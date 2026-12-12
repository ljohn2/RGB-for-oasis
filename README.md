# Afterglow — Unofficial RGB controller for Oasis lights

[![Latest Release](https://img.shields.io/github/v/release/ljohn2/RGB-for-oasis?label=Android%20APK)](https://github.com/ljohn2/RGB-for-oasis/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84.svg)](https://github.com/ljohn2/RGB-for-oasis/releases/latest)

Set a custom RGB color on one [Oasis Ambient lamp](https://heyoasis.com), dim the lights that are on, or schedule a favorite color for 8 PM. Afterglow for Android includes a home screen widget and works without a computer. For desktop control and automation, use the [Python CLI or local web app (PWA)](#python-cli-and-local-bridge).

**[Explore the app and try the color preview](https://ljohn2.github.io/RGB-for-oasis/#preview)** · [Download the latest Android APK](https://github.com/ljohn2/RGB-for-oasis/releases/latest) · [See all eight screenshots](#android-app-android)

> [!WARNING]
> **Unofficial software. Use at your own risk.**
> Afterglow is an independent project. It is not affiliated with, sponsored by or endorsed by Oasis, Mixtiles Ltd., Mixtiles USA, Inc. or Mixtiles B.V.
>
> Afterglow sends commands through unofficial interfaces, including direct five-channel RGB control. Read the [risks and privacy notes](#disclaimer-liability-and-privacy) and [Oasis terms](https://heyoasis.com/en/terms) before signing in.

## RGB color control

Oasis lights (tested on Oasis Ambient hardware) use an ESP32-C6 microcontroller and an SM5235E 5-channel LED driver (`red`, `green`, `blue`, `cold`, `warm`) running ESP RainMaker. On the tested lamps, the firmware accepts direct five-channel PWM writes through the `Light Set` parameter for custom RGB colors.

Sending raw sRGB values straight to linear PWM washes out mixed colors like orange, purple, pink, and cyan, and lets the green and blue emitters overpower red. Both the Android app and the Python bridge convert colors before sending them to the SM5235E driver:

- sRGB to linear gamma (`γ = 2.2`) so mixed hues match the picker.
- Brightness scaling of `(brightness / 100)^1.6` with a `0.02` floor so dimming stays even at low levels.
- Per-channel gain trim (`R = 1.0`, `G = 0.72`, `B = 0.85`) to balance the green and blue LEDs against red.

In the Android app, RGB controls include:

- Hue and saturation sliders preview a color before you send it to the room or an individual bulb.
- Enter a `#RRGGBB` value for an exact match, then tap **Apply**.
- Choose from eight built-in swatches or tap Save color to keep your own presets. Saved colors show a swatch and its hex code in the picker and color schedule editor.
- Tap **Undo** if you remove a saved color by mistake.
- On-device RGB schedules via ESP RainMaker's `esp.service.schedule` (`Schedule.Schedules`). Bulbs store up to 10 color and brightness schedules locally by time of day and days of the week, so they run even when your phone is offline.

See [docs/RGB_PROTOCOL.md](docs/RGB_PROTOCOL.md) for wire payloads, firmware quirks, and calibration math.

## Features

### Android app (`android/`)

A standalone Kotlin and Jetpack Compose (Material 3) app that talks directly to the Oasis ESP RainMaker cloud over Wi-Fi or mobile data. You do not need a PC or local server running.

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

- Turn the dial to adjust brightness. Brightness and warmth change as you move the controls. If some lights are off, they stay off. If all are off, adjusting either control turns them on.
- Tap a bulb to adjust it on its own. Use the power button on the tile to switch it on or off.
- Open **Color** to preview RGB changes. With some bulbs off, choose **Already on** to leave them off or **Turn on all** to include them. Check the swatch and hex value at the bottom, then tap **Apply**.
- **Schedules** shows the next timed event. Sunrise and sunset schedules appear separately. Pausing warmth schedules leaves color schedules running.
- Tunable white from `1000K` to `4000K` via a continuous Kelvin slider and all 9 Oasis warmth presets: Bright (4000K), Neutral (3600K), Soft (3200K), Glow (2800K), Amber (2400K), Candle (2000K), Dusk (1500K), Maui (1100K), and Red (1000K).
- A Schedules tab covering both schedule types:
  - Warmth schedules (`Automations`): fixed time or sunrise/sunset triggers (±120 min offset), repeat day masks, target brightness (`0%` turns bulbs off) and Kelvin, fade durations from `Instant` to `60m`, and a pause switch for warmth schedules.
  - RGB color schedules (`Schedule.Schedules`): on-bulb RainMaker schedules that turn lights on and apply calibrated `Light Set` RGB values instantly, without a fade.
- Home screen widget (`OasisWidgetProvider`) with one-tap buttons for All On, All Off, Candle (2000K), Glow (2800K), and Bright (4000K).
- Optimistic state tracking with a 35-second TTL so sliders do not snap back during the ~20-second cloud state echo delay.

### Local Python bridge and PWA (`oasisd.py` and `web/`)

Uses only the Python standard library, with no third-party dependencies.

- Runs a local HTTP bridge at `http://127.0.0.1:8765` with background polling, automatic token refresh, optimistic writes, and calibrated RGB output.
- Serves an installable mobile PWA (`web/index.html`, `manifest.webmanifest`, `sw.js`) with master and per-bulb brightness, Kelvin, warmth presets, 8 RGB swatches, and a custom color picker.
- Exposes JSON endpoints (`/api/lights`, `/api/all/set`, `/api/light/<id>/set`, `/api/refresh`) for scripts, dashboards, or remote access over Tailscale (`tailscale serve --bg 8765`).

### Python CLI (`oasis_probe.py`)

A standard-library command-line tool to sign in, inspect RainMaker node metadata and parameters, and control individual bulbs from the terminal.

## Installation and quick start

Afterglow was previously called Oasis Lights. Install the updated APK over the previous version to keep your settings and saved colors.

### Android release APK

1. Download the signed APK (`afterglow-v1.2.0.apk`) from the [GitHub Releases](https://github.com/ljohn2/RGB-for-oasis/releases/latest) page.
2. Install it on your Android device (requires Android 8.0 / API 26 or newer; enable Install unknown apps if prompted).
3. Sign in with your Oasis account email and password.
4. Optionally, long-press your home screen, open Widgets, and add Afterglow for quick room presets.

To build the Android app from source, see [docs/BUILDING_ANDROID.md](docs/BUILDING_ANDROID.md).

### Python CLI and local bridge

Requires Python 3.10 or newer and uses only the standard library, so you do not need to run `pip install`.

1. Sign in once:
   ```bash
   python oasis_probe.py login your-email@example.com
   ```
   The Python tools store session tokens in plain text in `%LOCALAPPDATA%\oasis\tokens.json` on Windows or `~/oasis/tokens.json` on macOS and Linux, outside this repository. Keep that file private.

2. Inspect or control bulbs from the terminal:
   ```bash
   python oasis_probe.py probe
   python oasis_probe.py set 0 Power true
   python oasis_probe.py set 0 Brightness 75
   python oasis_probe.py set 0 CCT 2400
   ```

3. Start the local bridge and PWA:
   ```bash
   python oasisd.py --host 127.0.0.1 --port 8765
   ```
   Open `http://127.0.0.1:8765` on the computer running the bridge. This address works only on that computer. The bridge still uses the Oasis cloud.

## Documentation

- [Interoperability notice](NOTICE.md) explains how the clients use the Oasis cloud and what the project license covers.
- [Contributor guidelines](CONTRIBUTING.md) explain how to report a bug or share a test without publishing private data.
- [docs/RGB_PROTOCOL.md](docs/RGB_PROTOCOL.md): 5-channel `Light Set` RGB payloads, SM5235E calibration math, and on-device RainMaker RGB schedules.
- [docs/API_AND_ARCHITECTURE.md](docs/API_AND_ARCHITECTURE.md): RainMaker cloud API endpoints, token refresh, Warmth `Automations` schema, optimistic UI reconciliation, and local bridge HTTP API.
- [docs/BUILDING_ANDROID.md](docs/BUILDING_ANDROID.md): building debug and signed release APKs from source with Gradle.

## Repository layout

```text
.
├── android/                  # Native Kotlin + Jetpack Compose Android app & widget
│   ├── app/src/main/java/com/local/oasislights/
│   │   ├── MainActivity.kt
│   │   ├── OasisViewModel.kt
│   │   ├── data/             # OasisApi, OasisModels (RGB PWM calibration), TokenStore
│   │   ├── ui/               # OasisScreen (RGB preview, hex, presets), SchedulesSection
│   │   └── widget/           # OasisWidgetProvider (Android home screen widget)
│   └── gradlew / gradlew.bat # Gradle 9.6.0 wrapper
├── docs/                     # Protocol, API, architecture, and build documentation
├── web/                      # Installable PWA served by oasisd.py
├── oasisd.py                 # Local stdlib Python HTTP bridge + PWA host
├── oasis_probe.py            # Stdlib Python CLI for auth, probing, and control
├── LICENSE                   # MIT License
└── README.md
```

## Attributions

[Third-party notices and license texts](android/app/src/main/assets/THIRD_PARTY_NOTICES.txt) are also available in the app under **About Afterglow → Third-party notices**.

This project relies on reverse-engineering and protocol documentation published by other open-source contributors:

- [longweekendprojects/oasis-lights](https://github.com/longweekendprojects/oasis-lights) (MIT License): Oasis ESP RainMaker cloud API endpoints, authentication flow, and warmth presets.
- [malpern/oasis-lights-mac](https://github.com/malpern/oasis-lights-mac) and [Oasis Lights: An Unofficial Technical Field Guide](https://malpern.github.io/oasis-lights-mac/) (MIT License): Oasis Ambient hardware and firmware teardown (ESP32-C6 and SM5235E 5-channel LED driver), local Bluetooth Mesh RGB findings, and the `Automations` schedule protocol.
- Espressif ESP RainMaker: cloud device parameter API and on-device `esp.service.schedule` service used by Oasis Ambient bulbs.
- Android Jetpack Compose, Material 3, and Kotlin Coroutines (Apache 2.0 License): UI and concurrency libraries used by the Android app.

## Disclaimer, liability, and privacy

Afterglow is an independent project. It is not affiliated with, sponsored by or endorsed by Oasis, Mixtiles Ltd., Mixtiles USA, Inc. or Mixtiles B.V. Oasis and HeyOasis identify compatible products and services. All trademarks belong to their respective owners.

Use Afterglow only with accounts and lights you own or have permission to control. Its unofficial interfaces may change or stop working. To the extent permitted by law, the developer disclaims liability for hardware damage, account restrictions or loss of service. Review the [Oasis terms of service](https://heyoasis.com/en/terms). Afterglow’s MIT license covers the project’s own software. It does not grant rights to third-party brands, firmware, hardware designs or services.

**Android.** When you sign in, Afterglow sends your email and password directly to the Oasis cloud. It saves your email, session tokens and cached bulb details in app-private storage on your phone. It sends an access token to Oasis with device requests and a refresh token to renew your session. Signing out clears those local account details and the bulb cache. Saved colors remain on the phone.

**Python CLI and local web app.** The CLI supports password sign-in and an optional browser-based OAuth flow. The CLI and bridge share a local `tokens.json` file and send tokens to the Oasis services to authorize requests and renew sessions. The CLI can also write sign-in state and device details to `pkce.json`, `nodes_raw.json` and `nodes.json`. Keep those files private. Signing out on Android does not clear them.

Afterglow does not run a separate login server or collect usage analytics. See the [interoperability notice](NOTICE.md) for the scope of the tools and the [API guide](docs/API_AND_ARCHITECTURE.md) for technical details.

## FAQ

**Where can I download the Afterglow Android APK?**

Open the [latest release](https://github.com/ljohn2/RGB-for-oasis/releases/latest) and choose the file ending in .apk under Assets. You need Android 8.0 or newer and the Oasis account you used to set up your lights. See the [installation guide](https://ljohn2.github.io/RGB-for-oasis/#install).

**Can I change the color of one lamp without turning on the others?**

Tap the lamp under **Individual lights**, open **Color**, choose a preset or enter a hex code, then tap **Apply**. For room control, choose **Already on** to leave switched-off lamps alone when at least one lamp is on.

**Which Oasis lights support RGB color?**
RGB control has been tested on Oasis Ambient lamps. Other HeyOasis smart bulbs may behave differently depending on their hardware and firmware. The tested hardware uses an SM5235E 5-channel LED driver with dedicated red, green, blue, cold white, and warm white channels. This app writes calibrated RGB values directly to the firmware's `Light Set` parameter over ESP RainMaker.

**Does the Android app require a computer or local server?**
No. The Android app communicates directly with the Oasis ESP RainMaker cloud over Wi-Fi or mobile data. The Python bridge (`oasisd.py`) and CLI (`oasis_probe.py`) are optional tools for desktop, web/PWA, or scripted control.

**Do RGB color schedules run when my phone is offline?**
Yes. RGB schedules are stored directly on the bulbs via ESP RainMaker's `esp.service.schedule` service (up to 10 schedules per bulb), so they trigger on time even if your phone is off or away from home.

**Who receives my sign-in information?**

The Android app sends your email and password to Oasis for sign-in. The app stores session tokens locally and sends them to Oasis when needed. See [privacy and storage details](#disclaimer-liability-and-privacy) for Android and Python.

## Questions and comments

Use [GitHub Issues](https://github.com/ljohn2/RGB-for-oasis/issues) for questions and bug reports. Before attaching logs or screenshots, [remove account and device details](CONTRIBUTING.md#reporting-a-problem).

## License

MIT License. See [LICENSE](LICENSE) for full terms.
