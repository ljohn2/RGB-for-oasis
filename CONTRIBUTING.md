# Contributing to Afterglow

Bug reports, documentation fixes and compatibility findings are welcome. Read the [interoperability notice](NOTICE.md) before testing a device or proposing a new command.

## Reporting a problem

Include the Afterglow version, platform, bulb model and firmware version if known. Describe what you expected, what happened and the shortest steps that reproduce it. Say whether you used Android, the Python CLI or the local web app. For a UI problem, a cropped screenshot with fictional room and bulb names is usually enough.

**GitHub issues and pull requests are public.** Replace private values with made-up examples before sharing anything. Check filenames, screenshots, logs, diffs and commit history. Never post:

- Passwords, tokens, authorization headers, sign-in redirects, pairing codes, private keys or signing files.
- Email addresses, account or node IDs, serial numbers, network addresses, room names or personal schedules.
- Raw cloud responses or local files such as `tokens.json`, `pkce.json`, `nodes.json` and `nodes_raw.json`.
- Vendor app packages, extracted or decompiled source, firmware images or proprietary artwork.

If you accidentally share a secret, revoke or rotate it where possible and remove the exposed material. Do not paste it again in a follow-up report.

## Testing and documenting changes

- Use simulated data whenever possible. Test live commands only on accounts and lights you are authorized to control.
- Keep tests to ordinary lighting functions. Do not bypass access controls, probe destructive commands, reset devices or change pairing or ownership.
- Distinguish behavior observed on hardware from behavior inferred from documentation or tested only in a simulation. Cite the source and note any limits.
- For a new command, explain its expected effect, supported models and failure behavior. Include a small reproducible test with fictional values.

## Submitting a pull request

Keep the change focused. Describe the user-visible effect, checks you ran and anything you could not verify. For Android changes, see the [build guide](docs/BUILDING_ANDROID.md). For cloud or bridge changes, update the [API guide](docs/API_AND_ARCHITECTURE.md) if behavior changes.

Submit only material you have the right to share. Credit outside work, preserve required copyright and license notices, and update the [third-party notices](android/app/src/main/assets/THIRD_PARTY_NOTICES.txt) when you add a dependency or reuse code.
