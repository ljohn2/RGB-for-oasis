# Oasis Phase-0 probe: RainMaker cloud via Cognito PKCE (Google sign-in). Stdlib only.
# Subcommands:
#   signin [google|apple]
#   auth-url
#   exchange <redirect_url_or_file>
#   probe
#   diagnostics
#   set <index|name|node_id> <Power|Brightness|CCT> <value>
import base64
import getpass
import hashlib
import json
import os
import secrets
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import warnings
import webbrowser

import oasis_commands

HOST = "https://applogin.heyoasis.com"
CLIENT = "20hc2tbnm5cqipo83tq7fr6lt1"
REDIRECT = "rainmaker://com.mixtiles.oasis/success"
API = "https://0sb7eb48mj.execute-api.us-east-1.amazonaws.com/dev/v1"
SCOPE = "openid email profile aws.cognito.signin.user.admin"
PKCE_TTL_S = 600
DIR = os.path.join(os.environ.get("LOCALAPPDATA", os.path.expanduser("~")), "oasis")
os.makedirs(DIR, exist_ok=True)
STATE_F = os.path.join(DIR, "pkce.json")
TOKEN_F = os.path.join(DIR, "tokens.json")


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def save(path, data):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2)


def _request_json(req):
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            raw = r.read().decode("utf-8", errors="replace")
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {e.code} {req.full_url}: {body}") from None


def post_form(url, data):
    body = urllib.parse.urlencode(data).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=body,
        headers={"Content-Type": "application/x-www-form-urlencoded"},
    )
    return _request_json(req)


def post_json(url, payload):
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        method="POST",
        headers={"Content-Type": "application/json"},
    )
    return _request_json(req)


def api_get(path, tok, params=None):
    url = API + path + ("?" + urllib.parse.urlencode(params) if params else "")
    req = urllib.request.Request(url, headers={"Authorization": tok})
    return _request_json(req)


def api_put(path, tok, payload):
    req = urllib.request.Request(
        API + path,
        data=json.dumps(payload).encode("utf-8"),
        method="PUT",
        headers={"Authorization": tok, "Content-Type": "application/json"},
    )
    return _request_json(req)


def _normalize_tokens(payload):
    d = {}
    for src, dst in (
        ("access_token", "access_token"),
        ("accesstoken", "access_token"),
        ("id_token", "id_token"),
        ("idtoken", "id_token"),
        ("refresh_token", "refresh_token"),
        ("refreshtoken", "refresh_token"),
    ):
        if payload.get(src):
            d[dst] = payload[src]
    d["obtained"] = time.time()
    return d


def _extract_access_token(payload):
    if not isinstance(payload, dict):
        return ""
    for key in ("access_token", "accesstoken"):
        tok = payload.get(key)
        if isinstance(tok, str) and tok and not any(ch.isspace() or ord(ch) < 32 for ch in tok):
            return tok
    return ""


def _same_session(a, b):
    sid_a, sid_b = a.get("session_id"), b.get("session_id")
    if sid_a or sid_b:
        return sid_a == sid_b
    return (
        a.get("auth_mode") == b.get("auth_mode")
        and a.get("username") == b.get("username")
        and (
            (a.get("refresh_token") and a.get("refresh_token") == b.get("refresh_token"))
            or (a.get("access_token") and a.get("access_token") == b.get("access_token"))
        )
    )


def read_session(path):
    try:
        return load(path)
    except FileNotFoundError:
        return None


def commit_session(path, expected, tokens, *, merge=False):
    """Compare and update under one short process lock shared with the bridge."""
    path = os.path.abspath(path)
    directory = os.path.dirname(path)
    os.makedirs(directory, exist_ok=True)
    # A separate file keeps the lock stable across token replacement and logout.
    # Closing it releases the OS lock, including if a process exits unexpectedly.
    with open(path + ".lock", "a+b") as lock:
        if os.name == "nt":
            import msvcrt
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_LOCK, 1)
        else:
            import fcntl
            fcntl.flock(lock, fcntl.LOCK_EX)
        current = read_session(path)
        if current != expected and not (
            current and expected and _same_session(current, expected)
        ):
            raise RuntimeError("Session changed. The newer session was left untouched.")
        if merge:
            # Probe and refresh own different fields. Apply only their changes
            # to the latest session while holding the shared writer lock.
            if not current:
                raise RuntimeError("Session changed. Please sign in again.")
            tokens = {**current, **tokens}
        if tokens is None:
            if current is not None:
                os.remove(path)
            return
        # Readers should see either a complete old file or a complete new one.
        fd, name = tempfile.mkstemp(dir=directory)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as tmp:
                json.dump(tokens, tmp, indent=2)
            os.replace(name, path)
            return tokens
        except BaseException:
            os.remove(name)
            raise


