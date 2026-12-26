package com.hayatayubi.foyer

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings
import java.io.File

/** Draws the real screens to build/screens, and checks the settings rows work from the remote. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LooksTest {
    private val out = File("build/screens").apply { mkdirs() }
    @Before fun clean() { Status.signedOut = false; Status.connected = true; Status.doorbells = listOf(Doorbell("7", "Front Door")) }
    private fun save(view: View, name: String) {
        view.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1920, 1080)
        val picture = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun popup(name: String, live: Boolean, aspect: Float = 0f) {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val camera = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(BitmapFactory.decodeFile("src/test/resources/door.png"))
        }
        val view = PopupView(activity, camera) { false }
        view.title.text = "Front Door"; view.detail.text = "now"; view.showWaking("Connecting to camera")
        if (live) view.showVideo("Press OK for full screen")
        if (aspect > 0) { view.setVideoAspect(aspect); view.fillScreen("Rang at 11:23") }
        val root = FrameLayout(activity).apply { setBackgroundColor(0xFF1746D8.toInt()) }
        root.addView(view, if (aspect > 0) FrameLayout.LayoutParams(-1, -1) else FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.END))
        save(root, name)
    }
    @Test fun corner() = popup("live", live = true)
    @Test fun waking() = popup("waking", live = false)
    @Test fun full() = popup("full", live = true, aspect = 1f)
    @Test fun fullWide() = popup("full-wide", live = true, aspect = 16 / 9f)

    @Test fun setup() {
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val root = screen.window.decorView
        ShadowSettings.setCanDrawOverlays(false)
        save(root, "setup-1-sign-in")
        MainActivity.attempt = { _, _, _, _, done -> done(RingSignIn.NeedsCode(false)) }
        root.all().filterIsInstance<EditText>().forEach { it.setText("name@example.com") }
        root.button("Sign In").performClick()
        root.all().filterIsInstance<EditText>().single().setText("417"); save(root, "setup-2-code")
        MainActivity.attempt = { _, _, _, _, done -> done(RingSignIn.Done(SignIn("t", "d"))) }
        root.all().filterIsInstance<EditText>().single().setText("417220"); save(root, "setup-3-allow")
        ShadowSettings.setCanDrawOverlays(true); Status.update { }; save(root, "setup-4-ready")
    }

    @Test fun settings() {
        ShadowSettings.setCanDrawOverlays(true)
        val screen = Robolectric.buildActivity(MainActivity::class.java)
        Store(screen.get()).run { signIn = SignIn("t", "d"); setUp = true }
        val root = screen.setup().get().window.decorView
        val row = root.button("Position")
        row.isFocusableInTouchMode = true; row.requestFocus(); save(root, "settings")
        assertEquals("Position, Top Right. Choose which corner the pop-up appears in.", row.contentDescription)
        row.performClick()
        assertEquals(Corner.TopLeft, Store(screen.get()).options.corner)
        assertEquals("Position, Top Left. Choose which corner the pop-up appears in.", row.contentDescription)
    }
}
