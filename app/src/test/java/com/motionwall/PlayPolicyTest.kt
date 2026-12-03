package com.motionwall

import com.motionwall.wallpaper.Conditions
import com.motionwall.wallpaper.PlayPolicy
import com.motionwall.wallpaper.Show
import com.motionwall.wallpaper.StillReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPolicyTest {
    private val ok = Conditions(
        hasVideo = true, keyguardLocked = false, playOnLockScreen = false, pauseOnLowBattery = true,
        batteryLow = false, powerSave = false, userPaused = false,
    )

    @Test fun playsWhenNothingStopsIt() = assertEquals(Show.Live, PlayPolicy.decide(ok))

    @Test fun noVideoShowsStill() = assertEquals(Show.Still, PlayPolicy.decide(ok.copy(hasVideo = false)))

    @Test fun homeOnlyIsStillWhileLocked() {
        assertEquals(Show.Still, PlayPolicy.decide(ok.copy(keyguardLocked = true)))
        assertEquals(Show.Live, PlayPolicy.decide(ok.copy(keyguardLocked = true, playOnLockScreen = true)))
    }

    @Test fun lowBatteryOrSaverIsStillOnlyWhenEnabled() {
        assertEquals(Show.Still, PlayPolicy.decide(ok.copy(batteryLow = true)))
        assertEquals(Show.Still, PlayPolicy.decide(ok.copy(powerSave = true)))
        assertEquals(Show.Live, PlayPolicy.decide(ok.copy(batteryLow = true, powerSave = true, pauseOnLowBattery = false)))
    }

    @Test fun userPauseWins() =
        assertEquals(Show.Still, PlayPolicy.decide(ok.copy(userPaused = true, playOnLockScreen = true)))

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
        assertEquals(StillReason.UserPaused, PlayPolicy.reason(ok.copy(userPaused = true, keyguardLocked = true)))
        assertEquals(StillReason.LockScreen, PlayPolicy.reason(ok.copy(keyguardLocked = true, powerSave = true)))
        assertEquals(StillReason.PowerSave, PlayPolicy.reason(ok.copy(powerSave = true, batteryLow = true)))
        assertEquals(StillReason.LowBattery, PlayPolicy.reason(ok.copy(batteryLow = true)))
    }

    @Test fun cardStatusExplainsAPause() {
        assertEquals("Paused · battery saver", PlayPolicy.cardStatus(ok.copy(powerSave = true), active = true))
        assertEquals("Paused · low battery", PlayPolicy.cardStatus(ok.copy(batteryLow = true), active = true))
        assertEquals("Home only · lock screen shows a still frame", PlayPolicy.cardStatus(ok, active = true))
        assertEquals("Playing · home and lock screen", PlayPolicy.cardStatus(ok.copy(playOnLockScreen = true), active = true))
        // The app is open, so the phone is unlocked: a stale "locked" never shows as a pause.
        assertEquals("Home only · lock screen shows a still frame", PlayPolicy.cardStatus(ok.copy(keyguardLocked = true), active = true))
        assertEquals("Not set as your wallpaper yet", PlayPolicy.cardStatus(ok.copy(powerSave = true), active = false))
    }
}
