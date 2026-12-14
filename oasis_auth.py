"""Local bridge sign-in. The CLI keeps a separate, file-backed PKCE session."""
import hmac
import secrets
import threading

import oasis_probe as probe
import oasis_windows as windows


def local_request(peer, bound, port, headers, *, native=False):
    """Only accept direct requests to the loopback listener."""
    if peer not in ("127.0.0.1", "::1") or bound not in ("127.0.0.1", "::1"):
        return False
    if any(k.lower().startswith(("forwarded", "x-forwarded", "tailscale-", "x-real-ip", "via"))
           for k in headers):
        return False
    hosts = {f"localhost:{port}", f"127.0.0.1:{port}", f"[::1]:{port}"}
    host = headers.get("Host")
    if host not in hosts or len(headers.get_all("Host", [])) != 1:
        return False
    if headers.get_all("Content-Type") != ["application/json"] or "Transfer-Encoding" in headers:
        return False
    if native:
        return "Origin" not in headers and "Sec-Fetch-Site" not in headers
    return (headers.get_all("Origin") == ["http://" + host]
            and headers.get("Sec-Fetch-Site", "same-origin") == "same-origin"
            and headers.get_all("X-Afterglow") == ["1"])


class LocalAuth:
    def __init__(self, bridge):
        self.bridge = bridge
        self.lock = threading.RLock()
        self.pending = None
        self.nonce = secrets.token_urlsafe(32)
        self.timer = None

    def cancel(self, state=None):
        with self.lock:
            if not self.pending or (state and state != self.pending["state"]):
                return
            pending, self.pending = self.pending, None
            if self.timer:
                self.timer.cancel()
                self.timer = None
            if pending.get("native"):
                windows.forget(pending["state"])

    def handle(self, action, body, port, nonce=None, host="127.0.0.1"):
        with self.lock:
            if action == "status":
                return {"signedIn": self.bridge.signed_in(), "handler": windows.status(),
                        "pending": bool(self.pending)}
            if action == "handler":
                enable = body.get("enable")
                if type(enable) is not bool:
                    raise ValueError()
                windows.configure(enable)
                self.cancel()
            elif action == "logout":
                self.cancel()
                self.bridge.change_login(None)
            elif action == "cancel":
                self.cancel()
            elif self.bridge.signed_in():
                raise ValueError()
            elif action == "password":
                email, password = body["email"], body["password"]
                if not all(isinstance(v, str) and v for v in (email, password)):
                    raise ValueError()
                self.cancel()
                self.bridge.change_login(probe.password_tokens(email, password))
            elif action == "begin":
                self.cancel()
                pending, url = probe.begin_oauth(body["provider"])
                if windows.status() == "enabled":
                    windows.publish(pending["state"], host, port, self.nonce)
                    pending["native"] = True
                self.pending = pending
                self.timer = threading.Timer(probe.PKCE_TTL_S, self.cancel, args=(pending["state"],))
                self.timer.daemon = True
                self.timer.start()
                return {"url": url}
            elif action in ("callback", "handoff"):
                pending = self.pending
                if not pending:
                    raise ValueError()
                if action == "handoff" and (not pending.get("native") or
                        not hmac.compare_digest(nonce or "", self.nonce)):
                    raise PermissionError()
                try:
                    code = probe.validate_pending(pending, body["url"])
                except probe.OAuthRejected:
                    self.cancel()
                    raise
                # A mismatched URL leaves the active login intact. Claim a valid
                # callback under the lock before contacting the token endpoint.
                self.cancel()
                self.bridge.change_login(probe.exchange_tokens(code, pending["verifier"]))
            else:
                raise ValueError()
            return {"ok": True}

