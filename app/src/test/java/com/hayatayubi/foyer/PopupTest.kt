package com.hayatayubi.foyer

import android.animation.ValueAnimator
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

import java.time.Duration

class FakePlayer(context: Context) : LivePlayer {
    lateinit var events: LivePlayer.Events
    var starts = 0; var loud = false; var released = false
    override val view = View(context)
    override fun start(camera: String, events: LivePlayer.Events) { starts++; this.events = events }
    override fun setAudible(audible: Boolean) { loud = audible }
    override fun release() { released = true }
}

class FakeWindow : PopupHost {
    var view: PopupView? = null; var full = false; var chimes = 0
    override fun show(view: PopupView, corner: Corner) { this.view = view; full = false }
    override fun expand(view: PopupView) { full = true }
    override fun hide(view: PopupView) { this.view = null }
    override fun chime() { chimes++ }
}

@RunWith(RobolectricTestRunner::class)
class PopupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val window = FakeWindow()
    private val players = mutableListOf<FakePlayer>()
    private val popup = Popup(context, window) { FakePlayer(context).also(players::add) }
    private val ring = Alert(Kind.Ring, "7", "Front door", test = false)
    private val options = Options(seconds = 30)
    private val player get() = players.last()

    // Otherwise the timer bar's own animation frames push the pretend clock forward as well.
    @Before fun stillAnimations() { ValueAnimator::class.java.getMethod("setDurationScale", Float::class.java).invoke(null, 0f) }

    private fun pass(seconds: Double) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis((seconds * 1000).toLong()))
    private fun press(key: Int): Boolean {
        val view = window.view!!
        val down = view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return down
    }
    private fun live() { popup.show(ring, options); pass(1.0); player.events.onFirstFrame() }

    @Test fun aRingShowsAtOnceWhileTheCameraWakes() {
        popup.show(ring, options)
        assertEquals("Front door", window.view!!.title.text); assertEquals("Connecting to camera", window.view!!.hint.text)
        assertEquals(View.VISIBLE, window.view!!.spinner.visibility); assertEquals(View.GONE, window.view!!.livePill.visibility)
        assertEquals(1, window.chimes); assertEquals(1, player.starts)
    }
    @Test fun theVideoIsCoveredNotHiddenWhileItStarts() {
        // Android gives a hidden TextureView no surface, so the first picture would never come.
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val video = View(activity); val view = PopupView(activity, video) { false }
        activity.setContentView(view); view.showWaking("Connecting to camera")
        assertTrue(video.isShown); assertTrue(view.cover.isShown)
        view.showVideo(""); assertFalse(view.cover.isShown)
    }
    @Test fun videoReplacesTheWakingScreen() {
        live(); assertEquals(View.GONE, window.view!!.spinner.visibility); assertEquals(View.VISIBLE, window.view!!.livePill.visibility)
    }
    @Test fun theCountdownStartsOnlyWhenVideoDoes() {
        popup.show(ring, options); pass(11.0); player.events.onFirstFrame()
        pass(29.0); assertTrue(popup.isShowing)
        pass(2.0); assertFalse(popup.isShowing); assertTrue(player.released)
    }
    @Test fun backDismisses() { live(); assertTrue(press(KeyEvent.KEYCODE_BACK)); assertFalse(popup.isShowing) }
    @Test fun arrowsGiveTheRemoteBack() { live(); press(KeyEvent.KEYCODE_DPAD_LEFT); assertFalse(popup.isShowing) }
    @Test fun volumeKeysStillReachTheTv() { live(); assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP)); assertTrue(popup.isShowing) }
    @Test fun okOpensFullScreenWithSoundAndNoCountdown() {
        live(); press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(window.full); assertTrue(player.loud); assertEquals(1, player.starts)
        pass(60.0); assertTrue(popup.isShowing)
        press(KeyEvent.KEYCODE_BACK); assertFalse(popup.isShowing); assertFalse(player.loud)
    }
    @Test fun okWhileTheCameraIsWakingStaysOpenOnceVideoStarts() {
        popup.show(ring, options); pass(1.0); press(KeyEvent.KEYCODE_DPAD_CENTER); player.events.onFirstFrame()
        pass(60.0); assertTrue(popup.isShowing)
    }
    @Test fun fullScreenClosesInTheEndToSaveTheDoorbellsBattery() {
        live(); press(KeyEvent.KEYCODE_DPAD_CENTER); pass(181.0); assertFalse(popup.isShowing)
    }
    @Test fun aButtonAlreadyBeingPressedIsNotTakenForThePopup() {
        popup.show(ring, options); pass(0.2); press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(window.full); assertTrue(popup.isShowing)
    }
    @Test fun aReleaseFromBeforeThePopupIsIgnored() {
        live(); window.view!!.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)); assertTrue(popup.isShowing)
    }
    @Test fun aSecondRingRestartsTheCountdownButNotTheVideo() {
        live(); pass(20.0); popup.show(ring, options); pass(20.0)
        assertTrue(popup.isShowing); assertEquals(2, window.chimes); assertEquals(1, player.starts)
    }
    @Test fun motionDoesNotInterruptARing() {
        live(); popup.show(ring.copy(kind = Kind.Motion), options)
        assertEquals(1, window.chimes); assertEquals("now", window.view!!.detail.text)
    }
    @Test fun aRingFromAnotherDoorReplacesThePopup() {
        live(); popup.show(ring.copy(camera = "8", name = "Side gate"), options)
        assertEquals("Side gate", window.view!!.title.text); assertTrue(players.first().released); assertFalse(player.released)
    }
    @Test fun noChimeWhenSoundIsOff() { popup.show(ring, options.copy(sound = false)); assertEquals(0, window.chimes) }
    @Test fun videoThatFailsIsTriedOnceMoreThenExplained() {
        popup.show(ring, options); player.events.onFailed(); pass(1.0)
        assertEquals(2, player.starts); player.events.onFailed()
        assertEquals("Camera didn't start", window.view!!.hint.text)
        pass(7.0); assertTrue(popup.isShowing); pass(2.0); assertFalse(popup.isShowing)
    }
    @Test fun aCameraThatNeverAnswersIsExplained() { popup.show(ring, options); pass(26.0); assertEquals("Camera didn't start", window.view!!.hint.text) }
    @Test fun fullScreenShowsTheWholePictureHoweverItIsShaped() {
        val video = View(context)
        val view = PopupView(context, video) { false }
        fun size() { view.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)); view.layout(0, 0, 1920, 1080) }
        view.setVideoAspect(1f); view.fillScreen(""); size()
        assertEquals(1080 to 1080, video.width to video.height)
        assertTrue("a square picture leaves room for the words", video.left > 600)
        view.setVideoAspect(2f); size()
        assertEquals(1920 to 960, video.width to video.height)
    }
    @Test fun theWordsFadeSoThePictureIsClear() {
        live(); assertEquals(1f, window.view!!.words.alpha); pass(6.0); assertEquals(0f, window.view!!.words.alpha)
        popup.show(ring, options); assertEquals(1f, window.view!!.words.alpha)
    }
    @Test fun fullScreenSaysWhenItRangAndKeepsTheWords() {
        live(); press(KeyEvent.KEYCODE_DPAD_CENTER); pass(10.0)
        assertTrue(window.view!!.hint.text.startsWith("Rang at ")); assertEquals(1f, window.view!!.words.alpha)
    }
    @Test fun wordsAreStillThereAfterGoingFullScreenLate() {
        live(); pass(10.0); press(KeyEvent.KEYCODE_DPAD_CENTER); assertEquals(1f, window.view!!.words.alpha)
    }
    @Test fun goingFullScreenNeverTakesTheVideoOffTheScreen() {
        val video = View(context); var detached = 0
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val view = PopupView(activity, video) { false }
        activity.setContentView(view)
        video.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { detached++ }
        })
        view.fillScreen(""); assertEquals(0, detached); assertTrue(video.isAttachedToWindow)
    }
    @Test fun itClosesWhenTheLiveViewEnds() { live(); press(KeyEvent.KEYCODE_DPAD_CENTER); player.events.onEnded(); assertFalse(popup.isShowing) }
}
