"""oasisd — Local HTTP bridge + PWA host for Oasis Ambient smart lights.

Stdlib Python only. Holds the ESP RainMaker session (%LOCALAPPDATA%/oasis/tokens.json),
polls cloud state in the background, applies optimistic state on writes so controls
don't snap back during the ~20s cloud echo lag, and serves a phone-first PWA.

Usage:
    python oasisd.py [--host 127.0.0.1] [--port 8765]
"""

from __future__ import annotations

import argparse
import functools
import json
import mimetypes
import os
import socket
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, NamedTuple

import oasis_auth
import oasis_commands
import oasis_windows
import oasis_probe


API_BASE = "https://0sb7eb48mj.execute-api.us-east-1.amazonaws.com/dev/v1"
COGNITO_BASE = "https://applogin.heyoasis.com"
CLIENT_ID = "20hc2tbnm5cqipo83tq7fr6lt1"

DATA_DIR = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "oasis")
TOKEN_FILE = os.path.join(DATA_DIR, "tokens.json")
WEB_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "web")

POLL_INTERVAL_S = 10.0
OPTIMISTIC_TTL_S = 35.0
MIN_KELVIN = 1000
MAX_KELVIN = 4000

# Color calibration for SM5235E linear PWM channels:
# sRGB -> linear gamma fixes washed-out mixed hues (orange/purple/pink/cyan);
# per-channel gain trims over-bright green/blue emitters.
RGB_GAMMA = 2.2
RGB_GAIN = (1.0, 0.72, 0.85)  # (R, G, B)

PRESETS = [
    {"name": "Bright", "kelvin": 4000},
    {"name": "Neutral", "kelvin": 3600},
    {"name": "Soft", "kelvin": 3200},
    {"name": "Glow", "kelvin": 2800},
    {"name": "Amber", "kelvin": 2400},
    {"name": "Candle", "kelvin": 2000},
    {"name": "Dusk", "kelvin": 1500},
    {"name": "Maui", "kelvin": 1100},
    {"name": "Red", "kelvin": 1000},
]

COLOR_SWATCHES = [
    {"name": "Crimson", "hex": "#ff1e1e"},
    {"name": "Sunset", "hex": "#ff6b2b"},
    {"name": "Gold", "hex": "#ffbf00"},
    {"name": "Emerald", "hex": "#10b981"},
    {"name": "Cyan", "hex": "#06b6d4"},
    {"name": "Ocean", "hex": "#2563eb"},
    {"name": "Violet", "hex": "#8b5cf6"},
    {"name": "Magenta", "hex": "#ec4899"},
]

PARAM_POWER = ("Power", "power", "switch")
PARAM_BRIGHTNESS = ("Brightness", "brightness")
PARAM_CCT = ("CCT", "Temperature", "temperature", "color_temp")


def _resolve_param(names: list[str], candidates: tuple[str, ...]) -> str | None:
    for cand in candidates:
        for name in names:
            if name and name.lower() == cand.lower():
                return name
    for cand in candidates:
        for name in names:
            if name and cand.lower() in name.lower():
                return name
    return None


def _http_json(
    url: str,
    *,
    method: str = "GET",
    headers: dict[str, str] | None = None,
    json_body: Any = None,
    form_body: dict[str, str] | None = None,
    timeout: float = 20.0,
) -> Any:
    hdrs = dict(headers or {})
    data: bytes | None = None
    if json_body is not None:
        data = json.dumps(json_body).encode("utf-8")
        hdrs.setdefault("Content-Type", "application/json")
    elif form_body is not None:
        data = urllib.parse.urlencode(form_body).encode("utf-8")
        hdrs.setdefault("Content-Type", "application/x-www-form-urlencoded")
    req = urllib.request.Request(url, data=data, method=method, headers=hdrs)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {e.code} {url}: {body}") from None


def _parse_hex_color(val: Any) -> tuple[str, tuple[int, int, int]]:
    if isinstance(val, str):
        s = val.strip().lstrip("#")
        if len(s) == 3:
            s = "".join(c * 2 for c in s)
        if len(s) != 6:
            raise ValueError(f"Invalid hex color: {val!r}")
        r, g, b = int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16)
        return f"#{r:02x}{g:02x}{b:02x}", (r, g, b)
    if isinstance(val, dict):
        r = max(0, min(255, int(round(float(val.get("r", val.get("red", 0)))))))
        g = max(0, min(255, int(round(float(val.get("g", val.get("green", 0)))))))
        b = max(0, min(255, int(round(float(val.get("b", val.get("blue", 0)))))))
        return f"#{r:02x}{g:02x}{b:02x}", (r, g, b)
    raise ValueError(f"Invalid color: {val!r}")


