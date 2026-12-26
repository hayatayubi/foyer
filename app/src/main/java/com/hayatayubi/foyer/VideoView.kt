package com.hayatayubi.foyer

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/**
 * Draws live video straight from the TV's video chip. A TextureView, so the card's round corners apply.
 * [onPicture] is called on the main thread, once the first picture is really on screen.
 */
class VideoView(context: Context, private val onPicture: (aspect: Float) -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener, VideoSink {
    private val renderer = EglRenderer("foyer")
    @Volatile private var aspect = 0f
    private var shown = 0f

    init {
        surfaceTextureListener = this
    }

    // The renderer has its own thread, and copes with these coming before or after the view has a surface.
    fun open(egl: EglBase.Context) = renderer.init(egl, EglBase.CONFIG_PLAIN, GlRectDrawer())
    fun close() = renderer.release()

    override fun onFrame(frame: VideoFrame) {
        aspect = frame.rotatedWidth / frame.rotatedHeight.toFloat()
        renderer.onFrame(frame)
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
        if (aspect == shown) return
        shown = aspect
        onPicture(shown)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        renderer.setLayoutAspectRatio(width / height.toFloat())
        renderer.createEglSurface(surface)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) =
        renderer.setLayoutAspectRatio(width / height.toFloat())

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        // The surface has to outlive the last frame drawn on it.
        renderer.releaseEglSurface { surface.release() }
        return false
    }
}