def _clear_state_file(expected_state=None):
    if expected_state is not None:
        try:
            current = load(STATE_F)
            if not isinstance(current, dict) or current.get("state") != expected_state:
                return
        except Exception:
            return
    try:
        os.remove(STATE_F)
    except FileNotFoundError:
        pass


class OAuthRejected(RuntimeError):
    """The current login expired, is incomplete or was rejected by the provider."""


def parse_oauth_callback(redirect_url, expected_state):
    """Validate an OAuth redirect URL strictly against REDIRECT and expected_state."""
    if not expected_state:
        raise RuntimeError("No pending OAuth state.")
    raw = (redirect_url or "").strip()
    if "#" in raw or any(ord(ch) < 32 for ch in raw):
        raise RuntimeError("Invalid OAuth callback.")
    parsed = urllib.parse.urlparse(raw)
    if raw.split("?", 1)[0] != REDIRECT or parsed.fragment:
        raise RuntimeError("Callback URL does not match the expected Oasis redirect URI.")

    params = {}
    for k, v in urllib.parse.parse_qsl(parsed.query, keep_blank_values=True):
        if k in params:
            raise RuntimeError("Callback URL contains duplicate parameters.")
        params[k] = v

    if params.get("state") != expected_state:
        raise RuntimeError("OAuth state mismatch. Please run auth-url and try again.")

    code = params.get("code")
    err = params.get("error")
    if code is not None and err is not None:
        raise RuntimeError("Callback URL contains both code and error.")
    if err is not None:
        if err == "access_denied":
            raise OAuthRejected("OAuth sign-in was cancelled.")
        raise OAuthRejected("OAuth sign-in failed. Please try again.")
    if not code or any(ch.isspace() or ord(ch) < 32 for ch in code):
        raise RuntimeError("Callback URL did not contain a valid authorization code.")
    return code


def login_password(email, password=None):
    previous = read_session(TOKEN_F)
    if password is None:
        print("Afterglow is independent of Oasis and Mixtiles. Sign-in sends your credentials to the Oasis cloud.", file=sys.stderr)
        password = getpass.getpass(f"Oasis password for {email}: ")
    d = password_tokens(email, password)
    commit_session(TOKEN_F, previous, d)
    print("tokens saved (password mode):", sorted(k for k in d if k.endswith("token")))


def password_tokens(email, password):
    r = post_json(API + "/login2", {"user_name": email, "password": password})
    if not _extract_access_token(r):
        raise RuntimeError("Login did not return an access token.")
    d = _normalize_tokens(r)
    d["auth_mode"] = "password"
    d["username"] = email
    d["session_id"] = secrets.token_hex(16)
    return d


def tokens():
    d = load(TOKEN_F)
    # Refresh if older than ~50 min
    if time.time() - d.get("obtained", 0) > 3000 and d.get("refresh_token"):
        if d.get("auth_mode") == "password" and d.get("username"):
            r = post_json(
                API + "/login2",
                {"user_name": d["username"], "refreshtoken": d["refresh_token"]},
            )
        else:
            r = post_form(
                HOST + "/oauth2/token",
                {
                    "grant_type": "refresh_token",
                    "client_id": CLIENT,
                    "refresh_token": d["refresh_token"],
                },
            )
        if not _extract_access_token(r):
            raise RuntimeError("Token refresh did not return an access token.")
        d = commit_session(TOKEN_F, d, _normalize_tokens(r), merge=True)
    return d


def begin_oauth(provider=None):
    ver = base64.urlsafe_b64encode(secrets.token_bytes(48)).decode().rstrip("=")
    chal = (
        base64.urlsafe_b64encode(hashlib.sha256(ver.encode()).digest())
        .decode()
        .rstrip("=")
    )
    st = secrets.token_urlsafe(24)
    pending = {"verifier": ver, "state": st, "created": time.time()}
    q = {
        "response_type": "code",
        "client_id": CLIENT,
        "redirect_uri": REDIRECT,
        "scope": SCOPE,
        "state": st,
        "code_challenge": chal,
        "code_challenge_method": "S256",
    }
    if provider:
        if provider not in ("Google", "SignInWithApple"):
            raise ValueError("Unknown sign-in provider")
        q["identity_provider"] = provider
    return pending, HOST + "/oauth2/authorize?" + urllib.parse.urlencode(q)


