package com.hayatayubi.foyer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONException
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.H264Decoders
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * A live view: a WebRTC call to the doorbell that only listens. Nothing here is loaded until someone
 * rings, and all of it goes when the pop-up closes. Visitors aren't told, just as in the Ring app.
 *
 * The call runs on a thread of its own, because WebRTC's calls can block and the pop-up must never wait.
 */
class RingCall(private val context: Context, private val ring: Ring, private val client: OkHttpClient, private val at: Addresses) : LivePlayer {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("foyer-call").apply { start() }
    private val work = Handler(thread.looper)
    private val tickets = Executors.newSingleThreadExecutor()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(SOUND).build()

    // Main thread only.
    private val video = VideoView(context, ::picture)
    private var events: LivePlayer.Events? = null
    private var live = false
    private var focused = false

    // Call thread only.
    private var engine: Engine? = null
    private var call: Call? = null
    private var audible = false

    override val view get() = video

    /** The video code. Loading it takes a moment. */
    private class Engine(context: Context) {
        val egl: EglBase = EglBase.create()
        val audio: JavaAudioDeviceModule
        val factory: PeerConnectionFactory

        init {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
            audio = JavaAudioDeviceModule.builder(context).setAudioAttributes(SOUND).createAudioDeviceModule()
            factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audio)
                .setVideoDecoderFactory(H264Decoders(egl.eglBaseContext))
                .createPeerConnectionFactory()
        }

