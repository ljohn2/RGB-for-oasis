"""Optional per-user Windows integration. No registry changes on import."""
import http.client
import json
import os
import sys
import time
import urllib.parse

import oasis_probe as probe

if sys.platform == "win32":
    import winreg
else:
    winreg = None

ROOT = r"Software\Classes\rainmaker"
CHOICE = r"Software\Microsoft\Windows\Shell\Associations\UrlAssociations\rainmaker\UserChoice"
PENDING = r"Software\Afterglow\Pending"
SCRIPT = os.path.abspath(os.path.join(os.path.dirname(__file__), "oasisd.py"))
COMMAND = f'"{sys.executable}" "{SCRIPT}" --callback "%1"'
# Only an exact match, including all values and subkeys, belongs to this install.
TREE = {
    "": {"": "URL:Afterglow sign-in", "URL Protocol": "", "AfterglowOwner": SCRIPT},
    r"\shell": {},
    r"\shell\open": {},
    r"\shell\open\command": {"": COMMAND},
}


def _exists(hive, path):
    try:
        with winreg.OpenKey(hive, path):
            return True
    except FileNotFoundError:
        return False


def _owned():
    for suffix, values in TREE.items():
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, ROOT + suffix) as key:
            children, count, _ = winreg.QueryInfoKey(key)
            if children != int(suffix != r"\shell\open\command") or count != len(values):
                return False
            for name, value in values.items():
                if winreg.QueryValueEx(key, name) != (value, winreg.REG_SZ):
                    return False
    return True


def status():
    if winreg is None:
        return "unsupported"
    try:
        if _exists(winreg.HKEY_CURRENT_USER, ROOT):
            return "enabled" if _owned() else "conflict"
        if (_exists(winreg.HKEY_CLASSES_ROOT, "rainmaker")
                or _exists(winreg.HKEY_CURRENT_USER, CHOICE)):
            return "conflict"
        return "available"
    except OSError:
        return "conflict"


def configure(enable):
    if status() != ("available" if enable else "enabled"):
        raise RuntimeError("Cannot safely change the Windows handler.")
    if enable:
        for suffix, values in TREE.items():
            with winreg.CreateKey(winreg.HKEY_CURRENT_USER, ROOT + suffix) as key:
                if winreg.QueryInfoKey(key)[:2] != (0, 0):
                    raise RuntimeError("Registry entry already in use.")
                for name, value in values.items():
                    winreg.SetValueEx(key, name, 0, winreg.REG_SZ, value)
    else:
        for suffix in reversed(TREE):
            winreg.DeleteKey(winreg.HKEY_CURRENT_USER, ROOT + suffix)


def publish(state, host, port, nonce):
    # A separate value per login allows multiple local bridges. No URL or verifier.
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, PENDING) as key:
        value = json.dumps([host, port, nonce, time.time() + probe.PKCE_TTL_S])
        winreg.SetValueEx(key, state, 0, winreg.REG_SZ, value)


def forget(state):
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, PENDING, 0, winreg.KEY_SET_VALUE) as key:
            winreg.DeleteValue(key, state)
    except FileNotFoundError:
        pass


def forward(url):
    if status() != "enabled" or len(url) > 8192:
        raise ValueError("Unavailable")
    query = urllib.parse.urlsplit(url).query
    state, = urllib.parse.parse_qs(query)["state"]
    if len(state) != 32 or not state.isascii() or not all(c.isalnum() or c in "_-" for c in state):
        raise ValueError("Invalid state")
    try:
        probe.parse_oauth_callback(url, state)
    except probe.OAuthRejected:
        pass  # Forward a matching provider cancellation too.
    with winreg.OpenKey(winreg.HKEY_CURRENT_USER, PENDING) as key:
        host, port, nonce, expires = json.loads(winreg.QueryValueEx(key, state)[0])
    if host not in ("127.0.0.1", "::1") or type(port) is not int or not 0 < port <= 65535:
        raise ValueError("Invalid local destination")
    if time.time() >= expires:
        forget(state)
        raise ValueError("Expired")
    # Never use proxy environment variables or follow HTTP redirects.
    conn = http.client.HTTPConnection(host, port, timeout=40)
    try:
        conn.request("POST", "/api/auth/handoff", json.dumps({"url": url}),
                     {"Content-Type": "application/json", "X-Afterglow-Nonce": nonce})
        if conn.getresponse().status != 200:
            raise ValueError("Callback rejected")
    finally:
        conn.close()

