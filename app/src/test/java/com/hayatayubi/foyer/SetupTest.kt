package com.hayatayubi.foyer

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSettings

fun View.all(): List<View> = listOf(this) + ((this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } } ?: emptyList())
fun View.shows(words: String) = all().any { it is TextView && it.isShown && words in it.text }
fun View.button(words: String): View = all().filterIsInstance<TextView>().first { it.isShown && it.text.toString() == words }.let { t -> generateSequence<View>(t) { it.parent as? View }.first { it.isClickable } }

@RunWith(RobolectricTestRunner::class)
class SetupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val asked = mutableListOf<Triple<String, String, String>>()
    private var answer: RingSignIn.Result = RingSignIn.Offline

    @Before fun start() {
        ShadowSettings.setCanDrawOverlays(false)
        Status.signedOut = false; Status.connected = false; Status.doorbells = emptyList()
        MainActivity.attempt = { _, email, password, code, done -> asked += Triple(email, password, code); done(answer) }
    }
    private fun allow() = Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        "com.other/.Thing:" + ComponentName(context, PopupService::class.java).flattenToString())
    private fun open() = Robolectric.buildActivity(MainActivity::class.java).setup()
    private val MainActivity.root get() = window.decorView
    private fun MainActivity.type(vararg words: String) = root.all().filterIsInstance<EditText>().zip(words).forEach { (box, w) -> box.setText(w) }

    @Test fun startsAtTheSignInAndSaysItIsUnofficial() {
        val screen = open().get()
        assertTrue(screen.root.shows("Sign In to Ring")); assertTrue(screen.root.shows("isn’t made or approved by Ring"))
    }
    @Test fun signingInWithACode() {
        val screen = open().get()
        answer = RingSignIn.NeedsCode(fromApp = false)
        screen.type("me@example.com", "pw"); screen.root.button("Sign In").performClick()
        assertTrue(screen.root.shows("Enter Your Code"))
        answer = RingSignIn.Done(SignIn("R", "tv"))
        screen.type("417220")
        assertEquals(listOf(Triple("me@example.com", "pw", ""), Triple("me@example.com", "pw", "417220")), asked)
        assertEquals("R", Store(context).signIn?.token)
        assertTrue(screen.root.shows("Allow Pop-Ups"))
        assertNotNull(shadowOf(screen).nextStartedService)
    }
    @Test fun aWrongPasswordIsExplained() {
        val screen = open().get(); answer = RingSignIn.WrongPassword
        screen.type("a@b.c", "pw"); screen.root.button("Sign In").performClick()
        assertTrue(screen.root.shows("email or password")); assertNull(Store(context).signIn)
    }
    @Test fun aWrongCodeClearsTheBoxesForAnotherGo() {
        val screen = open().get(); answer = RingSignIn.NeedsCode(false)
        screen.type("a@b.c", "pw"); screen.root.button("Sign In").performClick()
        answer = RingSignIn.WrongCode; screen.type("111111")
        assertTrue(screen.root.shows("didn’t work")); assertEquals("", screen.root.all().filterIsInstance<EditText>().single().text.toString())
    }
    @Test fun enterOnARealKeyboardSignsIn() {
        val screen = open().get(); screen.type("a@b.c", "pw")
        val box = screen.root.all().filterIsInstance<EditText>().last(); box.requestFocus()
        box.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER))
        assertEquals(1, asked.size)
    }
    @Test fun nothingIsSentUntilBothBoxesAreFilled() {
        val screen = open().get(); screen.type("a@b.c", ""); screen.root.button("Sign In").performClick(); assertTrue(asked.isEmpty())
    }
    @Test fun backFromTheCodeReturnsToTheSignIn() {
        val screen = open().get(); answer = RingSignIn.NeedsCode(false)
        screen.type("a@b.c", "pw"); screen.root.button("Sign In").performClick()
        @Suppress("DEPRECATION") screen.onBackPressed(); assertTrue(screen.root.shows("Sign In to Ring")); assertFalse(screen.isFinishing)
    }
    @Test fun allowingPopupsOnTheTvFinishesSetup() {
        Store(context).signIn = SignIn("t", "d")
        val screen = open(); assertTrue(screen.get().root.shows("Allow Pop-Ups"))
        screen.get().root.button("Open Settings").performClick()
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(screen.get()).let { s -> generateSequence { s.nextStartedActivity }.first().action })
        screen.pause(); allow(); screen.resume()
        assertTrue(screen.get().root.shows("You’re All Set"))
        screen.get().root.button("Done").performClick(); assertTrue(screen.get().root.shows("Position"))
        assertTrue(open().get().root.shows("Position"))
    }
    @Test fun theOlderPermissionCountsToo() {
        Store(context).signIn = SignIn("t", "d"); assertFalse(canPopUp(context))
        ShadowSettings.setCanDrawOverlays(true); assertTrue(canPopUp(context))
    }
    @Test fun signingOutTakesTwoPressesAndForgetsTheAccount() {
        allow(); Store(context).signIn = SignIn("t", "d"); Store(context).setUp = true
        val screen = open().get()
        screen.root.button("Sign Out").performClick(); assertNotNull(Store(context).signIn)
        screen.root.button("Press Again").performClick(); assertNull(Store(context).signIn); assertNull(Store(context).push)
        assertTrue(screen.root.shows("Sign In to Ring"))
    }
    @Test fun ringEndingTheSignInAsksForItAgain() {
        allow(); Store(context).signIn = SignIn("t", "d"); Store(context).setUp = true
        val screen = open().get(); assertTrue(screen.root.shows("Position"))
        Status.update { signedOut = true }; assertTrue(screen.root.shows("Sign In to Ring"))
    }
}
