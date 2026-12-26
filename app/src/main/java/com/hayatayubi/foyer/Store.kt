package com.hayatayubi.foyer

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** The Ring sign-in: the current token, and the ID Ring knows this TV by. */
data class SignIn(val token: String, val device: String) {
    // Keeps the token out of logs.
    override fun toString() = "SignIn"
}

/** Everything the app remembers, in its own private storage. */
class Store(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("doorbell", Context.MODE_PRIVATE)

    // Each token works once, so losing a new one means signing in again. Saved before anything else happens.
    var signIn: SignIn?
        get() = both("token", "device") { token, device -> SignIn(token, device) }
        set(value) = prefs.edit(commit = true) { putString("token", value?.token); putString("device", value?.device) }

    var push: PushIdentity?
        get() = both("pushId", "pushSecret") { id, secret ->
            PushIdentity(id, secret, PushKeys(text("pushPrivate"), text("pushPublic"), text("pushAuth")), text("pushToken"))
        }
        set(value) = prefs.edit {
            putString("pushId", value?.androidId)
            putString("pushSecret", value?.securityToken)
            putString("pushPrivate", value?.keys?.privateKey)
            putString("pushPublic", value?.keys?.publicKey)
            putString("pushAuth", value?.keys?.authSecret)
            putString("pushToken", value?.token)
        }

    /** Whether the "You're all set" screen has been seen. */
    var setUp: Boolean
        get() = prefs.getBoolean("setUp", false)
        set(value) = prefs.edit { putBoolean("setUp", value) }

    var options: Options
        get() = Options(
            corner = Corner.entries.find { it.name == prefs.getString("corner", null) } ?: Corner.TopRight,
            seconds = prefs.getInt("seconds", 30),
            sound = prefs.getBoolean("sound", true),
            motion = prefs.getBoolean("motion", false),
            quiet = prefs.getInt("quietFrom", 23 * 60).takeIf { it >= 0 }?.let { QuietHours(it, prefs.getInt("quietUntil", 7 * 60)) },
        )
        set(value) = prefs.edit {
            putString("corner", value.corner.name)
            putInt("seconds", value.seconds)
            putBoolean("sound", value.sound)
            putBoolean("motion", value.motion)
            putInt("quietFrom", value.quiet?.from ?: -1)
            putInt("quietUntil", value.quiet?.until ?: -1)
        }

    private fun text(name: String) = prefs.getString(name, null).orEmpty()

    private fun <T> both(first: String, second: String, make: (String, String) -> T): T? {
        val a = prefs.getString(first, null) ?: return null
        val b = prefs.getString(second, null) ?: return null
        return make(a, b)
    }
}
