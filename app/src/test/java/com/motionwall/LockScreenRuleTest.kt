package com.motionwall

import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.EditStore
import com.motionwall.ui.MotionwallApp
import com.motionwall.ui.MotionwallTheme
import com.motionwall.wallpaper.LockScreenWriter
import com.motionwall.wallpaper.WallpaperApply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/**
 * The lock-screen rule: with "Where it plays" = Home screen (the default),
 * nothing in the app writes to the lock screen: not on open, not on an edit,
 * not on settings changes. Only the explicit, confirmed Settings action does.
 */
@RunWith(AndroidJUnit4::class)
class LockScreenRuleTest {
    @get:Rule val rule = createEmptyComposeRule()

    private class FakeWriter : LockScreenWriter {
        var stills = 0
        var pictures = 0
        override fun putVideoStill(edit: Edit, settings: AppSettings, done: (Boolean) -> Unit) { stills++; done(true) }
        override fun putPicture(uri: Uri, done: (Boolean) -> Unit) { pictures++; done(true) }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val writer = FakeWriter()

    private fun assertLockScreenUntouched() {
        assertEquals("lock writes", 0, writer.stills + writer.pictures)
        assertNull("no lock bitmap", shadowOf(WallpaperManager.getInstance(context)).getBitmap(WallpaperManager.FLAG_LOCK))
    }

    private fun openSettings() {
        rule.onNodeWithContentDescription("Open menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Settings").performClick()
        rule.waitForIdle()
    }

    @Test fun homeScreenDefault_neverTouchesTheLockScreen() {
        // motionwall is the active live wallpaper: the case where the old automatic sync wrote the lock screen.
        shadowOf(context as android.app.Application).grantPermissions("android.permission.SET_WALLPAPER_COMPONENT")
        WallpaperManager::class.java.getMethod("setWallpaperComponent", ComponentName::class.java)
            .invoke(WallpaperManager.getInstance(context), WallpaperApply.component(context))
        assertTrue("motionwall active", WallpaperApply.isActive(context))
        val clip = Uri.parse("content://motionwall.test/clip")
        context.contentResolver.takePersistableUriPermission(clip, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        EditStore(context).save(Edit(clip.toString(), trimStartMs = 1_000, trimEndMs = 4_000))
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { it.setContent { MotionwallTheme { MotionwallApp(lockWriter = writer) } } }
            rule.mainClock.advanceTimeBy(5_000)  // splash, landing, any debounce that used to exist
            rule.waitForIdle()
            assertLockScreenUntouched()          // app open

            openSettings()
            rule.onNodeWithText("Home and lock screen").performScrollTo().performClick()
            rule.onNodeWithText("Home screen only").performClick()
            rule.onNodeWithContentDescription("Pause on low battery").performScrollTo().performClick()
            rule.mainClock.advanceTimeBy(5_000)
            rule.waitForIdle()
            assertLockScreenUntouched()          // settings changes, including Where it plays

            // The explicit action asks first; cancelling changes nothing.
            rule.onNodeWithText("Put a still of this video on the lock screen").performScrollTo().performClick()
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            ShadowLooper.idleMainLooper()
            assertLockScreenUntouched()

            // Confirmed: exactly one write.
            rule.onNodeWithText("Put a still of this video on the lock screen").performClick()
            ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            ShadowLooper.idleMainLooper()
            assertEquals(1, writer.stills)
            assertEquals(0, writer.pictures)
        }
    }
}
