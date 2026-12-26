package com.hayatayubi.foyer

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun startsWithTheSettingsFromTheDesign() =
        assertEquals(Options(Corner.TopRight, 30, sound = true, motion = false, quiet = QuietHours(23 * 60, 7 * 60)), Store(context).options)

    @Test fun keepsChanges() {
        val changed = Options(Corner.BottomLeft, 60, sound = false, motion = true, quiet = null)
        Store(context).options = changed
        assertEquals(changed, Store(context).options)
    }

    @Test fun remembersTheSignIn() {
        assertNull(Store(context).signIn)
        Store(context).signIn = SignIn("token", "my-tv")
        assertEquals(SignIn("token", "my-tv"), Store(context).signIn)
    }
    @Test fun keepsTheSignInFromWhenTheAppWasCalledDoorbell() {
        assertEquals("com.hayatayubi.doorbell", context.packageName)
        context.getSharedPreferences("doorbell", Context.MODE_PRIVATE).edit()
            .putString("token", "old").putString("device", "my-tv").putString("corner", "BottomLeft").commit()
        assertEquals(SignIn("old", "my-tv"), Store(context).signIn)
        assertEquals(Corner.BottomLeft, Store(context).options.corner)
    }
    @Test fun remembersThePushIdentity() {
        assertNull(Store(context).push)
        val push = PushIdentity("1", "2", PushKeys("a", "b", "c"), "fcm")
        Store(context).push = push
        assertEquals(push, Store(context).push)
    }
}
