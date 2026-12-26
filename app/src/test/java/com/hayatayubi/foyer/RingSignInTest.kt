package com.hayatayubi.foyer

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RingSignInTest {
    private val web = MockWebServer()
    private val signIn = RingSignIn(OkHttpClient(), web.url("/oauth").toString(), device = "my-tv")
    private fun answers(code: Int, body: String) = web.enqueue(MockResponse().setResponseCode(code).setBody(body))
    @After fun stop() = web.shutdown()

    @Test fun aPasswordAloneCanBeEnough() {
        answers(200, """{"access_token":"A","refresh_token":"R","expires_in":3600}""")
        assertEquals(RingSignIn.Done(SignIn("R", "my-tv")), signIn.attempt("me@example.com", "p&ss word"))
        val sent = web.takeRequest()
        assertEquals("my-tv", sent.getHeader("hardware_id")); assertEquals("true", sent.getHeader("2fa-support")); assertEquals("", sent.getHeader("2fa-code"))
        val body = sent.body.readUtf8()
        assertTrue(body, "grant_type=password" in body && "username=me%40example.com" in body && "password=p%26ss%20word" in body)
    }
    @Test fun ringAsksForACode() {
        answers(412, """{"tsv_state":"sms","phone":"+44xxxxxxx12","next_time_in_secs":60}""")
        assertEquals(RingSignIn.NeedsCode(fromApp = false), signIn.attempt("a", "b"))
    }
    @Test fun ringAsksForACodeFromAnAuthenticatorApp() {
        answers(412, """{"tsv_state":"totp"}""")
        assertEquals(RingSignIn.NeedsCode(fromApp = true), signIn.attempt("a", "b"))
    }
    @Test fun theCodeIsSentWithThePassword() {
        answers(200, """{"access_token":"A","refresh_token":"R"}""")
        signIn.attempt("a", "b", "417220"); assertEquals("417220", web.takeRequest().getHeader("2fa-code"))
    }
    @Test fun aWrongCodeIsToldApartFromAWrongPassword() {
        answers(400, """{"err_msg":"Verification Code is invalid or expired"}"""); assertEquals(RingSignIn.WrongCode, signIn.attempt("a", "b", "1"))
        answers(401, """{"error":"access_denied","error_description":"invalid user credentials"}"""); assertEquals(RingSignIn.WrongPassword, signIn.attempt("a", "b"))
    }
    @Test fun tooManyTries() { answers(429, "{}"); assertEquals(RingSignIn.TooMany, signIn.attempt("a", "b")) }
    @Test fun ringHavingABadMoment() { answers(503, "<html>"); assertEquals(RingSignIn.Offline, signIn.attempt("a", "b")) }
    @Test fun noInternet() { web.shutdown(); assertEquals(RingSignIn.Offline, signIn.attempt("a", "b")) }
    @Test fun theResultNeverPrintsTheToken() = assertFalse("secret" in RingSignIn.Done(SignIn("secret", "tv")).toString())
}
