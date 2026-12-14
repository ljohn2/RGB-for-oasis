# RGB Color Control & On-Device RGB Schedules

> [!WARNING]
> Driving Oasis Ambient bulbs via direct 5-channel `Light Set` PWM commands is an **unofficial, manufacturer-unsupported control path**. Use at your own risk — the author is not responsible for any hardware damage, malfunction, or voided warranty that may occur.

Oasis lights (tested on Oasis Ambient hardware) contain an **ESP32-C6** microcontroller paired with an **SM5235E 5-channel LED driver** (`red`, `green`, `blue`, `cold`, `warm`). Even though standard CCT white control exposes `Power`, `Brightness`, and `CCT` (`1000K–4000K`), the firmware also accepts direct 5-channel PWM commands via the `Light Set` parameter.

---

## 1. Direct 5-Channel `Light Set` Payload

To drive an Oasis light in full RGB color mode, send a `PUT /v1/user/nodes/params` request with `Light Set` under the bulb's `Light` device object:

```json
[
  {
    "node_id": "<node_id>",
    "payload": {
      "Light": {
        "Power": true,
        "Light Set": {
          "red": 0.6542,
          "green": 0.0891,
          "blue": 0.0156,
          "cold": 0.0,
          "warm": 0.0
        }
      }
    }
  }
]
```

### Important Firmware Behavior
- **Do NOT send `Light Mode: 1` together with `Light Set`.** Sending `Light Set` directly activates the 5 PWM channels; including `Light Mode` can override or reset the color state.
- **Include `"Power": true` when waking from Off.** If the bulb is currently off, include `Power: true` in the same payload so the output turns on cleanly.
- **Returning to White / CCT mode:** Simply send a standard `CCT` payload (e.g., `{"Power": true, "CCT": 2800}`) and clear client-side RGB tracking.
- **State echo quirk:** Cloud polling (`GET /v1/user/nodes?node_details=true`) does not continuously mirror arbitrary `Light Set` RGB hex values back as a separate hex parameter, so both the Android app (`OasisViewModel.activeColors`) and the local bridge (`OasisBridge._color_state`) track active RGB colors per bulb and apply brightness changes through `Light Set` while a bulb is in color mode.

---

## 2. SM5235E Perceptual Color Calibration

Driving the SM5235E LED channels with raw sRGB bytes (`0..255` divided by `255.0`) produces two visual artifacts:
1. **Washed-out mixed hues** (orange looks pale yellow, purple looks white-pink, cyan looks washed out) because human vision responds non-linearly while PWM duty cycles are linear.
2. **Green/blue channel dominance** because the green and blue LED dies have higher luminous efficacy than the red channel.

Both [`OasisConstants.rgbToPwm`](../android/app/src/main/java/com/local/oasislights/data/OasisModels.kt) and [`_rgb_to_pwm`](../oasisd.py) apply the exact same calibration pipeline:

```text
scale     = clamp((brightness_pct / 100.0) ^ 1.6, 0.02, 1.0)

red_pwm   = clamp((R / 255.0) ^ 2.2 * 1.00 * scale, 0.0, 1.0)
green_pwm = clamp((G / 255.0) ^ 2.2 * 0.72 * scale, 0.0, 1.0)
blue_pwm  = clamp((B / 255.0) ^ 2.2 * 0.85 * scale, 0.0, 1.0)
cold_pwm  = 0.0
warm_pwm  = 0.0
```

| Constant | Value | Purpose |
|---|---|---|
| `RGB_GAMMA` | `2.2` | sRGB → linear light conversion for accurate mixed hues |
| Brightness exponent | `1.6` | Perceptually uniform dimming curve with a `0.02` low-end floor |
| `GAIN_R` | `1.00` | Reference red channel gain |
| `GAIN_G` | `0.72` | Attenuates over-bright green emitter |
| `GAIN_B` | `0.85` | Attenuates over-bright blue emitter |

Each PWM value is rounded to 4 decimal places before serialization.

---

## 3. On-Device RGB Color Schedules (`Schedule.Schedules`)

Oasis's native `Light.Automations` schema only accepts `brightness` and `temperature` (Kelvin) — it cannot trigger RGB colors. However, the firmware also runs ESP RainMaker's standard **`esp.service.schedule`** service (`Schedule.Schedules`), which executes arbitrary parameter actions directly on the ESP32-C6 bulb with no phone or bridge online.

### Capacity & Operations
- **Max schedules per bulb:** 10
- **Supported `operation` values:** `"add"`, `"edit"`, `"enable"`, `"disable"`, `"remove"`

### Wire Payload (`add` / `edit`)
```json
[
  {
    "node_id": "<node_id>",
    "payload": {
      "Schedule": {
        "Schedules": [
          {
            "id": "c1a2b3c",
            "name": "Color #2563EB · 80%",
            "operation": "add",
            "enabled": true,
            "triggers": [
              { "m": 1200, "d": 127 }
            ],
            "action": {
              "Light": {
                "Power": true,
                "Light Set": {
                  "red": 0.0112,
                  "green": 0.0725,
                  "blue": 0.4919,
                  "cold": 0.0,
                  "warm": 0.0
                }
              }
            }
          }
        ]
      }
    }
  }
]
```

### Day-of-Week Bitmask Conversion
Note that Oasis Warmth `Automations` and RainMaker `Schedule.Schedules` use **different bit orders** for days of the week:

| Bit | Oasis `Automations` (`daysOfWeek`) | RainMaker `Schedule` (`triggers[].d`) |
|---|---|---|
| Bit 0 (`1`) | Sunday | Monday |
| Bit 1 (`2`) | Monday | Tuesday |
| Bit 2 (`4`) | Tuesday | Wednesday |
| Bit 3 (`8`) | Wednesday | Thursday |
| Bit 4 (`16`) | Thursday | Friday |
| Bit 5 (`32`) | Friday | Saturday |
| Bit 6 (`64`) | Saturday | Sunday |
| `127` | Every day | Every day |

For RGB schedules, [RainMaker](https://docs.rainmaker.espressif.com/docs/product_overview/features/scheduling/) uses `d = 0` for a one-time event and `d = 127` for daily repeats. The Android editor offers **Run once** for RGB schedules only.

The Android app converts the masks with `OasisConstants.sunMaskToRmDays` and `OasisConstants.rmDaysToSunMask`. It encodes the human-readable hex color and brightness percentage in the schedule `name` (e.g., `Color #2563EB · 80%`) so the exact uncalibrated picker color round-trips cleanly on reload.
