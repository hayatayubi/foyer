package com.hayatayubi.foyer

import android.content.Context
import android.provider.Settings
import java.net.Socket

/** `adb shell settings put global foyer_fake 10.0.2.2` points a debug build at tools/fake-ring.mjs. */
fun addresses(context: Context): Addresses {
    val host = Settings.Global.getString(context.contentResolver, "foyer_fake")?.takeIf { it.isNotBlank() } ?: return Addresses()
    val web = "http://$host:8790"
    return Addresses("$web/oauth", "$web/api/", "$web/ticket", "$web/ws", { Socket(host, 8791) }, wakeLimitMs = 240_000) {
        // The fake needs the keys to encrypt its alerts, so they travel as the push token.
        PushKeys.create().let { PushIdentity("1", "1", it, "${it.publicKey}.${it.authSecret}") }
    }
}
