# RGB color control and on-device schedules

> [!WARNING]
> Driving Oasis Ambient bulbs with direct 5-channel `Light Set` PWM commands is an unofficial, unsupported control path. Use it at your own risk. The author is not responsible for hardware damage, malfunction or voided warranties.

Oasis Ambient bulbs tested with Afterglow use an ESP32-C6 microcontroller and an SM5235E 5-channel LED driver (`red`, `green`, `blue`, `cold`, `warm`). Standard white control exposes `Power`, `Brightness` and `CCT` (1000 K to 4000 K), while the firmware also accepts direct 5-channel PWM commands through the `Light Set` parameter.

## Direct 5-channel `Light Set` payload

To set a bulb to an RGB color, send a `PUT /v1/user/nodes/params` request with `Light Set` under the bulb's `Light` object:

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

### Firmware quirks

- Omit `Light Mode: 1` when sending `Light Set`. Sending `Light Set` directly activates the 5 PWM channels, while including `Light Mode` can override or reset the color state.
- Include `"Power": true` when waking a bulb from off so the output turns on cleanly in the same request.
- To return to white/CCT mode, send a normal `CCT` payload (such as `{"Power": true, "CCT": 2800}`) and clear client-side RGB tracking.
- Cloud polling (`GET /v1/user/nodes?node_details=true`) does not echo arbitrary `Light Set` RGB values back as a separate hex parameter. Both the Android app (`OasisViewModel.activeColors`) and the local bridge (`OasisBridge._color_state`) track active RGB colors per bulb and apply brightness changes through `Light Set` while a bulb is in color mode.

## SM5235E color calibration

Sending raw sRGB bytes (`0..255` divided by `255.0`) straight to the SM5235E driver causes two issues. Mixed colors wash out (orange looks pale yellow, purple looks white-pink, cyan looks faded) because human vision is non-linear while PWM duty cycles are linear. Green and blue LEDs also overpower red because their emitters have higher luminous efficacy.

Both [`OasisConstants.rgbToPwm`](../android/app/src/main/java/com/local/oasislights/data/OasisModels.kt) and [`_rgb_to_pwm`](../oasisd.py) apply the same calibration before rounding each channel to 4 decimal places:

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
| `RGB_GAMMA` | `2.2` | sRGB to linear conversion for accurate mixed hues |
| Brightness exponent | `1.6` | Smoother dimming curve with a `0.02` low-end floor |
| `GAIN_R` | `1.00` | Reference red channel gain |
| `GAIN_G` | `0.72` | Attenuates over-bright green emitter |
| `GAIN_B` | `0.85` | Attenuates over-bright blue emitter |

## On-device RGB schedules (`Schedule.Schedules`)

Oasis's `Light.Automations` schema only accepts `brightness` and `temperature` (Kelvin) and cannot trigger RGB colors. The firmware also runs ESP RainMaker's `esp.service.schedule` service (`Schedule.Schedules`), which runs arbitrary parameter actions on the ESP32-C6 bulb without a phone or bridge online.

Each bulb supports up to 10 schedules with `operation` values `"add"`, `"edit"`, `"enable"`, `"disable"` and `"remove"`.

### Wire payload (`add` / `edit`)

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

### Day-of-week bitmask conversion

Oasis warmth `Automations` and RainMaker `Schedule.Schedules` use different bit orders for days of the week:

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

The Android app converts masks with `OasisConstants.sunMaskToRmDays` and `OasisConstants.rmDaysToSunMask`. It stores the hex color and brightness percentage in the schedule `name` (for example, `Color #2563EB · 80%`) so the uncalibrated picker color reloads accurately.
