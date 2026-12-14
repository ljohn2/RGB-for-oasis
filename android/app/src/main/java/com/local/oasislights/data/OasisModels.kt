package com.local.oasislights.data

import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

data class AutomationStartTime(
    val type: String, // "fixed", "sunrise", "sunset"
    val minutes: Int = 540, // for "fixed" (0..1439)
    val offset: Int = 0, // for "sunrise" / "sunset" (-120..120)
)

data class OasisAutomation(
    val id: String,
    val enabled: Boolean,
    val startTime: AutomationStartTime,
    val daysOfWeek: Int, // 7-bit mask: bit 0 = Sun .. bit 6 = Sat
    val brightness: Int, // 0 = turn off, 1..100
    val temperature: Int, // 1000..4000 K
    val fadeDuration: Int, // seconds
)

data class OasisColorSchedule(
    val id: String,
    val enabled: Boolean,
    val minutes: Int, // 0..1439 local time
    val daysOfWeek: Int, // UI bitmask: bit 0 = Sun .. bit 6 = Sat (converted to RainMaker Mon=bit0 on wire)
    val colorRgb: Int, // 0xRRGGBB
    val brightness: Int, // 1..100
)

data class OasisLight(
    val id: String,
    val device: String,
    val name: String,
    val serial: String,
    val fwVersion: String,
    val online: Boolean,
    val power: Boolean,
    val brightness: Int,
    val kelvin: Int,
    val colorRgb: Int? = null, // 0xRRGGBB when in RGB mode, null when in white mode
    val syncing: Boolean = false,
    val automations: List<OasisAutomation> = emptyList(),
    val automationsPaused: Boolean = false,
    val colorSchedules: List<OasisColorSchedule> = emptyList(),
    val keyPower: String = "Power",
    val keyBrightness: String = "Brightness",
    val keyCct: String = "CCT",
)

data class WhitePreset(val name: String, val kelvin: Int)

data class ColorSwatch(val name: String, val rgb: Int)

object OasisConstants {
    const val API_BASE = "https://0sb7eb48mj.execute-api.us-east-1.amazonaws.com/dev/v1"
    const val MIN_KELVIN = 1000
    const val MAX_KELVIN = 4000
    const val OPTIMISTIC_TTL_MS = 35_000L

    // Calibrated for SM5235E 5-channel linear PWM driver
    private const val RGB_GAMMA = 2.2
    private const val GAIN_R = 1.0
    private const val GAIN_G = 0.72
    private const val GAIN_B = 0.85

    val WHITE_PRESETS = listOf(
        WhitePreset("Bright", 4000),
        WhitePreset("Neutral", 3600),
        WhitePreset("Soft", 3200),
        WhitePreset("Glow", 2800),
        WhitePreset("Amber", 2400),
        WhitePreset("Candle", 2000),
        WhitePreset("Dusk", 1500),
        WhitePreset("Maui", 1100),
        WhitePreset("Red", 1000),
    )

    val COLOR_SWATCHES = listOf(
        ColorSwatch("Crimson", 0xFF1E1E),
        ColorSwatch("Sunset", 0xFF6B2B),
        ColorSwatch("Gold", 0xFFBF00),
        ColorSwatch("Emerald", 0x10B981),
        ColorSwatch("Cyan", 0x06B6D4),
        ColorSwatch("Ocean", 0x2563EB),
        ColorSwatch("Violet", 0x8B5CF6),
        ColorSwatch("Magenta", 0xEC4899),
    )

    fun rgbToPwm(rgb: Int, brightnessPct: Int): Triple<Double, Double, Double> {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val scale = (brightnessPct.coerceIn(1, 100) / 100.0).pow(1.6).coerceIn(0.02, 1.0)
        fun ch(v: Int, gain: Double): Double {
            val lin = (v.coerceIn(0, 255) / 255.0).pow(RGB_GAMMA)
            return ((lin * gain * scale).coerceAtMost(1.0) * 10000.0).roundToInt() / 10000.0
        }
        return Triple(ch(r, GAIN_R), ch(g, GAIN_G), ch(b, GAIN_B))
    }

    fun formatHex(rgb: Int): String = String.format(Locale.US, "#%06X", rgb and 0xFFFFFF)

    // RainMaker: bit 0=Mon..bit 5=Sat, bit 6=Sun -> UI: bit 0=Sun, bit 1=Mon..bit 6=Sat.
    // Preserves 0 (one-shot schedule) instead of coercing to daily (127).
    fun rmDaysToSunMask(rmMask: Int): Int {
        if (rmMask == 0) return 0
        if (rmMask == 127) return 127
        var sun = 0
        if ((rmMask and (1 shl 6)) != 0) sun = sun or 1
        for (i in 0..5) {
            if ((rmMask and (1 shl i)) != 0) sun = sun or (1 shl (i + 1))
        }
        return sun
    }

    // UI: bit 0=Sun, bit 1=Mon..bit 6=Sat -> RainMaker: bit 0=Mon..bit 5=Sat, bit 6=Sun.
    fun sunMaskToRmDays(sunMask: Int): Int {
        if (sunMask == 0) return 0
        if (sunMask == 127) return 127
        var rm = 0
        if ((sunMask and 1) != 0) rm = rm or (1 shl 6)
        for (i in 1..6) {
            if ((sunMask and (1 shl i)) != 0) rm = rm or (1 shl (i - 1))
        }
        return rm
    }
}

// Light Set has no reliable RGB echo. Retain the local level only while the
// cloud still reports the same white-light settings as at acknowledgement.
internal data class RgbReading(val rgb: Int, val level: Int, val cloudLevel: Int, val cloudKelvin: Int) {
    fun matches(light: OasisLight, awaitingPower: Boolean): Boolean =
        (light.power || awaitingPower) && light.kelvin == cloudKelvin &&
            (light.brightness == cloudLevel || light.brightness == level)
}

internal fun occursOnOffset(days: Int, minutes: Int, nowMinutes: Int, today: Int, offset: Int): Boolean {
    if (days == 0) return offset == (if (minutes > nowMinutes) 0 else 1)
    val bit = 1 shl ((today + offset) % 7)
    return days and bit != 0 && (offset > 0 || minutes > nowMinutes)
}