def auth_url():
    pending, url = begin_oauth()
    save(STATE_F, pending)
    print(url)


def signin(provider=None, open_browser=True):
    """Interactive browser sign-in with in-memory PKCE and a hidden callback prompt."""
    mapped = None
    if provider:
        key = provider.strip().lower()
        mapped = {
            "google": "Google",
            "apple": "SignInWithApple",
            "signinwithapple": "SignInWithApple",
        }.get(key)
        if not mapped:
            raise ValueError("Provider must be 'google' or 'apple'.")
    previous = read_session(TOKEN_F)
    pending, url = begin_oauth(mapped)
    print(
        "Afterglow is independent of Oasis and Mixtiles. Sign-in opens the Oasis login page in your browser.",
        file=sys.stderr,
    )
    try:
        opened = open_browser and webbrowser.open(url)
    except Exception:
        # Browser backends can raise platform-specific errors containing the URL.
        opened = False
    if not opened:
        print(f"Open this link in your browser:\n{url}\n", file=sys.stderr)
    try:
        with warnings.catch_warnings():
            # getpass warns before falling back to a visible read. Stop before that read.
            warnings.simplefilter("error", getpass.GetPassWarning)
            redirect_url = getpass.getpass("Paste the rainmaker:// return URL (input hidden): ").strip()
    except (getpass.GetPassWarning, OSError):
        raise RuntimeError("Hidden input unavailable. Run signin in an interactive terminal.") from None
    except (KeyboardInterrupt, EOFError):
        raise RuntimeError("Sign-in cancelled.") from None
    if not redirect_url:
        raise RuntimeError("Sign-in cancelled.")
    code = validate_pending(pending, redirect_url)
    try:
        d = exchange_tokens(code, pending["verifier"])
    except (RuntimeError, OSError, ValueError):
        raise RuntimeError("Could not complete sign-in. Run signin again.") from None
    commit_session(TOKEN_F, previous, d)
    print("tokens saved:", sorted(k for k in d if k.endswith("token")))


def exchange(url_or_file):
    if os.path.isfile(url_or_file):
        with open(url_or_file, encoding="utf-8") as f:
            lines = [ln.strip() for ln in f if ln.strip()]
        if not lines:
            raise RuntimeError("Callback file is empty.")
        redirect_url = lines[-1]
    else:
        redirect_url = url_or_file.strip()

    if not os.path.isfile(STATE_F):
        raise RuntimeError("No pending OAuth login found. Run auth-url first.")
    st = load(STATE_F)
    try:
        code = validate_pending(st, redirect_url)
    except OAuthRejected:
        _clear_state_file(expected_state=st.get("state"))
        raise
    # Two CLI processes may have read the same file before either exchanged it.
    # Claim this specific login without blocking a newer auth-url or its exchange.
    digest = hashlib.sha256(st["state"].encode()).hexdigest()
    claim = f"{STATE_F}.{digest}.lock"
    try:
        with open(claim, "x"):
            pass
    except FileExistsError:
        raise RuntimeError("This sign-in is already being processed.") from None
    try:
        if not os.path.isfile(STATE_F) or load(STATE_F).get("state") != st["state"]:
            raise RuntimeError("Sign-in changed. Use the latest return link.")
        previous = read_session(TOKEN_F)
        d = exchange_tokens(code, st["verifier"])
        commit_session(TOKEN_F, previous, d)
        _clear_state_file(expected_state=st["state"])
        print("tokens saved:", sorted(k for k in d if k.endswith("token")))
    finally:
        os.remove(claim)


def validate_pending(st, redirect_url):
    created = st.get("created")
    if not isinstance(created, (int, float)) or not 0 <= time.time() - created < PKCE_TTL_S:
        raise OAuthRejected("Pending OAuth login expired. Run auth-url again.")
    if not st.get("verifier") or not st.get("state"):
        raise OAuthRejected("Pending OAuth state is incomplete. Run auth-url again.")
    return parse_oauth_callback(redirect_url, st["state"])


def exchange_tokens(code, verifier):
    r = post_form(
        HOST + "/oauth2/token",
        {
            "grant_type": "authorization_code",
            "client_id": CLIENT,
            "code": code,
            "redirect_uri": REDIRECT,
            "code_verifier": verifier,
        },
    )
    if not _extract_access_token(r):
        raise RuntimeError("Token exchange did not return an access token.")
    d = _normalize_tokens(r)
    d["auth_mode"] = "oauth"
    d["session_id"] = secrets.token_hex(16)
    return d


