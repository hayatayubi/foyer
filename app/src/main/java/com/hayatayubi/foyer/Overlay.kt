package com.hayatayubi.foyer

import android.content.Context
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/** Puts the pop-up in its own window, above whatever app is on. */
class Overlay(private val context: Context) : PopupHost {
    // Which permission the TV gave decides how the window is opened, and it can change between rings.
    private var windows = context.getSystemService(WindowManager::class.java)
    private var type = LayoutParams.TYPE_APPLICATION_OVERLAY

    @Suppress("DEPRECATION") // The newer way needs an activity, and the pop-up has none.
    private val awake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "foyer:popup")

    override fun show(view: PopupView, corner: Corner) {
        // Ends the screensaver, which would cover the pop-up.
        awake.acquire(5_000)
        val helper = PopupService.running
        windows = (helper ?: context).getSystemService(WindowManager::class.java)
        type = if (helper != null) LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else LayoutParams.TYPE_APPLICATION_OVERLAY
        val right = corner == Corner.TopRight || corner == Corner.BottomRight
        windows.addView(view, params(LayoutParams.WRAP_CONTENT).apply {
            gravity = (if (right) Gravity.RIGHT else Gravity.LEFT) or
                (if (corner == Corner.TopRight || corner == Corner.TopLeft) Gravity.TOP else Gravity.BOTTOM)
        })
        view.requestFocus()
        view.alpha = 0f
        view.translationX = context.px(if (right) 54 else -54).toFloat()
        view.animate().alpha(1f).translationX(0f).setDuration(220).start()
    }

    override fun expand(view: PopupView) {
        view.animate().cancel()
        view.alpha = 1f
        view.translationX = 0f
        windows.updateViewLayout(view, params(LayoutParams.MATCH_PARENT))
        view.requestFocus()
    }

    override fun hide(view: PopupView) {
        // Turning the permission off takes the window away by itself.
        if (view.isAttachedToWindow) runCatching { windows.removeViewImmediate(view) }
    }

    override fun chime() {
        val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        MediaPlayer.create(context, R.raw.chime, sound, AudioManager.AUDIO_SESSION_ID_GENERATE)?.run {
            setOnCompletionListener { release() }
            start()
        }
    }

    private fun params(size: Int) = LayoutParams(
        size, size, type,
        LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_HARDWARE_ACCELERATED or LayoutParams.FLAG_KEEP_SCREEN_ON or
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply { title = "Foyer" }
}
