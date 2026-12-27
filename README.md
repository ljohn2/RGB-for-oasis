# Afterglow for Oasis lights (unofficial RGB controller)

[![Latest Release](https://img.shields.io/github/v/release/ljohn2/RGB-for-oasis?label=Android%20APK)](https://github.com/ljohn2/RGB-for-oasis/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84.svg)](https://github.com/ljohn2/RGB-for-oasis/releases/latest)

Pick a custom RGB color for one [Oasis Ambient lamp](https://heyoasis.com) or schedule the whole room to turn blue at 8 PM. If three lamps are on and one is off, you can dim the three without turning the fourth back on.

Afterglow runs on Android without a computer and includes a home screen widget. For desktop control or automation, use the [Python CLI or local web app (PWA)](#python-cli-and-local-bridge).

[Try the color preview](https://ljohn2.github.io/RGB-for-oasis/#preview) · [Download the latest Android APK](https://github.com/ljohn2/RGB-for-oasis/releases/latest) · [See all eight screenshots](#android-app-android)

> [!WARNING]
> **Unofficial software. Use at your own risk.**
> Afterglow is an independent project. It is not affiliated with, sponsored by or endorsed by Oasis, Mixtiles Ltd., Mixtiles USA, Inc. or Mixtiles B.V.
>
> Afterglow sends commands through unofficial interfaces, including direct five-channel RGB control. Read the [risks and privacy notes](#disclaimer-liability-and-privacy) and [Oasis terms](https://heyoasis.com/en/terms) before signing in.

## RGB color control

Open **Color** for a room or a single bulb. Use the hue and saturation sliders to preview a color, pick one of eight swatches or enter a `#RRGGBB` value. Tap **Apply** when you're ready to change the lights.

Tap **Save color** to keep a swatch and its hex code in both the picker and the color schedule editor. If you remove one by mistake, tap **Undo**.

Each bulb can store up to 10 schedules for color and brightness. Choose a time and the days you want it to repeat. On Android, tap **Run once** for a single event. ESP RainMaker stores these schedules on the bulb through `esp.service.schedule` (`Schedule.Schedules`), so they run even when your phone is offline.

### How the app matches the color you picked

The Oasis Ambient lamps tested with Afterglow use an ESP32-C6 microcontroller running ESP RainMaker and an SM5235E LED driver. The firmware accepts PWM values for five channels (`red`, `green`, `blue`, `cold`, `warm`) through `Light Set`.

Sending sRGB values straight to the driver washes out orange, purple, pink and cyan. Green and blue can overpower red. The Android app and Python bridge make the same adjustments before sending a color.

- Convert sRGB to linear values with `γ = 2.2` so mixed colors look closer to the picker.
- Scale brightness by `(brightness / 100)^1.6` with a minimum of `0.02` for smoother dimming at low levels.
- Balance the LEDs with a separate gain for each channel (`R = 1.0`, `G = 0.72`, `B = 0.85`).

See [docs/RGB_PROTOCOL.md](docs/RGB_PROTOCOL.md) for wire payloads, firmware quirks, and calibration math.

## Features

### Android app (`android/`)

The Android app uses Kotlin and Jetpack Compose (Material 3). It connects directly to the Oasis ESP RainMaker cloud over Wi-Fi or mobile data. Sign in with your existing Oasis account using email, Google or Apple.

<table>
  <tr>
    <td align="center" width="50%"><a href="docs/images/android-home-v1.2.0.png"><img src="docs/images/android-home-v1.2.0.png" alt="Room brightness at 72% with three of four bulbs on" width="320" /></a><br />Room controls</td>
    <td align="center" width="50%"><a href="docs/images/android-color-v1.2.0.png"><img src="docs/images/android-color-v1.2.0.png" alt="Violet preview with hue, saturation, saved colors and the Apply pill" width="320" /></a><br />RGB preview</td>
  </tr>
</table>

<details>
<summary>See six more screenshots of bulb controls, presets and schedules</summary>

<table>
  <tr>
    <td align="center" width="50%"><a href="docs/images/android-target-v1.2.0.png"><img src="docs/images/android-target-v1.2.0.png" alt="RGB menu with Already on selected and the option to turn on all four lights" width="320" /></a><br />Choose lights</td>
    <td align="center" width="50%"><a href="docs/images/android-bulb-v1.2.0.png"><img src="docs/images/android-bulb-v1.2.0.png" alt="Bulb 1 controls for brightness, warmth, color and power" width="320" /></a><br />Individual bulb</td>
  </tr>
  <tr>
    <td align="center" width="50%"><a href="docs/images/android-presets-v1.2.0.png"><img src="docs/images/android-presets-v1.2.0.png" alt="Nine white presets with Glow at 2800 K selected" width="320" /></a><br />Warmth presets</td>
    <td align="center" width="50%"><a href="docs/images/android-schedules-v1.2.0.png"><img src="docs/images/android-schedules-v1.2.0.png" alt="Next timed event and separate warmth and color schedules" width="320" /></a><br />Schedules</td>
  </tr>
  <tr>
    <td align="center" width="50%"><a href="docs/images/android-warmth-v1.2.0.png"><img src="docs/images/android-warmth-v1.2.0.png" alt="Weekday schedule at 7 AM with brightness, temperature and a 15-minute fade" width="320" /></a><br />Warmth schedule</td>
    <td align="center" width="50%"><a href="docs/images/android-auto-v1.2.0.png"><img src="docs/images/android-auto-v1.2.0.png" alt="Ocean blue at 8:15 PM with repeat days, saved colors and brightness" width="320" /></a><br />Color schedule</td>
  </tr>
</table>

</details>

Turn the dial to change brightness or move the temperature slider to adjust warmth. Both take effect as you move the control. If some bulbs are off, they stay off. If every bulb is off, either control turns them all on.

Tap a bulb's tile to adjust it individually. The power button on the tile switches just that bulb on or off.

In **Color**, choose **Already on** to leave unlit bulbs off when others are on. Choose **Turn on all** to include every bulb. Check the swatch and hex code at the bottom, then tap **Apply**.

The warmth slider covers `1000K` to `4000K`. You can also choose one of nine Oasis presets.

| Preset | Temperature |
| --- | ---: |
| Bright | 4000 K |
| Neutral | 3600 K |
| Soft | 3200 K |
| Glow | 2800 K |
| Amber | 2400 K |
| Candle | 2000 K |
| Dusk | 1500 K |
| Maui | 1100 K |
| Red | 1000 K |

**Schedules** shows the next timed event and lists sunrise and sunset separately. Pausing warmth schedules leaves color schedules running.

- Warmth schedules (`Automations`) can start at a fixed time or up to 120 minutes before or after sunrise or sunset. Pick the repeat days, temperature in Kelvin and brightness. Set brightness to `0%` to turn the lights off. Fade times range from `Instant` to `60m`.
- RGB schedules (`Schedule.Schedules`) run on the bulbs through RainMaker. They turn the lights on and apply the calibrated `Light Set` color immediately, without a fade.

The home screen widget (`OasisWidgetProvider`) gives you one-tap access to All On, All Off, Candle (2000 K), Glow (2800 K) and Bright (4000 K).

If you dim a lamp and immediately tap **Off**, Afterglow drops any brightness change it hasn't sent yet. That keeps an old slider adjustment from turning the lamp back on. The app and widget take turns sending commands, so you can switch between RGB and warm white without sending both at once.

The cloud can take about 20 seconds to report a change. To keep the sliders from jumping back, the app remembers your last adjustment for up to 35 seconds.

### Local Python bridge and PWA (`oasisd.py` and `web/`)

<p>
  <a href="docs/images/web-app.png"><img src="docs/images/web-app.png" alt="Afterglow web app showing violet room controls and a separate desk lamp at 80% brightness" width="360" /></a>
</p>

The bridge runs at `http://127.0.0.1:8765` and uses only the Python standard library. It polls for changes in the background, refreshes tokens automatically and shows your adjustments while it waits for the cloud to confirm them. It uses the same RGB calibration as the Android app.

You can install the web app (`web/index.html`, `manifest.webmanifest`, `sw.js`) as a PWA from your browser. Adjust brightness and color temperature in Kelvin for one bulb or the whole room. Choose a warmth preset, pick one of eight RGB swatches or choose **Custom** to mix your own color.

Scripts and dashboards can use the JSON endpoints `/api/lights`, `/api/all/set`, `/api/light/<id>/set` and `/api/refresh`. Use `/api/batch/set` to send different settings to several lights in one request. The lighting API has no separate access controls. Keep it private. Anyone who can reach the bridge can operate your lights once you sign in. See the [computer setup guide](https://ljohn2.github.io/RGB-for-oasis/computer.html) for step-by-step instructions.

### Python CLI (`oasis_probe.py`)

Use the CLI to sign in, inspect RainMaker node metadata and parameters, or control a single bulb from the terminal. It uses only the Python standard library. The `set` command accepts only `Power` (`true` or `false`), `Brightness` (`1` to `100`) and `CCT` (`1000` to `4000` K). For RGB control from Python scripts, send requests to the local bridge API.

## Installation and quick start

Install the updated APK over a previous version to keep your settings and saved colors.

### Android release APK

1. Download the signed APK (`afterglow-v1.2.3.apk`) from the [GitHub Releases](https://github.com/ljohn2/RGB-for-oasis/releases/latest) page.
2. Open the APK on Android 8.0 (API 26) or newer. If Android asks, allow **Install unknown apps**.
3. Sign in with your existing Oasis account using email, Google or Apple.
4. For quick access to room presets, long-press the home screen, open **Widgets** and add Afterglow.

To build the Android app from source, see [docs/BUILDING_ANDROID.md](docs/BUILDING_ANDROID.md).

### Python CLI and local bridge

Use Python 3.10 or newer (`python`, `py` on Windows, or `python3` on macOS and Linux). Both tools use the standard library, so you can skip `pip install`. [Download the Python tools and web app](https://github.com/ljohn2/RGB-for-oasis/releases/download/v1.2.3/afterglow-python-v1.2.3.zip) or clone the repo (`git clone https://github.com/ljohn2/RGB-for-oasis.git`).

If you use automatic sign-in return on Windows, turn it off before switching folders. To update, stop the bridge with **Ctrl+C**. Extract the whole ZIP so the new `oasis_commands.py` stays with the other Python files and the `web/` folder. Restart the bridge and reload the web app.

You can also follow the [interactive computer setup guide](https://ljohn2.github.io/RGB-for-oasis/computer.html). Using Claude Code, Codex or Antigravity? Point your assistant at [AGENTS.md](AGENTS.md) and it can walk through setup with you.

**Quick start for the web app.** From the project folder, run `python oasisd.py`. The browser opens on this computer. Sign in with email, Google or Apple, or go straight to the dashboard if you already signed in through the CLI. Use `--no-browser` for a background server. Signing out removes the local session shared with the CLI.

On Windows, expand **Automatic sign-in return on Windows** before choosing Google or Apple. Enabling it registers this copy of Afterglow for `rainmaker://` links for your Windows user. Skip this if you use another RainMaker app. Disable it before moving the project or changing Python installations. You can also run `python oasisd.py --register-handler` or `python oasisd.py --unregister-handler` using the same Python installation. Without automatic return, paste the complete return link into the masked field within 10 minutes. Apple sign-in is still unverified.

**Terminal setup**

1. Sign in once with your Oasis account.
   ```bash
   python oasis_probe.py login your-email@example.com
   ```
   Keep the session file private. The Python tools store tokens as plain text in `%LOCALAPPDATA%\oasis\tokens.json` on Windows or `~/oasis/tokens.json` on macOS and Linux, outside this repository.

   <details>
   <summary>Signing in with Google or Apple instead</summary>

   In an interactive terminal, run `signin` (pass `google` or `apple` to jump straight to that provider):
   ```bash
   python oasis_probe.py signin
   ```
   Afterglow opens the Oasis login page in your browser. Google sign-in has been tested. Apple sign-in is still unverified. If your browser asks to open another app, stay in the browser.

   Copy the full return address starting with `rainmaker://` and paste it into the hidden terminal prompt within 10 minutes. If the browser hides the return address, open **Network** in the browser's developer tools and check the last redirect.

   In a non-interactive terminal where hidden input is unavailable, run `python oasis_probe.py auth-url`, save the `rainmaker://` return address on one line in `callback.txt` one folder above the project folder (for example, `Downloads/callback.txt` if the project is in `Downloads/RGB-for-oasis`), then run:
   ```bash
   python oasis_probe.py exchange ../callback.txt
   ```
   Delete `callback.txt` after signing in and keep the return address private.

   </details>

2. Inspect or control bulbs from the terminal. Keep `probe` output private because it includes device IDs.
   ```bash
   python oasis_probe.py probe
   python oasis_probe.py set 0 Power true
   python oasis_probe.py set 0 Brightness 75
   python oasis_probe.py set 0 CCT 2400
   ```
   Replace `0` with the number in brackets next to your bulb, or use its name in quotes.

3. Start the local bridge and PWA.
   ```bash
   python oasisd.py --host 127.0.0.1 --port 8765
   ```
   Open `http://127.0.0.1:8765` on the computer running the bridge. This address works only on that computer. Sign-in and account settings are available only through a direct local connection. Leave the terminal running while you use the app. If you switch accounts with the CLI, restart the bridge.

   If your browser offers **Install app** or an install icon, use it on the local page to install Afterglow as a progressive web app (PWA). You can also bookmark the page to open it in a browser tab without installing anything. Both options require the bridge to be running.

   <details>
   <summary>Setting RGB colors from Python</summary>

   With the local bridge running, save this example as `violet.py` and run `python violet.py` to turn on all lights and set them to violet at 60% brightness:
   ```python
   import json
   from urllib.request import Request, urlopen

   url = "http://127.0.0.1:8765/api/all/set"
   body = {"color": "#8b5cf6", "brightness": 60}
   request = Request(
       url,
       data=json.dumps(body).encode(),
       headers={"Content-Type": "application/json"},
   )
   with urlopen(request, timeout=30) as response:
       print(response.status)
   ```
   For a single light, send to `/api/light/<id>/set` using its ID from `/api/lights`. See [docs/API_AND_ARCHITECTURE.md](docs/API_AND_ARCHITECTURE.md) for the full list of endpoints.

   </details>

## Documentation

- The [interoperability notice](NOTICE.md) explains how Afterglow uses the Oasis cloud and what the license covers.
- Follow the [contributor guidelines](CONTRIBUTING.md) to report a bug or share a test without exposing private data.
- [docs/RGB_PROTOCOL.md](docs/RGB_PROTOCOL.md) covers five-channel `Light Set` commands, SM5235E calibration and RainMaker RGB schedules.
- [docs/API_AND_ARCHITECTURE.md](docs/API_AND_ARCHITECTURE.md) explains the RainMaker cloud endpoints, token refresh, warmth `Automations`, how the app reconciles changes with the cloud and the local bridge HTTP API.
- Follow [docs/BUILDING_ANDROID.md](docs/BUILDING_ANDROID.md) to build debug and signed release APKs with Gradle.
- [AGENTS.md](AGENTS.md) is a setup, troubleshooting and development guide for AI assistants like Claude Code, Codex and Antigravity (Claude Code also picks it up through [CLAUDE.md](CLAUDE.md)).

## Repository layout

```text
.
├── android/                  # Native Kotlin + Jetpack Compose Android app & widget
│   ├── app/src/main/java/com/local/oasislights/
│   │   ├── MainActivity.kt
│   │   ├── OasisViewModel.kt
│   │   ├── data/             # OasisApi, OasisModels (RGB PWM calibration), TokenStore
│   │   ├── ui/               # Afterglow (dial), OasisScreen (RGB picker), SchedulesSection
│   │   └── widget/           # OasisWidgetProvider (Android home screen widget)
│   └── gradlew / gradlew.bat # Gradle 9.6.0 wrapper
├── docs/                     # Protocol, API, architecture, and build documentation
├── web/                      # Installable PWA served by oasisd.py
├── oasis_commands.py         # Write serialization, cloud responses and local diagnostics
├── oasis_auth.py             # Local browser sign-in and callback checks
├── oasis_windows.py          # Optional Windows link handling
├── oasisd.py                 # Local stdlib Python HTTP bridge + PWA host
├── oasis_probe.py            # Stdlib Python CLI for auth, probing, and control
├── AGENTS.md                 # Setup, troubleshooting, and development guide for AI agents
├── LICENSE                   # MIT License
└── README.md
```

## Attributions

[Third-party notices and license texts](android/app/src/main/assets/THIRD_PARTY_NOTICES.txt) are also available in the app under **More → About Afterglow → Third-party notices**.

Afterglow draws on reverse engineering and protocol documentation from two open-source projects.

- [longweekendprojects/oasis-lights](https://github.com/longweekendprojects/oasis-lights) documents the Oasis ESP RainMaker cloud endpoints, sign-in process and warmth presets (MIT License).
- [malpern/oasis-lights-mac](https://github.com/malpern/oasis-lights-mac) and [Oasis Lights: An Unofficial Technical Field Guide](https://malpern.github.io/oasis-lights-mac/) cover the Oasis Ambient hardware and firmware teardown, including the ESP32-C6 and SM5235E five-channel LED driver. They also document local Bluetooth Mesh RGB control and the `Automations` schedule protocol (MIT License).

Afterglow uses Espressif ESP RainMaker's cloud device parameter API and the bulbs' `esp.service.schedule` service. The Android app uses Jetpack Compose and Material 3 for the interface and Kotlin Coroutines for background work (Apache 2.0 License).

## Disclaimer, liability, and privacy

Afterglow is an independent project. It is not affiliated with, sponsored by or endorsed by Oasis, Mixtiles Ltd., Mixtiles USA, Inc. or Mixtiles B.V. Oasis and HeyOasis identify compatible products and services. All trademarks belong to their respective owners.

Use Afterglow only with accounts and lights you own or have permission to control. Its unofficial interfaces may change or stop working. To the extent permitted by law, the developer disclaims liability for hardware damage, account restrictions or loss of service. Review the [Oasis terms of service](https://heyoasis.com/en/terms). Afterglow's MIT license covers the project's own software. It does not grant rights to third-party brands, firmware, hardware designs or services.

When you sign in on Android, Afterglow either sends your email and password directly to the Oasis cloud or opens the Oasis login page in your browser for Google or Apple sign-in. It saves your email, session tokens and cached bulb details in private app storage on your phone, encrypting saved tokens and temporary sign-in state with Android Keystore. Afterglow sends an access token to Oasis with each device request and a refresh token when it needs to renew your session. Signing out clears those local account details and the bulb cache. Saved colors remain on the phone.

On a computer, you can sign in through the local web app or the Python CLI with email, Google or Apple. The bridge and CLI share a local `tokens.json` file and send tokens to the Oasis services to authorize requests and renew sessions. Depending on the commands you run, the CLI can also write temporary sign-in state and device details to `pkce.json`, `nodes_raw.json` and `nodes.json`. Keep those files private. Signing out in the web app removes the shared local session on that computer, while signing out on Android clears only the phone's session.

Afterglow does not run a separate login server or collect usage analytics. See the [interoperability notice](NOTICE.md) for the scope of the tools and the [API guide](docs/API_AND_ARCHITECTURE.md) for technical details.

## FAQ

**Where can I download the Afterglow Android APK?**

Open the [latest release](https://github.com/ljohn2/RGB-for-oasis/releases/latest) and choose the file ending in `.apk` under Assets. You need Android 8.0 or newer and the Oasis account you used to set up your lights. See the [installation guide](https://ljohn2.github.io/RGB-for-oasis/#install).

**Can I sign in with Google or Apple?**

Yes, on both Android and a computer. Google sign-in has been tested on both. Apple sign-in is available, though it has not been verified yet.

On Android, if you also have the official Oasis app installed, Android may ask which app to open after you sign in. Choose **Afterglow**. If the Oasis app opens automatically, open Android **Settings → Apps → Oasis → Open by default** and clear its default link setting.

On a computer, run `python oasisd.py` to sign in through the local web app, or run `python oasis_probe.py signin` in a terminal. Windows users can enable automatic sign-in return in the web app or paste the `rainmaker://` return link manually. See the [computer setup guide](https://ljohn2.github.io/RGB-for-oasis/computer.html) for details.

**Can I change the color of one lamp without turning on the others?**

Tap the lamp under **Individual lights**, open **Color**, choose a preset or enter a hex code, then tap **Apply**. If some lamps are on and others are off, **Already on** changes the color of just the lit lamps.

**Which Oasis lights support RGB color?**

RGB control has been tested on Oasis Ambient lamps. Compatibility with other HeyOasis bulbs depends on their hardware and firmware. On the tested lamps, Afterglow sends calibrated RGB values through ESP RainMaker to the firmware's `Light Set` parameter. The SM5235E driver has five channels for red, green, blue, cold white and warm white.

**What if a light stops responding?**

On Android, open **More (•••) → Recent activity** before closing Afterglow. On a computer, run `python oasis_probe.py diagnostics` to see recent activity from the web app and CLI. Look for an unconfirmed command or a drop in the number of lights online. The cloud can accept a command even if the bulb never changes. If you report a freeze, mention whether the same bulb also stopped responding in the official Oasis app.

Both histories keep up to 40 events locally, without device IDs, names, credentials or raw responses. Android keeps them in memory until sign-out or process exit. The Python tools keep `commands.json` beside `tokens.json` across restarts and sign-outs. You can delete the history file with the tools closed.

**Does the Android app require a computer or local server?**

No. The Android app talks directly to the Oasis ESP RainMaker cloud over Wi-Fi or mobile data. The Python bridge (`oasisd.py`) and CLI (`oasis_probe.py`) are optional tools for desktop, web/PWA or scripted control.

**Do RGB color schedules run when my phone is offline?**

Yes. Each bulb stores up to 10 RGB schedules through ESP RainMaker's `esp.service.schedule` service. The schedules run even if your phone is off or you're away from home.

**Who receives my sign-in information?**

Only Oasis (and Google or Apple if you choose one of those sign-in options). For email sign-in, Afterglow sends your email and password directly to Oasis. For Google or Apple sign-in, the Oasis login page opens in your browser. Afterglow sends tokens to Oasis to access your lights and refresh your session. It stores them locally, encrypted with Android Keystore on Android or in a `tokens.json` file on your computer. Afterglow does not run its own login server or collect analytics. See [privacy and storage details](#disclaimer-liability-and-privacy).

## Questions and comments

Use [GitHub Issues](https://github.com/ljohn2/RGB-for-oasis/issues) for questions and bug reports. Before attaching logs or screenshots, [remove account and device details](CONTRIBUTING.md#reporting-a-problem).

## License

MIT License. See [LICENSE](LICENSE) for full terms.
