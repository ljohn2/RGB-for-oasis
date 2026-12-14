package com.local.oasislights

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.local.oasislights.data.OasisApi
import com.local.oasislights.data.OasisApiException
import com.local.oasislights.data.SessionChangedException
import com.local.oasislights.data.OasisAutomation
import com.local.oasislights.data.OasisColorSchedule
import com.local.oasislights.data.OasisConstants
import com.local.oasislights.data.OasisLight
import com.local.oasislights.data.OasisOAuth
import com.local.oasislights.data.OAuthCallbackResult
import com.local.oasislights.data.TokenStore
import com.local.oasislights.widget.OasisWidgetProvider
import kotlinx.coroutines.CancellationException
import com.local.oasislights.data.RgbReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private const val CONNECTION_GRACE_MS = 3_000L

data class OasisUiState(
    val signedIn: Boolean = false,
    val restoring: Boolean = false,
    val username: String = "",
    val lights: List<OasisLight> = emptyList(),
    val automations: List<OasisAutomation> = emptyList(),
    val automationsPaused: Boolean = false,
    val colorSchedules: List<OasisColorSchedule> = emptyList(),
    val savedColors: List<Int> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val connectionWarning: String? = null,
    val lastAckMs: Long? = null,
    val lastPollMs: Long? = null,
)

private data class OptimisticEntry(
    val power: Boolean? = null,
    val brightness: Int? = null,
    val kelvin: Int? = null,
    val colorRgb: Int? = null,
    val clearColor: Boolean = false,
    val expiresAtMs: Long,
)

class OasisViewModel(app: Application) : AndroidViewModel(app) {
    private val store = TokenStore(app)
    private val api = OasisApi(store)

    private val _state = MutableStateFlow(OasisUiState(restoring = true))
    val state: StateFlow<OasisUiState> = _state.asStateFlow()

