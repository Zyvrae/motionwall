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
            defaultSpeed = 1.5f, loopWhole = true, doubleTapToPause = true, lockScreen = true, pauseOnLowBattery = false,
            pauseWhenHot = false)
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

    private fun status(active: Boolean, pid: Int = 77, beatMs: Long = 0L) =
        WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = active, pid = pid, beatMs = beatMs)

    @Test fun systemNamingUsIsActive() {
        assertTrue(WallpaperStatus.isActive(true, null))
        assertTrue(WallpaperStatus.isActive(true, status(active = false)))
    }

    @Test fun systemNamingAnotherWallpaperIsNotActive() {
        // Another live wallpaper was chosen; a stale "active" from a killed engine doesn't count.
        assertFalse(WallpaperStatus.isActive(false, status(active = true)))
    }

    @Test fun systemSilent_trustsTheEnginesLastStatus() {
        // ColorOS / HyperOS: getWallpaperInfo() says nothing; our engine says it's active.
        assertTrue(WallpaperStatus.isActive(null, status(active = true)))
    }

    @Test fun systemSilent_noAgeOrPidLimit() {
        // ColorOS killed ":wallpaper" hours ago (dead pid, ancient write): the system rebinds
        // it because it's still the wallpaper, so it still counts as set.
        assertTrue(WallpaperStatus.isActive(null, status(active = true, pid = 77, beatMs = 1L)))
        assertTrue(WallpaperStatus.isActive(null, status(active = true, pid = 0)))
    }

    @Test fun systemSilent_falseOnlyAfterOnDestroyOrWithoutAStatus() {
        assertFalse(WallpaperStatus.isActive(null, status(active = false)))   // onDestroy wrote it
        assertFalse(WallpaperStatus.isActive(null, null))                     // never ran
        assertFalse(WallpaperStatus.isActive(null, WallpaperStatus.decode("Live - false")))
    }

    @Test fun systemSilent_changedWallpaperIdMeansAnotherWallpaperWasSet() {
        val s = status(active = true).copy(wallpaperId = 41)
        assertTrue(WallpaperStatus.isActive(null, s, currentWallpaperId = 41))   // same wallpaper
        assertFalse(WallpaperStatus.isActive(null, s, currentWallpaperId = 42))  // a static image since
        assertTrue(WallpaperStatus.isActive(null, s, currentWallpaperId = null)) // getWallpaperId threw
        assertTrue(WallpaperStatus.isActive(null, status(active = true), currentWallpaperId = 42)) // no stored id
        assertTrue(WallpaperStatus.isActive(true, s, currentWallpaperId = 42))   // system names us
        assertFalse(WallpaperStatus.isActive(null, s.copy(active = false), currentWallpaperId = 41))
        // The id survives the status file.
        assertEquals(41, WallpaperStatus.decode(WallpaperStatus.encode(s))!!.wallpaperId)
    }

    @Test fun runningStillUsesPidAndHeartbeat() {
        val now = 10_000_000L
        assertTrue(WallpaperStatus.running(status(true), now) { it == 77 })
        assertTrue(WallpaperStatus.running(status(true, beatMs = now - 3_000), now) { false })
        assertFalse(WallpaperStatus.running(status(true, beatMs = now - 60_000), now) { false })
    }

    @Test fun statusCarriesMemoryDecoderAndSession() {
        val st = WallpaperStatus.Status(
            WallpaperStatus.State.Live, null, false, active = true, pid = 9001,
            pssKb = 81_234, peakPssKb = 95_000, beatMs = 1_700_000_000_000, decoder = "c2.mtk.avc.decoder",
            hardware = true,
            last = WallpaperStatus.Session(3840, 2160, 59.94f, "c2.mtk.hevc.decoder", true, 3.5f, 130),
        )
        assertEquals(st, WallpaperStatus.decode(WallpaperStatus.encode(st)))
        // Malformed extras are ignored; the positional line still decodes.
        val bad = WallpaperStatus.decode("Live - false true 5\npss=x\nsess=1 2\nhw=perhaps")
        assertEquals(WallpaperStatus.Status(WallpaperStatus.State.Live, null, false, active = true, pid = 5), bad)
    }

    @Test fun wallpaperRunningFromPidOrHeartbeat() {
        val now = 1_000_000L
        val s = WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = true, pid = 42)
        assertTrue(WallpaperStatus.running(s, now) { it == 42 })                       // /proc/<pid> is ours
        assertTrue(WallpaperStatus.running(s.copy(beatMs = now - 9_000), now) { false }) // /proc hidden, fresh beat
        assertFalse(WallpaperStatus.running(s.copy(beatMs = now - 60_000), now) { false }) // stale beat
        assertFalse(WallpaperStatus.running(s, now) { false })
        assertFalse(WallpaperStatus.running(s.copy(pid = 0), now) { true })
        assertFalse(WallpaperStatus.running(null, now) { true })
    }

    @Test fun cpuTicksAndPercent() {
        // The process name can contain spaces and parentheses.
        val stat = "1234 (motionwall:wall (x) y) S 1 2 3 4 5 6 7 8 9 10 250 50 0 0 20 0 30 0"
        assertEquals(300L, Diagnostics.parseCpuTicks(stat))
        assertNull(Diagnostics.parseCpuTicks("garbage"))
        // 300 ticks at 100/s = 3 s of CPU over 60 s on 8 cores = 0.625 %.
        assertEquals(0.625f, Diagnostics.cpuPercent(300, 100, 60_000, 8), 1e-4f)
        assertEquals(0f, Diagnostics.cpuPercent(300, 100, 0, 8), 0f)
    }

    @Test fun approximateFiguresAreFlagged() {
        val d = Diagnostics(
            appKb = 60_000, wallpaperKb = 34_000, javaHeapKb = 1, nativeHeapKb = 1,
            wallpaper = WallpaperStatus.State.Live, deviceAvailKb = 1, deviceTotalKb = 2,
        )
        assertFalse(d.approx)
        assertTrue(d.copy(wallpaperApprox = true).approx)
        assertTrue(d.copy(appApprox = true).approx)
        // Running but unreadable: total is app only, and says so.
        val unread = d.copy(wallpaperKb = null)
        assertTrue(unread.wallpaperUnreadable)
        assertTrue(unread.approx)
        assertEquals(60_000L, unread.motionwallKb)
        // Not running isn't "approximate".
        val off = d.copy(wallpaperKb = null, wallpaper = null, wallpaperRunning = false)
        assertFalse(off.approx)
    }

    @Test fun appBreakdownFromMemoryStats() {
        val stats = mapOf(
            "summary.java-heap" to "9120", "summary.native-heap" to "14300", "summary.code" to "11800",
            "summary.stack" to "600", "summary.graphics" to "18400", "summary.private-other" to "2100",
            "summary.system" to "6900", "summary.total-pss" to "63220",
        )
        assertEquals(Diagnostics.Breakdown(9120, 14300, 18400, 11800, 9600), Diagnostics.Breakdown.from(stats))
        assertNull(Diagnostics.Breakdown.from(emptyMap()))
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
