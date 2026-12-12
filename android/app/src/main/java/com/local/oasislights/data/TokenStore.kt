package com.local.oasislights.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedTokens(
    val username: String,
    val accessToken: String,
    val idToken: String,
    val refreshToken: String,
    val obtainedAtMs: Long,
)

data class CachedNodeRef(
    val id: String,
    val device: String,
    val keyPower: String,
    val keyCct: String,
)

class TokenStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("oasis_auth", Context.MODE_PRIVATE)
    private val userPrefs = context.applicationContext.getSharedPreferences("oasis_user_prefs", Context.MODE_PRIVATE)

    fun loadSavedColors(): List<Int> {
        val raw = userPrefs.getString("saved_colors", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getInt(it) and 0xFFFFFF }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveSavedColors(colors: List<Int>) {
        val arr = JSONArray()
        for (c in colors) arr.put(c and 0xFFFFFF)
        userPrefs.edit().putString("saved_colors", arr.toString()).apply()
    }

    fun load(): SavedTokens? {
        val access = prefs.getString("access_token", null) ?: return null
        val refresh = prefs.getString("refresh_token", null) ?: return null
        val user = prefs.getString("username", "") ?: ""
        val id = prefs.getString("id_token", "") ?: ""
        val obtained = prefs.getLong("obtained_at", 0L)
        return SavedTokens(user, access, id, refresh, obtained)
    }

    // A token refresh stays in the same session. A login or sign-out invalidates late results.
    private companion object {
        var generation = 0L
    }

    fun sessionGeneration(): Long = synchronized(prefs) { generation }

    fun save(tokens: SavedTokens, replacing: SavedTokens? = null) = synchronized(prefs) {
        if (replacing != null && load() != replacing) {
            throw OasisApiException(401, "Session changed")
        }
        if (replacing == null) generation++
        prefs.edit()
            .putString("username", tokens.username)
            .putString("access_token", tokens.accessToken)
            .putString("id_token", tokens.idToken)
            .putString("refresh_token", tokens.refreshToken)
            .putLong("obtained_at", tokens.obtainedAtMs)
            .apply()
    }

    fun clear() = synchronized(prefs) {
        generation++
        prefs.edit().clear().apply()
    }

    fun saveNodes(lights: List<OasisLight>, session: Long) = synchronized(prefs) {
        if (session != generation || load() == null) return@synchronized
        val arr = JSONArray()
        for (l in lights) {
            arr.put(
                JSONObject()
                    .put("id", l.id)
                    .put("device", l.device)
                    .put("kp", l.keyPower)
                    .put("kc", l.keyCct)
            )
        }
        prefs.edit().putString("cached_nodes", arr.toString()).apply()
    }

    fun loadNodes(): List<CachedNodeRef> {
        val raw = prefs.getString("cached_nodes", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                CachedNodeRef(
                    id = o.getString("id"),
                    device = o.optString("device", "Light"),
                    keyPower = o.optString("kp", "Power"),
                    keyCct = o.optString("kc", "CCT"),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