def _rgb_to_pwm(rgb: tuple[int, int, int], brightness_pct: int) -> tuple[float, float, float]:
    """Convert sRGB (0-255) + brightness % to gamma-corrected, gain-balanced PWM (0.0-1.0)."""
    scale = max(0.02, min(1.0, (brightness_pct / 100.0) ** 1.6))
    out = []
    for ch, gain in zip(rgb, RGB_GAIN):
        lin = (max(0, min(255, ch)) / 255.0) ** RGB_GAMMA
        out.append(round(min(1.0, lin * gain * scale), 4))
    return out[0], out[1], out[2]


def session_operation(method):
    """Finish each poll or write under the account it started with."""
    @functools.wraps(method)
    def wrapped(self, *args, **kwargs):
        with self._session_lock:
            if not self.signed_in():
                raise RuntimeError("Sign in on the bridge computer first.")
            return method(self, *args, **kwargs)
    return wrapped


class ColorState(NamedTuple):
    hex: str
    brightness: int
    cloud_brightness: int
    kelvin: int


class OasisBridge:
    """Thread-safe RainMaker client with background polling and optimistic state."""

    def __init__(self, token_file: str = TOKEN_FILE) -> None:
        self._token_file = token_file
        self._lock = threading.RLock()
        self._session_lock = threading.RLock()
        self._tokens: dict[str, Any] = self._load_tokens()
        self._lights: list[dict[str, Any]] = []
        self._pending: dict[str, dict[str, Any]] = {}  # node_id -> {values, expires_at}
        self._color_state: dict[str, ColorState] = {}
        self._updated_at: float = 0.0
        self._last_rtt_ms: int | None = None
        self._last_error: str | None = None
        self._stop = threading.Event()
        self._poll_thread = threading.Thread(target=self._poll_loop, daemon=True)

    def start(self) -> None:
        try:
            if self.signed_in():
                self.refresh()
        except Exception as e:
            with self._lock:
                self._last_error = str(e)
        self._poll_thread.start()

    def stop(self) -> None:
        self._stop.set()

    # -- token handling -------------------------------------------------

    def signed_in(self):
        with self._lock:
            return bool(self._tokens)

    def change_login(self, tokens):
        with self._session_lock, self._lock:
            oasis_probe.commit_session(self._token_file, self._tokens or None, tokens)
            self._tokens = tokens or {}
            self._lights.clear()
            self._pending.clear()
            self._color_state.clear()
            self._last_error = self._last_rtt_ms = None
            self._updated_at = 0

    def _load_tokens(self) -> dict[str, Any]:
        if not os.path.isfile(self._token_file):
            return {}
        with open(self._token_file, encoding="utf-8") as f:
            return json.load(f)

    def _read_disk_tokens(self) -> dict[str, Any] | None:
        if not os.path.isfile(self._token_file):
            return None
        try:
            with open(self._token_file, encoding="utf-8") as f:
                data = json.load(f)
            return data if isinstance(data, dict) else None
        except Exception:
            return None

    def _refresh_tokens(self) -> None:
        disk = self._read_disk_tokens()
        if disk is None or not oasis_probe._same_session(self._tokens, disk):
            raise RuntimeError("Session changed; restart oasisd to use the new login")
        rt = self._tokens.get("refresh_token")
        if not rt:
            raise RuntimeError("No refresh_token available; run oasis_probe.py login")
        if self._tokens.get("auth_mode") == "password" and self._tokens.get("username"):
            resp = _http_json(
                f"{API_BASE}/login2",
                method="POST",
                json_body={"user_name": self._tokens["username"], "refreshtoken": rt},
            )
        else:
            resp = _http_json(
                f"{COGNITO_BASE}/oauth2/token",
                method="POST",
                form_body={
                    "grant_type": "refresh_token",
                    "client_id": CLIENT_ID,
                    "refresh_token": rt,
                },
            )
        if not oasis_probe._extract_access_token(resp):
            raise RuntimeError("Token refresh did not return an access token")
        self._tokens = oasis_probe.commit_session(
            self._token_file, self._tokens, oasis_probe._normalize_tokens(resp), merge=True
        )

    def _api(self, method: str, path: str, payload: Any = None) -> Any:
        with self._lock:
            if not oasis_probe._same_session(self._tokens, self._read_disk_tokens() or {}):
                raise RuntimeError("Session changed; restart oasisd to use the new login")
            if time.time() - self._tokens.get("obtained", 0) > 3000:
                self._refresh_tokens()
            preferred = self._tokens.get("token_field", "access_token")
            token = self._tokens.get(preferred) or self._tokens.get("access_token") or self._tokens.get("id_token")

        url = f"{API_BASE}{path}"
        try:
            return _http_json(
                url, method=method, headers={"Authorization": token}, json_body=payload
            )
        except RuntimeError as e:
            if not str(e).startswith(("HTTP 401 ", "HTTP 403 ")):
                raise
            with self._lock:
                self._refresh_tokens()
                preferred = self._tokens.get("token_field", "access_token")
                token = self._tokens.get(preferred) or self._tokens.get("access_token")
            return _http_json(
                url, method=method, headers={"Authorization": token}, json_body=payload
            )

    # -- polling & state ------------------------------------------------

    def _poll_loop(self) -> None:
        while not self._stop.wait(POLL_INTERVAL_S):
            if not self.signed_in():
                continue
            try:
                self.refresh()
            except Exception as e:
                with self._lock:
                    self._last_error = str(e)

    @session_operation
    def refresh(self) -> list[dict[str, Any]]:
        t0 = time.time()
        try:
            data = self._api("GET", "/user/nodes?node_details=true")
        except Exception:
            oasis_commands.connectivity(self._token_file)
            raise
        rtt_ms = int((time.time() - t0) * 1000)

        lights: list[dict[str, Any]] = []
        for node in data.get("node_details", []) or []:
            nid = node.get("id") or node.get("node_id") or ""
            config = node.get("config", {}) or {}
            params = node.get("params", {}) or {}
            online = bool(
                (node.get("status", {}) or {})
                .get("connectivity", {})
                .get("connected", False)
            )
            for dev in config.get("devices", []) or []:
                dname = dev.get("name") or "Light"
                dparams = params.get(dname, {}) or {}
                pdefs = dev.get("params", []) or []
                names = [p.get("name") for p in pdefs] or list(dparams)
                kp = _resolve_param(names, PARAM_POWER) or "Power"
                kb = _resolve_param(names, PARAM_BRIGHTNESS) or "Brightness"
                kc = _resolve_param(names, PARAM_CCT) or "CCT"
                lights.append(
                    {
                        "id": nid,
                        "device": dname,
                        "name": dparams.get("Name") or dname,
                        "serial": dparams.get("Serial Number") or "",
                        "fw_version": dparams.get("FW Version") or "",
                        "online": online,
                        "power": bool(dparams.get(kp, False)),
                        "brightness": int(dparams.get(kb, 80)),
                        "kelvin": int(dparams.get(kc, 2800)),
                        "keys": {"power": kp, "brightness": kb, "kelvin": kc},
                    }
                )

        oasis_commands.connectivity(self._token_file, [l["online"] for l in lights])
        lights.sort(key=lambda x: x["name"].lower())
        now = time.time()
        with self._lock:
            self._lights = lights
            self._updated_at = now
            self._last_rtt_ms = rtt_ms
            self._last_error = None
            # Clear optimistic entries once cloud echoes match or TTL expires
            for light in lights:
                nid = light["id"]
                pend = self._pending.get(nid)
                if pend:
                    if now < pend["expires_at"] and any(
                        light.get(k) != v for k, v in pend["values"].items()
                    ):
                        continue
                    self._pending.pop(nid, None)
                # Light Set may leave the cloud's white brightness unchanged.
                color = self._color_state.get(nid)
                if color and (not light["power"] or light["kelvin"] != color.kelvin
                              or light["brightness"] not in (color.cloud_brightness, color.brightness)):
                    self._color_state.pop(nid)
            return self._merged_lights_locked()

    def _merged_lights_locked(self) -> list[dict[str, Any]]:
        now = time.time()
        out = []
        for idx, light in enumerate(self._lights):
            color = self._color_state.get(light["id"])
            item = {
                "index": idx,
                "id": light["id"],
                "name": light["name"],
                "serial": light["serial"],
                "fw_version": light["fw_version"],
                "online": light["online"],
                "power": light["power"],
                "brightness": color.brightness if color else light["brightness"],
                "kelvin": light["kelvin"],
                "mode": "color" if color else "white",
                "color": color.hex if color else None,
                "syncing": False,
            }
            pend = self._pending.get(light["id"])
            if pend and now < pend["expires_at"]:
                item.update(pend["values"])
                item["syncing"] = True
            out.append(item)
        return out

    def snapshot(self) -> dict[str, Any]:
        with self._lock:
            return {
                "signedIn": bool(self._tokens),
                "ok": self._last_error is None,
                "error": self._last_error,
                "updated_at": self._updated_at,
                "rtt_ms": self._last_rtt_ms,
                "presets": PRESETS,
                "swatches": COLOR_SWATCHES,
                "lights": self._merged_lights_locked(),
            }

    # -- commands -------------------------------------------------------

    def _normalize_cmd(self, body: dict[str, Any]) -> dict[str, Any]:
        cmd: dict[str, Any] = {}
        if "power" in body and body["power"] is not None:
            cmd["power"] = bool(body["power"])
        if cmd.get("power") is False:
            return cmd
        if body.get("color") is not None and body.get("kelvin") is not None:
            raise ValueError("Choose either color or kelvin")
        b_raw = body.get("brightness", body.get("brightness_pct"))
        if b_raw is not None:
            cmd["brightness"] = max(1, min(100, int(round(float(b_raw)))))
            cmd.setdefault("power", True)
        if "color" in body and body["color"] is not None:
            hex_str, rgb = _parse_hex_color(body["color"])
            cmd["color"] = hex_str
            cmd["_rgb"] = rgb
            cmd["mode"] = "color"
            cmd.setdefault("power", True)
        elif "kelvin" in body and body["kelvin"] is not None:
            cmd["kelvin"] = max(MIN_KELVIN, min(MAX_KELVIN, int(round(float(body["kelvin"])))))
            cmd["mode"] = "white"
            cmd["color"] = None
            cmd.setdefault("power", True)
        if not cmd:
            raise ValueError("Specify at least one of: power, brightness, kelvin, color")
        return cmd

    def _for_light(self, light: dict[str, Any], cmd: dict[str, Any]) -> dict[str, Any]:
        if not cmd.get("color") or "brightness" in cmd:
            return cmd
        color = self._color_state.get(light["id"])
        level = color.brightness if color else light["brightness"]
        pending = self._pending.get(light["id"])
        if pending and time.time() < pending["expires_at"]:
            level = pending["values"].get("brightness", level)
        return {**cmd, "brightness": level}

    def _build_put_entry(self, light: dict[str, Any], cmd: dict[str, Any]) -> dict[str, Any]:
        keys = light["keys"]
        dev_payload: dict[str, Any] = {}

        # Determine if this command should drive 5-channel RGB Light Set
        color = self._color_state.get(light["id"])
        active_hex = cmd.get("color", color.hex if color else None)
        is_color_write = (
            cmd.get("mode") == "color"
            or (active_hex is not None and "brightness" in cmd and "kelvin" not in cmd and cmd.get("power") is not False)
        )

        if is_color_write and active_hex:
            _, rgb = _parse_hex_color(active_hex)
            b_pct = cmd["brightness"]
            r_pwm, g_pwm, b_pwm = _rgb_to_pwm(rgb, b_pct)
            if not light["power"] or self._pending.get(light["id"], {}).get("values", {}).get("power") is False:
                dev_payload[keys["power"]] = True
            dev_payload["Light Set"] = {
                "red": r_pwm,
                "green": g_pwm,
                "blue": b_pwm,
                "cold": 0.0,
                "warm": 0.0,
            }
            return {"node_id": light["id"], "payload": {light["device"]: dev_payload}}

        if "power" in cmd:
            dev_payload[keys["power"]] = cmd["power"]
        if "brightness" in cmd:
            dev_payload[keys["brightness"]] = cmd["brightness"]
        if "kelvin" in cmd:
            dev_payload[keys["kelvin"]] = cmd["kelvin"]
        return {"node_id": light["id"], "payload": {light["device"]: dev_payload}}

    def _record_pending_locked(self, light: dict[str, Any], cmd: dict[str, Any], now: float) -> None:
        light_id = light["id"]
        color = self._color_state.get(light_id)
        if cmd.get("mode") == "white" or cmd.get("power") is False:
            self._color_state.pop(light_id, None)
        elif cmd.get("color") or (color and "brightness" in cmd):
            self._color_state[light_id] = ColorState(
                cmd.get("color") or color.hex, cmd["brightness"], light["brightness"], light["kelvin"]
            )

        public_cmd = {k: v for k, v in cmd.items() if not k.startswith("_")}
        pending = self._pending.get(light_id)
        existing = pending["values"] if pending and now < pending["expires_at"] else {}
        merged = dict(existing)
        if cmd.get("power") is False:
            merged.clear()
        elif cmd.get("color"):
            merged.pop("kelvin", None)
        merged.update(public_cmd)
        self._pending[light_id] = {
            "values": merged,
            "expires_at": now + OPTIMISTIC_TTL_S,
        }

    @session_operation
    def set_one(self, target: str, body: dict[str, Any]) -> dict[str, Any]:
        cmd = self._normalize_cmd(body)
        with self._lock:
            light = None
            if target.isdigit():
                idx = int(target)
                if 0 <= idx < len(self._lights):
                    light = self._lights[idx]
            else:
                tl = target.lower()
                for item in self._lights:
                    if item["id"].lower() == tl or item["name"].lower() == tl:
                        light = item
                        break
            if light is None:
                raise KeyError(f"Light not found: {target}")
            cmd = self._for_light(light, cmd)
        return self._send([(light, cmd)])

    @session_operation
    def set_all(self, body: dict[str, Any]) -> dict[str, Any]:
        cmd = self._normalize_cmd(body)
        return self._send([(light, self._for_light(light, cmd)) for light in self._lights])

    @session_operation
    def set_batch(self, body: dict[str, Any]) -> dict[str, Any]:
        # Explicit targets let the web app combine room and individual adjustments.
        changes = body.get("changes")
        if not isinstance(changes, dict) or not changes:
            raise ValueError("Expected light changes")
        lights = {light["id"]: light for light in self._lights}
        targets = []
        for nid, change in changes.items():
            if nid not in lights or not isinstance(change, dict):
                raise ValueError("Unknown light or invalid command")
            light = lights[nid]
            targets.append((light, self._for_light(light, self._normalize_cmd(change))))
        return self._send(targets)

    def _send(self, targets):
        if not targets:
            raise RuntimeError("No lights discovered yet")
        entries = [self._build_put_entry(light, cmd) for light, cmd in targets]
        resp, failed, ack_ms = oasis_commands.send(
            self._token_file, entries, lambda: self._api("PUT", "/user/nodes/params", entries)
        )
        now = time.time()
        with self._lock:
            for light, cmd in targets:
                if light["id"] not in failed:
                    self._record_pending_locked(light, cmd, now)
            snap = self.snapshot()
        if failed:
            raise RuntimeError(f"RainMaker did not confirm {len(failed)} of {len(targets)} lights")
        return {"ok": True, "ack_ms": ack_ms, "response": resp, "state": snap}


