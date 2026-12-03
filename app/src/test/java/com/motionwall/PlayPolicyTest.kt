package com.motionwall

import com.motionwall.wallpaper.Conditions
import com.motionwall.wallpaper.PlayPolicy
import com.motionwall.wallpaper.Show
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
}
