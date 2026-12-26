package com.hayatayubi.foyer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RingTest {
    private val web = MockWebServer()
    private val store = Store(ApplicationProvider.getApplicationContext<Context>())
    private val seen = mutableListOf<RecordedRequest>()
    private val answers = mutableMapOf<String, ArrayDeque<MockResponse>>()
    private val ring by lazy { Ring(store, OkHttpClient(), web.url("/oauth").toString(), web.url("/api/").toString(), web.url("/ticket").toString()) }
    private fun on(path: String, vararg r: MockResponse) { answers[path] = ArrayDeque(r.toList()) }
    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)

    @Before fun start() {
        store.signIn = SignIn("first", "my-tv")
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(seen) {
                seen += request
                val q = answers[request.path] ?: return MockResponse().setResponseCode(404)
                if (q.size > 1) q.removeFirst() else q.first()
            }
        }
        on("/oauth", json("""{"access_token":"A","refresh_token":"second","expires_in":3600}"""))
        on("/api/session", json("{}"))
        on("/api/ring_devices", json("""{"doorbots":[{"id":7,"description":"Front door"}],"authorized_doorbots":[{"id":9,"description":"Mum's"}],"stickup_cams":[{"id":8,"description":"Garden"}]}"""))
        on("/api/device", json("")); for (id in listOf(7, 9)) { on("/api/doorbots/$id/subscribe", json("")); on("/api/doorbots/$id/motions_subscribe", json("")) }
        on("/ticket", json("""{"ticket":"T"}"""))
    }
    @After fun stop() = web.shutdown()

    @Test fun keepsTheNewTokenBecauseTheOldOneStopsWorking() {
        ring.doorbells(); assertEquals(SignIn("second", "my-tv"), store.signIn)
        val sent = JSONObject(seen.first { it.path == "/oauth" }.body.readUtf8())
        assertEquals("first", sent.getString("refresh_token")); assertEquals("refresh_token", sent.getString("grant_type"))
    }
    @Test fun findsDoorbellsButNotOtherCameras() =
        assertEquals(listOf(Doorbell("7", "Front door"), Doorbell("9", "Mum's")), ring.doorbells())
    @Test fun signsInOnceForSeveralRequests() { ring.doorbells(); ring.ticket(); assertEquals(1, seen.count { it.path == "/oauth" }) }
    @Test fun asksRingToSendAlertsHere() {
        ring.sendAlertsTo("push-token", listOf(Doorbell("7", "Front door")))
        val device = JSONObject(seen.first { it.path == "/api/device" }.body.readUtf8()).getJSONObject("device")
        assertEquals("push-token", device.getString("push_notification_token"))
        assertEquals(listOf("/api/session", "/api/device", "/api/doorbots/7/subscribe", "/api/doorbots/7/motions_subscribe"), seen.map { it.path }.filter { it != "/oauth" })
    }
    @Test fun anExpiredSignInIsRenewedOnce() {
        on("/ticket", json("", 401), json("""{"ticket":"T"}"""))
        assertEquals("T", ring.ticket()); assertEquals(2, seen.count { it.path == "/oauth" })
    }
    @Test fun aRefusedTokenMeansSignInAgain() {
        on("/oauth", json("""{"error":"invalid_grant"}""", 401))
        assertThrows(SignedOut::class.java) { ring.doorbells() }
        assertEquals("first", store.signIn?.token)
    }
    @Test fun aRingOutageKeepsTheToken() {
        on("/oauth", json("oops", 503))
        val e = assertThrows(java.io.IOException::class.java) { ring.doorbells() }
        assertTrue(e !is SignedOut); assertEquals("first", store.signIn?.token)
    }
    @Test fun aRenewalThatLandsAfterSigningOutDoesNotSignBackIn() {
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { store.signIn = null; return json("""{"access_token":"A","refresh_token":"second","expires_in":3600}""") }
        }
        assertThrows(SignedOut::class.java) { ring.doorbells() }; assertEquals(null, store.signIn)
    }
    @Test fun noSignInYet() { store.signIn = null; assertThrows(SignedOut::class.java) { ring.ticket() } }
}