def make_handler(bridge: OasisBridge):
    auth = oasis_auth.LocalAuth(bridge)

    class Handler(BaseHTTPRequestHandler):
        local_auth = auth

        def log_message(self, fmt, *args):
            # Never include request targets, which may contain private URLs.
            pass

        def end_headers(self):
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Referrer-Policy", "no-referrer")
            super().end_headers()

        def _auth(self, action):
            port = self.server.server_port
            if not oasis_auth.local_request(
                self.client_address[0], self.server.server_address[0], port,
                self.headers, native=action == "handoff"
            ):
                return self._send_json(403, {"error": "Local sign-in only."})
            try:
                if len(self.headers.get_all("Content-Length", [])) != 1:
                    raise ValueError()
                if not 0 < int(self.headers["Content-Length"]) <= 16384:
                    raise ValueError()
                body = self._read_json()
                if not isinstance(body, dict):
                    raise ValueError()
                result = auth.handle(action, body, port, self.headers.get("X-Afterglow-Nonce"),
                                     self.server.server_address[0])
            except PermissionError:
                return self._send_json(403, {"error": "Access denied."})
            except Exception:
                return self._send_json(400, {"error": "Request failed. Check your details or start sign-in again."})
            self._send_json(200, result)

        def _send_json(self, code: int, obj: Any) -> None:
            raw = json.dumps(obj).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(raw)

        def _send_file(self, rel_path: str, content_type: str | None = None) -> None:
            full = os.path.normpath(os.path.join(WEB_DIR, rel_path))
            if not full.startswith(os.path.normpath(WEB_DIR)) or not os.path.isfile(full):
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "not found"})
                return
            with open(full, "rb") as f:
                raw = f.read()
            ctype = content_type or mimetypes.guess_type(full)[0] or "application/octet-stream"
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-cache")
            self.end_headers()
            self.wfile.write(raw)

        def _read_json(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0") or "0")
            if length <= 0:
                return {}
            raw = self.rfile.read(length).decode("utf-8", errors="replace")
            return json.loads(raw) if raw.strip() else {}

        def do_GET(self) -> None:
            path = urllib.parse.urlparse(self.path).path
            if path in ("/", "/index.html"):
                return self._send_file("index.html", "text/html; charset=utf-8")
            if path == "/manifest.webmanifest":
                return self._send_file("manifest.webmanifest", "application/manifest+json; charset=utf-8")
            if path == "/signin.js":
                return self._send_file("signin.js", "application/javascript; charset=utf-8")
            if path == "/sw.js":
                return self._send_file("sw.js", "application/javascript; charset=utf-8")
            if path == "/icon.svg":
                return self._send_file("icon.svg", "image/svg+xml")
            if path in ("/api/lights", "/lights"):
                return self._send_json(HTTPStatus.OK, bridge.snapshot())
            if path == "/api/health":
                return self._send_json(HTTPStatus.OK, {"ok": True})
            self._send_json(HTTPStatus.NOT_FOUND, {"error": "not found"})

        def do_POST(self) -> None:
            path = urllib.parse.urlparse(self.path).path
            if path.startswith("/api/auth/"):
                return self._auth(path[len("/api/auth/"):])
            try:
                body = self._read_json()
                if path == "/api/refresh":
                    bridge.refresh()
                    return self._send_json(HTTPStatus.OK, bridge.snapshot())
                if path == "/api/batch/set":
                    return self._send_json(HTTPStatus.OK, bridge.set_batch(body))
                if path in ("/api/all/set", "/all/set"):
                    return self._send_json(HTTPStatus.OK, bridge.set_all(body))
                parts = [p for p in path.split("/") if p]
                # /api/light/<id>/set or /light/<id>/set
                if len(parts) == 4 and parts[0] == "api" and parts[1] == "light" and parts[3] == "set":
                    return self._send_json(
                        HTTPStatus.OK, bridge.set_one(urllib.parse.unquote(parts[2]), body)
                    )
                if len(parts) == 3 and parts[0] == "light" and parts[2] == "set":
                    return self._send_json(
                        HTTPStatus.OK, bridge.set_one(urllib.parse.unquote(parts[1]), body)
                    )
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            except KeyError as e:
                self._send_json(HTTPStatus.NOT_FOUND, {"ok": False, "error": str(e)})
            except ValueError as e:
                self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": str(e)})
            except Exception as e:
                self._send_json(HTTPStatus.BAD_GATEWAY, {"ok": False, "error": str(e)})

    return Handler


def main() -> None:
    parser = argparse.ArgumentParser(description="Afterglow local bridge + PWA server")
    parser.add_argument("--host", default=os.environ.get("OASIS_HOST", "127.0.0.1"))
    parser.add_argument("--port", type=int, default=int(os.environ.get("OASIS_PORT", "8765")))
    parser.add_argument("--no-browser", action="store_true", help="Run without opening a browser")
    actions = parser.add_mutually_exclusive_group()
    actions.add_argument("--register-handler", action="store_true")
    actions.add_argument("--unregister-handler", action="store_true")
    actions.add_argument("--callback", help=argparse.SUPPRESS)
    args = parser.parse_args()
    if args.callback is not None:
        try:
            oasis_windows.forward(args.callback)
        except Exception:
            parser.exit(1, "No matching Afterglow sign-in.\n")
        return
    if args.register_handler or args.unregister_handler:
        try:
            oasis_windows.configure(args.register_handler)
        except (RuntimeError, OSError):
            parser.exit(1, "Cannot safely change the Windows handler.\n")
        print("Afterglow handler enabled." if args.register_handler else "Afterglow handler removed.")
        return

    bridge = OasisBridge()
    class IPv6Server(ThreadingHTTPServer):
        address_family = socket.AF_INET6

    server_type = IPv6Server if ":" in args.host else ThreadingHTTPServer
    server = server_type((args.host, args.port), make_handler(bridge))
    bridge.start()
    host = server.server_address[0]
    address = f"[{host}]" if ":" in host else host
    url = f"http://{address}:{server.server_port}"
    print(f"oasisd listening on {url} (Ctrl+C to stop)", flush=True)
    if not args.no_browser and host in ("127.0.0.1", "::1"):
        threading.Thread(target=webbrowser.open, args=(url,), daemon=True).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down oasisd...", flush=True)
    finally:
        bridge.stop()
        server.server_close()
        server.RequestHandlerClass.local_auth.cancel()


if __name__ == "__main__":
    main()