def _auth_candidates(tok_dict):
    return [
        ("access_token", tok_dict.get("access_token", "")),
        ("id_token", tok_dict.get("id_token", "")),
        ("Bearer access_token", "Bearer " + tok_dict.get("access_token", "")),
        ("Bearer id_token", "Bearer " + tok_dict.get("id_token", "")),
    ]


def fetch_nodes(tok):
    r = api_get("/user/nodes", tok, {"node_details": "true"})
    save(os.path.join(DIR, "nodes_raw.json"), r)
    if isinstance(r, dict):
        if isinstance(r.get("node_details"), list):
            return r["node_details"]
        if isinstance(r.get("nodes"), list) and (
            not r["nodes"] or isinstance(r["nodes"][0], dict)
        ):
            return r["nodes"]
    return []


def node_id(n):
    return n.get("id") or n.get("node_id") or ""


def node_devices(n):
    return n.get("config", {}).get("devices", [])


def node_label(n):
    params = n.get("params", {})
    for dev in node_devices(n):
        dname = dev.get("name")
        if dname and isinstance(params.get(dname), dict):
            if params[dname].get("Name"):
                return str(params[dname]["Name"])
    info_name = n.get("config", {}).get("info", {}).get("name")
    return str(n.get("name") or info_name or node_id(n))


def node_online(n):
    conn = n.get("status", {}).get("connectivity", {})
    if "connected" in conn:
        return conn["connected"]
    return None


def resolve(n, key):
    """Find (device_name, param_name) from RainMaker node config instead of hardcoding."""
    if "." in key:
        dev_name, param_name = key.split(".", 1)
        return dev_name, param_name

    k = key.lower()
    want_types = {
        "power": ("esp.param.power",),
        "brightness": ("esp.param.brightness",),
        "cct": ("esp.param.cct",),
    }.get(k, ())
    want_names = {
        "power": ("power", "on", "switch"),
        "brightness": ("brightness", "bright"),
        "cct": ("cct", "color temperature", "temperature", "kelvin"),
    }.get(k, (k,))

    for dev in node_devices(n):
        dname = dev.get("name")
        for p in dev.get("params", []):
            ptype = (p.get("type") or "").lower()
            pname = p.get("name") or ""
            if ptype in want_types or pname.lower() in want_names:
                return dname, pname
    return None, None


def probe():
    td = tokens()
    t0 = time.time()
    ns = None
    last_err = None
    for label, hdr in _auth_candidates(td):
        if not hdr or hdr.endswith(" "):
            continue
        try:
            ns = fetch_nodes(hdr)
            print(f"Auth succeeded with: {label}")
            if label in ("access_token", "id_token") and td.get("token_field") != label:
                commit_session(TOKEN_F, td, {"token_field": label}, merge=True)
            break
        except RuntimeError as e:
            last_err = e
            if "HTTP 401" not in str(e) and "HTTP 403" not in str(e):
                oasis_commands.connectivity(TOKEN_F)
                raise
        except OSError:
            oasis_commands.connectivity(TOKEN_F)
            raise
    if ns is None:
        oasis_commands.connectivity(TOKEN_F)
        raise last_err or RuntimeError("All auth header variants failed")
    oasis_commands.connectivity(TOKEN_F, [node_online(n) for n in ns])
    print(f"GET /user/nodes: {len(ns)} nodes in {time.time() - t0:.2f}s")
    for i, n in enumerate(ns):
        devs = node_devices(n)
        params_summary = []
        for dev in devs:
            dname = dev.get("name", "?")
            pnames = [p.get("name", "?") for p in dev.get("params", [])]
            params_summary.append(f"{dname}:[{', '.join(pnames)}]")
        print(f"\n[{i}] {node_label(n)}  id={node_id(n)}")
        print("    devices:", " | ".join(params_summary) or "(none)")
        print("    state  :", json.dumps(n.get("params", {})))
        print(
            "    map    :",
            {k: resolve(n, k) for k in ("Power", "Brightness", "CCT")},
        )
        conn = n.get("status", {}).get("connectivity", {})
        print("    online :", node_online(n), "| timestamp:", conn.get("timestamp"))
    save(os.path.join(DIR, "nodes.json"), ns)


def _parse_val(val):
    low = val.lower()
    if low == "true":
        return True
    if low == "false":
        return False
    if val.isdigit():
        return int(val)
    try:
        return float(val)
    except ValueError:
        return val


