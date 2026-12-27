package com.local.oasislights.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalTime
import java.time.format.DateTimeFormatter

// Shared across API instances, including the widget. Release as soon as the request finishes.
internal class CommandGate {
    private val mutex = Mutex()

    suspend fun <T> run(send: suspend () -> T): T = mutex.withLock { send() }
}

internal data class Adjustment(
    val power: Boolean = true,
    val brightness: Int? = null,
    val kelvin: Int? = null,
    val rgb: Int? = null,
) {
    fun followedBy(next: Adjustment): Adjustment {
        if (!next.power || !power) return next
        return next.copy(
            brightness = next.brightness ?: brightness,
            kelvin = if (next.rgb != null) null else next.kelvin ?: kelvin,
            rgb = if (next.kelvin != null) null else next.rgb ?: rgb,
        )
    }
}

internal fun rgbChannels(rgb: Int, level: Int): JSONObject {
    val (red, green, blue) = OasisConstants.rgbToPwm(rgb, level)
    return JSONObject().put("red", red).put("green", green).put("blue", blue)
        .put("cold", 0.0).put("warm", 0.0)
}

internal fun Adjustment.resolve(active: RgbReading?, level: Int): Adjustment {
    if (!power) return Adjustment(power = false)
    val color = rgb ?: active?.rgb?.takeIf { brightness != null && kelvin == null } ?: return this
    return copy(rgb = color, brightness = brightness ?: active?.level ?: level, kelvin = null)
}

internal fun Adjustment.payload(light: OasisLight): JSONObject {
    val dev = JSONObject().put(light.keyPower, power)
    if (power && rgb != null) {
        dev.put("Light Set", rgbChannels(rgb, requireNotNull(brightness)))
    } else if (power) {
        if (brightness != null) dev.put(light.keyBrightness, brightness)
        if (kelvin != null) dev.put(light.keyCct, kelvin)
    }
    return JSONObject().put(light.device, dev)
}

internal class CommandFailure(val failed: Set<String>, total: Int) :
    Exception("RainMaker did not confirm ${failed.size} of $total lights")

private fun JSONObject.failed(): Boolean {
    val status = opt("status")?.toString()?.trim()?.lowercase()
    return status in setOf("fail", "failed", "failure", "error", "offline", "false", "rejected") ||
        (status?.toIntOrNull() ?: 0) >= 400 || opt("success") == false || opt("ok") == false ||
        opt("error")?.toString() !in setOf(null, "null", "", "false", "0") ||
        opt("error_code")?.toString() !in setOf(null, "null", "", "0")
}

internal fun unconfirmed(raw: String, ids: Set<String>): Set<String> {
    if (raw.isBlank()) return emptySet()
    val root = JSONTokener(raw).nextValue()
    val rows = when (root) {
        is JSONArray -> root
        is JSONObject -> listOf("results", "responses", "nodes", "data")
            .firstNotNullOfOrNull { root.optJSONArray(it) } ?: JSONArray().put(root)
        else -> return ids
    }
    val seen = mutableSetOf<String>()
    val failed = mutableSetOf<String>()
    var nodeResults = false
    for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: continue
        val id = row.optString("node_id", row.optString("id", ""))
        if (row.has("node_id")) nodeResults = true
        if (id in ids) {
            seen.add(id)
            if (row.failed()) failed.add(id)
        } else if (row.failed() && id.isEmpty()) return ids
    }
    if (nodeResults || seen.isNotEmpty()) return failed + (ids - seen)
    return if (root is JSONObject && root.failed()) ids else emptySet()
}

internal fun commandType(payload: JSONObject): String {
    val device = payload.keys().asSequence().firstOrNull() ?: return "Other"
    val keys = payload.optJSONObject(device)?.keys()?.asSequence()?.map { it.lowercase() }?.toSet().orEmpty()
    return when {
        device == "Schedule" || keys.any { it.startsWith("automations") } -> "Schedule"
        "light set" in keys -> "RGB"
        keys.any { it in setOf("cct", "temperature", "color_temp") } -> "White"
        "brightness" in keys -> "Brightness"
        else -> "Power"
    }
}

// Only aggregate results, never payloads, exception messages, lamp names or IDs.
internal object CommandHistory {
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val rows = ArrayDeque<String>()
    private var lastStatus: String? = null

    private fun add(message: String) {
        if (rows.size == 40) rows.removeFirst()
        rows.addLast("${LocalTime.now().format(clock)}  $message")
    }

    @Synchronized fun connectivity(online: Int? = null, total: Int = 0) {
        val status = if (online == null) "Poll failed" else "$online/$total online"
        if (status != lastStatus) add(status)
        lastStatus = status
    }

    @Synchronized fun record(entries: List<Pair<String, JSONObject>>, ms: Long, failed: Int?) {
        val kind = entries.map { commandType(it.second) }.distinct().singleOrNull() ?: "Mixed"
        val result = when (failed) {
            null -> "request failed"
            0 -> "cloud accepted"
            else -> "$failed unconfirmed"
        }
        add("$kind ×${entries.size} · $result · $ms ms")
    }

    @Synchronized fun snapshot() = rows.reversed().joinToString("\n")

    @Synchronized fun clear() {
        rows.clear()
        lastStatus = null
    }
}
