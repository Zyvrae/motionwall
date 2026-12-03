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
 * The headline is motionwall's OWN footprint: the app process plus the
 * wallpaper process. Each is measured as PSS from /proc/<pid>/smaps_rollup
 * (shared pages split between the processes that use them), so adding the two
 * doesn't count the shared Android runtime twice the way an RSS sum would.
 * Where smaps_rollup isn't readable it falls back to VmRSS from
 * /proc/<pid>/status. getProcessMemoryInfo is deliberately not used
 * (rate-limited on recent Android). Call [read] off the main thread.
 */
data class Diagnostics(
    val appKb: Long?,
    /** null = the wallpaper process isn't running (motionwall not set, or released by the system). */
    val wallpaperKb: Long?,
    val javaHeapKb: Long,
    val nativeHeapKb: Long,
    val wallpaper: WallpaperStatus.State,
    val deviceAvailKb: Long,
    val deviceTotalKb: Long,
    /** True when the numbers are PSS; false = VmRSS fallback. */
    val proportional: Boolean = true,
) {
    /** motionwall's whole footprint: app + wallpaper. */
    val motionwallKb: Long? get() = appKb?.let { it + (wallpaperKb ?: 0L) }

    companion object {
        const val WALLPAPER_PROCESS_SUFFIX = ":wallpaper"

        /** "VmRSS:	   84236 kB" → 84236. Null if absent or malformed. */
        fun parseVmRssKb(status: String): Long? = field(status, "VmRSS:")

        /** The "Pss:" line of smaps_rollup (not Pss_Anon/Pss_File/…). Null if absent or malformed. */
        fun parsePssKb(smapsRollup: String): Long? = field(smapsRollup, "Pss:")

        private fun field(text: String, key: String): Long? {
            val line = text.lineSequence().firstOrNull { it.startsWith(key) } ?: return null
            return line.removePrefix(key).trim().removeSuffix("kB").trim().toLongOrNull()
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
            val wallPid = try {
                am.runningAppProcesses
                    ?.firstOrNull { it.processName == context.packageName + WALLPAPER_PROCESS_SUFFIX }
                    ?.pid
            } catch (_: Exception) {
                null
            }
            val appPss = pssKb(Process.myPid())
            val wallPss = wallPid?.let(::pssKb)
            // Both PSS, or both RSS: never add one of each.
            val pss = appPss != null && (wallPid == null || wallPss != null)
            val app = if (pss) appPss else rssKb(Process.myPid())
            val wall = wallPid?.let { if (pss) wallPss else rssKb(it) }
            val rt = Runtime.getRuntime()
            val mem = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
            val state = if (wallPid == null || wall == null) WallpaperStatus.State.Released
            else WallpaperStatus.read(context)?.state ?: WallpaperStatus.State.Released
            return Diagnostics(
                appKb = app,
                wallpaperKb = wall,
                javaHeapKb = (rt.totalMemory() - rt.freeMemory()) / 1024,
                nativeHeapKb = Debug.getNativeHeapAllocatedSize() / 1024,
                wallpaper = state,
                deviceAvailKb = mem.availMem / 1024,
                deviceTotalKb = mem.totalMem / 1024,
                proportional = pss,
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
