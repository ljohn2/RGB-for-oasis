"""Unit tests for oasis_probe.py and oasisd.py guardrails and OAuth handling."""

import contextlib
import warnings
import io
import os
import tempfile
import time
import unittest
from unittest.mock import patch

import oasis_commands
import oasis_probe
import oasisd


class CommandTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.token = os.path.join(temp.name, "tokens.json")
        self.entries = [{"node_id": "private-id", "payload": {"secret-name": {"Power": False}}}]

    def test_unconfirmed_nodes(self):
        ids = {"a", "b"}
        for reply in ({}, {"status": "success"}, None):
            self.assertEqual(oasis_commands.unconfirmed(reply, ids), set())
        for reply in ({"status": "failure"}, {"error_code": 23}, [{"node_id": "other"}]):
            self.assertEqual(oasis_commands.unconfirmed(reply, ids), ids)
        for result in ([], [{"node_id": "b", "success": False}], [{"id": "b", "status": 403}]):
            reply = {"results": [{"node_id": "a", "status": "success"}, *result]}
            self.assertEqual(oasis_commands.unconfirmed(reply, ids), {"b"})

    def test_timeout_is_not_replayed_and_next_write_has_no_cooldown(self):
        calls = []
        def fail():
            calls.append(1)
            raise TimeoutError("secret timeout")
        with patch("oasis_commands.time.monotonic", side_effect=[1, 3, 3.1, 3.2]), \
             patch("oasis_commands.time.sleep") as sleep:
            with self.assertRaises(TimeoutError):
                oasis_commands.send(self.token, self.entries, fail)
            oasis_commands.send(self.token, self.entries, lambda: {})
            sleep.assert_not_called()
        self.assertEqual(calls, [1])
        rows = oasis_commands.history(self.token)
        self.assertTrue(rows[0]["error"])
        self.assertFalse(rows[1]["error"])
        self.assertNotIn("private", str(rows))
        self.assertNotIn("secret", str(rows))

    def test_connectivity_log_is_bounded_and_deduplicated(self):
        for i in range(45):
            oasis_commands.connectivity(self.token, [i % 2])
        oasis_commands.connectivity(self.token, [False])
        rows = oasis_commands.history(self.token)
        self.assertEqual(len(rows), 40)
        self.assertEqual([r["online"] for r in rows[-2:]], [1, 0])

    def test_cli_and_bridge_share_lock_and_diagnostics(self):
        td = {"access_token": "fake", "session_id": "test"}
        node = {"id": "private-id", "config": {"devices": [{"name": "Light", "params": [{"name": "Power"}]}]}}
        oasis_probe.save(self.token, td)
        locks = patch("oasis_commands._locked", wraps=oasis_commands._locked)
        lock = locks.start()
        self.addCleanup(locks.stop)
        bridge = oasisd.OasisBridge(self.token)
        with patch.object(bridge, "_api", side_effect=[{"node_details": [node]}, {}]):
            bridge.refresh()
            bridge.set_one("0", {"power": True})
        out = io.StringIO()
        with patch.object(oasis_probe, "TOKEN_F", self.token), \
             patch.object(oasis_probe, "tokens", return_value=td), \
             patch.object(oasis_probe, "fetch_nodes", return_value=[node]), \
             patch.object(oasis_probe, "api_put", return_value={"status": "failure"}) as put, \
             patch("oasis_commands.time.sleep") as sleep, contextlib.redirect_stdout(out):
            with self.assertRaisesRegex(RuntimeError, "did not confirm"):
                oasis_probe.set_param("0", "Power", "false")
            put.assert_called_once()
            sleep.assert_not_called()
            oasis_probe.diagnostics()
        write_locks = [c.args[0] for c in lock.call_args_list if c.args[0].name == "commands.lock"]
        self.assertEqual(len(write_locks), 2)
        self.assertEqual(write_locks[0], write_locks[1])
        self.assertIn("unconfirmed=1", out.getvalue())
        self.assertNotIn("private-id", out.getvalue())