        fun close() {
            factory.dispose()
            audio.release()
            egl.release()
        }
    }

    override fun start(camera: String, events: LivePlayer.Events) {
        this.events = events
        // Getting the pass and loading the video code both take a moment, so they run side by side.
        val pass = tickets.submit(Callable { ring.ticket() })
        work.post {
            call?.end()
            val next = Call(camera).also { call = it }
            if (engine == null) engine = Engine(context).also { video.open(it.egl.eglBaseContext) }
            try {
                next.dial(pass.get())
            } catch (e: ExecutionException) {
                next.over("No ticket: ${e.cause}")
            } catch (_: CancellationException) {
                // The pop-up has closed.
            }
        }
    }

    /** Taking the sound pauses whatever was playing. Giving it back lets that carry on. */
    override fun setAudible(audible: Boolean) {
        if (focused == audible) return
        focused = audible
        val manager = context.getSystemService(AudioManager::class.java)
        if (audible) manager.requestAudioFocus(focus) else manager.abandonAudioFocusRequest(focus)
        work.post {
            this.audible = audible
            call?.peer?.setAudioPlayout(audible)
        }
    }

    override fun release() {
        events = null
        setAudible(false)
        tickets.shutdownNow()
        work.post {
            call?.end()
            call = null
            engine?.let { video.close(); it.close() }
            engine = null
            thread.quitSafely()
        }
    }

    private fun picture(aspect: Float) {
        val events = events ?: return
        live = true
        events.onAspect(aspect)
        events.onFirstFrame()
    }

    private fun tellOver() {
        main.post { events?.run { if (live) onEnded() else onFailed() } }
    }

    /** One attempt at a call. Everything in it runs on the call thread. */
    private inner class Call(camera: String) : WebSocketListener() {
        private val doorbell = camera.toLong()
        private val dialog = UUID.randomUUID().toString()
        private var socket: WebSocket? = null
        private var session: String? = null
        private var ended = false
        private var answered = false
        private val early = mutableListOf<IceCandidate>()
        var peer: PeerConnection? = null

        private val ping = object : Runnable {
            override fun run() {
                if (session != null) say("ping")
                work.postDelayed(this, 5_000)
            }
        }

        fun dial(ticket: String) {
            if (ended) return
            val url = at.signal + "?api_version=4.0&auth_type=ring_solutions" +
                "&client_id=ring_site-${UUID.randomUUID()}&token=$ticket"
            socket = client.newWebSocket(Request.Builder().url(url).header("User-Agent", Ring.AGENT).build(), this)
        }

        /** Hangs up quietly, because we're the ones leaving. */
        fun end() {
            if (ended) return
            ended = true
            work.removeCallbacks(ping)
            socket?.send(JSONObject().put("method", "close").put("reason", JSONObject().put("code", 0).put("text", "")).toString())
            socket?.close(1000, null)
            peer?.dispose()
            peer = null
        }

        fun over(why: String) {
            if (ended) return
            Log.w(TAG, "Live view over: $why")
            end()
            tellOver()
        }

        override fun onOpen(webSocket: WebSocket, response: Response) = onCall { offer() }
        override fun onMessage(webSocket: WebSocket, text: String) = onCall { heard(text) }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = onCall { over("Ring hung up ($code $reason)") }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = onCall { over("$t") }

        private fun onCall(block: () -> Unit) {
            work.post { if (!ended) block() }
        }

        private fun offer() {
            val config = PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder(STUN).createIceServer()))
            config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            val peer = engine?.factory?.createPeerConnection(config, Watcher()) ?: return over("No connection")
            this.peer = peer
            peer.setAudioPlayout(audible)
            // Ring expects a two-way offer for sound, but there's no microphone attached to it.
            peer.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV))
            peer.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY))
            peer.createOffer(Sdp { offer ->
                peer.setLocalDescription(Sdp {
                    send("live_view", JSONObject()
                        .put("doorbot_id", doorbell)
                        .put("stream_options", JSONObject().put("audio_enabled", true).put("video_enabled", true))
                        .put("sdp", offer!!.description))
                }, offer)
            }, MediaConstraints())
            work.postDelayed(ping, 5_000)
        }

        private fun heard(text: String) {
            val message = try { JSONObject(text) } catch (_: JSONException) { return }
            val body = message.optJSONObject("body") ?: return
            if (body.optLong("doorbot_id") != doorbell) return
            val from = body.optString("session_id")
            when (val method = message.optString("method")) {
                "session_created", "session_started" -> if (session == null && from.isNotEmpty()) session = from
                else -> if (from.isEmpty() || from == session) when (method) {
                    "sdp" -> peer?.setRemoteDescription(Sdp {
                        answered = true
                        early.forEach { peer?.addIceCandidate(it) }
                        // Without this, Ring stops the video after about a minute.
                        say("activate_session")
                        say("stream_options", JSONObject().put("audio_enabled", true).put("video_enabled", true))
                    }, SessionDescription(SessionDescription.Type.ANSWER, body.optString("sdp")))
                    "ice" -> route(IceCandidate("", body.optInt("mlineindex"), body.optString("ice"))) // Never null: the library crashes.
                    "ping" -> say("pong")
                    "close" -> over("Ring closed it: ${body.opt("reason")}")
                }
            }
        }

        /** Ring sends some of these before its answer, and the library drops any that come too soon. */
        private fun route(candidate: IceCandidate) {
            if (answered) peer?.addIceCandidate(candidate) else early += candidate
        }

        private fun say(method: String, body: JSONObject = JSONObject()) = send(method, body.put("doorbot_id", doorbell).put("session_id", session))

        private fun send(method: String, body: JSONObject) {
            socket?.send(JSONObject().put("method", method).put("dialog_id", dialog).put("body", body).toString())
        }

        private inner class Sdp(private val done: (SessionDescription?) -> Unit) : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) = onCall { done(description) }
            override fun onSetSuccess() = onCall { done(null) }
            override fun onCreateFailure(why: String?) = onCall { over("$why") }
            override fun onSetFailure(why: String?) = onCall { over("$why") }
        }

        private inner class Watcher : PeerConnection.Observer {
            // Ring only knows the call once it has the offer, and these always follow it on the same socket.
            override fun onIceCandidate(candidate: IceCandidate) = onCall {
                send("ice", JSONObject().put("doorbot_id", doorbell).put("ice", candidate.sdp).put("mlineindex", candidate.sdpMLineIndex))
            }
            override fun onTrack(transceiver: RtpTransceiver) {
                (transceiver.receiver.track() as? VideoTrack)?.addSink(video)
            }
            override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
                if (state == PeerConnection.PeerConnectionState.FAILED) onCall { over("Connection failed") }
            }
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(channel: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) = Unit
        }
    }

    private companion object {
        const val TAG = "Foyer"
        val STUN = listOf(
            "stun:stun.kinesisvideo.us-east-1.amazonaws.com:443", "stun:stun.kinesisvideo.us-east-2.amazonaws.com:443",
            "stun:stun.kinesisvideo.us-west-2.amazonaws.com:443", "stun:stun.l.google.com:19302",
        )
        val SOUND: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}
