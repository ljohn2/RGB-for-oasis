# API and architecture guide

This document covers the Oasis ESP RainMaker cloud endpoints, authentication lifecycle, state synchronization, warmth `Automations` schema and the local Python bridge HTTP API.

These are unofficial interfaces. Read the [interoperability notice](../NOTICE.md) and [privacy notes](../README.md#disclaimer-liability-and-privacy) before using them. Use fictional values in examples and never post raw device responses or authorization headers.

## Cloud API overview

Oasis Ambient lights connect to an AWS API Gateway ESP RainMaker deployment:

- API base: `https://0sb7eb48mj.execute-api.us-east-1.amazonaws.com/dev/v1`
- Cognito OAuth domain (PKCE login): `https://applogin.heyoasis.com`

### Authentication (`POST /v1/login2`)

Direct email and password sign-in:
```json
{
  "user_name": "user@example.com",
  "password": "********"
}
```
Returns `accesstoken`, `idtoken` and `refreshtoken`.

Refreshing an expired password session:
```json
{
  "user_name": "user@example.com",
  "refreshtoken": "<refresh_token>"
}
```

Android sends the access token in the `Authorization` header for device requests. Password sessions refresh through `/v1/login2`, while Google and Apple OAuth sessions refresh through Cognito `/oauth2/token`. The app refreshes tokens older than 50 minutes and retries once after a `401` or `403` response.

Android encrypts session tokens with AES-GCM using a key held by Android Keystore and migrates older plaintext tokens on read. If it cannot protect or read a saved session, it asks you to sign in again. Saved colors are stored separately.

Concurrent requests share a token refresh. Signing out or signing in starts a new session, so a request from a previous session cannot retry with credentials from the new one. If the refresh endpoint rejects the session (`invalid_grant` or HTTP 401/403) or a retry returns HTTP 401, the app returns to sign-in.

The Python CLI and bridge read and update a shared local token file. Depending on the sign-in flow and API response, the Python tools can use an access or ID token for device requests. Password sessions use the refresh flow above, and OAuth sessions use the Oasis Cognito token endpoint. The web app sends commands to the local bridge, which makes the cloud requests.

## Reading and writing bulb state

### Read all nodes

```http
GET /v1/user/nodes?node_details=true
Authorization: <access_token>
```

Typical round-trip time is 200 to 270 ms. Each node in `node_details` includes:

- `id` / `node_id`: unique RainMaker node identifier
- `status.connectivity.connected`: online status
- `config.devices[]`: device parameter schema (resolved dynamically for `Power`, `Brightness` and `CCT`)
- `params.Light`: live state, `Automations` and `Automations Paused`
- `params.Schedule.Schedules`: on-device RainMaker schedules (used for RGB color schedules)

### Write parameters (single or batch)

```http
PUT /v1/user/nodes/params
Authorization: <access_token>
Content-Type: application/json

[
  {
    "node_id": "<node_id>",
    "payload": {
      "Light": {
        "Power": true,
        "Brightness": 80,
        "CCT": 2800
      }
    }
  }
]
```

Multiple bulbs can be updated in a single HTTP request by passing one object per `node_id` in the array. Typical acknowledgement time is about 180 ms.

### Write timing and failures

Android sends one batch at a time across the app, widget and schedule editor. The Python bridge and CLI share a separate file lock in the local session directory. Each can send the next ready command as soon as the previous request finishes. Individual computers, phones and schedules already running on a bulb cannot coordinate through these local queues.

The Android and web controls merge unsent adjustments for each light. Off discards earlier slider input. Switching between warmth and RGB keeps the latest mode and any pending brightness. Scripts send commands one at a time.

When RainMaker returns per-node results, only accepted lights get the new state. A failed or missing node in an identified batch counts as unconfirmed. A generic HTTP success provides no proof that the bulb changed. The clients never automatically replay a timed-out write. A 401 or 403 can trigger one token refresh and a second attempt.

### Optimistic UI reconciliation

ESP RainMaker acknowledges `PUT /user/nodes/params` quickly (around 180 ms), while the updated device shadow often takes 15 to 20 seconds to echo back on `GET /user/nodes?node_details=true`.

The Android app refreshes on return to the foreground and every ten seconds while visible. It pauses polling in the background. If an automatic request fails quickly with a connection or server error, the app retries once three seconds after the first attempt began.

To keep sliders and toggles from snapping back to stale values during polling:

- Both `OasisViewModel` (Android) and `OasisBridge` (`oasisd.py`) keep a per-bulb optimistic cache with a 35-second TTL.
- Pending changes clear when the cloud reports the expected values or after 35 seconds. Android clears the RGB adjustment on acknowledgment and tracks any remaining power change separately.
- The cloud may omit the active RGB value. Android and the bridge each remember the last acknowledged color and level until they see a conflicting brightness, temperature or power state. A change from another controller that leaves all three values unchanged can go undetected.
- Brightness and warmth slider changes are debounced before the app sends them. Hue and saturation changes stay in the picker until you tap **Apply**.

## Warmth schedules (`Light.Automations`)

Oasis's warmth scheduling runs on the bulbs through `Light.Automations` and `Light.Automations Paused`:

```json
{
  "Light": {
    "Automations Paused": false,
    "Automations": [
      {
        "id": "uuid-string",
        "enabled": true,
        "startTime": { "type": "fixed", "minutes": 1140 },
        "daysOfWeek": 127,
        "brightness": 70,
        "temperature": 2400,
        "fadeDuration": 300
      },
      {
        "id": "uuid-string-2",
        "enabled": true,
        "startTime": { "type": "sunset", "offset": -15 },
        "daysOfWeek": 127,
        "brightness": 50,
        "temperature": 2000,
        "fadeDuration": 900
      }
    ]
  }
}
```

| Field | Values |
|---|---|
| `startTime.type` | `"fixed"` (`minutes`: `0..1439`), `"sunrise"` (`offset`: `-120..120`) or `"sunset"` (`offset`: `-120..120`) |
| `daysOfWeek` | 7-bit mask, Sunday = bit 0 (`1`) .. Saturday = bit 6 (`64`), `127` = every day |
| `brightness` | `0` = turn off, `1..100` = target percentage |
| `temperature` | `1000..4000` (Kelvin) |
| `fadeDuration` | Transition duration in seconds (`0` = instant) |

## Local bridge HTTP API (`oasisd.py`)

When running `python oasisd.py` (default `http://127.0.0.1:8765`), these endpoints are available alongside the PWA:

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Serves the installable PWA (`web/index.html`) |
| `GET` | `/api/health` | Health check (`{"ok": true}`) |
| `GET` | `/api/lights` | Current state snapshot (optimistic values, presets, swatches and RTT) |
| `POST` | `/api/refresh` | Forces an immediate cloud poll and returns the updated snapshot |
| `POST` | `/api/batch/set` | Accepts a `changes` object keyed by light ID, with one set of adjustments per target |
| `POST` | `/api/all/set` | Updates all discovered lights |
| `POST` | `/api/light/<id_or_index_or_name>/set` | Updates a single light |

### Local sign-in

The browser uses JSON POST requests under `/api/auth/` for status, password login, starting or cancelling OAuth, callback exchange, Windows integration and sign-out. These routes require a loopback listener and peer, a matching local Host and Origin, and a custom browser header. Forwarding and Tailscale headers are rejected. The Windows handoff uses a per-launch nonce instead of a browser Origin. Proxies must block these routes, especially if they rewrite headers.

The bridge holds one pending verifier in memory for up to ten minutes. It checks the redirect and state before consuming a valid callback. The CLI keeps the verifier in memory for `signin`. Only `auth-url` saves it to disk for `exchange`. Both share the same local session file. The optional Windows handler records the local destination, nonce and expiry under the current user's Afterglow registry key for the pending state. Windows passes the return URL as a process argument, which can be visible to local process monitoring tools. Use manual return if you prefer.

These restrictions apply to sign-in. Keep the lighting API private.

### Example request bodies for `/set`

```json
{ "power": true, "brightness": 75, "kelvin": 2400 }
```
```json
{ "power": true, "brightness": 85, "color": "#8b5cf6" }
```
```json
{ "power": false }
```
