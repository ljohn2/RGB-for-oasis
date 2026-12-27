"""Loopback-only integration tests with fake Oasis responses and registry."""
import contextlib
import http.client
import io
import json
import os
from pathlib import Path
import tempfile
import threading
import unittest
from concurrent.futures import ThreadPoolExecutor
from email.message import Message
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

import oasis_auth
import oasis_probe as probe
import oasis_windows as windows
import oasisd


class Registry:
    HKEY_CURRENT_USER, HKEY_CLASSES_ROOT, REG_SZ, KEY_SET_VALUE = range(4)

    def __init__(self):
        self.keys = {}

    def OpenKey(self, hive, path, *args):
        if (hive, path) not in self.keys:
            raise FileNotFoundError()
        return contextlib.nullcontext((hive, path))

    def CreateKey(self, hive, path):
        self.keys.setdefault((hive, path), {})
        return self.OpenKey(hive, path)

    def QueryInfoKey(self, key):
        hive, path = key
        children = [p for h, p in self.keys if h == hive and p.rpartition("\\")[0] == path]
        return len(children), len(self.keys[key]), 0

    def QueryValueEx(self, key, name):
        if name not in self.keys[key]:
            raise FileNotFoundError()
        return self.keys[key][name]

    def SetValueEx(self, key, name, reserved, kind, value):
        self.keys[key][name] = (value, kind)

    def DeleteValue(self, key, name):
        del self.keys[key][name]

    def DeleteKey(self, hive, path):
        del self.keys[hive, path]


class ColorTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.bridge = oasisd.OasisBridge(os.path.join(tmp.name, "tokens.json"))
        self.bridge._tokens = {"test": True}
        self.nodes = [{"id": name, "config": {"devices": [{"name": "Light"}]},
                       "params": {"Light": {"Name": name, "Power": True, "Brightness": 80}}}
                      for name in ("a", "b")]
        self.writes = []

        def api(method, path, body=None):
            if method == "GET":
                return {"node_details": self.nodes}
            self.writes.append([item["payload"]["Light"] for item in body])
            return {}

        self.bridge._api = api
        self.bridge.refresh()

    def test_batch_preserves_off_and_separates_modes(self):
        self.bridge.set_batch({"changes": {
            "a": {"power": False, "color": "#ff0000", "brightness": 80},
            "b": {"kelvin": 2500, "brightness": 45},
        }})
        self.assertEqual(self.writes, [[{"Power": False}, {"Power": True, "CCT": 2500, "Brightness": 45}]])
        with self.assertRaises(ValueError):
            self.bridge.set_all({"color": "#ff0000", "kelvin": 4000})
        with self.assertRaises(ValueError):
            self.bridge.set_batch({"changes": {"a": {"power": True}, "unknown": {"power": True}}})
        self.assertEqual(len(self.writes), 1)

    def test_partial_success_only_updates_confirmed_light(self):
        with patch.object(self.bridge, "_api", return_value=[
            {"node_id": "b", "status": "failure", "description": "private"},
            {"node_id": "a", "status": "success"},
        ]) as api:
            with self.assertRaisesRegex(RuntimeError, "1 of 2"):
                self.bridge.set_all({"color": "#ff0000"})
            api.assert_called_once()
        a, b = self.bridge.snapshot()["lights"]
        self.assertEqual(a["mode"], "color")
        self.assertEqual(b["mode"], "white")
        self.assertFalse(b["syncing"])

    def test_off_then_rgb_during_cloud_delay_powers_back_on(self):
        self.bridge.set_one("a", {"power": False})
        self.bridge.set_one("a", {"color": "#ff0000"})
        self.assertEqual(set(self.writes[-1][0]), {"Power", "Light Set"})
        self.assertTrue(self.writes[-1][0]["Power"])

    def test_color_uses_pending_white_brightness(self):
        self.bridge.set_one("a", {"brightness": 20})
        self.bridge.refresh()
        self.bridge.set_one("a", {"color": "#00ff00"})
        self.assertEqual(self.writes[-1][0]["Light Set"]["green"], 0.0548)

    def test_group_color_preserves_each_level_across_delayed_poll(self):
        self.bridge.set_all({"color": "#ff0000", "brightness": 20})
        self.bridge.set_one("b", {"brightness": 55})
        self.bridge.refresh()
        self.bridge.set_all({"color": "#00ff00"})
        self.assertEqual([v["Light Set"]["green"] for v in self.writes[-1]],
                         [oasisd._rgb_to_pwm((0, 255, 0), b)[1] for b in (20, 55)])

    def test_rgb_survives_unchanged_white_level_until_external_change(self):
        self.bridge.set_one("a", {"color": "#ff0000", "brightness": 20})
        with patch("oasisd.time.time", return_value=self.bridge._pending["a"]["expires_at"] + 1):
            light = self.bridge.refresh()[0]
            self.assertEqual((light["brightness"], light["syncing"]), (20, False))
            self.nodes[0]["params"]["Light"]["Brightness"] = 60
            light = self.bridge.refresh()[0]
            self.assertEqual((light["brightness"], light["mode"]), (60, "white"))

    def test_white_and_power_off_clear_color(self):
        for command in ({"kelvin": 2700}, {"power": False}):
            self.bridge.set_one("a", {"color": "#ff0000"})
            self.bridge.set_one("a", command)
            self.assertIsNone(self.bridge.snapshot()["lights"][0]["color"])
            self.bridge.set_one("a", {"brightness": 40})
            self.assertNotIn("Light Set", self.writes[-1][0])


