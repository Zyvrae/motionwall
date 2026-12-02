package com.motionwall

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.motionwall.ui.SPLASH_FADE_MS
import com.motionwall.ui.SPLASH_HOLD_MS
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test for the splash hang: the app must get from the splash to
 * Landing on a fixed timeline, whatever the system animation scale is.
 * Launches the real MainActivity under Robolectric (no emulator needed).
 */
@RunWith(AndroidJUnit4::class)
class SplashTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    @Test
    fun reachesLanding_withSystemAnimationsOff() = splashAdvances(animatorScale = 0f)

    @Test
    fun reachesLanding_withSystemAnimationsOn() = splashAdvances(animatorScale = 1f)

    private fun splashAdvances(animatorScale: Float) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, animatorScale)

        // Drive time by hand so the test proves the timeline, not luck.
        rule.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.mainClock.advanceTimeByFrame()

            // Splash is up, with the wordmark and tagline.
            rule.onNodeWithTag("splash").assertExists()
            rule.onNodeWithText("live video wallpapers").assertExists()

            // Still holding just before the hold time.
            rule.mainClock.advanceTimeBy(SPLASH_HOLD_MS - 100)
            rule.onNodeWithTag("splash").assertExists()

            // Past hold + fade + margin: splash is gone and Landing is usable.
            rule.mainClock.advanceTimeBy(100 + SPLASH_FADE_MS + 200)
            rule.onNodeWithTag("splash").assertDoesNotExist()
            rule.onNodeWithText("Choose a video").assertIsDisplayed()
            rule.onNodeWithText("Live wallpapers.").assertIsDisplayed()
            // v5: How it works / Settings are drawer-only, not cards on Landing.
            rule.onNodeWithText("Learn and tune").assertDoesNotExist()
        }
    }
}
