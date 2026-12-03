package com.motionwall

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.motionwall.edit.Edit
import com.motionwall.edit.EditStore
import com.motionwall.ui.MotionwallApp
import com.motionwall.ui.MotionwallTheme
import com.motionwall.wallpaper.WallpaperApply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * Not the wallpaper yet: the app opens to Landing, says so on the card, and offers
 * "Open wallpaper list", but never launches the list (or anything else) by itself.
 */
@RunWith(AndroidJUnit4::class)
class NoAutoChooserTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun listOpensOnlyOnTap() {
        assertFalse(WallpaperApply.isActive(context))
        val clip = Uri.parse("content://motionwall.test/clip")
        context.contentResolver.takePersistableUriPermission(clip, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        EditStore(context).save(Edit(clip.toString()))
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { it.setContent { MotionwallTheme { MotionwallApp() } } }
            rule.mainClock.advanceTimeBy(5_000)
            rule.waitForIdle()
            // The live status ticker runs on a background thread: let it land.
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTextCount("Not set as your wallpaper yet") > 0
            }
            sc.onActivity { assertNull("nothing auto-launched", shadowOf(it).nextStartedActivity) }

            rule.onNodeWithText("Open wallpaper list").performScrollTo().performClick()
            rule.waitForIdle()
            sc.onActivity {
                val started = shadowOf(it).nextStartedActivityForResult?.intent
                assertEquals(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER, started?.action)
            }
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