ALLOWED_SET_PARAMS = {
    "power": "Power",
    "brightness": "Brightness",
    "cct": "CCT",
}


def parse_lighting_param(name, val):
    """Validate and parse a supported lighting parameter for the `set` subcommand."""
    key = (name or "").strip().lower()
    if key not in ALLOWED_SET_PARAMS:
        allowed = ", ".join(ALLOWED_SET_PARAMS.values())
        raise ValueError(
            f"Unsupported parameter {name!r}. Allowed lighting parameters: {allowed}"
        )
    parsed = _parse_val(val)
    if key == "power":
        if not isinstance(parsed, bool):
            raise ValueError(f"Power requires 'true' or 'false', got {val!r}")
    elif key == "brightness":
        if isinstance(parsed, bool) or not isinstance(parsed, int) or not 1 <= parsed <= 100:
            raise ValueError(f"Brightness requires an integer from 1 to 100, got {val!r}")
    elif key == "cct":
        if isinstance(parsed, bool) or not isinstance(parsed, int) or not 1000 <= parsed <= 4000:
            raise ValueError(f"CCT requires an integer from 1000 to 4000, got {val!r}")
    return ALLOWED_SET_PARAMS[key], parsed


def set_param(which, name, val):
    canonical_name, parsed = parse_lighting_param(name, val)
    td = tokens()
    tok = td.get(td.get("token_field", "access_token")) or td.get("access_token") or td.get("id_token")
    try:
        ns = fetch_nodes(tok)
    except Exception:
        oasis_commands.connectivity(TOKEN_F)
        raise
    oasis_commands.connectivity(TOKEN_F, [node_online(n) for n in ns])
    if not ns:
        raise RuntimeError("No nodes returned from RainMaker")

    if which.isdigit():
        n = ns[int(which)]
    else:
        wl = which.lower()
        n = next(
            (
                x
                for x in ns
                if node_label(x).lower() == wl or node_id(x).lower() == wl
            ),
            None,
        )
        if n is None:
            raise RuntimeError(f"Node not found: {which}")

    dev_name, param_name = resolve(n, canonical_name)
    if not dev_name or not param_name:
        raise RuntimeError(
            f"Could not resolve param {canonical_name!r} for node {node_label(n)} ({node_id(n)})"
        )

    body = [{"node_id": node_id(n), "payload": {dev_name: {param_name: parsed}}}]
    def put():
        if not _same_session(td, read_session(TOKEN_F) or {}):
            raise RuntimeError("Session changed before sending")
        return api_put("/user/nodes/params", tok, body)

    _, failed, ms = oasis_commands.send(TOKEN_F, body, put)
    if failed:
        raise RuntimeError("RainMaker did not confirm the command")
    print(f"{canonical_name}={parsed!r} -> cloud ack {ms} ms")


def diagnostics():
    rows = oasis_commands.history(TOKEN_F)
    if not rows:
        print("No recent commands or connectivity changes.")
    for row in rows:
        stamp = time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(row["time"]))
        fields = " ".join(f"{k}={v}" for k, v in row.items() if k not in ("time", "event"))
        print(stamp, row["event"], fields)


def main():
    if len(sys.argv) < 2:
        print(
            "Usage: oasis_probe.py <login <email> | signin [google|apple] | auth-url | exchange <url_or_file> | probe | diagnostics | set <idx|name> <Power|Brightness|CCT> <val>>"
        )
        sys.exit(2)
    cmd = sys.argv[1]
    if cmd == "login" and len(sys.argv) >= 3:
        login_password(sys.argv[2])
    elif cmd == "signin":
        try:
            signin(sys.argv[2] if len(sys.argv) >= 3 else None)
        except (RuntimeError, ValueError) as exc:
            sys.exit(str(exc))
    elif cmd == "auth-url":
        auth_url()
    elif cmd == "exchange" and len(sys.argv) >= 3:
        exchange(sys.argv[2])
    elif cmd == "probe":
        probe()
    elif cmd == "diagnostics":
        diagnostics()
    elif cmd == "set" and len(sys.argv) >= 5:
        try:
            set_param(sys.argv[2], sys.argv[3], sys.argv[4])
        except (RuntimeError, ValueError, IndexError, OSError) as exc:
            if str(exc).startswith("HTTP "):
                sys.exit("RainMaker request failed: " + " ".join(str(exc).split()[:2]))
            sys.exit(str(exc))
    else:
        print(f"Invalid command or arguments: {sys.argv[1:]}")
        sys.exit(2)


if __name__ == "__main__":
    main()
