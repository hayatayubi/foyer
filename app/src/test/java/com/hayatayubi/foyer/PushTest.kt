package com.hayatayubi.foyer

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Made with the http_ece library that Ring's own Node client uses. */
private val keys = PushKeys(
    privateKey = "qbnvGiH4TZWafdTiHYmNLJtXX7yXR-WnW1OM9Tbvj_g",
    publicKey = "BEUHWluLvx15ggHmw9l0adHvEOlnzUMC-oEB5nscxvgdimbujK_IvDIEFOGB2zOJeM_OJ5xh73oZup3Qm3CQ6h0",
    authSecret = "2SeAa2abXaPkx2XhzSSfUw",
)
private const val DH = "BD32P1QswH46iIJPG-xy0K9QZQckLvETCPnUcZs6GnvOcxUXRLAP7gnFl3PONKpIf2UQXY-r1XTEhe6stSbCWLs"
private const val SALT = "iSnv4Q1P7N1HBRLCvedtlA"
private val RAW = "QkaMyLiPiNnj3w81UB4dPDlfIn0GeY3Xa-_gbdWFulniTS0RhUWPdoXrcAOvUF2VuuYKCw".fromBase64Url()

@RunWith(RobolectricTestRunner::class)
class PushTest {
    @Test fun protoRoundTrip() {
        val bytes = Proto.write { int(1, 300); text(2, "héllo"); fixed64(7, -2L); message(5) { bool(1, true) }; int(9, -1) }
        val read = Proto.read(bytes)
        assertEquals(300L, read.long(1)); assertEquals("héllo", read.text(2)); assertEquals(-2L, read.long(7))
        assertEquals(1L, Proto.read(read.bytes(5)!!).long(1)); assertEquals(-1L, read.long(9)); assertNull(read.text(4))
    }

    @Test fun decryptsWhatRingsPushServiceSends() =
        assertEquals("""{"data":{"hello":"door"}}""", String(keys.decrypt(RAW, "dh=$DH; p256ecdsa=abc", "salt=$SALT")))

    @Test fun newKeysHaveTheRightShape() {
        val made = PushKeys.create()
        assertEquals(65, made.publicKey.fromBase64Url().size); assertEquals(32, made.privateKey.fromBase64Url().size)
        assertEquals(16, made.authSecret.fromBase64Url().size)
    }

    private val google = ServerSocket(0)
    private val heard = LinkedBlockingQueue<String>()
    private val states = LinkedBlockingQueue<Boolean>()
    private var now = 1_000_000L
    private val link = PushLink(
        PushIdentity(androidId = "5000000000000000001", securityToken = "17000000000000000001", keys = keys),
        connectSocket = { Socket("127.0.0.1", google.localPort) }, retryMs = 20, idleMs = 150, clock = { now },
        onMessage = { heard += it }, onConnected = { states += it },
    )
    private fun InputStream.frame(): Pair<Int, Proto> {
        val tag = read(); var size = 0; var shift = 0
        do { val b = read(); size = size or ((b and 0x7f) shl shift); shift += 7 } while (b and 0x80 != 0)
        return tag to Proto.read(readNBytes(size))
    }
    private fun Socket.say(tag: Int, body: ByteArray) = getOutputStream().run { write(Proto.frame(tag, body)); flush() }
    private fun accept(): Pair<Socket, Proto> {
        val s = google.accept(); assertEquals(41, s.getInputStream().read())
        val (tag, login) = s.getInputStream().frame(); assertEquals(2, tag)
        s.getOutputStream().write(41); s.say(3, Proto.write { text(1, "ok") })
        return s to login
    }
    private fun alert(id: String, sent: Long) = Proto.write {
        text(3, "x"); message(7) { text(1, "crypto-key"); text(2, "dh=$DH") }; message(7) { text(1, "encryption"); text(2, "salt=$SALT") }
        text(9, id); int(18, sent); bytes(21, RAW)
    }

    @After fun stop() { link.stop(); google.close() }

    @Test fun signsInAndHearsAnAlert() {
        link.start(); val (s, login) = accept()
        assertEquals("5000000000000000001", login.text(3)); assertEquals("17000000000000000001", login.text(5))
        assertEquals("android-4563918244f40001", login.text(6)); assertEquals(true, states.poll(3, TimeUnit.SECONDS))
        s.say(8, alert("a", now))
        assertEquals("""{"data":{"hello":"door"}}""", heard.poll(3, TimeUnit.SECONDS))
    }
    @Test fun anAlertFromAWhileAgoIsNotShownAsNew() {
        link.start(); val (s, _) = accept()
        s.say(8, alert("old", now - 120_000)); s.say(8, alert("new", now))
        heard.poll(3, TimeUnit.SECONDS); assertNull(heard.poll(200, TimeUnit.MILLISECONDS))
    }
    @Test fun reconnectsAndSaysWhatItAlreadyHas() {
        link.start(); val (s, _) = accept(); s.say(8, alert("a", now)); heard.poll(3, TimeUnit.SECONDS); s.close()
        val (_, login) = accept()
        assertEquals("a", login.text(10)); assertEquals(listOf(true, false, true), List(3) { states.poll(3, TimeUnit.SECONDS) })
    }
    @Test fun checksAQuietConnectionThenReplacesADeadOne() {
        link.start(); val (s, _) = accept()
        assertEquals(0, s.getInputStream().frame().first)
        accept() // no answer to the ping, so it connects again
    }
    @Test fun answersPings() {
        link.start(); val (s, _) = accept(); s.say(0, ByteArray(0))
        assertEquals(1, s.getInputStream().frame().first)
    }
    @Test fun aMessageItCannotReadIsSkipped() {
        link.start(); val (s, _) = accept()
        s.say(8, Proto.write { text(9, "junk"); int(18, now); bytes(21, ByteArray(40)) }); s.say(8, alert("a", now))
        assertTrue(heard.poll(3, TimeUnit.SECONDS)!!.contains("door"))
    }
}
