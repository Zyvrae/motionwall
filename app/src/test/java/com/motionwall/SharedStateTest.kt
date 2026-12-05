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

    private val now = 10_000_000L
    private fun active(system: Boolean, s: WallpaperStatus.Status?, launchedAt: Long = 0L, alive: (Int) -> Boolean) =
        WallpaperStatus.isActive(system, s, now, launchedAt, alive)

    @Test fun activeWhenSystemSaysSo() {
        assertTrue(active(true, null) { false })
    }

    @Test fun activeFromALiveNonPreviewEngine() {
        // ColorOS / HyperOS: getWallpaperInfo() says nothing, but our engine is alive.
        val alive = WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = true, pid = 77)
        assertTrue(active(false, alive) { it == 77 })
    }

    @Test fun activeFromAFreshWriteEvenWithoutProc() {
        // /proc/<pid> not readable, but the engine wrote 3 s ago (every write is stamped).
        val s = WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = true, pid = 77, beatMs = now - 3_000)
        assertTrue(active(false, s) { false })
        assertFalse(active(false, s.copy(beatMs = now - 60_000)) { false }) // old write, dead pid
    }

    @Test fun activeWhenCreatedAfterWeOpenedTheSetScreen() {
        val launched = now - 20_000
        val s = WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = true, pid = 77,
            beatMs = now - 60_000, bornMs = launched + 4_000)
        assertTrue(active(false, s, launchedAt = launched) { false })
        assertFalse(active(false, s.copy(bornMs = launched - 1), launchedAt = launched) { false }) // older engine
        assertFalse(active(false, s) { false })                                    // never launched: no such claim
        assertFalse(active(false, s.copy(active = false), launchedAt = launched) { true }) // destroyed since
    }

    @Test fun notActiveWhenEngineGoneOrStale() {
        val destroyed = WallpaperStatus.Status(WallpaperStatus.State.Released, null, false, active = false, pid = 77)
        assertFalse(active(false, destroyed) { true })
        // Process killed without onDestroy, no recent write: stale.
        assertFalse(active(false, destroyed.copy(active = true)) { false })
        // Old-format file (no pid), or no file at all.
        assertFalse(active(false, WallpaperStatus.decode("Live - false")) { true })
        assertFalse(active(false, null) { true })
    }

    @Test fun statusCarriesMemoryDecoderAndSession() {
        val st = WallpaperStatus.Status(
            WallpaperStatus.State.Live, null, false, active = true, pid = 9001,
            pssKb = 81_234, peakPssKb = 95_000, beatMs = 1_700_000_000_000, bornMs = 1_699_999_000_000, decoder = "c2.mtk.avc.decoder",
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
