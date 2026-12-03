package com.motionwall

import com.motionwall.wallpaper.Conditions
import com.motionwall.wallpaper.Placement
import com.motionwall.wallpaper.PlayPolicy
import com.motionwall.wallpaper.SetAction
import com.motionwall.wallpaper.Show
import com.motionwall.wallpaper.StillReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The play decision has no lock-screen rule: it plays wherever the system shows it. */
class PlayPolicyTest {
    private val ok = Conditions(
        hasVideo = true, pauseOnLowBattery = true, batteryLow = false, powerSave = false, userPaused = false,
    )
    private val homeOnly = Placement(active = true, wantsLock = false, lockShowsUs = null)
    private val homeAndLock = Placement(active = true, wantsLock = true, lockShowsUs = true)

    @Test fun playsWhenNothingStopsIt() = assertEquals(Show.Live, PlayPolicy.decide(ok))

    @Test fun noVideoShowsStill() = assertEquals(Show.Still, PlayPolicy.decide(ok.copy(hasVideo = false)))

    @Test fun hotPausesOnlyWhenEnabled() {
        assertEquals(StillReason.Hot, PlayPolicy.reason(ok.copy(pauseWhenHot = true, hot = true)))
        assertEquals(Show.Live, PlayPolicy.decide(ok.copy(pauseWhenHot = false, hot = true)))
        assertEquals("Paused · cooling down", PlayPolicy.cardStatus(ok.copy(pauseWhenHot = true, hot = true), homeOnly))
    }

    @Test fun thermalHysteresis() {
        // NONE 0, LIGHT 1, MODERATE 2, SEVERE 3, CRITICAL 4, EMERGENCY 5, SHUTDOWN 6
        assertFalse(PlayPolicy.hot(false, 0))
        assertFalse(PlayPolicy.hot(false, 2))
        assertTrue(PlayPolicy.hot(false, 3))
        assertTrue(PlayPolicy.hot(false, 6))
        assertFalse(PlayPolicy.hot(true, 2)) // cooled to MODERATE: play again
        assertFalse(PlayPolicy.hot(true, 0))
        assertTrue(PlayPolicy.hot(true, 4))
    }

    @Test fun lowBatteryOrSaverIsStillOnlyWhenEnabled() {
        assertEquals(Show.Still, PlayPolicy.decide(ok.copy(batteryLow = true)))
        assertEquals(Show.Still, PlayPolicy.decide(ok.copy(powerSave = true)))
        assertEquals(Show.Live, PlayPolicy.decide(ok.copy(batteryLow = true, powerSave = true, pauseOnLowBattery = false)))
    }

    @Test fun userPauseStops() = assertEquals(Show.Still, PlayPolicy.decide(ok.copy(userPaused = true)))

    @Test fun batteryThreshold() {
        assertTrue(PlayPolicy.isBatteryLow(15, 100, plugged = false))
        assertFalse(PlayPolicy.isBatteryLow(16, 100, plugged = false))
        assertFalse(PlayPolicy.isBatteryLow(5, 100, plugged = true))   // charging never counts
        assertTrue(PlayPolicy.isBatteryLow(30, 200, plugged = false))  // scale isn't always 100
        assertFalse(PlayPolicy.isBatteryLow(-1, -1, plugged = false))  // unknown ≠ low
    }

    @Test fun reasonsInPriorityOrder() {
        assertEquals(null, PlayPolicy.reason(ok))
        assertEquals(StillReason.NoVideo, PlayPolicy.reason(ok.copy(hasVideo = false, userPaused = true)))
        assertEquals(StillReason.UserPaused, PlayPolicy.reason(ok.copy(userPaused = true, powerSave = true)))
        assertEquals(StillReason.PowerSave, PlayPolicy.reason(ok.copy(powerSave = true, batteryLow = true)))
        assertEquals(StillReason.LowBattery, PlayPolicy.reason(ok.copy(batteryLow = true)))
    }

    @Test fun cardStatusExplainsAPause() {
        assertEquals("Paused · battery saver", PlayPolicy.cardStatus(ok.copy(powerSave = true), homeOnly))
        assertEquals("Paused · low battery", PlayPolicy.cardStatus(ok.copy(batteryLow = true), homeOnly))
        assertEquals("Paused · double-tap the home screen to play", PlayPolicy.cardStatus(ok.copy(userPaused = true), homeOnly))
        assertEquals("Not set as your wallpaper yet", PlayPolicy.cardStatus(ok.copy(powerSave = true), homeOnly.copy(active = false)))
    }

    @Test fun cardStatusSaysWhereItPlays() {
        assertEquals("Playing on your home screen", PlayPolicy.cardStatus(ok, homeOnly))
        assertEquals("Playing on your home and lock screen", PlayPolicy.cardStatus(ok, homeAndLock))
        // Asked for lock too, but the system shows something else there.
        assertEquals(
            "Playing on your home screen · tap Set as wallpaper to add the lock screen",
            PlayPolicy.cardStatus(ok, homeAndLock.copy(lockShowsUs = false)),
        )
        // Can't tell on this Android version: trust the setting.
        assertEquals("Playing on your home and lock screen", PlayPolicy.cardStatus(ok, homeAndLock.copy(lockShowsUs = null)))
    }

    @Test fun setAsWallpaper_homeScreenNeverInvolvesTheLockScreen() {
        // Home screen (default): only "is it set?" matters; the lock screen isn't even consulted.
        for (lockShowsUs in listOf(true, false)) {
            assertEquals(SetAction.OpenSystem, PlayPolicy.setAction(active = false, wantsLock = false, lockShowsUs = lockShowsUs))
            assertEquals(SetAction.Saved, PlayPolicy.setAction(active = true, wantsLock = false, lockShowsUs = lockShowsUs))
        }
    }

    @Test fun setAsWallpaper_homeAndLockOpensTheSystemScreenUntilTheLockScreenIsUs() {
        assertEquals(SetAction.OpenSystemForLock, PlayPolicy.setAction(active = false, wantsLock = true, lockShowsUs = false))
        assertEquals(SetAction.OpenSystemForLock, PlayPolicy.setAction(active = true, wantsLock = true, lockShowsUs = false))
        assertEquals(SetAction.Saved, PlayPolicy.setAction(active = true, wantsLock = true, lockShowsUs = true))
    }
}