    private var rawLights: List<OasisLight> = emptyList()
    private val pending = mutableMapOf<String, OptimisticEntry>()
    private val activeColors = mutableMapOf<String, RgbReading>()
    private var pendingAutomations: List<OasisAutomation>? = null
    private var pendingAutomationsUntilMs: Long = 0L
    private var pendingPaused: Boolean? = null
    private var pendingPausedUntilMs: Long = 0L
    private var pendingColorSchedules: List<OasisColorSchedule>? = null
    private var pendingColorSchedulesUntilMs: Long = 0L
    private val debounceJobs = mutableMapOf<String, Job>()
    private var screenStarted = false
    private var authInProgress = false
    private var pollJob: Job? = null
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            val colors = store.loadSavedColors()
            val saved = try {
                withContext(Dispatchers.IO) { store.load() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!authInProgress && _state.value.restoring) {
                    _state.value = OasisUiState(savedColors = colors, error = "Please sign in again to restore your session.")
                }
                return@launch
            }
            if (authInProgress || !_state.value.restoring) {
                _state.update { it.copy(savedColors = colors) }
                return@launch
            }
            _state.value = OasisUiState(
                signedIn = saved != null, username = saved?.username.orEmpty(),
                savedColors = colors, loading = saved != null,
            )
            if (screenStarted && saved != null) startPolling()
        }
    }

    fun saveCustomColor(rgb: Int) {
        val clean = rgb and 0xFFFFFF
        val next = listOf(clean) + _state.value.savedColors.filterNot { it == clean }
        store.saveSavedColors(next)
        _state.update { it.copy(savedColors = next) }
    }

    fun removeCustomColor(rgb: Int): Int? {
        val clean = rgb and 0xFFFFFF
        val current = _state.value.savedColors
        val index = current.indexOf(clean)
        if (index < 0) return null
        val next = current.filterNot { it == clean }
        store.saveSavedColors(next)
        _state.update { it.copy(savedColors = next) }
        return index
    }

    fun restoreCustomColor(rgb: Int, index: Int) {
        val clean = rgb and 0xFFFFFF
        val current = _state.value.savedColors
        if (clean in current) return
        val next = current.toMutableList().apply {
            add(index.coerceIn(0, size), clean)
        }
        store.saveSavedColors(next)
        _state.update { it.copy(savedColors = next) }
    }

    fun login(email: String, password: String) {
        viewModelScope.launch {
            authInProgress = true
            _state.update { it.copy(loading = true, restoring = false, error = null) }
            try {
                val tokens = api.login(email, password)
                authInProgress = false
                _state.update { it.copy(signedIn = true, restoring = false, username = tokens.username, loading = true) }
                OasisWidgetProvider.updateAll(getApplication(), "Ready")
                if (screenStarted) startPolling()
            } catch (e: CancellationException) {
                authInProgress = false
                throw e
            } catch (e: Exception) {
                authInProgress = false
                _state.update { it.copy(loading = false, restoring = false, error = e.message ?: "Sign-in failed") }
            }
        }
    }

    fun startOAuth(identityProvider: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(error = null) }
            try {
                val pkce = OasisOAuth.generatePkce()
                withContext(Dispatchers.IO) { store.savePendingPkce(pkce) }
                val url = OasisOAuth.buildAuthorizeUrl(
                    state = pkce.state,
                    codeChallenge = OasisOAuth.pkceChallenge(pkce.verifier),
                    identityProvider = identityProvider,
                )
                onReady(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Could not start sign-in") }
            }
        }
    }

    fun handleOAuthCallback(uriString: String) {
        viewModelScope.launch {
            val consumed = try {
                withContext(Dispatchers.IO) { store.consumeOAuthCallback(uriString) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            val (parsed, verifier) = consumed
            when (parsed) {
                is OAuthCallbackResult.Ignored -> return@launch
                is OAuthCallbackResult.Error -> {
                    _state.update { it.copy(loading = false, restoring = false, error = parsed.message) }
                }
                is OAuthCallbackResult.Code -> {
                    authInProgress = true
                    _state.update { it.copy(loading = true, restoring = false, error = null) }
                    try {
                        val tokens = api.exchangeOAuthCode(parsed.code, verifier)
                        authInProgress = false
                        _state.update { it.copy(signedIn = true, restoring = false, username = tokens.username, loading = true) }
                        OasisWidgetProvider.updateAll(getApplication(), "Ready")
                        if (screenStarted) startPolling()
                    } catch (e: CancellationException) {
                        authInProgress = false
                        throw e
                    } catch (e: Exception) {
                        authInProgress = false
                        _state.update { it.copy(loading = false, restoring = false, error = e.message ?: "Sign-in failed") }
                    }
                }
            }
        }
    }

    fun signOut() {
        pollJob?.cancel()
        refreshJob?.cancel()
        debounceJobs.values.forEach { it.cancel() }
        debounceJobs.clear()
        pendingAutomations = null
        pendingColorSchedules = null
        pendingPaused = null
        store.clear()
        rawLights = emptyList()
        pending.clear()
        activeColors.clear()
        OasisWidgetProvider.updateAll(getApplication(), "Sign in in app")
        _state.value = OasisUiState(savedColors = store.loadSavedColors())
    }

    private fun handleExpiredSession(error: Exception): Boolean {
        if (error !is OasisApiException || error.code != 401) return false
        signOut()
        _state.update { it.copy(error = "Your session expired. Please sign in again.") }
        return true
    }

    fun onScreenStarted() {
        screenStarted = true
        if (_state.value.signedIn) startPolling()
    }

    fun onScreenStopped() {
        screenStarted = false
        pollJob?.cancel()
        refreshJob?.cancel()
        _state.update {
            if (it.connectionWarning == null) it
            else it.copy(connectionWarning = null, loading = it.lights.isEmpty())
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                refreshLights(automatic = true)
                delay(10_000L)
            }
        }
    }

    fun refresh() = refreshLights(automatic = false)

    private fun Exception.isTransient() = this is IOException || (this is OasisApiException && code in 500..599)

    private suspend fun loadLights(automatic: Boolean): Pair<List<OasisLight>, Long> {
        if (!automatic) return api.getLights()
        val started = SystemClock.elapsedRealtime()
        try {
            return api.getLights()
        } catch (e: Exception) {
            val remaining = CONNECTION_GRACE_MS - (SystemClock.elapsedRealtime() - started)
            if (!e.isTransient() || remaining <= 0) throw e
            // Retry a fast connection failure once. Never add another wait after a timeout.
            delay(remaining)
            return api.getLights()
        }
    }

    private fun refreshLights(automatic: Boolean) {
        if (!_state.value.signedIn || (automatic && refreshJob?.isActive == true)) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (!automatic) {
                _state.update { it.copy(loading = true, error = null, connectionWarning = null) }
            }
            try {
                val (lights, rtt) = loadLights(automatic)
                rawLights = lights
                reconcilePending(lights)
                val now = System.currentTimeMillis()
                val cloudAutos = lights.firstOrNull { it.automations.isNotEmpty() }?.automations
                    ?: lights.firstOrNull()?.automations
                    ?: emptyList()
                val cloudPaused = lights.firstOrNull()?.automationsPaused ?: false
                val cloudColorScheds = lights.firstOrNull { it.colorSchedules.isNotEmpty() }?.colorSchedules
                    ?: lights.firstOrNull()?.colorSchedules
                    ?: emptyList()
                if (now >= pendingAutomationsUntilMs) pendingAutomations = null
                if (now >= pendingPausedUntilMs || pendingPaused == cloudPaused) pendingPaused = null
                if (now >= pendingColorSchedulesUntilMs) pendingColorSchedules = null
                _state.update {
                    it.copy(
                        lights = mergedLights(),
                        automations = pendingAutomations ?: cloudAutos,
                        automationsPaused = pendingPaused ?: cloudPaused,
                        colorSchedules = pendingColorSchedules ?: cloudColorScheds,
                        loading = false,
                        error = null,
                        connectionWarning = null,
                        lastPollMs = rtt,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SessionChangedException) {
                return@launch
            } catch (e: Exception) {
                if (!isActive) return@launch
                if (handleExpiredSession(e)) return@launch
                _state.update {
                    if (e.isTransient()) {
                        it.copy(loading = false, connectionWarning = "Can't reach Oasis. Retrying automatically.")
                    } else {
                        it.copy(loading = false, connectionWarning = null, error = e.message ?: "Failed to load lights")
                    }
                }
            }
        }
    }

    private fun reconcilePending(cloud: List<OasisLight>) {
        val now = System.currentTimeMillis()
        activeColors.keys.retainAll(cloud.map { it.id }.toSet())
        for (l in cloud) {
            val pendingPower = pending[l.id]?.let { it.power == true && now < it.expiresAtMs } == true
            activeColors[l.id]?.let { reading ->
                if (!reading.matches(l, pendingPower)) activeColors.remove(l.id)
                else if (reading.cloudLevel != l.brightness) activeColors[l.id] = reading.copy(cloudLevel = l.brightness)
            }
            val p = pending[l.id] ?: continue
            val expired = now >= p.expiresAtMs
            val matches = (p.power == null || p.power == l.power) &&
                (p.brightness == null || p.brightness == l.brightness) &&
                (p.kelvin == null || p.kelvin == l.kelvin) &&
                p.colorRgb == null
            if (expired || matches) {
                pending.remove(l.id)
            }
        }
    }

    private fun mergedLights(): List<OasisLight> {
        val now = System.currentTimeMillis()
        return rawLights.map { l ->
            val p = pending[l.id]?.takeIf { now < it.expiresAtMs }
            val color = when {
                p?.clearColor == true -> null
                p?.colorRgb != null -> p.colorRgb
                else -> activeColors[l.id]?.rgb
            }
            val effectiveBrightness = p?.brightness
                ?: if (color != null) activeColors[l.id]?.level ?: l.brightness else l.brightness
            l.copy(
                power = p?.power ?: l.power,
                brightness = effectiveBrightness,
                kelvin = p?.kelvin ?: l.kelvin,
                colorRgb = color,
                syncing = p != null,
            )
        }
    }

    private fun recordOptimistic(
        ids: List<String>,
        power: Boolean? = null,
        brightness: Int? = null,
        kelvin: Int? = null,
        colorRgb: Int? = null,
        clearColor: Boolean = false,
    ) {
        val exp = System.currentTimeMillis() + OasisConstants.OPTIMISTIC_TTL_MS
        for (id in ids) {

            val prev = pending[id]
            pending[id] = OptimisticEntry(
                power = power ?: prev?.power,
                brightness = brightness ?: prev?.brightness,
                kelvin = kelvin ?: prev?.kelvin,
                colorRgb = if (clearColor || power == false) null else (colorRgb ?: prev?.colorRgb),
                clearColor = clearColor || (prev?.clearColor == true && colorRgb == null),
                expiresAtMs = exp,
            )
        }
        _state.update { it.copy(lights = mergedLights()) }
    }

    private fun buildPayload(
        light: OasisLight,
        power: Boolean? = null,
        brightness: Int? = null,
        kelvin: Int? = null,
        colorRgb: Int? = null,
    ): JSONObject {
        val dev = JSONObject()
        val effectiveColor = colorRgb ?: if (kelvin == null && power != false) activeColors[light.id]?.rgb else null
        val isColorWrite = colorRgb != null || (effectiveColor != null && brightness != null && kelvin == null)

        if (isColorWrite && effectiveColor != null) {
            val rawPower = rawLights.firstOrNull { it.id == light.id }?.power ?: light.power
            val b = brightness ?: activeColors[light.id]?.level ?: light.brightness
            val (r, g, bl) = OasisConstants.rgbToPwm(effectiveColor, b)
            if (power == true || !rawPower) dev.put(light.keyPower, true)
            dev.put(
                "Light Set",
                JSONObject()
                    .put("red", r)
                    .put("green", g)
                    .put("blue", bl)
                    .put("cold", 0.0)
                    .put("warm", 0.0)
            )
        } else {
            if (power != null) dev.put(light.keyPower, power)
            if (brightness != null) dev.put(light.keyBrightness, brightness)
            if (kelvin != null) dev.put(light.keyCct, kelvin)
        }
        return JSONObject().put(light.device, dev)
    }

    private fun sendDebounced(key: String, delayMs: Long = 160L, targets: List<OasisLight>? = null, block: suspend () -> Unit) {
        val scope = key.substringBeforeLast(':')
        val operation = key.substringAfterLast(':')
        val changes = if (operation in listOf("power", "b", "k", "c")) {
            pending.filterKeys { id -> targets?.any { it.id == id } ?: (id == scope) }
        } else emptyMap()
        val autos = pendingAutomations
        val schedules = pendingColorSchedules
        val paused = pendingPaused
        debounceJobs[key]?.cancel()
        debounceJobs[key] = viewModelScope.launch {
            if (delayMs > 0) delay(delayMs)
            try {
                block()
                // A rejected color must never be reused by a later brightness command.
                var lightsDirty = false
                for ((id, change) in changes) {
                    if (operation == "k" || (operation == "power" && change.power == false)) {
                        activeColors.remove(id)
                        continue
                    }
                    val previous = activeColors[id]
                    val rgb = when (operation) {
                        "c" -> change.colorRgb
                        "b" -> previous?.rgb
                        else -> null
                    } ?: continue
                    val raw = rawLights.firstOrNull { it.id == id } ?: continue
                    val level = change.brightness ?: previous?.level ?: raw.brightness
                    activeColors[id] = RgbReading(rgb, level, raw.brightness, raw.kelvin)
                    if (pending[id] === change) {
                        if (raw.power) pending.remove(id)
                        else pending[id] = OptimisticEntry(power = true, expiresAtMs = change.expiresAtMs)
                        lightsDirty = true
                    }
                }
                if (lightsDirty) {
                    _state.update { it.copy(lights = mergedLights()) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SessionChangedException) {
                return@launch
            } catch (e: Exception) {
                if (!isActive || handleExpiredSession(e)) return@launch
                for ((id, change) in changes) {
                    if (pending[id] === change) pending.remove(id)
                }
                when {
                    operation == "automations" && pendingAutomations === autos -> pendingAutomations = null
                    operation == "automations_paused" && pendingPaused == paused -> pendingPaused = null
                    operation.startsWith("color_sched_") && pendingColorSchedules === schedules -> pendingColorSchedules = null
                }
                val cloud = rawLights
                _state.update {
                    it.copy(
                        lights = mergedLights(),
                        automations = pendingAutomations ?: cloud.firstOrNull { l -> l.automations.isNotEmpty() }?.automations.orEmpty(),
                        colorSchedules = pendingColorSchedules ?: cloud.firstOrNull { l -> l.colorSchedules.isNotEmpty() }?.colorSchedules.orEmpty(),
                        automationsPaused = pendingPaused ?: cloud.firstOrNull()?.automationsPaused ?: false,
                        error = e.message ?: "Command failed",
                    )
                }
            }
        }
    }

    fun setLightPower(light: OasisLight, on: Boolean) {
        recordOptimistic(listOf(light.id), power = on, clearColor = !on)
        sendDebounced("${light.id}:power", 0L) {
            val ack = api.putParams(listOf(light.id to buildPayload(light, power = on)))
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun setLightBrightness(light: OasisLight, pct: Int) {
        val b = pct.coerceIn(1, 100)
        recordOptimistic(listOf(light.id), power = true, brightness = b)
        sendDebounced("${light.id}:b") {
            val ack = api.putParams(listOf(light.id to buildPayload(light, power = true, brightness = b)))
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun setLightKelvin(light: OasisLight, kelvin: Int, immediate: Boolean = false) {
        val k = kelvin.coerceIn(OasisConstants.MIN_KELVIN, OasisConstants.MAX_KELVIN)
        recordOptimistic(listOf(light.id), power = true, kelvin = k, clearColor = true)
        sendDebounced("${light.id}:k", if (immediate) 0L else 160L) {
            val ack = api.putParams(listOf(light.id to buildPayload(light, power = true, kelvin = k)))
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun setLightColor(light: OasisLight, rgb: Int, immediate: Boolean = false) {
        recordOptimistic(listOf(light.id), power = true, colorRgb = rgb)
        sendDebounced("${light.id}:c", if (immediate) 0L else 160L) {
            val ack = api.putParams(listOf(light.id to buildPayload(light, power = true, colorRgb = rgb)))
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun setAllPower(on: Boolean) {
        val targets = _state.value.lights
        if (targets.isEmpty()) return
        recordOptimistic(targets.map { it.id }, power = on, clearColor = !on)
        sendDebounced("all:power", 0L, targets = targets) {
            val entries = targets.map { it.id to buildPayload(it, power = on) }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun setAllBrightness(pct: Int) {
        val targets = _state.value.lights.let { lights -> lights.filter { it.power }.ifEmpty { lights } }
        if (targets.isEmpty()) return
        val b = pct.coerceIn(1, 100)
        recordOptimistic(targets.map { it.id }, power = true, brightness = b)
        sendDebounced("all:b", targets = targets) {
            val entries = targets.map { it.id to buildPayload(it, power = true, brightness = b) }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun setAllKelvin(kelvin: Int, immediate: Boolean = false) {
        val targets = _state.value.lights.let { lights -> lights.filter { it.power }.ifEmpty { lights } }
        if (targets.isEmpty()) return
        val k = kelvin.coerceIn(OasisConstants.MIN_KELVIN, OasisConstants.MAX_KELVIN)
        recordOptimistic(targets.map { it.id }, power = true, kelvin = k, clearColor = true)
        sendDebounced("all:k", if (immediate) 0L else 160L, targets = targets) {
            val entries = targets.map { it.id to buildPayload(it, power = true, kelvin = k) }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun setAllColor(rgb: Int, immediate: Boolean = false, includeOff: Boolean = false) {
        val targets = _state.value.lights.filter { includeOff || it.power }
        if (targets.isEmpty()) return
        recordOptimistic(targets.map { it.id }, power = true, colorRgb = rgb)
        sendDebounced("all:c", if (immediate) 0L else 160L, targets = targets) {
            val entries = targets.map { it.id to buildPayload(it, power = true, colorRgb = rgb) }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    // -- automations ----------------------------------------------------

    private fun serializeAutomations(list: List<OasisAutomation>): JSONArray {
        val arr = JSONArray()
        for (a in list) {
            val st = JSONObject().put("type", a.startTime.type)
            if (a.startTime.type == "fixed") {
                st.put("minutes", a.startTime.minutes.coerceIn(0, 1439))
            } else {
                st.put("offset", a.startTime.offset.coerceIn(-120, 120))
            }
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("enabled", a.enabled)
                    .put("startTime", st)
                    .put("daysOfWeek", a.daysOfWeek)
                    .put("brightness", a.brightness.coerceIn(0, 100))
                    .put("temperature", a.temperature.coerceIn(OasisConstants.MIN_KELVIN, OasisConstants.MAX_KELVIN))
                    .put("fadeDuration", a.fadeDuration.coerceAtLeast(0))
            )
        }
        return arr
    }

    private fun pushAutomations(nextList: List<OasisAutomation>) {
        val targets = _state.value.lights
        if (targets.isEmpty()) return
        pendingAutomations = nextList
        pendingAutomationsUntilMs = System.currentTimeMillis() + OasisConstants.OPTIMISTIC_TTL_MS
        _state.update { it.copy(automations = nextList) }
        val jsonArr = serializeAutomations(nextList)
        sendDebounced("all:automations", 0L) {
            val entries = targets.map { light ->
                light.id to JSONObject().put(light.device, JSONObject().put("Automations", jsonArr))
            }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun saveAutomation(item: OasisAutomation) {
        val current = _state.value.automations.toMutableList()
        val idx = current.indexOfFirst { it.id == item.id }
        if (idx >= 0) current[idx] = item else current.add(item)
        pushAutomations(current)
    }

    fun toggleAutomation(id: String, enabled: Boolean) {
        val next = _state.value.automations.map { if (it.id == id) it.copy(enabled = enabled) else it }
        pushAutomations(next)
    }

    fun deleteAutomation(id: String) {
        val next = _state.value.automations.filterNot { it.id == id }
        pushAutomations(next)
    }

    fun setAutomationsPaused(paused: Boolean) {
        val targets = _state.value.lights
        if (targets.isEmpty()) return
        pendingPaused = paused
        pendingPausedUntilMs = System.currentTimeMillis() + OasisConstants.OPTIMISTIC_TTL_MS
        _state.update { it.copy(automationsPaused = paused) }
        sendDebounced("all:automations_paused", 0L) {
            val entries = targets.map { light ->
                light.id to JSONObject().put(light.device, JSONObject().put("Automations Paused", paused))
            }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    // -- RainMaker RGB color schedules (Schedule.Schedules) -------------

    private fun buildRmScheduleJson(item: OasisColorSchedule, operation: String, deviceName: String): JSONObject {
        val (r, g, b) = OasisConstants.rgbToPwm(item.colorRgb, item.brightness)
        val lightSet = JSONObject()
            .put("red", r)
            .put("green", g)
            .put("blue", b)
            .put("cold", 0.0)
            .put("warm", 0.0)
        val action = JSONObject().put(
            deviceName,
            JSONObject()
                .put("Power", true)
                .put("Light Set", lightSet)
        )
        val trigger = JSONObject()
            .put("m", item.minutes.coerceIn(0, 1439))
            .put("d", OasisConstants.sunMaskToRmDays(item.daysOfWeek))
        return JSONObject()
            .put("id", item.id)
            .put("name", "Color ${OasisConstants.formatHex(item.colorRgb)} · ${item.brightness}%")
            .put("operation", operation)
            .put("enabled", item.enabled)
            .put("triggers", JSONArray().put(trigger))
            .put("action", action)
    }

    fun saveColorSchedule(item: OasisColorSchedule, isNew: Boolean) {
        val targets = _state.value.lights
        if (targets.isEmpty()) return
        val next = _state.value.colorSchedules.toMutableList()
        val idx = next.indexOfFirst { it.id == item.id }
        if (idx >= 0) next[idx] = item else next.add(item)
        pendingColorSchedules = next
        pendingColorSchedulesUntilMs = System.currentTimeMillis() + OasisConstants.OPTIMISTIC_TTL_MS
        _state.update { it.copy(colorSchedules = next) }

        val op = if (isNew) "add" else "edit"
        sendDebounced("all:color_sched_${item.id}", 0L) {
            val entries = targets.map { light ->
                val schedObj = buildRmScheduleJson(item, op, light.device)
                light.id to JSONObject().put("Schedule", JSONObject().put("Schedules", JSONArray().put(schedObj)))
            }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun toggleColorSchedule(id: String, enabled: Boolean) {
        val targets = _state.value.lights
        if (targets.isEmpty()) return
        val next = _state.value.colorSchedules.map { if (it.id == id) it.copy(enabled = enabled) else it }
        pendingColorSchedules = next
        pendingColorSchedulesUntilMs = System.currentTimeMillis() + OasisConstants.OPTIMISTIC_TTL_MS
        _state.update { it.copy(colorSchedules = next) }

        val op = if (enabled) "enable" else "disable"
        sendDebounced("all:color_sched_tog_$id", 0L) {
            val entries = targets.map { light ->
                val obj = JSONObject().put("id", id).put("operation", op)
                light.id to JSONObject().put("Schedule", JSONObject().put("Schedules", JSONArray().put(obj)))
            }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }

    fun deleteColorSchedule(id: String) {
        val targets = _state.value.lights
        if (targets.isEmpty()) return
        val next = _state.value.colorSchedules.filterNot { it.id == id }
        pendingColorSchedules = next
        pendingColorSchedulesUntilMs = System.currentTimeMillis() + OasisConstants.OPTIMISTIC_TTL_MS
        _state.update { it.copy(colorSchedules = next) }

        sendDebounced("all:color_sched_del_$id", 0L) {
            val entries = targets.map { light ->
                val obj = JSONObject().put("id", id).put("operation", "remove")
                light.id to JSONObject().put("Schedule", JSONObject().put("Schedules", JSONArray().put(obj)))
            }
            val ack = api.putParams(entries)
            _state.update { it.copy(lastAckMs = ack, error = null) }
        }
    }
}
