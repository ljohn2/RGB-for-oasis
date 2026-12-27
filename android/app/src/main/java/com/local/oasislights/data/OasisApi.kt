package com.local.oasislights.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class OasisApiException(val code: Int, message: String, val errorCode: String? = null) : Exception(message)

internal fun isRefreshSessionExpired(authMode: String, e: OasisApiException): Boolean {
    if (e.code == 401 || e.code == 403) return true
    if (authMode == "oauth" && e.code == 400) {
        return if (e.errorCode != null) {
            e.errorCode.equals("invalid_grant", ignoreCase = true)
        } else {
            e.message?.contains("invalid_grant", ignoreCase = true) == true
        }
    }
    return false
}

internal class SessionChangedException : IllegalStateException("Session changed")

internal fun requireSession(expected: Long, actual: Long) {
    if (expected != actual) throw SessionChangedException()
}

class OasisApi(private val store: TokenStore) {

    private companion object {
        val refreshLock = Any()
        val writes = CommandGate()
    }

    suspend fun login(email: String, password: String, session: Long = store.sessionGeneration()): SavedTokens = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("user_name", email.trim())
            .put("password", password)
        val resp = requestJson("POST", "${OasisConstants.API_BASE}/login2", body = body.toString())
        val obj = JSONObject(resp)
        val access = obj.optString("accesstoken", obj.optString("access_token", ""))
        val id = obj.optString("idtoken", obj.optString("id_token", ""))
        val refresh = obj.optString("refreshtoken", obj.optString("refresh_token", ""))
        if (access.isEmpty()) {
            throw OasisApiException(401, obj.optString("description", "Login failed"))
        }
        val tokens = SavedTokens(
            username = email.trim(),
            accessToken = access,
            idToken = id,
            refreshToken = refresh,
            obtainedAtMs = System.currentTimeMillis(),
            authMode = "password",
        )
        store.save(tokens, session)
        tokens
    }

    suspend fun exchangeOAuthCode(
        code: String,
        codeVerifier: String,
        session: Long = store.sessionGeneration(),
    ): SavedTokens = withContext(Dispatchers.IO) {
        val form = OasisOAuth.encodeForm(
            mapOf(
                "grant_type" to "authorization_code",
                "client_id" to OasisOAuth.CLIENT_ID,
                "code" to code,
                "redirect_uri" to OasisOAuth.REDIRECT_URI,
                "code_verifier" to codeVerifier,
            )
        )
        val resp = requestJson(
            method = "POST",
            urlStr = "${OasisOAuth.HOST}/oauth2/token",
            body = form,
            contentType = "application/x-www-form-urlencoded",
        )
        val obj = JSONObject(resp)
        val access = obj.optString("access_token", obj.optString("accesstoken", ""))
        val id = obj.optString("id_token", obj.optString("idtoken", ""))
        val refresh = obj.optString("refresh_token", obj.optString("refreshtoken", ""))
        if (access.isEmpty()) {
            throw OasisApiException(401, obj.optString("error_description", obj.optString("error", "Sign-in failed")))
        }
        val username = OasisOAuth.extractEmailFromIdToken(id).ifBlank { "Oasis account" }
        val tokens = SavedTokens(
            username = username,
            accessToken = access,
            idToken = id,
            refreshToken = refresh,
            obtainedAtMs = System.currentTimeMillis(),
            authMode = "oauth",
        )
        store.save(tokens, session)
        tokens
    }

    private fun refreshTokensSync(current: SavedTokens, session: Long): SavedTokens = synchronized(refreshLock) {
        val latest = store.load(session) ?: throw OasisApiException(401, "Not signed in")
        if (latest != current) {
            return latest
        }
        val resp = try {
            if (current.authMode == "oauth") {
                val form = OasisOAuth.encodeForm(
                    mapOf(
                        "grant_type" to "refresh_token",
                        "client_id" to OasisOAuth.CLIENT_ID,
                        "refresh_token" to current.refreshToken,
                    )
                )
                requestJson(
                    method = "POST",
                    urlStr = "${OasisOAuth.HOST}/oauth2/token",
                    body = form,
                    contentType = "application/x-www-form-urlencoded",
                )
            } else {
                val body = JSONObject()
                    .put("user_name", current.username)
                    .put("refreshtoken", current.refreshToken)
                requestJson("POST", "${OasisConstants.API_BASE}/login2", body = body.toString())
            }
        } catch (e: OasisApiException) {
            if (isRefreshSessionExpired(current.authMode, e)) throw OasisApiException(401, "Session expired")
            throw e
        }
        val obj = JSONObject(resp)
        val access = obj.optString("accesstoken", obj.optString("access_token", ""))
        val id = obj.optString("idtoken", obj.optString("id_token", current.idToken))
        val refresh = obj.optString("refreshtoken", obj.optString("refresh_token", current.refreshToken))
        if (access.isEmpty()) {
            throw OasisApiException(401, "Session expired; please sign in again")
        }
        val updated = current.copy(
            accessToken = access,
            idToken = id,
            refreshToken = refresh,
            obtainedAtMs = System.currentTimeMillis(),
        )
        store.save(updated, session, replacing = current)
        return updated
    }

    private fun authedRequestSync(session: Long, method: String, path: String, body: String? = null): String {
        var tokens = store.load(session) ?: throw OasisApiException(401, "Not signed in")
        if (System.currentTimeMillis() - tokens.obtainedAtMs > 50 * 60 * 1000L) {
            tokens = refreshTokensSync(tokens, session)
        }
        val url = "${OasisConstants.API_BASE}$path"
        fun send(): String {
            requireSession(session, store.sessionGeneration())
            return requestJson(method, url, auth = tokens.accessToken, body = body)
        }
        return try {
            send()
        } catch (e: OasisApiException) {
            if (e.code == 401 || e.code == 403) {
                tokens = refreshTokensSync(tokens, session)
                send()
            } else {
                throw e
            }
        }
    }

    suspend fun getLights(session: Long = store.sessionGeneration()): Pair<List<OasisLight>, Long> = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val raw = authedRequestSync(session, "GET", "/user/nodes?node_details=true")
        val rtt = System.currentTimeMillis() - t0
        val root = JSONObject(raw)
        val details = root.optJSONArray("node_details") ?: JSONArray()
        val out = mutableListOf<OasisLight>()

        for (i in 0 until details.length()) {
            val node = details.getJSONObject(i)
            val nodeId = node.optString("id", node.optString("node_id", ""))
            val config = node.optJSONObject("config") ?: JSONObject()
            val params = node.optJSONObject("params") ?: JSONObject()
            val status = node.optJSONObject("status")
            val online = status?.optJSONObject("connectivity")?.optBoolean("connected", false) ?: false
            val devices = config.optJSONArray("devices") ?: JSONArray()

            for (d in 0 until devices.length()) {
                val dev = devices.getJSONObject(d)
                val devName = dev.optString("name", "Light")
                val dparams = params.optJSONObject(devName) ?: JSONObject()
                val pdefs = dev.optJSONArray("params") ?: JSONArray()
                val pnames = mutableListOf<String>()
                for (p in 0 until pdefs.length()) {
                    pnames.add(pdefs.getJSONObject(p).optString("name", ""))
                }
                val kp = resolveParam(pnames, listOf("Power", "power", "switch")) ?: "Power"
                val kb = resolveParam(pnames, listOf("Brightness", "brightness")) ?: "Brightness"
                val kc = resolveParam(pnames, listOf("CCT", "Temperature", "temperature", "color_temp")) ?: "CCT"
                val autoList = parseAutomations(dparams.optJSONArray("Automations"))
                val autoPaused = dparams.optBoolean("Automations Paused", false)
                val schedObj = params.optJSONObject("Schedule")
                val colorScheds = parseColorSchedules(schedObj?.optJSONArray("Schedules"))

                out.add(
                    OasisLight(
                        id = nodeId,
                        device = devName,
                        name = dparams.optString("Name", devName).ifBlank { devName },
                        serial = dparams.optString("Serial Number", ""),
                        fwVersion = dparams.optString("FW Version", ""),
                        online = online,
                        power = dparams.optBoolean(kp, false),
                        brightness = dparams.optInt(kb, 80),
                        kelvin = dparams.optInt(kc, 2800),
                        automations = autoList,
                        automationsPaused = autoPaused,
                        colorSchedules = colorScheds,
                        keyPower = kp,
                        keyBrightness = kb,
                        keyCct = kc,
                    )
                )
            }
        }
        out.sortBy { it.name.lowercase() }
        store.saveNodes(out, session)
        CommandHistory.connectivity(out.count { it.online }, out.size)
        out to rtt
    }

    suspend fun putParams(
        entries: List<Pair<String, JSONObject>>,
        session: Long = store.sessionGeneration(),
    ): Long = putLatest(session) { entries }

    // Prepare on the caller's dispatcher only after the gate opens, so pending
    // slider updates can still replace one another while waiting.
    internal suspend fun putLatest(
        session: Long = store.sessionGeneration(),
        prepare: () -> List<Pair<String, JSONObject>>,
    ): Long = writes.run {
        val entries = prepare()
        withContext(Dispatchers.IO) {
            val ids = entries.map { it.first }.toSet()
            require(ids.isNotEmpty() && ids.size == entries.size && ids.none { it.isBlank() }) {
                "Expected one command per light"
            }
            val arr = JSONArray()
            for ((nodeId, payload) in entries) {
                arr.put(JSONObject().put("node_id", nodeId).put("payload", payload))
            }
            val start = System.nanoTime()
            var failed: Set<String>? = null
            try {
                val raw = authedRequestSync(session, "PUT", "/user/nodes/params", body = arr.toString())
                failed = unconfirmed(raw, ids)
                if (failed.isNotEmpty()) throw CommandFailure(failed, entries.size)
                (System.nanoTime() - start) / 1_000_000
            } finally {
                if (session == store.sessionGeneration()) {
                    CommandHistory.record(entries, (System.nanoTime() - start) / 1_000_000, failed?.size)
                }
            }
        }
    }

    private fun parseColorSchedules(arr: JSONArray?): List<OasisColorSchedule> {
        if (arr == null) return emptyList()
        val list = mutableListOf<OasisColorSchedule>()
        val hexRegex = Regex("#([0-9A-Fa-f]{6})")
        val pctRegex = Regex("(\\d{1,3})%")
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").ifBlank { continue }
            val name = o.optString("name", "")
            val triggers = o.optJSONArray("triggers")
            val trig = if (triggers != null && triggers.length() > 0) triggers.optJSONObject(0) else null
            val mins = trig?.optInt("m", 19 * 60) ?: (19 * 60)
            val rmDays = trig?.optInt("d", 127) ?: 127

            val hexMatch = hexRegex.find(name)
            val rgb = hexMatch?.groupValues?.get(1)?.toIntOrNull(16) ?: run {
                val ls = o.optJSONObject("action")?.optJSONObject("Light")?.optJSONObject("Light Set")
                if (ls != null) {
                    val r = (ls.optDouble("red", 0.0).coerceIn(0.0, 1.0) * 255).toInt()
                    val g = (ls.optDouble("green", 0.0).coerceIn(0.0, 1.0) * 255).toInt()
                    val b = (ls.optDouble("blue", 0.0).coerceIn(0.0, 1.0) * 255).toInt()
                    (r shl 16) or (g shl 8) or b
                } else 0x2563EB
            }
            val pct = pctRegex.find(name)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 100) ?: 80

            list.add(
                OasisColorSchedule(
                    id = id,
                    enabled = o.optBoolean("enabled", true),
                    minutes = mins.coerceIn(0, 1439),
                    daysOfWeek = OasisConstants.rmDaysToSunMask(rmDays),
                    colorRgb = rgb,
                    brightness = pct,
                )
            )
        }
        return list
    }

    private fun parseAutomations(arr: JSONArray?): List<OasisAutomation> {
        if (arr == null) return emptyList()
        val list = mutableListOf<OasisAutomation>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val st = o.optJSONObject("startTime") ?: JSONObject()
            val type = st.optString("type", "fixed")
            list.add(
                OasisAutomation(
                    id = o.optString("id", "auto-$i"),
                    enabled = o.optBoolean("enabled", true),
                    startTime = AutomationStartTime(
                        type = type,
                        minutes = st.optInt("minutes", 540),
                        offset = st.optInt("offset", 0),
                    ),
                    daysOfWeek = o.optInt("daysOfWeek", 127),
                    brightness = o.optInt("brightness", 80),
                    temperature = o.optInt("temperature", 2800),
                    fadeDuration = o.optInt("fadeDuration", 300),
                )
            )
        }
        return list
    }

    private fun resolveParam(names: List<String>, candidates: List<String>): String? {
        for (c in candidates) {
            names.firstOrNull { it.equals(c, ignoreCase = true) }?.let { return it }
        }
        for (c in candidates) {
            names.firstOrNull { it.contains(c, ignoreCase = true) }?.let { return it }
        }
        return null
    }

    private fun requestJson(
        method: String,
        urlStr: String,
        auth: String? = null,
        body: String? = null,
        contentType: String = "application/json; charset=utf-8",
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            if (auth != null) setRequestProperty("Authorization", auth)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", contentType)
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { BufferedReader(InputStreamReader(it)).readText() } ?: ""
            if (code !in 200..299) {
                var errCode: String? = null
                val msg = try {
                    val o = JSONObject(text)
                    errCode = o.optString("error", "").ifBlank { null }
                    o.optString("description", "")
                        .ifBlank { o.optString("error_description", "") }
                        .ifBlank { errCode.orEmpty() }
                        .ifBlank { text }
                } catch (_: Exception) {
                    text.ifBlank { "HTTP $code" }
                }
                throw OasisApiException(code, msg, errCode)
            }
            text
        } finally {
            conn.disconnect()
        }
    }
}
