package com.hayatayubi.foyer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts listening again after the TV restarts or the app updates. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in STARTS && Store(context).signIn != null) FoyerService.start(context)
    }

    private companion object {
        val STARTS = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
    }
}
