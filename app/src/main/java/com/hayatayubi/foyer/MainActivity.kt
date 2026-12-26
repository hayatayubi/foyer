package com.hayatayubi.foyer

import android.app.Activity
import android.os.Bundle
import android.view.View
import okhttp3.OkHttpClient
import java.util.UUID
import kotlin.concurrent.thread

/** The app's one window: sign in, allow pop-ups, then settings. */
class MainActivity : Activity() {
    private enum class Step { SignIn, Code, Allow, Ready, Settings }

    lateinit var store: Store
        private set
    private var step: Step? = null
    private var refreshers = mutableListOf<() -> Unit>()

    // Only held while signing in. Never written anywhere.
    private var email = ""
    private var password = ""
    private var code: RingSignIn.NeedsCode? = null
    private val device by lazy { UUID.randomUUID().toString() }
    val signIn by lazy { RingSignIn(OkHttpClient(), addresses(this).oauth, device) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        if (store.signIn != null) FoyerService.start(this)
    }

    override fun onResume() {
        super.onResume()
        Status.onChange = ::refresh
        refresh()
    }

    override fun onPause() {
        Status.onChange = null
        super.onPause()
    }

    @Deprecated("The newer way starts at Android 13")
    override fun onBackPressed() {
        if (step == Step.Code) {
            code = null
            password = ""
            refresh()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    /** Shows whichever step comes next, and brings what's on it up to date. */
    private fun refresh() {
        val next = when {
            code != null -> Step.Code
            store.signIn == null || Status.signedOut -> Step.SignIn
            !canPopUp(this) -> Step.Allow
            !store.setUp -> Step.Ready
            else -> Step.Settings
        }
        if (next != step) {
            step = next
            refreshers = mutableListOf()
            setContentView(when (next) {
                Step.SignIn -> signInScreen(email, ::start)
                Step.Code -> codeScreen(code!!.fromApp, ::finish)
                Step.Allow -> allowScreen()
                Step.Ready -> readyScreen { store.setUp = true; refresh() }
                Step.Settings -> settingsScreen(::signOut)
            })
        }
        refreshers.forEach { it() }
    }

    /** Runs now, and again whenever something changes. */
    fun <T : View> T.live(update: T.() -> Unit): T = also { refreshers += { update() } }

    private fun start(email: String, password: String, tell: (String) -> Unit) {
        this.email = email
        this.password = password
        attempt(this, email, password, "") { answered(it, tell) }
    }

    private fun finish(code: String, tell: (String) -> Unit) = attempt(this, email, password, code) { answered(it, tell) }

    private fun answered(result: RingSignIn.Result, tell: (String) -> Unit) {
        when (result) {
            is RingSignIn.Done -> {
                store.signIn = result.signIn
                password = ""
                code = null
                Status.signedOut = false
                FoyerService.start(this)
                refresh()
            }
            is RingSignIn.NeedsCode -> if (step == Step.Code) tell("Ring has sent a new code.") else { code = result; refresh() }
            RingSignIn.WrongPassword -> tell("Ring didn’t accept that email or password.")
            RingSignIn.WrongCode -> tell("That code didn’t work. Check it, or send a new one.")
            RingSignIn.TooMany -> tell("Too many tries. Wait a few minutes, then try again.")
            RingSignIn.Offline -> tell("Can’t reach Ring. Check the TV’s internet, then try again.")
        }
    }

    private fun signOut() {
        store.signIn = null
        store.push = null
        FoyerService.stop(this)
        Status.update { signedOut = false; connected = false; doorbells = emptyList(); lastRing = 0 }
        refresh()
    }

    companion object {
        /** Asks Ring in the background and answers on the main thread. Tests replace it. */
        var attempt: (MainActivity, String, String, String, (RingSignIn.Result) -> Unit) -> Unit = { screen, email, password, code, done ->
            thread {
                val result = screen.signIn.attempt(email, password, code)
                screen.runOnUiThread { if (!screen.isDestroyed) done(result) }
            }
        }
    }
}
