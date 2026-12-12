# Contributing to Afterglow

You can help by reporting a bug, correcting the docs or sharing what worked on your bulbs. Read the [interoperability notice](NOTICE.md) before testing a device or proposing a new command.

## Reporting a problem

Give the shortest steps that reproduce the problem. What did you expect to happen, and what happened instead?

Include your Afterglow version and platform. Say whether you used the Android app, Python CLI or local web app. If you know your bulb model and firmware version, include those too. For a display issue, a cropped screenshot with made-up room and bulb names is usually enough.

**Issues and pull requests are public.** Check your filenames, screenshots, logs, diffs and commit history before posting. Use fictional examples in place of private details. Never share any of the following.

- Passwords, tokens, authorization headers, sign-in redirects, pairing codes, private keys or signing files.
- Email addresses, account or node IDs, serial numbers, network addresses, room names or personal schedules.
- Raw cloud responses or local files such as `tokens.json`, `pkce.json`, `nodes.json` and `nodes_raw.json`.
- Vendor app packages, extracted or decompiled source, firmware images or proprietary artwork.

If you post a secret by mistake, revoke or replace it if you can. Remove it from the original post and leave it out of any follow-up.

## Testing and documenting changes

Use simulated data when you can. Only test live commands on accounts and lights you have permission to control. Stick to everyday lighting functions. Do not bypass access controls, try destructive commands, reset devices or change pairing or ownership.

Say what you observed on a real bulb, what you tested in a simulation and what you inferred from the documentation. Cite your sources and explain any limits on what you could verify.

If you propose a command, tell us which models support it, what it should do and what happens if it fails. Include a small test that others can repeat with fictional values.

## Submitting a pull request

Keep each pull request focused on one change. Explain what users will notice, how you tested it and what you couldn’t verify.

For Android builds, follow the [build guide](docs/BUILDING_ANDROID.md). If you change how the cloud client or bridge works, update the [API guide](docs/API_AND_ARCHITECTURE.md).

Submit only material you have the right to share. Credit outside work, preserve required copyright and license notices, and update the [third-party notices](android/app/src/main/assets/THIRD_PARTY_NOTICES.txt) when you add a dependency or reuse code.
