# Afterglow interoperability notice

Afterglow is an independent controller for compatible Oasis lights. It is not affiliated with, sponsored by or endorsed by Oasis, Mixtiles or Espressif. The names Oasis, HeyOasis and ESP RainMaker identify the products and services Afterglow works with. Their trademarks belong to their respective owners.

## How control works

Use Afterglow for personal lighting control with accounts and lights you own or have permission to control. The Android app and Python tools use your Oasis account to read bulb state and send commands through the Oasis cloud. The web app talks to the Python bridge, which still needs cloud access. RGB schedules already stored on a bulb can run without your phone.

Afterglow uses undocumented interfaces that may change or stop working. The [protocol notes](docs/RGB_PROTOCOL.md) describe behavior observed on tested hardware. They are not an official specification or a guarantee that another bulb or firmware version will behave the same way.

The Android interface offers power, brightness, warmth, RGB and scheduling controls. The Python CLI also accepts named device parameters beyond those controls. A parameter the CLI accepts may be unsupported or unsafe for your bulb. Avoid unverified writes.

## Permissions and ownership

Permission to control a device does not establish permission from the service provider to use or redistribute its software. Review the [Oasis Terms of Service](https://heyoasis.com/en/terms), particularly sections 2 (personal use), 6 (use restrictions) and 8 (intellectual property). This project makes no claim of vendor authorization.

The [MIT license](LICENSE) covers Afterglow’s own code. It grants no rights to vendor services, software, firmware, trademarks or designs. See the [third-party notices](android/app/src/main/assets/THIRD_PARTY_NOTICES.txt) for research credits and library licenses.

## What belongs in this repository

Share original code, test fixtures with invented data and redacted observations. Keep vendor binaries, extracted source, proprietary assets, credentials and private device or account data out of issues, pull requests and releases. See the [contributor guidelines](CONTRIBUTING.md) and [privacy notes](README.md#disclaimer-liability-and-privacy).
