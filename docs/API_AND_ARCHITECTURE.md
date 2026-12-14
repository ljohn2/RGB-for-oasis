# API & Architecture Guide

This document covers the Oasis ESP RainMaker cloud endpoints, authentication lifecycle, state synchronization strategy, Warmth `Automations` schema, and the local Python bridge HTTP API.

These are unofficial interfaces. Read the [interoperability notice](../NOTICE.md) and [privacy notes](../README.md#disclaimer-liability-and-privacy) before using them. Use fictional values in examples and never post raw device responses or authorization headers.

---

## 1. Cloud API Overview

Oasis Ambient lights connect to an AWS API Gateway–hosted **ESP RainMaker** deployment:

- **API Base:** `https://0sb7eb48mj.execute-api.us-east-1.amazonaws.com/dev/v1`
- **Cognito OAuth Domain (optional PKCE login):** `https://applogin.heyoasis.com`

### Authentication (`POST /v1/login2`)
Direct email + password sign-in:
```json
POST /v1/login2
{
  "user_name": "user@example.com",
  "password": "********"
}
```
Returns `accesstoken`, `idtoken`, and `refreshtoken`.

Refreshing an expired token:
```json
POST /v1/login2
{
  "user_name": "user@example.com",
  "refreshtoken": "<refresh_token>"
}
```
Android sends the access token in the `Authorization` header for device requests. It sends the username and refresh token to the sign-in endpoint to renew the session. It refreshes tokens older than 50 minutes and retries once after a `401` or `403` response.

Starting with v1.2.1, Android encrypts session tokens with AES-GCM using a key held by Android Keystore. The app migrates older plaintext tokens when it reads them. If it cannot protect or read a saved session, it asks you to sign in again. Saved colors are stored separately.

Concurrent requests share a token refresh. Signing out or signing in starts a new session, so a request from a previous session cannot retry with credentials from the new one. If the refresh endpoint rejects the session or a retry returns HTTP 401, the app returns to sign-in.

The Python CLI and bridge read and update a shared local token file. Depending on the sign-in flow and the API response, the Python tools can use an access or ID token for device requests. Password sessions use the refresh flow above. OAuth sessions use the Oasis Cognito token endpoint. The web app sends commands to the local bridge, which makes the cloud requests.

---

## 2. Reading & Writing Bulb State

### Read All Nodes
```http
GET /v1/user/nodes?node_details=true
Authorization: <access_token>
```
Typical round-trip time is ~200–270 ms. Each node in `node_details` includes:
- `id` / `node_id` — Unique RainMaker node identifier
- `status.connectivity.connected` — Online status
- `config.devices[]` — Device parameter schema (dynamically resolved for `Power`, `Brightness`, `CCT`)
- `params.Light` — Live state, `Automations`, and `Automations Paused`
- `params.Schedule.Schedules` — On-device RainMaker schedules (used for RGB Color Schedules)

### Write Parameters (Single or Batch)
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
Multiple bulbs can be updated atomically in a single HTTP request by passing one object per `node_id` in the array. Typical acknowledgement time is ~180 ms.

### Optimistic UI Reconciliation
ESP RainMaker acknowledges `PUT /user/nodes/params` quickly (~180 ms), but the updated device shadow often takes **~15–20 seconds** to echo back on `GET /user/nodes?node_details=true`.

The Android app refreshes on return to the foreground and every ten seconds while visible. It pauses polling in the background. If an automatic request fails quickly with a connection or server error, the app retries once three seconds after the first attempt began.

To prevent sliders and toggles from snapping back to stale values during polling:

- Both `OasisViewModel` (Android) and `OasisBridge` (`oasisd.py`) maintain a per-bulb optimistic cache with a **35-second TTL**.
- Pending changes clear when the cloud reports the expected values or after 35 seconds. Android clears the RGB adjustment on acknowledgment and tracks any remaining power change separately.
- The cloud may omit the active RGB value. Android remembers the last acknowledged color and level until it sees a conflicting brightness, temperature or power state. A change from another controller that leaves all three values unchanged can go undetected.
- Brightness and warmth slider changes are debounced before the app sends them. Hue and saturation changes stay in the picker until you tap **Apply**.

---

## 3. Warmth Schedules (`Light.Automations`)

Oasis's native warmth scheduling runs directly on the bulbs via `Light.Automations` and `Light.Automations Paused`:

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
| `startTime.type` | `"fixed"` (`minutes`: `0..1439`), `"sunrise"` (`offset`: `-120..120`), or `"sunset"` (`offset`: `-120..120`) |
| `daysOfWeek` | 7-bit mask, Sunday = bit 0 (`1`) .. Saturday = bit 6 (`64`), `127` = Every day |
| `brightness` | `0` = Turn Off, `1..100` = target percentage |
| `temperature` | `1000..4000` (Kelvin) |
| `fadeDuration` | Transition duration in seconds (`0` = Instant) |

---

## 4. Local Bridge HTTP API (`oasisd.py`)

When running `python oasisd.py` (default `http://127.0.0.1:8765`), the following endpoints are available alongside the PWA:

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Serves the installable PWA (`web/index.html`) |
| `GET` | `/api/health` | Health check (`{"ok": true}`) |
| `GET` | `/api/lights` | Current state snapshot (including optimistic values, presets, swatches, and RTT) |
| `POST` | `/api/refresh` | Forces an immediate cloud poll and returns the updated snapshot |
| `POST` | `/api/all/set` | Updates all discovered lights |
| `POST` | `/api/light/<id_or_index_or_name>/set` | Updates a single light |

### Local sign-in

The browser uses JSON POST requests under `/api/auth/` for status, password login, starting or cancelling OAuth, callback exchange, Windows integration and sign-out. These routes require a loopback listener and peer, a matching local Host and Origin, and a custom browser header. Forwarding and Tailscale headers are rejected. The Windows handoff uses a per-launch nonce instead of a browser Origin. Proxies must block these routes, especially if they rewrite headers.

The bridge holds one pending verifier in memory for up to ten minutes. It checks the redirect and state before consuming a valid callback. The CLI uses its own pending file. Both share the same local session file. The optional Windows handler records the local destination, nonce and expiry under the current user's Afterglow registry key for the pending state. Windows passes the return URL as a process argument, which can be visible to local process monitoring tools. Use manual return if you prefer.

These restrictions apply to sign-in. Keep the lighting API private.

### Example Request Bodies for `/set`
```json
{ "power": true, "brightness": 75, "kelvin": 2400 }
```
```json
{ "power": true, "brightness": 85, "color": "#8b5cf6" }
```
```json
{ "power": false }
```
