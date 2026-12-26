package com.hayatayubi.foyer

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Lets the pop-up show over other apps. Google TV has no screen for the usual permission, but it does have
 * one for accessibility services, so this can be turned on from the sofa. It asks for no events and no
 * window content (see res/xml/popup_service.xml), so it can't see what's on screen.
 */
class PopupService : AccessibilityService() {
    override fun onServiceConnected() {
        running = this
        // Also brings Foyer back if the TV had closed it.
        if (Store(this).signIn != null) FoyerService.start(this)
        Status.update { }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        var running: PopupService? = null
            private set
    }
}

fun canPopUp(context: Context): Boolean {
    if (PopupService.running != null || Settings.canDrawOverlays(context)) return true
    val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    return on.split(':').any { ComponentName.unflattenFromString(it) == ComponentName(context, PopupService::class.java) }
}
