package com.hayatayubi.foyer

import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** How Google's push service knows this TV, and the token Ring sends alerts to. */
data class PushIdentity(val androidId: String, val securityToken: String, val keys: PushKeys, val token: String = "")

/**
 * The one connection the app keeps open: Google's push service, where Ring's alerts arrive. Its
 * thread sleeps until something comes in, so waiting costs next to nothing. It reconnects for good.
 */
class PushLink(
    private val identity: PushIdentity,
    private val connectSocket: () -> Socket,
    private val retryMs: Long = 1_000,
    private val idleMs: Int = 4 * 60_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onMessage: (String) -> Unit,
    private val onConnected: (Boolean) -> Unit,
) {
    @Volatile private var stopped = false
    @Volatile private var socket: Socket? = null
    @Volatile private var failures = 0
    private val nudge = Semaphore(0)
    private val received = mutableListOf<String>()
    private var connected = false

    fun start() {
        thread(name = "foyer-push", isDaemon = true) {
            while (!stopped) {
                try {
                    connectSocket().use { socket = it; if (!stopped) talk(it) }
                } catch (e: IOException) {
                    Log.i(TAG, "Alerts disconnected: $e")
                }
                setConnected(false)
                if (stopped) break
                nudge.drainPermits()
                nudge.tryAcquire((retryMs shl failures.coerceAtMost(6)).coerceAtMost(60_000), TimeUnit.MILLISECONDS)
                failures++
            }
        }
    }

    /** Connects afresh now, for when the TV wakes up or the network comes back. */
    fun reconnect() {
        failures = 0
        nudge.release()
        runCatching { socket?.close() }
    }

    fun stop() {
        stopped = true
        reconnect()
    }

    private fun setConnected(value: Boolean) {
        if (connected == value) return
        connected = value
        onConnected(value)
    }

    private fun talk(socket: Socket) {
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val told = received.toList()
        output.write(byteArrayOf(VERSION.toByte()) + Proto.frame(LOGIN, login(told)))
        output.flush()
        socket.soTimeout = REPLY_MS
        if (input.read() < 0) throw IOException("Closed")
        while (true) {
            val tag = nextTag(socket, input, output)
            // Once a message has begun, the rest of it should follow straight away.
            socket.soTimeout = REPLY_MS
            val body = Proto.exactly(input, Proto.varint(input).toInt())
            when (tag) {
                LOGGED_IN -> {
                    received.removeAll(told)
                    failures = 0
                    setConnected(true)
                }
                PING -> send(output, PONG)
                DATA -> alert(Proto.read(body))
                CLOSE -> throw IOException("Google asked to reconnect")
            }
        }
    }

    private fun nextTag(socket: Socket, input: InputStream, output: OutputStream): Int {
        socket.soTimeout = idleMs
        val tag = try {
            input.read()
        } catch (_: SocketTimeoutException) {
            send(output, PING)
            socket.soTimeout = idleMs.coerceAtMost(REPLY_MS)
            input.read()
        }
        if (tag < 0) throw IOException("Closed")
        return tag
    }

    private fun send(output: OutputStream, tag: Int) {
        output.write(Proto.frame(tag, ByteArray(0)))
        output.flush()
    }

    private fun alert(message: Proto) {
        message.text(9)?.let { received += it }
        // Google keeps alerts that came while the TV was off. Nobody is at the door any more.
        if (clock() - (message.long(18) ?: 0) > STALE_MS) return
        val headers = message.messages(7).associate { it.text(1) to it.text(2) }
        val plain = try {
            identity.keys.decrypt(message.bytes(21) ?: return, headers["crypto-key"] ?: return, headers["encryption"] ?: return)
        } catch (e: GeneralSecurityException) {
            return Unit.also { Log.w(TAG, "Unreadable alert: $e") }
        } catch (e: IllegalArgumentException) {
            return Unit.also { Log.w(TAG, "Unreadable alert: $e") }
        }
        onMessage(String(plain))
    }

    private fun login(told: List<String>) = Proto.write {
        text(1, "chrome-$CHROME")
        text(2, "mcs.android.com")
        text(3, identity.androidId)
        text(4, identity.androidId)
        text(5, identity.securityToken)
        text(6, "android-" + java.lang.Long.toHexString(java.lang.Long.parseUnsignedLong(identity.androidId)))
        message(8) { text(1, "new_vc"); text(2, "1") }
        told.forEach { text(10, it) }
        bool(12, false)
        message(13) { text(1, ""); bool(2, true); int(3, idleMs) }
        bool(14, true)
        int(16, 2)
        int(17, 1)
    }

    companion object {
        const val CHROME = "94.0.4606.51"
        private const val TAG = "Foyer"
        private const val VERSION = 41
        private const val PING = 0
        private const val PONG = 1
        private const val LOGIN = 2
        private const val LOGGED_IN = 3
        private const val CLOSE = 4
        private const val DATA = 8
        private const val REPLY_MS = 30_000
        private const val STALE_MS = 60_000

        fun connectToGoogle(): Socket {
            val plain = Socket().apply { connect(InetSocketAddress("mtalk.google.com", 5228), 10_000); keepAlive = true }
            return try {
                ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, "mtalk.google.com", 5228, true) as SSLSocket).apply {
                    sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    soTimeout = 10_000
                    startHandshake()
                }
            } catch (e: IOException) {
                plain.close()
                throw e
            }
        }
    }
}