class OasisProbeSetGuardrailTests(unittest.TestCase):
    def test_allows_valid_lighting_parameters(self):
        self.assertEqual(oasis_probe.parse_lighting_param("Power", "true"), ("Power", True))
        self.assertEqual(oasis_probe.parse_lighting_param("power", "false"), ("Power", False))
        self.assertEqual(oasis_probe.parse_lighting_param("Brightness", "75"), ("Brightness", 75))
        self.assertEqual(oasis_probe.parse_lighting_param("cct", "2400"), ("CCT", 2400))

    def test_rejects_arbitrary_or_system_parameters(self):
        for bad in (
            "System.Factory-Reset",
            "System.Wi-Fi-Reset",
            "Light.BLE Mesh Reset",
            "BLE Mesh Reset",
            "Reboot",
            "Automations",
            "Light.Power",
            "",
        ):
            with self.assertRaises(ValueError):
                oasis_probe.parse_lighting_param(bad, "true")

    def test_rejects_out_of_range_or_wrong_type_values(self):
        for name, val in (
            ("Power", "1"),
            ("Power", "yes"),
            ("Brightness", "0"),
            ("Brightness", "101"),
            ("Brightness", "true"),
            ("Brightness", "50.5"),
            ("CCT", "999"),
            ("CCT", "4001"),
            ("CCT", "warm"),
        ):
            with self.assertRaises(ValueError):
                oasis_probe.parse_lighting_param(name, val)

    def test_oauth_scope_includes_rainmaker_admin_scope(self):
        scopes = set(oasis_probe.SCOPE.split())
        self.assertTrue(
            {"openid", "email", "profile", "aws.cognito.signin.user.admin"}.issubset(scopes)
        )


