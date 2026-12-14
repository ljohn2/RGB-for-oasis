package com.local.oasislights

import com.local.oasislights.data.OasisApiException
import com.local.oasislights.data.OasisConstants
import com.local.oasislights.data.OasisLight
import com.local.oasislights.data.OasisOAuth
import com.local.oasislights.data.PendingPkce
import com.local.oasislights.data.OAuthCallbackResult
import com.local.oasislights.data.RgbReading
import com.local.oasislights.data.SessionChangedException
import com.local.oasislights.data.isRefreshSessionExpired
import com.local.oasislights.data.occursOnOffset
import com.local.oasislights.data.requireSession
import com.local.oasislights.ui.followsDial
import com.local.oasislights.widget.OasisWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OasisLogicTest {

    @Test
    fun rgbToPwmAppliesChannelGainsAtFullBrightness() {
        val (r, g, b) = OasisConstants.rgbToPwm(0xFFFFFF, 100)
        assertEquals(1.0, r, 0.0001)
        assertEquals(0.72, g, 0.0001)
        assertEquals(0.85, b, 0.0001)
    }

    @Test
    fun rgbToPwmAppliesGammaAndBrightnessFloor() {
        val (r0, g0, b0) = OasisConstants.rgbToPwm(0x000000, 100)
        assertEquals(0.0, r0, 0.0001)
        assertEquals(0.0, g0, 0.0001)
        assertEquals(0.0, b0, 0.0001)

        // At 1% brightness, scale clamps to the 0.02 floor.
        val (rMin, _, _) = OasisConstants.rgbToPwm(0xFF0000, 1)
        assertEquals(0.02, rMin, 0.0001)

        // Mid-gray (128/255)^2.2 ~= 0.2195 at 100% brightness.
        val (rMid, _, _) = OasisConstants.rgbToPwm(0x800000, 100)
        assertTrue("Expected gamma-compressed red < 0.25, got $rMid", rMid in 0.20..0.24)
    }

    @Test
    fun formatHexMasksToSixUppercaseDigits() {
        assertEquals("#2563EB", OasisConstants.formatHex(0x2563EB))
        assertEquals("#000000", OasisConstants.formatHex(0))
        assertEquals("#00FF80", OasisConstants.formatHex(0xFF00FF80.toInt()))
    }

    @Test
    fun dayMaskConversionRoundTripsAllDaysAndPreservesOneShotZero() {
        assertEquals(0, OasisConstants.rmDaysToSunMask(0))
        assertEquals(0, OasisConstants.sunMaskToRmDays(0))
        assertEquals(127, OasisConstants.rmDaysToSunMask(127))
        assertEquals(127, OasisConstants.sunMaskToRmDays(127))

        // Sunday is bit 0 in UI and bit 6 in RainMaker.
        assertEquals(1 shl 6, OasisConstants.sunMaskToRmDays(1 shl 0))
        assertEquals(1 shl 0, OasisConstants.rmDaysToSunMask(1 shl 6))

        // Monday is bit 1 in UI and bit 0 in RainMaker.
        assertEquals(1 shl 0, OasisConstants.sunMaskToRmDays(1 shl 1))
        assertEquals(1 shl 1, OasisConstants.rmDaysToSunMask(1 shl 0))

        // Round-trip every 7-bit combination.
        for (mask in 0..127) {
            val rm = OasisConstants.sunMaskToRmDays(mask)
            assertEquals("Round-trip failed for mask=$mask", mask, OasisConstants.rmDaysToSunMask(rm))
        }
    }

    @Test
    fun widgetCommandAllowlistRejectsUnknownCommands() {
        for (cmd in listOf("on", "off", "candle", "glow", "bright")) {
            assertTrue("Expected $cmd to be valid", OasisWidgetProvider.isValidCommand(cmd))
        }
        for (bad in listOf(null, "", "reset", "ON", "factory_reset")) {
            assertFalse("Expected $bad to be rejected", OasisWidgetProvider.isValidCommand(bad))
        }
    }

    @Test
    fun sameSessionRefreshCanRetry() {
        requireSession(10, 10)
    }

    @Test(expected = SessionChangedException::class)
    fun retryAfterSignOutAndNewLoginIsRejected() {
        requireSession(10, 12)
    }

    @Test
    fun dialYieldsToScrollingAndRadialMotion() {
        assertFalse(followsDial(0f, -90f, 1f, 10f, false))
        assertFalse(followsDial(90f, 0f, 0f, 10f, false))
        assertFalse(followsDial(90f, 0f, 12f, 1f, true))
        assertTrue(followsDial(0f, -90f, 12f, 1f, false))
        assertTrue(followsDial(90f, 0f, 0f, 10f, true))
    }

    @Test
    fun rgbMemoryYieldsToExternalChanges() {
        val light = OasisLight("1", "Light", "Desk", "", "", true, true, 80, 2800)
        val reading = RgbReading(0x123456, 55, 80, 2800)
        assertTrue(reading.matches(light, false))
        assertTrue(reading.matches(light.copy(brightness = 55), false))
        assertFalse(reading.matches(light.copy(brightness = 20), false))
        assertFalse(reading.matches(light.copy(kelvin = 3200), false))
        assertFalse(reading.matches(light.copy(power = false), false))
        assertTrue(reading.matches(light.copy(power = false), true))
    }

    @Test
    fun oneShotOnlyAppearsAtNextOccurrence() {
        fun offsets(days: Int, minutes: Int) = (0..7).filter { occursOnOffset(days, minutes, 600, 6, it) }
        assertEquals(listOf(0), offsets(0, 601))
        assertEquals(listOf(1), offsets(0, 599))
        assertEquals(listOf(1), offsets(1, 601))
        assertEquals(listOf(7), offsets(64, 599))
    }

    @Test
    fun pkceChallengeMatchesRfc7636Vector() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            OasisOAuth.pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun oauthAuthorizeUrlIncludesAdminScopeAndProvider() {
        val url = OasisOAuth.buildAuthorizeUrl("state123", "chal456", OasisOAuth.PROVIDER_APPLE)
        assertTrue(url.startsWith("${OasisOAuth.HOST}/oauth2/authorize?"))
        assertTrue(url.contains("client_id=${OasisOAuth.CLIENT_ID}"))
        assertTrue(url.contains("aws.cognito.signin.user.admin"))
        assertTrue(url.contains("identity_provider=SignInWithApple"))
        assertTrue(url.contains("code_challenge=chal456"))
        assertTrue(url.contains("code_challenge_method=S256"))
    }

    @Test
    fun oauthCallbackParsesCodeErrorsAndIgnoresOtherUris() {
        assertEquals(
            OAuthCallbackResult.Code("abc-123"),
            OasisOAuth.parseCallbackUri(
                "rainmaker://com.mixtiles.oasis/success?code=abc-123&state=st1",
                expectedState = "st1",
            ),
        )
        assertEquals(
            OAuthCallbackResult.Error("Sign-in cancelled."),
            OasisOAuth.parseCallbackUri(
                "rainmaker://com.mixtiles.oasis/success?state=st1&error=access_denied&error_description=untrusted",
                expectedState = "st1",
            ),
        )
        assertEquals(
            OAuthCallbackResult.Ignored,
            OasisOAuth.parseCallbackUri("https://example.com/success?code=abc&state=st1", "st1"),
        )
    }

    @Test
    fun callbackRequiresExactStateForSuccessAndFailure() {
        for (response in listOf("code=abc", "error=access_denied")) {
            for (suffix in listOf("", "&state=", "&state=wrong", "&state=st+1", "&state=st%201")) {
                assertEquals(OAuthCallbackResult.Ignored,
                    OasisOAuth.parseCallbackUri("${OasisOAuth.REDIRECT_URI}?$response$suffix", "st1"))
            }
        }
    }

    @Test
    fun ambiguousAndMalformedCallbacksDoNotConsumeNewerSignIn() {
        var pending: PendingPkce? = PendingPkce("verifier", "new")
        fun receive(query: String) = OasisOAuth.consumeCallback(
            "${OasisOAuth.REDIRECT_URI}?$query", pending
        ) { pending = null }
        for (query in listOf(
            "state=old&code=a", "state=old&error=access_denied", "state=old&state=new&code=b",
            "state=new&%73tate=new&code=b", "state=new&code=a&code=b",
            "state=new&error=denied&code=b", "state=new&code=", "state=new&code=%",
            "state=new&code=b#fragment", "state=new",
        )) {
            assertEquals(null, receive(query))
            assertTrue(pending != null)
        }
        assertEquals(OAuthCallbackResult.Code("b") to "verifier", receive("state=new&code=b"))
        assertEquals(null, receive("state=new&code=b"))
    }

    @Test
    fun matchingCancellationConsumesPendingSignInOnce() {
        var cleared = 0
        val result = OasisOAuth.consumeCallback(
            "${OasisOAuth.REDIRECT_URI}?error=access_denied&state=valid",
            PendingPkce("verifier", "valid", createdAtMs = 1_000L),
            nowMs = 2_000L,
        ) { cleared++ }
        assertEquals(1, cleared)
        assertTrue(result?.first is OAuthCallbackResult.Error)
    }

    @Test
    fun expiredPendingPkceIsClearedAndRejected() {
        var cleared = 0
        val expired = OasisOAuth.consumeCallback(
            "${OasisOAuth.REDIRECT_URI}?code=abc&state=valid",
            PendingPkce("verifier", "valid", createdAtMs = 1_000L),
            nowMs = 1_000L + OasisOAuth.PKCE_TTL_MS + 1L,
        ) { cleared++ }
        assertEquals(null, expired)
        assertEquals(1, cleared)

        var missingTsCleared = 0
        val missingTs = OasisOAuth.consumeCallback(
            "${OasisOAuth.REDIRECT_URI}?code=abc&state=valid",
            PendingPkce("verifier", "valid", createdAtMs = 0L),
            nowMs = 5_000L,
        ) { missingTsCleared++ }
        assertEquals(null, missingTs)
        assertEquals(1, missingTsCleared)
    }

    @Test
    fun extractEmailFromIdTokenHandlesValidAndMalformedTokens() {
        val payload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"123","email":"user@example.com"}""".toByteArray(Charsets.UTF_8))
        assertEquals("user@example.com", OasisOAuth.extractEmailFromIdToken("hdr.$payload.sig"))
        assertEquals("", OasisOAuth.extractEmailFromIdToken("not-a-jwt"))
    }

    @Test
    fun refreshExpiryOnlyTreatsInvalidGrant400AsExpired() {
        assertTrue(isRefreshSessionExpired("oauth", OasisApiException(400, "Refresh token expired", "invalid_grant")))
        assertFalse(isRefreshSessionExpired("oauth", OasisApiException(400, "Bad request", "invalid_request")))
        assertFalse(isRefreshSessionExpired("oauth", OasisApiException(400, "Mentions invalid_grant in text", "invalid_request")))
        assertTrue(isRefreshSessionExpired("oauth", OasisApiException(400, "invalid_grant")))
        assertFalse(isRefreshSessionExpired("password", OasisApiException(400, "invalid_grant", "invalid_grant")))
        assertTrue(isRefreshSessionExpired("oauth", OasisApiException(401, "Unauthorized")))
        assertTrue(isRefreshSessionExpired("password", OasisApiException(403, "Forbidden")))
        assertFalse(isRefreshSessionExpired("oauth", OasisApiException(500, "Server error")))
    }
}
