package com.hayatayubi.foyer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.View
import java.util.Date

/** Plays one camera's live view. */
interface LivePlayer {
    interface Events {
        fun onFirstFrame()
        fun onAspect(aspect: Float)
        fun onFailed()
        fun onEnded()
    }

    val view: View
    fun start(camera: String, events: Events)
    fun setAudible(audible: Boolean)
    fun release()
}

/** Where the pop-up is put. */
interface PopupHost {
    fun show(view: PopupView, corner: Corner)
    fun expand(view: PopupView)
    fun hide(view: PopupView)
    fun chime()
}

/** Decides what the pop-up does: when it opens, what the remote's buttons do, and when it closes. */
class Popup(
    private val context: Context,
    private val host: PopupHost,
    private val wakeLimitMs: Long = 25_000,
    private val newPlayer: () -> LivePlayer,
) {
    private class Showing(val alert: Alert, val view: PopupView, val player: LivePlayer, var options: Options) {
        val since = SystemClock.uptimeMillis()
        val time: String = DateFormat.getTimeFormat(view.context).format(Date())
        var live = false
        var failed = false
        var tries = 0
        val held = mutableSetOf<Int>()
    }

    private val main = Handler(Looper.getMainLooper())
    private var showing: Showing? = null
    val isShowing get() = showing != null

    fun show(alert: Alert, options: Options) {
        val current = showing
        if (current != null) {
            if (alert.kind == Kind.Motion) return
            if (alert.camera == current.alert.camera && !current.failed) {
                current.options = options
                current.view.detail.text = detail(alert)
                current.view.showWords()
                if (options.sound) host.chime()
                if (current.live && !current.view.isFull) countDown(current, options.seconds)
                return
            }
            dismiss()
        }
        val player = newPlayer()
        lateinit var next: Showing
        next = Showing(alert, PopupView(context, player.view) { key(next, it) }, player, options)
        showing = next
        next.view.title.text = alert.name
        next.view.detail.text = detail(alert)
        next.view.showWaking("Connecting to camera")
        host.show(next.view, options.corner)
        if (options.sound && alert.kind == Kind.Ring) host.chime()
        startVideo(next)
        after(wakeLimitMs) { if (!next.live) fail(next) }
    }

    fun dismiss() {
        val old = showing ?: return
        showing = null
        main.removeCallbacksAndMessages(null)
        old.view.showWords()
        old.player.setAudible(false)
        host.hide(old.view)
        old.player.release()
    }

    private fun detail(alert: Alert) = if (alert.kind == Kind.Motion) "Motion" else "now"

    private fun caption(it: Showing) = when {
        !it.view.isFull -> "Press OK for full screen"
        it.alert.kind == Kind.Motion -> "Motion at ${it.time}"
        else -> "Rang at ${it.time}"
    }

    private fun startVideo(it: Showing) {
        it.tries++
        it.player.start(it.alert.camera, object : LivePlayer.Events {
            override fun onFirstFrame() = current(it) {
                if (it.live) return@current
                it.live = true
                main.removeCallbacksAndMessages(null)
                it.view.showVideo(caption(it))
                if (it.view.isFull) after(FULL_LIMIT_MS, ::dismiss) else countDown(it, it.options.seconds)
            }

            override fun onAspect(aspect: Float) = current(it) { it.view.setVideoAspect(aspect) }

            override fun onFailed() = current(it) {
                when {
                    it.live -> dismiss()
                    it.tries < 2 -> after(RETRY_MS) { startVideo(it) }
                    else -> fail(it)
                }
            }

            override fun onEnded() = if (it.live) current(it, ::dismiss) else onFailed()
        })
    }

    private fun current(it: Showing, block: () -> Unit) {
        if (it === showing && !it.failed) block()
    }

    private fun fail(it: Showing) {
        it.failed = true
        it.view.showWaking("Camera didn't start", busy = false)
        countDown(it, FAILED_SECONDS)
    }

    private fun countDown(it: Showing, seconds: Int) {
        main.removeCallbacksAndMessages(null)
        val ms = seconds * 1000L
        after(ms, ::dismiss)
        if (it.live && !it.view.isFull) after(WORDS_MS) { it.view.fadeWords() }
    }

    private fun after(ms: Long, block: () -> Unit) {
        main.postDelayed(block, ms)
    }

    /** Acts when a button is let go, and only if it went down on the pop-up, so nothing leaks through. */
    private fun key(it: Showing, event: KeyEvent): Boolean {
        val action = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { -> if (!it.view.isFull) expand(it) }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> ::dismiss
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
                { -> if (!it.view.isFull) dismiss() }
            else -> return false
        }
        if (it !== showing) return true
        if (event.action == KeyEvent.ACTION_DOWN) {
            // Someone may be mid-press when the pop-up lands. Don't take that press for an answer.
            if (event.repeatCount == 0 && SystemClock.uptimeMillis() - it.since >= SETTLE_MS) it.held += event.keyCode
        } else if (event.action == KeyEvent.ACTION_UP && it.held.remove(event.keyCode) && !event.isCanceled) {
            action()
        }
        return true
    }

    private fun expand(it: Showing) {
        if (it.failed) return dismiss()
        if (it.live) {
            main.removeCallbacksAndMessages(null)
            after(FULL_LIMIT_MS, ::dismiss)
        }
        it.view.fillScreen("")
        if (it.live) it.view.showVideo(caption(it))
        host.expand(it.view)
        it.player.setAudible(true)
    }

    private companion object {
        const val SETTLE_MS = 600L
        const val RETRY_MS = 800L
        const val WORDS_MS = 5_000L
        const val FAILED_SECONDS = 8

        // Live view drains a battery doorbell, so it never runs on in an empty room.
        const val FULL_LIMIT_MS = 180_000L
    }
}
