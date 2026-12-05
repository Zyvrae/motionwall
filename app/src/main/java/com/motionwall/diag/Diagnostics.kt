package com.motionwall.diag

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import com.motionwall.wallpaper.WallpaperStatus
import java.io.File

/**
 * Live memory numbers for Landing's RAM pill and Settings → Performance.
 *
 * The headline is motionwall's OWN footprint, "real memory" (PSS: pages shared
 * with other processes are split between them), app + wallpaper:
 * - App: Debug.getMemoryInfo().totalPss for this process (works on every OEM).
 * - Wallpaper: it measures its own PSS the same way and writes it to
 *   [WallpaperStatus] on show/hide, state changes and every ~10 s while playing.
 * Only if those aren't available: /proc/<pid>/smaps_rollup (PSS), then VmRSS from
 * /proc/<pid>/status, which counts shared framework/GPU-driver pages in full and
 * so reads higher than motionwall really uses: such figures are marked approximate.
 * Call [read] off the main thread.
 */
data class Diagnostics(
    val appKb: Long?,
    /** null = the wallpaper isn't running, or it is but its figure couldn't be read ([wallpaperRunning]). */
    val wallpaperKb: Long?,
    val javaHeapKb: Long,
    val nativeHeapKb: Long,
    /** null = the wallpaper process isn't running. */
    val wallpaper: WallpaperStatus.State?,
    val deviceAvailKb: Long,
    val deviceTotalKb: Long,
    /** The app figure is VmRSS (shared pages counted in full), not PSS. */
    val appApprox: Boolean = false,
    /** The wallpaper figure is VmRSS, not PSS. */
    val wallpaperApprox: Boolean = false,
    val wallpaperRunning: Boolean = wallpaper != null,
    /** Highest wallpaper PSS measured while playing. */
    val wallpaperPeakKb: Long? = null,
    /** The wallpaper's decoder right now (null = not decoding). */
    val decoder: String? = null,
    val hardware: Boolean? = null,
    val lastSession: WallpaperStatus.Session? = null,
    /** Where the app's own PSS goes (Debug.MemoryInfo.getMemoryStats); null if unavailable. */
    val appBreakdown: Breakdown? = null,
) {
    /** The app's PSS by kind, kB (Android Studio's memory categories). */
    data class Breakdown(
        val javaKb: Long,
        val nativeKb: Long,
        /** GL / gralloc buffers: textures, surfaces, the video frames on screen. */
        val graphicsKb: Long,
        val codeKb: Long,
        /** Stack + private other + system. */
        val otherKb: Long,
    ) {
        companion object {
            /** From getMemoryStats(): values are kB as strings. Null if the summary keys are missing. */
            fun from(stats: Map<String, String>): Breakdown? {
                fun k(key: String) = stats["summary.$key"]?.toLongOrNull()
                val java = k("java-heap") ?: return null
                val native = k("native-heap") ?: return null
                return Breakdown(
                    javaKb = java,
                    nativeKb = native,
                    graphicsKb = k("graphics") ?: 0L,
                    codeKb = k("code") ?: 0L,
                    otherKb = (k("stack") ?: 0L) + (k("private-other") ?: 0L) + (k("system") ?: 0L),
                )
            }
        }
    }

    /** motionwall's whole footprint: app + wallpaper. */
    val motionwallKb: Long? get() = appKb?.let { it + (wallpaperKb ?: 0L) }

    /** Running, but its memory couldn't be read: the total covers the app only. */
    val wallpaperUnreadable: Boolean get() = wallpaperRunning && wallpaperKb == null

    /** Any figure (and so the total) is approximate or incomplete. */
    val approx: Boolean get() = appApprox || wallpaperApprox || wallpaperUnreadable

    companion object {
        /** "VmRSS:	   84236 kB" → 84236. Null if absent or malformed. */
        fun parseVmRssKb(status: String): Long? = field(status, "VmRSS:")

        /** The "Pss:" line of smaps_rollup (not Pss_Anon/Pss_File/…). Null if absent or malformed. */
        fun parsePssKb(smapsRollup: String): Long? = field(smapsRollup, "Pss:")

        private fun field(text: String, key: String): Long? {
            val line = text.lineSequence().firstOrNull { it.startsWith(key) } ?: return null
            return line.removePrefix(key).trim().removeSuffix("kB").trim().toLongOrNull()
        }

        /** utime + stime (clock ticks) from /proc/<pid>/stat. The name may hold spaces: parse after the last ')'. */
        fun parseCpuTicks(stat: String): Long? {
            val f = stat.substringAfterLast(')').trim().split(' ')
            // After ')': state is field 3, so utime (14) and stime (15) are at 11 and 12.
            val u = f.getOrNull(11)?.toLongOrNull() ?: return null
            val s = f.getOrNull(12)?.toLongOrNull() ?: return null
            return u + s
        }

        /** Average CPU, % of ALL cores, over [ms] of wall time. */
        fun cpuPercent(ticks: Long, clockTicksPerSec: Long, ms: Long, cores: Int): Float =
            if (ms <= 0 || clockTicksPerSec <= 0 || cores <= 0) 0f
            else ticks * 1000f / clockTicksPerSec / ms / cores * 100f

        /** This process's CPU ticks so far (null if /proc isn't readable). */
        fun selfCpuTicks(): Long? = try {
            parseCpuTicks(File("/proc/self/stat").readText())
        } catch (_: Exception) {
            null
        }

        /** This process's own PSS, kB, via Debug.getMemoryInfo (allowed on every OEM). Slow-ish: off the main thread. */
        fun selfPssKb(): Long? = try {
            Debug.MemoryInfo().also(Debug::getMemoryInfo).totalPss.toLong().takeIf { it > 0 }
        } catch (_: Exception) {
            null
        }

        /** "84 MB" style, one decimal under 10 MB; "3.3 GB" from 1 GB up. */
        fun mb(kb: Long?): String = when {
            kb == null -> "—"
            kb < 10 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", kb / 1024f)
            kb < 1024 * 1024 -> "${(kb + 512) / 1024} MB"
            else -> String.format(java.util.Locale.US, "%.1f GB", kb / (1024f * 1024f))
        }

        fun read(context: Context): Diagnostics {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val me = Process.myPid()
            // App: precise PSS + its breakdown via Debug; /proc fallbacks only if that fails.
            val info = try { Debug.MemoryInfo().also(Debug::getMemoryInfo) } catch (_: Exception) { null }
            val breakdown = try { info?.memoryStats?.let(Breakdown::from) } catch (_: Exception) { null }
            val appPss = info?.totalPss?.toLong()?.takeIf { it > 0 } ?: pssKb(me)
            val app = appPss ?: rssKb(me)

            // Wallpaper: its own report; alive = status pid + /proc + heartbeat
            // (getRunningAppProcesses hides it on ColorOS).
            val status = WallpaperStatus.read(context)
            val running = WallpaperStatus.running(status, System.currentTimeMillis()) {
                WallpaperStatus.wallpaperProcessAlive(context, it)
            }
            var wallApprox = false
            val wall = if (!running || status == null) null else status.pssKb ?: pssKb(status.pid)
                ?: rssKb(status.pid)?.also { wallApprox = true }

            val rt = Runtime.getRuntime()
            val mem = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
            return Diagnostics(
                appKb = app,
                wallpaperKb = wall,
                javaHeapKb = (rt.totalMemory() - rt.freeMemory()) / 1024,
                nativeHeapKb = Debug.getNativeHeapAllocatedSize() / 1024,
                appBreakdown = breakdown,
                wallpaper = if (running) status?.state else null,
                deviceAvailKb = mem.availMem / 1024,
                deviceTotalKb = mem.totalMem / 1024,
                appApprox = appPss == null && app != null,
                wallpaperApprox = wallApprox,
                wallpaperRunning = running,
                wallpaperPeakKb = if (running) status?.peakPssKb else null,
                decoder = if (running) status?.decoder else null,
                hardware = if (running) status?.hardware else null,
                lastSession = status?.last,
            )
        }

        private fun pssKb(pid: Int): Long? = try {
            parsePssKb(File("/proc/$pid/smaps_rollup").readText())
        } catch (_: Exception) {
            null
        }

        private fun rssKb(pid: Int): Long? = try {
            parseVmRssKb(File("/proc/$pid/status").readText())
        } catch (_: Exception) {
            null
        }
    }
}
