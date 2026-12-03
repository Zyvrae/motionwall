package com.motionwall

import com.motionwall.diag.Diagnostics
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.FitMode
import com.motionwall.wallpaper.SharedConfig
import com.motionwall.wallpaper.StillReason
import com.motionwall.wallpaper.WallpaperStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
            WallpaperStatus.Status(WallpaperStatus.State.Paused, null, false),
            WallpaperStatus.Status(WallpaperStatus.State.Released, null, true),
            WallpaperStatus.Status(WallpaperStatus.State.Live, null, false, active = true, pid = 4242),
            WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = false, pid = 4242),
        )) assertEquals(st, WallpaperStatus.decode(WallpaperStatus.encode(st)))
        // Files written before the active/pid fields: still readable, "not active".
        assertEquals(
            WallpaperStatus.Status(WallpaperStatus.State.Still, StillReason.PowerSave, true),
            WallpaperStatus.decode("Still PowerSave true"),
        )
        assertNull(WallpaperStatus.decode("???"))
        assertNull(WallpaperStatus.decode(null))
    }

    @Test fun activeWhenSystemSaysSo() {
        assertTrue(WallpaperStatus.isActive(true, null) { false })
    }

    @Test fun activeFromALiveNonPreviewEngine() {
        // HyperOS: getWallpaperInfo() says nothing, but our engine is alive.
        val alive = WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = true, pid = 77)
        assertTrue(WallpaperStatus.isActive(false, alive) { it == 77 })
    }

    @Test fun notActiveWhenEngineGoneOrStale() {
        val destroyed = WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = false, pid = 77)
        assertFalse(WallpaperStatus.isActive(false, destroyed) { true })
        // Process killed without onDestroy: the pid no longer belongs to our wallpaper process.
        val stale = destroyed.copy(active = true)
        assertFalse(WallpaperStatus.isActive(false, stale) { false })
        // Old-format file (no pid), or no file at all.
        assertFalse(WallpaperStatus.isActive(false, WallpaperStatus.decode("Live - false")) { true })
        assertFalse(WallpaperStatus.isActive(false, null) { true })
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

    @Test fun pssParsing() {
        val rollup = """
            12c00000-7ffd1000 ---p 00000000 00:00 0                                  [rollup]
            Rss:              101132 kB
            Pss:               47310 kB
            Pss_Anon:          20480 kB
            Pss_File:          26830 kB
            Shared_Clean:      52000 kB
        """.trimIndent()
        assertEquals(47310L, Diagnostics.parsePssKb(rollup))   // "Pss:", not Pss_Anon / Pss_File
        assertNull(Diagnostics.parsePssKb("Rss: 1 kB\nPss_Anon: 2 kB"))
        assertNull(Diagnostics.parsePssKb(""))
    }

    @Test fun motionwallTotalIsAppPlusWallpaper() {
        val d = Diagnostics(
            appKb = 60_000, wallpaperKb = 34_000, javaHeapKb = 8_000, nativeHeapKb = 12_000,
            wallpaper = WallpaperStatus.State.Live, deviceAvailKb = 1, deviceTotalKb = 2,
        )
        assertEquals(94_000L, d.motionwallKb)
        assertEquals("92 MB", Diagnostics.mb(d.motionwallKb))
        assertEquals(60_000L, d.copy(wallpaperKb = null).motionwallKb) // wallpaper not running
        assertNull(d.copy(appKb = null).motionwallKb)
    }

    @Test fun megabytes() {
        assertEquals("82 MB", Diagnostics.mb(84236))
        assertEquals("4.5 MB", Diagnostics.mb(4608))
        assertEquals("—", Diagnostics.mb(null))
        assertEquals("3.3 GB", Diagnostics.mb(3_412L * 1024))
    }
}
