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
 * Not the wallpaper yet: the app opens to Landing, says "Not set yet" on the card
 * and offers "Set as wallpaper", which opens the system's set screen for motionwall.
 * Nothing launches by itself, and no UI path leads to the live-wallpaper list.
 */
@RunWith(AndroidJUnit4::class)
class NoAutoChooserTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun notSet_offersSetAsWallpaper_neverTheList() {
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
                rule.onAllNodesWithTextCount("Not set yet") > 0
            }
            sc.onActivity { assertNull("nothing auto-launched", shadowOf(it).nextStartedActivity) }

            assertEquals(0, rule.onAllNodesWithTextCount("Open wallpaper list"))
            rule.onNodeWithText("Set as wallpaper").performScrollTo().performClick()
            rule.waitForIdle()
            sc.onActivity {
                val actions = generateSequence { shadowOf(it).nextStartedActivity }.map { i -> i.action }.toList()
                // Exactly one launch: the system's set screen for motionwall. Never the list.
                assertEquals(listOf(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER), actions)
            }
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}