class AuthTests(unittest.TestCase):
    def setUp(self):
        stack = contextlib.ExitStack()
        self.addCleanup(stack.close)
        self.root = Path(stack.enter_context(tempfile.TemporaryDirectory()))
        self.registry = stack.enter_context(patch.object(windows, "winreg", Registry()))
        stack.enter_context(patch.object(probe, "STATE_F", str(self.root / "pkce.json")))
        stack.enter_context(patch.object(probe, "TOKEN_F", str(self.root / "tokens.json")))
        self.exchange = stack.enter_context(patch.object(
            probe, "post_form", return_value={"access_token": "example-token"}))
        self.bridge = oasisd.OasisBridge(probe.TOKEN_F)
        self.server = oasisd.ThreadingHTTPServer(("127.0.0.1", 0), oasisd.make_handler(self.bridge))
        self.auth = self.server.RequestHandlerClass.local_auth
        self.port = self.server.server_port
        thread = threading.Thread(target=self.server.serve_forever, args=(0.01,), daemon=True)
        thread.start()
        stack.callback(self.auth.cancel)
        stack.callback(self.server.server_close)
        stack.callback(self.server.shutdown)

    def post(self, action, body=None, native=False, **headers):
        default = {"Content-Type": "application/json"}
        if not native:
            default.update({"Origin": f"http://127.0.0.1:{self.port}", "X-Afterglow": "1"})
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=3)
        try:
            conn.request("POST", "/api/auth/" + action, json.dumps(body or {}), default | headers)
            resp = conn.getresponse()
            return resp.status, json.loads(resp.read())
        finally:
            conn.close()

    def begin(self):
        status, data = self.post("begin", {"provider": "SignInWithApple"})
        self.assertEqual(status, 200)
        q = parse_qs(urlsplit(data["url"]).query)
        self.assertEqual(q["identity_provider"], ["SignInWithApple"])
        self.assertIn("aws.cognito.signin.user.admin", q["scope"][0].split())
        self.assertEqual(q["code_challenge_method"], ["S256"])
        self.assertNotIn("verifier", data["url"])
        return probe.REDIRECT + "?code=synthetic&state=" + q["state"][0]

    def test_registration_round_trip_and_foreign_ownership(self):
        r = self.registry
        for key in [(r.HKEY_CLASSES_ROOT, "rainmaker"), (r.HKEY_CURRENT_USER, windows.CHOICE),
                    (r.HKEY_CURRENT_USER, windows.ROOT)]:
            r.keys[key] = {}
            self.assertEqual(windows.status(), "conflict")
            for enabled in (True, False):
                with self.assertRaises(RuntimeError):
                    windows.configure(enabled)
            self.assertEqual(r.keys, {key: {}})
            r.keys.clear()
        self.assertEqual(self.post("handler", {"enable": True})[0], 200)
        self.assertEqual(windows.status(), "enabled")
        self.assertEqual(self.post("handler", {"enable": False})[0], 200)
        self.assertFalse(r.keys)
        windows.configure(True)
        command = (r.HKEY_CURRENT_USER, windows.ROOT + r"\shell\open\command")
        r.keys[command][""] = ("third party", r.REG_SZ)
        with self.assertRaises(RuntimeError):
            windows.configure(False)
        self.assertIn(command, r.keys)

    def test_local_only(self):
        self.assertEqual(self.post("status")[0], 200)
        for key in ["Host", "Origin", "Forwarded", "X-Forwarded-For", "X-Forwarded-Host",
                    "Tailscale-User-Login", "Via", "Content-Type", "Sec-Fetch-Site", "X-Afterglow"]:
            self.assertEqual(self.post("handler", {"enable": True}, **{key: "other"})[0], 403, key)
        self.assertFalse(self.registry.keys)
        self.assertEqual(self.post("status", native=True)[0], 403)
        h = Message()
        for k, v in {"Host": "[::1]:8765", "Origin": "http://[::1]:8765",
                     "X-Afterglow": "1", "Content-Type": "application/json"}.items():
            h[k] = v
        self.assertTrue(oasis_auth.local_request("::1", "::1", 8765, h))
        self.assertFalse(oasis_auth.local_request("192.0.2.1", "::1", 8765, h))
        self.assertFalse(oasis_auth.local_request("::1", "::", 8765, h))
        h["Host"] = "[::1]:8765"
        self.assertFalse(oasis_auth.local_request("::1", "::1", 8765, h))

    def test_native_nonce_and_single_use(self):
        windows.configure(True)
        url = self.begin()
        for nonce in ("", "wrong"):
            result = self.post("handoff", {"url": url}, native=True, **{"X-Afterglow-Nonce": nonce})
            self.assertEqual(result[0], 403)
        self.exchange.assert_not_called()
        windows.forward(url)
        self.assertTrue(self.bridge.signed_in())
        with self.assertRaises(FileNotFoundError):
            windows.forward(url)
        self.exchange.assert_called_once()
        self.assertNotIn("example-token", str(self.post("status")))

    def test_browser_rejects_mismatches_and_replay(self):
        old = self.begin()
        url = self.begin()
        for bad in [old, url + "&state=extra", url + "#frag", url + "&code=extra",
                    url.replace("rainmaker:", "other:"), url.replace("state=", "state=%20")]:
            self.assertEqual(self.post("callback", {"url": bad})[0], 400)
        self.exchange.assert_not_called()
        verifier = self.auth.pending["verifier"]
        with ThreadPoolExecutor(2) as pool:
            results = list(pool.map(lambda _: self.post("callback", {"url": url})[0], range(2)))
        self.assertEqual(sorted(results), [200, 400])
        self.exchange.assert_called_once()
        self.assertEqual(self.exchange.call_args.args[1]["code_verifier"], verifier)

    def test_expired_and_cancelled(self):
        url = self.begin()
        self.auth.pending["created"] -= 600
        self.assertEqual(self.post("callback", {"url": url})[0], 400)
        self.assertIsNone(self.auth.pending)
        url = self.begin().replace("code=synthetic", "error=access_denied")
        self.assertEqual(self.post("callback", {"url": url})[0], 400)
        self.assertIsNone(self.auth.pending)
        self.exchange.assert_not_called()

    def test_password_logout_and_session_switch(self):
        credentials = {"email": "a@example.com", "password": "dummy"}
        with patch.object(probe, "post_json", return_value={"access_token": "example"}):
            self.assertEqual(self.post("password", credentials)[0], 200)
        self.assertNotIn("dummy", Path(probe.TOKEN_F).read_text())
        self.bridge._lights.append({"id": "test"})
        self.assertEqual(self.post("logout")[0], 200)
        self.assertFalse(os.path.exists(probe.TOKEN_F))
        self.assertEqual(self.bridge.snapshot()["lights"], [])
        url = self.begin()
        probe.save(probe.TOKEN_F, {"session_id": "another-login"})
        self.assertEqual(self.post("callback", {"url": url})[0], 400)
        self.assertEqual(probe.load(probe.TOKEN_F)["session_id"], "another-login")

    def test_signout_during_cli_refresh_does_not_restore_session(self):
        probe.save(probe.TOKEN_F, {"access_token": "a", "refresh_token": "r", "obtained": 0})
        def logout(*args):
            os.remove(probe.TOKEN_F)
            return {"access_token": "stale"}
        self.exchange.side_effect = logout
        with self.assertRaisesRegex(RuntimeError, "Session changed"):
            probe.tokens()
        self.assertFalse(os.path.exists(probe.TOKEN_F))

    def test_cli_cannot_exchange_same_state_concurrently(self):
        with contextlib.redirect_stdout(io.StringIO()):
            probe.auth_url()
            state = probe.load(probe.STATE_F)["state"]
            url = probe.REDIRECT + "?state=" + state + "&code=sample"

            def concurrent(*args):
                with self.assertRaisesRegex(RuntimeError, "already being processed"):
                    probe.exchange(url)
                return {"access_token": "fresh"}

            self.exchange.side_effect = concurrent
            probe.exchange(url)
            self.exchange.assert_called_once()
            # Only the per-login PKCE claim is temporary. The empty session
            # lock file stays in place so different processes lock the same file.
            self.assertFalse(list(self.root.glob("pkce.json.*.lock")))

    def test_mac_cli_stays_independent(self):
        with patch.object(windows, "winreg", None), contextlib.redirect_stdout(io.StringIO()):
            probe.auth_url()
            state = probe.load(probe.STATE_F)
            self.begin()
            self.post("cancel")
            self.assertEqual(probe.load(probe.STATE_F), state)
            path = self.root / "callback.txt"
            path.write_text(probe.REDIRECT + "?code=demo&state=" + state["state"])
            probe.exchange(str(path))
            self.assertFalse(os.path.exists(probe.STATE_F))
            self.assertEqual(oasisd.OasisBridge(probe.TOKEN_F)._tokens["access_token"], "example-token")
            self.assertEqual(windows.status(), "unsupported")
            with patch.object(probe, "DIR", str(self.root)), patch.object(
                probe, "api_get", return_value={"node_details": []}
            ) as get:
                probe.probe()
                self.assertEqual(get.call_args.args[1], "example-token")