class OasisOAuthAndSessionTests(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self._orig_state_f = oasis_probe.STATE_F
        self._orig_token_f = oasis_probe.TOKEN_F
        oasis_probe.STATE_F = os.path.join(self._tmp.name, "pkce.json")
        oasis_probe.TOKEN_F = os.path.join(self._tmp.name, "tokens.json")

    def tearDown(self):
        oasis_probe.STATE_F = self._orig_state_f
        oasis_probe.TOKEN_F = self._orig_token_f
        self._tmp.cleanup()

    def test_callback_validation_rejects_malformed_duplicate_and_wrong_state(self):
        self.assertEqual(
            oasis_probe.parse_oauth_callback(
                f"{oasis_probe.REDIRECT}?code=abc123&state=secret_state",
                "secret_state",
            ),
            "abc123",
        )
        bad_urls = [
            f"https://example.invalid/success?code=abc&state=secret_state",
            f"{oasis_probe.REDIRECT}?code=abc&state=secret_state#frag",
            f"{oasis_probe.REDIRECT}?code=abc&state=secret+state",
            f"{oasis_probe.REDIRECT}?code=abc&state=secret_state&state=other",
            f"{oasis_probe.REDIRECT}?code=a&code=b&state=secret_state",
            f"{oasis_probe.REDIRECT}?code=abc&error=access_denied&state=secret_state",
            f"{oasis_probe.REDIRECT}?error=access_denied&state=wrong",
            f"{oasis_probe.REDIRECT}?state=secret_state",
            f"{oasis_probe.REDIRECT}?code=has%20space&state=secret_state",
        ]
        for url in bad_urls:
            with self.assertRaises(RuntimeError) as ctx:
                oasis_probe.parse_oauth_callback(url, "secret_state")
            self.assertNotIn("secret_state", str(ctx.exception))
            self.assertNotIn("rainmaker://", str(ctx.exception))

    def test_exchange_clears_state_and_rejects_expired_or_empty_token_response(self):
        oasis_probe.save(
            oasis_probe.STATE_F,
            {"state": "st1", "verifier": "ver1", "created": time.time() - oasis_probe.PKCE_TTL_S - 5},
        )
        with self.assertRaises(RuntimeError):
            oasis_probe.exchange(f"{oasis_probe.REDIRECT}?code=abc&state=st1")
        self.assertFalse(os.path.exists(oasis_probe.STATE_F))

        oasis_probe.save(oasis_probe.TOKEN_F, {"access_token": "existing", "session_id": "s0"})
        oasis_probe.save(
            oasis_probe.STATE_F,
            {"state": "st2", "verifier": "ver2", "created": time.time()},
        )
        with patch.object(oasis_probe, "post_form", return_value={}):
            with self.assertRaises(RuntimeError):
                oasis_probe.exchange(f"{oasis_probe.REDIRECT}?code=abc&state=st2")
        self.assertEqual(oasis_probe.load(oasis_probe.TOKEN_F)["access_token"], "existing")

        with patch.object(
            oasis_probe,
            "post_form",
            return_value={"access_token": "fresh", "refresh_token": "rt"},
        ), contextlib.redirect_stdout(io.StringIO()):
            oasis_probe.exchange(f"{oasis_probe.REDIRECT}?code=abc&state=st2")
        self.assertFalse(os.path.exists(oasis_probe.STATE_F))
        saved = oasis_probe.load(oasis_probe.TOKEN_F)
        self.assertEqual(saved["access_token"], "fresh")
        self.assertEqual(saved["auth_mode"], "oauth")
        self.assertTrue(saved.get("session_id"))

    def test_refresh_rejects_empty_response_without_advancing_obtained(self):
        oasis_probe.save(
            oasis_probe.TOKEN_F,
            {"access_token": "old", "refresh_token": "rt", "obtained": 0},
        )
        for bad in ({}, {"access_token": "   "}, {"access_token": 123}):
            with patch.object(oasis_probe, "post_form", return_value=bad):
                with self.assertRaises(RuntimeError):
                    oasis_probe.tokens()
        saved = oasis_probe.load(oasis_probe.TOKEN_F)
        self.assertEqual(saved["access_token"], "old")
        self.assertEqual(saved["obtained"], 0)

    def test_cli_refresh_does_not_overwrite_concurrent_new_login(self):
        old = {"access_token": "first", "refresh_token": "r1", "session_id": "A", "obtained": 0}
        new = {"access_token": "second", "refresh_token": "r2", "session_id": "B", "obtained": time.time()}
        oasis_probe.save(oasis_probe.TOKEN_F, old)

        def concurrent_login(*_args, **_kwargs):
            oasis_probe.save(oasis_probe.TOKEN_F, new)
            return {"access_token": "first-refreshed"}

        with patch.object(oasis_probe, "post_form", side_effect=concurrent_login):
            with self.assertRaises(RuntimeError):
                oasis_probe.tokens()
        self.assertEqual(oasis_probe.load(oasis_probe.TOKEN_F)["session_id"], "B")

    def test_probe_preserves_rotated_tokens_during_bridge_refresh(self):
        old = dict(session_id="A", access_token="old", refresh_token="old-rt", obtained=time.time())
        oasis_probe.save(oasis_probe.TOKEN_F, old)
        bridge = oasisd.OasisBridge(oasis_probe.TOKEN_F)
        rotated = dict(access_token="fresh", refresh_token="new-rt", id_token="new-id")

        def refresh_during_fetch(header):
            self.assertEqual(header, "old")
            with patch.object(oasisd, "_http_json", return_value=rotated):
                bridge._refresh_tokens()
            return []

        with patch.object(oasis_probe, "DIR", self._tmp.name), \
             patch.object(oasis_probe, "fetch_nodes", side_effect=refresh_during_fetch), \
             contextlib.redirect_stdout(io.StringIO()):
            oasis_probe.probe()
        self.assertEqual(oasis_probe.load(oasis_probe.TOKEN_F),
                         {**bridge._tokens, "token_field": "access_token"})

    def test_bridge_refresh_preserves_concurrent_probe_preference(self):
        old = dict(session_id="A", access_token="old", refresh_token="rt", obtained=time.time())
        oasis_probe.save(oasis_probe.TOKEN_F, old)
        bridge = oasisd.OasisBridge(oasis_probe.TOKEN_F)

        def probe_during_refresh(*args, **kwargs):
            with patch.object(oasis_probe, "DIR", self._tmp.name), \
                 patch.object(oasis_probe, "fetch_nodes", return_value=[]), \
                 contextlib.redirect_stdout(io.StringIO()):
                oasis_probe.probe()
            return {"access_token": "fresh"}

        with patch.object(oasisd, "_http_json", side_effect=probe_during_refresh):
            bridge._refresh_tokens()
        saved = oasis_probe.load(oasis_probe.TOKEN_F)
        self.assertEqual(saved["access_token"], "fresh")
        self.assertEqual(saved.get("token_field"), "access_token")
        self.assertEqual(bridge._tokens, saved)

    def test_older_exchange_does_not_delete_newer_pending_pkce(self):
        oasis_probe.save(
            oasis_probe.STATE_F,
            {"state": "st_old", "verifier": "v_old", "created": time.time()},
        )

        def start_newer(*_args, **_kwargs):
            oasis_probe.save(
                oasis_probe.STATE_F,
                {"state": "st_new", "verifier": "v_new", "created": time.time()},
            )
            return {"access_token": "tok_old"}

        with patch.object(oasis_probe, "post_form", side_effect=start_newer), contextlib.redirect_stdout(
            io.StringIO()
        ):
            oasis_probe.exchange(f"{oasis_probe.REDIRECT}?code=abc&state=st_old")
        self.assertTrue(os.path.exists(oasis_probe.STATE_F))
        self.assertEqual(oasis_probe.load(oasis_probe.STATE_F)["state"], "st_new")

    def test_bridge_rejects_command_after_account_switch(self):
        oasis_probe.save(
            oasis_probe.TOKEN_F,
            {"access_token": "old_tok", "refresh_token": "old_rt", "session_id": "sess_a", "obtained": 0},
        )
        bridge = oasisd.OasisBridge(token_file=oasis_probe.TOKEN_F)
        oasis_probe.save(
            oasis_probe.TOKEN_F,
            {"access_token": "new_login", "refresh_token": "new_rt", "session_id": "sess_b", "obtained": time.time()},
        )
        with patch.object(oasisd, "_http_json", return_value={"access_token": "stale_refresh"}) as mock_http:
            with self.assertRaises(RuntimeError):
                bridge._api("PUT", "/user/nodes/params", [{"node_id": "old-node"}])
        mock_http.assert_not_called()
        self.assertEqual(oasis_probe.load(oasis_probe.TOKEN_F)["access_token"], "new_login")

    def test_interactive_signin_uses_hidden_prompt_without_writing_state_file(self):
        with self.assertRaises(ValueError):
            oasis_probe.signin("unknown", open_browser=False)

        opened = []

        def fake_open(url):
            opened.append(url)
            return True

        def fake_prompt(_prompt):
            state = oasis_probe.urllib.parse.parse_qs(oasis_probe.urllib.parse.urlparse(opened[-1]).query)["state"][0]
            return f"{oasis_probe.REDIRECT}?code=cli-code&state={state}"

        with patch.object(oasis_probe.webbrowser, "open", side_effect=fake_open), patch.object(
            oasis_probe.getpass, "getpass", side_effect=fake_prompt
        ), patch.object(
            oasis_probe, "post_form", return_value={"access_token": "cli-tok", "refresh_token": "cli-rt"}
        ) as mock_post, contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()) as err:
            oasis_probe.signin("google")

        self.assertNotIn(opened[0], err.getvalue())

        self.assertEqual(len(opened), 1)
        self.assertIn("identity_provider=Google", opened[0])
        self.assertFalse(os.path.exists(oasis_probe.STATE_F))
        mock_post.assert_called_once()
        saved = oasis_probe.load(oasis_probe.TOKEN_F)
        self.assertEqual(saved["access_token"], "cli-tok")
        self.assertEqual(saved["auth_mode"], "oauth")

    def test_signin_keeps_newer_session_and_respects_logout(self):
        pending, url = oasis_probe.begin_oauth()
        callback = f"{oasis_probe.REDIRECT}?code=example&state={pending['state']}"
        old = {"session_id": "before", "access_token": "a"}
        newer = {"session_id": "after", "access_token": "b"}
        for before, after in [(None, newer), (old, newer), (old, None)]:
            with self.subTest(before=before, after=after):
                if before:
                    oasis_probe.save(oasis_probe.TOKEN_F, before)

                def finish_elsewhere(*args):
                    oasis_probe.commit_session(oasis_probe.TOKEN_F, before, after)
                    return {"access_token": "late"}

                with patch.object(oasis_probe, "begin_oauth", return_value=(pending, url)), \
                     patch.object(oasis_probe.getpass, "getpass", return_value=callback), \
                     patch.object(oasis_probe, "post_form", side_effect=finish_elsewhere), \
                     contextlib.redirect_stderr(io.StringIO()), self.assertRaisesRegex(RuntimeError, "Session changed"):
                    oasis_probe.signin(open_browser=False)
                self.assertEqual(oasis_probe.read_session(oasis_probe.TOKEN_F), after)

    def test_signin_refuses_visible_input_before_reading(self):
        def fallback(prompt):
            warnings.warn("Echo enabled", oasis_probe.getpass.GetPassWarning)
            self.fail("The fallback must not read the return URL")

        with patch.object(oasis_probe.getpass, "getpass", side_effect=fallback), \
             contextlib.redirect_stderr(io.StringIO()), self.assertRaisesRegex(RuntimeError, "Hidden input"):
            oasis_probe.signin(open_browser=False)
        self.assertFalse(os.path.exists(oasis_probe.TOKEN_F))

    def test_signin_fallback_on_browser_failure(self):
        for outcome in (False, oasis_probe.webbrowser.Error("launch failed"), OSError("no browser")):
            with self.subTest(outcome=outcome), \
                 patch.object(oasis_probe.webbrowser, "open", side_effect=[outcome]) as launch, \
                 patch.object(oasis_probe.getpass, "getpass", return_value=""), \
                 contextlib.redirect_stderr(io.StringIO()) as err, self.assertRaisesRegex(RuntimeError, "cancelled"):
                oasis_probe.signin("apple")
            url = launch.call_args.args[0]
            self.assertIn("identity_provider=SignInWithApple", url)
            self.assertEqual(err.getvalue().count(url), 1)


if __name__ == "__main__":
    unittest.main()
