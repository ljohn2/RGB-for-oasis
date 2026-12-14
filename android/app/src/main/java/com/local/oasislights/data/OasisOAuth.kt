package com.local.oasislights.data

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class PendingPkce(
    val verifier: String,
    val state: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

sealed class OAuthCallbackResult {
    data class Code(val code: String) : OAuthCallbackResult()
    data class Error(val message: String) : OAuthCallbackResult()
    data object Ignored : OAuthCallbackResult()
}

object OasisOAuth {
    const val HOST = "https://applogin.heyoasis.com"
    const val CLIENT_ID = "20hc2tbnm5cqipo83tq7fr6lt1"
    const val REDIRECT_URI = "rainmaker://com.mixtiles.oasis/success"
    const val SCOPE = "openid email profile aws.cognito.signin.user.admin"
    const val PROVIDER_GOOGLE = "Google"
    const val PROVIDER_APPLE = "SignInWithApple"
    const val PKCE_TTL_MS = 10 * 60 * 1000L

    private val random = SecureRandom()
    private val base64Url = Base64.getUrlEncoder().withoutPadding()
    private val emailRegex = Regex("\"email\"\\s*:\\s*\"([^\"]+)\"")
    private val usernameRegex = Regex("\"cognito:username\"\\s*:\\s*\"([^\"]+)\"")

    fun generatePkce(): PendingPkce {
        val verifierBytes = ByteArray(48).also { random.nextBytes(it) }
        val stateBytes = ByteArray(24).also { random.nextBytes(it) }
        return PendingPkce(
            verifier = base64Url.encodeToString(verifierBytes),
            state = base64Url.encodeToString(stateBytes),
        )
    }

    fun pkceChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64Url.encodeToString(digest)
    }

    fun encodeForm(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    fun buildAuthorizeUrl(
        state: String,
        codeChallenge: String,
        identityProvider: String? = null,
    ): String {
        val params = linkedMapOf(
            "response_type" to "code",
            "client_id" to CLIENT_ID,
            "redirect_uri" to REDIRECT_URI,
            "scope" to SCOPE,
            "state" to state,
            "code_challenge" to codeChallenge,
            "code_challenge_method" to "S256",
        )
        if (!identityProvider.isNullOrBlank()) {
            params["identity_provider"] = identityProvider
        }
        return "$HOST/oauth2/authorize?${encodeForm(params)}"
    }

    fun parseCallbackUri(uriString: String, expectedState: String): OAuthCallbackResult {
        val uri = try {
            URI(uriString)
        } catch (_: Exception) {
            return OAuthCallbackResult.Ignored
        }
        if (uriString.substringBefore('?') != REDIRECT_URI || uri.rawFragment != null) {
            return OAuthCallbackResult.Ignored
        }
        val query = parseQuery(uri.rawQuery.orEmpty()) ?: return OAuthCallbackResult.Ignored
        if (expectedState.isBlank() || query["state"] != expectedState) return OAuthCallbackResult.Ignored

        val code = query["code"]
        val error = query["error"]
        if (code != null && error != null) return OAuthCallbackResult.Ignored
        if (!error.isNullOrBlank()) {
            val message = if (error == "access_denied") "Sign-in cancelled." else "Sign-in failed. Please try again."
            return OAuthCallbackResult.Error(message)
        }
        if (code.isNullOrBlank() || code.any { it.isWhitespace() || it.isISOControl() }) {
            return OAuthCallbackResult.Ignored
        }
        return OAuthCallbackResult.Code(code)
    }

    // The caller holds the preferences lock across validation and removal.
    internal fun consumeCallback(
        uri: String,
        pending: PendingPkce?,
        nowMs: Long = System.currentTimeMillis(),
        clear: () -> Unit,
    ): Pair<OAuthCallbackResult, String>? {
        if (pending == null) return null
        if (pending.createdAtMs <= 0L || nowMs - pending.createdAtMs > PKCE_TTL_MS) {
            clear()
            return null
        }
        val result = parseCallbackUri(uri, pending.state)
        if (result == OAuthCallbackResult.Ignored) return null
        clear()
        return result to pending.verifier
    }

    fun extractEmailFromIdToken(idToken: String): String {
        val parts = idToken.split('.')
        if (parts.size < 2) return ""
        return try {
            val payload = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            emailRegex.find(payload)?.groupValues?.get(1)
                ?: usernameRegex.find(payload)?.groupValues?.get(1)
                ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun parseQuery(rawQuery: String): Map<String, String>? {
        if (rawQuery.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val key = URLDecoder.decode(if (idx >= 0) pair.substring(0, idx) else pair, "UTF-8")
            val value = if (idx >= 0) URLDecoder.decode(pair.substring(idx + 1), "UTF-8") else ""
            if (out.put(key, value) != null) return null
        }
        return out
    }
}
