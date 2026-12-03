package com.motionwall

import com.motionwall.diag.Diagnostics
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.FitMode
import com.motionwall.wallpaper.SharedConfig
import com.motionwall.wallpaper.StillReason
import com.motionwall.wallpaper.WallpaperStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Cross-process config/status files and /proc parsing. */
class SharedStateTest {

    @Test fun configRoundTrips() {
        val e = Edit("content://media/external/video/42", zoom = 0.8f, offsetX = 0.1f, rotation = 90,
            trimStartMs = 1200, trimEndMs = 9400, speed = 0.75f, muted = false, stretch = true)
        val s = AppSettings(fitMode = FitMode.Stretch, blur = 0.3f, backgroundDim = 0.1f, wallpaperDim = 0.2f,
            defaultSpeed = 1.5f, loopWhole = true, doubleTapToPause = true, lockScreen = true, pauseOnLowBattery = false)
        assertEquals(SharedConfig.Snapshot(e, s), SharedConfig.decode(SharedConfig.encode(e, s)))
        assertEquals(SharedConfig.Snapshot(null, s), SharedConfig.decode(SharedConfig.encode(null, s)))
    }

    @Test fun configMissingOrGarbageFallsBackToDefaults() {
        assertEquals(SharedConfig.Snapshot(null, AppSettings()), SharedConfig.decode(null))
        assertEquals(SharedConfig.Snapshot(null, AppSettings()), SharedConfig.decode("nonsense\nblur=x"))
        // Unknown keys and bad values are ignored, the rest still applies.
        val text = SharedConfig.encode(null, AppSettings(blur = 0.9f)) + "future=1\nlock=maybe\n"
        assertEquals(AppSettings(blur = 0.9f), SharedConfig.decode(text).settings)
    }

    @Test fun statusRoundTrips() {
        for (st in listOf(
            WallpaperStatus.Status(WallpaperStatus.State.Live, null, false),
            WallpaperStatus.Status(WallpaperStatus.State.Still, StillReason.PowerSave, true),
            WallpaperStatus.Status(WallpaperStatus.State.Released, null, true),
        )) assertEquals(st, WallpaperStatus.decode(WallpaperStatus.encode(st)))
        assertNull(WallpaperStatus.decode("???"))
        assertNull(WallpaperStatus.decode(null))
    }

    @Test fun vmRssParsing() {
        val status = """
            Name:	com.motionwall:wallpaper
            Umask:	0077
            State:	S (sleeping)
            VmPeak:	 5532680 kB
            VmSize:	 5402636 kB
            VmHWM:	  101132 kB
            VmRSS:	   84236 kB
            RssAnon:	   21204 kB
        """.trimIndent()
        assertEquals(84236L, Diagnostics.parseVmRssKb(status))
        assertEquals(512L, Diagnostics.parseVmRssKb("VmRSS: 512 kB"))
        assertNull(Diagnostics.parseVmRssKb("Name:\tx\nVmSize:\t1 kB"))     // kernel thread: no VmRSS
        assertNull(Diagnostics.parseVmRssKb("VmRSS:\tlots kB"))
        assertNull(Diagnostics.parseVmRssKb(""))
    }

    @Test fun megabytes() {
        assertEquals("82 MB", Diagnostics.mb(84236))
        assertEquals("4.5 MB", Diagnostics.mb(4608))
        assertEquals("—", Diagnostics.mb(null))
        assertEquals("3.3 GB", Diagnostics.mb(3_412L * 1024))
    }
}
