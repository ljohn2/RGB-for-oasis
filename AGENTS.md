# Afterglow: Agent Guide

Afterglow is an unofficial Android app, local web app (PWA) and Python CLI for controlling Oasis Ambient smart lights over ESP RainMaker. All Python tools use the standard library only (Python 3.10+, no `pip install`).

## Privacy and safety boundaries

- Keep credentials, session files and device identifiers out of commits, logs, screenshots and issues: `tokens.json`, `pkce.json`, `nodes.json`, `nodes_raw.json`, `callback.txt`, `keystore.properties`, `*.jks` and raw `probe` output.
- Never ask the user to paste passwords or `rainmaker://` callback URLs into chat. Have them enter secrets directly in the local web app, in their own interactive terminal prompt, or in a temporary file outside the repo that is deleted right after `exchange`.
- Keep `oasisd.py` bound to `127.0.0.1`. Its lighting endpoints have no separate authentication layer, and its sign-in and account endpoints accept only direct local connections.

For setup, stop once the user can see their lights. Only send a command to a physical light when the user asks for control or a live test. Keep raw diagnostics in the user’s terminal. Report counts or a redacted error summary.

## Helping a user install and set up Afterglow

Pick the branch that matches what the user wants:

### 1. Android app (standalone, no computer required)

1. Point the user to the latest signed APK and `.sha256` checksum on [GitHub Releases](https://github.com/ljohn2/RGB-for-oasis/releases/latest) (Android 8.0+ / API 26+).
2. Sign in with an existing Oasis account using email, Google (tested) or Apple (unverified).
3. If the official Oasis app intercepts the Google or Apple sign-in redirect, clear its default link handler in Android **Settings → Apps → Oasis → Open by default**.
- Done when the user's bulbs appear.

### 2. Local web app / PWA on a computer

1. Verify Python 3.10+ (`python --version`, `py --version` on Windows, or `python3 --version` on macOS and Linux).
2. Clone the repo or extract the source ZIP, keeping `web/` alongside `oasisd.py`, `oasis_probe.py`, `oasis_commands.py`, `oasis_auth.py` and `oasis_windows.py`.
3. Run `python oasisd.py` (or `python oasisd.py --host 127.0.0.1 --port 8765 --no-browser` when starting it in the background from an agent shell) and have the user open `http://127.0.0.1:8765` on that same computer.
4. Have the user sign in with email, Google or Apple in their browser:
   - On Windows, they can optionally enable **Automatic sign-in return on Windows** before choosing Google or Apple (or run `python oasisd.py --register-handler` / `--unregister-handler` using the same Python installation). Skip this if they use another RainMaker app, and unregister before moving the repo or switching Python installations.
   - Without automatic return, paste the `rainmaker://` return link into the masked field within 10 minutes. If the browser hides the link, copy the `location` header from the final redirect in browser DevTools **Network**.
- Done when `http://127.0.0.1:8765` loads the user's bulbs.

### 3. Python CLI and scripting

`oasis_probe.py login` and `oasis_probe.py signin` require a real interactive TTY for hidden `getpass` input (`signin` refuses visible fallback). From a non-interactive agent tool runner, either start the loopback bridge with the background command above so the user signs in via their browser at `http://127.0.0.1:8765`, ask the user to run `login` or `signin` in their own terminal, or guide them through the `auth-url` / `exchange` file fallback below.

1. Sign in once (shares `%LOCALAPPDATA%\oasis\tokens.json` on Windows or `~/oasis/tokens.json` on macOS and Linux with `oasisd.py`):
   - Email and password (interactive TTY): `python oasis_probe.py login <email>`
   - Interactive Google or Apple SSO (interactive TTY): `python oasis_probe.py signin [google|apple]`
   - Non-interactive fallback: run `python oasis_probe.py auth-url`, have the user open the URL, save the `rainmaker://` return address on one line in `../callback.txt` (outside the repo), run `python oasis_probe.py exchange ../callback.txt`, then delete `../callback.txt`.
2. Verify connectivity with `python oasis_probe.py probe` (keep raw output out of public logs because it contains device IDs).
3. Control white light and power with `python oasis_probe.py set <index-or-name> <Power|Brightness|CCT> <value>`. For RGB from Python scripts, send JSON requests to `http://127.0.0.1:8765/api/all/set` or `/api/light/<id>/set` while `oasisd.py` is running.
- Done when `probe` lists the user's bulbs in their own terminal.

## Key technical invariants

- **Cognito OAuth:** Oasis Cognito (`applogin.heyoasis.com`) requires `aws.cognito.signin.user.admin` in `scope`, and the working redirect is `rainmaker://com.mixtiles.oasis/success`. Tested localhost callbacks fail with `redirect_mismatch`. Prefer the access token. Preserve the Python CLI’s ID token and Bearer fallbacks and the successful `token_field` setting.
- **RGB calibration and wire format:** Both Android (`OasisModels.kt`) and Python (`oasisd.py`) keep identical RGB calibration (sRGB gamma `2.2`, brightness `^1.6` with a `0.02` floor, channel gains `R=1.0, G=0.72, B=0.85`). Send `Light Set` directly and omit `Light Mode: 1`.
- **Command delivery:** Route writes through the shared Android command gate or Python `oasis_commands.send`. Keep group writes batched. Send the next ready command as soon as the previous request finishes. Check **More → Recent activity** or `python oasis_probe.py diagnostics` for aggregate results. Avoid replaying timed-out writes.
- **Cloud propagation delay:** RainMaker takes roughly 20 seconds to echo parameter changes. Both Android and `oasisd.py` hold optimistic UI state for 35 seconds to prevent slider snap-back.
- **Session locking:** Use `commit_session` in `oasis_probe.py`. New sign-ins replace the session and sign-out clears it. Only refreshes and preference updates use `merge=True` to preserve rotated tokens and preferences.

## Troubleshooting

- If a module is missing, check the Python version and extract the entire source ZIP again.
- If port 8765 is busy, check for an existing bridge first. Otherwise use `--host 127.0.0.1 --port 8766` and open the matching address.
- If a callback expires or fails the state check, restart sign-in and use only the newest return link in the same flow.
- If no bulbs appear, check the account and bulb status in the official app. Restart a running bridge after changing accounts through the CLI.

## Deep reference (read on demand)

- **Wire payloads, SM5235E calibration and schedules:** read `docs/RGB_PROTOCOL.md`.
- **RainMaker cloud endpoints, token refresh and `oasisd.py` HTTP API:** read `docs/API_AND_ARCHITECTURE.md`.
- **Building debug and signed release Android APKs:** read `docs/BUILDING_ANDROID.md`.
- **Reporting bugs or preparing PRs without leaking private data:** read `CONTRIBUTING.md`.

## Releases

For new releases, increment `versionCode` and update `versionName` in `android/app/build.gradle.kts`. Build from the clean commit being tagged. Follow `docs/BUILDING_ANDROID.md` and `.github/release-template.md`. Verify the package, version and signing certificate against the last release with Android SDK tools. Generate the SHA-256 file and verify both downloads after publishing. Keep README and website links in sync.

## Verification commands

Run the relevant test suite before finishing any code change.

- **Site and PWA:** Run `python check_docs.py`, `node --test test_web_commands.js` and `node --check` on each edited JavaScript file. Check the computer guide’s launcher selector and copy buttons, screenshot dismissal and narrow screens. For bridge changes, run the Python tests with simulated bulbs.

- **Python CLI, auth and bridge:**
  `python -m unittest -v test_oasis_probe.py test_oasis_auth.py`
- **Android unit tests:**
  `cd android && ./gradlew testDebugUnitTest` (`.\gradlew.bat testDebugUnitTest` on Windows). If `JAVA_HOME` is unset on Windows and Android Studio is installed, set `JAVA_HOME` to `C:\Program Files\Android\Android Studio\jbr`.
