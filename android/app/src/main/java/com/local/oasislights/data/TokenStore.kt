package com.local.oasislights.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SavedTokens(
    val username: String,
    val accessToken: String,
    val idToken: String,
    val refreshToken: String,
    val obtainedAtMs: Long,
    val authMode: String = "password",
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
        userPrefs.edit { putString("saved_colors", arr.toString()) }
    }

    // Widget status only. Reading or migrating the secrets requires a worker thread.
    fun hasSession() = prefs.contains("access_token") && prefs.contains("refresh_token")

    fun load(session: Long = sessionGeneration()): SavedTokens? = synchronized(prefs) {
        requireSession(session, generation)
        val access = prefs.getString("access_token", null) ?: return null
        val refresh = prefs.getString("refresh_token", null) ?: return null
        val id = prefs.getString("id_token", "").orEmpty()
        try {
            val tokens = SavedTokens(
                prefs.getString("username", "").orEmpty(),
                decryptSecret(access), decryptSecret(id), decryptSecret(refresh),
                prefs.getLong("obtained_at", 0L),
                prefs.getString("auth_mode", "password") ?: "password",
            )
            if (listOf(access, refresh, id).any { it.isNotEmpty() && !it.startsWith(ENC_PREFIX) }) {
                persist(tokens, newLogin = false)
            }
            tokens
        } catch (e: Exception) {
            // Don't leave legacy plaintext behind if the device cannot protect it.
            clear()
            throw OasisApiException(401, "Could not open your saved session. Please sign in again.")
        }
    }

    // A token refresh stays in the same session. A login or sign-out invalidates late results.
    private companion object {
        const val KEY_ALIAS = "oasis_auth_token_key"
        const val ENC_PREFIX = "enc:v1:"
        const val GCM_IV_LEN = 12
        const val GCM_TAG_BITS = 128
        var generation = 0L

        private fun getOrCreateKey(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore",
            ).apply {
                init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
            }.generateKey()
        }

        private fun encryptSecret(plain: String): String {
            if (plain.isEmpty()) return ""
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            check(cipher.iv.size == GCM_IV_LEN)
            val encrypted = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            return ENC_PREFIX + Base64.encodeToString(encrypted, Base64.NO_WRAP)
        }

        private fun decryptSecret(stored: String): String {
            if (!stored.startsWith(ENC_PREFIX)) return stored
            val raw = Base64.decode(stored.removePrefix(ENC_PREFIX), Base64.NO_WRAP)
            require(raw.size > GCM_IV_LEN)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val params = GCMParameterSpec(GCM_TAG_BITS, raw, 0, GCM_IV_LEN)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), params)
            return String(cipher.doFinal(raw, GCM_IV_LEN, raw.size - GCM_IV_LEN), Charsets.UTF_8)
        }
    }

    fun sessionGeneration(): Long = synchronized(prefs) { generation }

    fun save(tokens: SavedTokens, session: Long, replacing: SavedTokens? = null) = synchronized(prefs) {
        requireSession(session, generation)
        if (replacing != null && load(session) != replacing) throw SessionChangedException()
        persist(tokens, newLogin = replacing == null)
        if (replacing == null) generation++
    }

    private fun persist(tokens: SavedTokens, newLogin: Boolean) {
        // Prepare every field before changing any preference, including the legacy values.
        val encrypted = try {
            tokens.copy(
                accessToken = encryptSecret(tokens.accessToken),
                idToken = encryptSecret(tokens.idToken),
                refreshToken = encryptSecret(tokens.refreshToken),
            )
        } catch (e: Exception) {
            throw IllegalStateException("This device couldn't securely save your session.", e)
        }
        val committed = prefs.edit()
            .apply { if (newLogin) remove("cached_nodes") }
            .putString("username", encrypted.username)
            .putString("access_token", encrypted.accessToken)
            .putString("refresh_token", encrypted.refreshToken)
            .putString("id_token", encrypted.idToken)
            .putLong("obtained_at", encrypted.obtainedAtMs)
            .putString("auth_mode", encrypted.authMode)
            .remove("pkce_verifier")
            .remove("pkce_state")
            .remove("pkce_created_at")
            .commit()
        if (!committed) {
            clear()
            error("Could not save your session.")
        }
    }

    fun clear() = synchronized(prefs) {
        generation++
        prefs.edit { clear() }
    }

    private fun clearPendingPkceLocked() {
        prefs.edit {
            remove("pkce_verifier")
            remove("pkce_state")
            remove("pkce_created_at")
        }
    }

    fun savePendingPkce(pkce: PendingPkce) = synchronized(prefs) {
        val encVerifier = try {
            encryptSecret(pkce.verifier)
        } catch (e: Exception) {
            throw IllegalStateException("This device couldn't securely start sign-in.", e)
        }
        val encState = try {
            encryptSecret(pkce.state)
        } catch (e: Exception) {
            throw IllegalStateException("This device couldn't securely start sign-in.", e)
        }
        val committed = prefs.edit()
            .putString("pkce_verifier", encVerifier)
            .putString("pkce_state", encState)
            .putLong("pkce_created_at", pkce.createdAtMs)
            .commit()
        if (!committed) {
            clearPendingPkceLocked()
            error("Could not start sign-in.")
        }
    }

    fun consumeOAuthCallback(uri: String, nowMs: Long = System.currentTimeMillis()): Pair<OAuthCallbackResult, String>? = synchronized(prefs) {
        val rawVerifier = prefs.getString("pkce_verifier", null)
        val rawState = prefs.getString("pkce_state", null)
        val createdAt = prefs.getLong("pkce_created_at", 0L)
        if (rawVerifier.isNullOrBlank() || rawState.isNullOrBlank()) return null
        if (!rawVerifier.startsWith(ENC_PREFIX) || !rawState.startsWith(ENC_PREFIX)) {
            clearPendingPkceLocked()
            return null
        }
        val pending = try {
            PendingPkce(
                verifier = decryptSecret(rawVerifier),
                state = decryptSecret(rawState),
                createdAtMs = createdAt,
            )
        } catch (_: Exception) {
            clearPendingPkceLocked()
            return null
        }
        OasisOAuth.consumeCallback(uri, pending, nowMs = nowMs) {
            clearPendingPkceLocked()
        }
    }

    fun saveNodes(lights: List<OasisLight>, session: Long) = synchronized(prefs) {
        if (session != generation || !hasSession()) return@synchronized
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
        prefs.edit { putString("cached_nodes", arr.toString()) }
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
