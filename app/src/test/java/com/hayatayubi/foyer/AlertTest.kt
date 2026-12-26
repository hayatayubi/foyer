package com.hayatayubi.foyer

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlertTest {
    private val ring = Alert(Kind.Ring, "7", "Front door", test = false)
    private val night = QuietHours(23 * 60, 7 * 60)
    private val noon = 12 * 60

    // Ring packs each part as a string of JSON inside the JSON.
    private fun push(category: String) = JSONObject().put(
        "data",
        JSONObject()
            .put("android_config", """{"category":"$category","body":"x"}""")
            .put("data", """{"device":{"id":7,"name":"Front door"},"event":{"ding":{"id":"1"}}}"""),
    ).toString()

    @Test fun readsARing() = assertEquals(ring, Alert.fromRing(push("com.ring.pn.live-event.ding")))
    @Test fun readsMotion() = assertEquals(ring.copy(kind = Kind.Motion), Alert.fromRing(push("com.ring.pn.live-event.motion")))
    @Test fun ignoresAnythingElse() = listOf("", "nope", "[]", "{}", """{"data":{"x":"y"}}""", push("com.ring.push.OTHER")).forEach { assertNull(it, Alert.fromRing(it)) }

    @Test fun quietHoursCrossMidnight() {
        assertTrue(night.contains(23 * 60)); assertTrue(night.contains(0)); assertTrue(night.contains(7 * 60 - 1))
        assertFalse(night.contains(7 * 60)); assertFalse(night.contains(noon))
    }
    @Test fun quietHoursWithinOneDay() {
        val q = QuietHours(13 * 60, 15 * 60)
        assertTrue(q.contains(14 * 60)); assertFalse(q.contains(15 * 60)); assertFalse(q.contains(1))
    }
    @Test fun aRingShows() = assertTrue(Options().wants(ring, noon))
    @Test fun motionIsOffUntilTurnedOn() {
        val motion = ring.copy(kind = Kind.Motion)
        assertFalse(Options().wants(motion, noon)); assertTrue(Options(motion = true).wants(motion, noon))
    }
    @Test fun quietHoursHoldBackRings() = assertFalse(Options(quiet = night).wants(ring, 60))
    @Test fun aTestRingShowsEvenInQuietHours() = assertTrue(Options(quiet = night).wants(ring.copy(test = true), 60))
}
