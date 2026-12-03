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
 * Resident memory comes from /proc/<pid>/status (VmRSS): cheap, current, and
 * readable for our own processes. getProcessMemoryInfo is deliberately not
 * used (rate-limited on recent Android). Call [read] off the main thread.
 */
data class Diagnostics(
    val appRssKb: Long?,
    /** null = the wallpaper process isn't running (motionwall not set, or released by the system). */
    val wallpaperRssKb: Long?,
    val javaHeapKb: Long,
    val nativeHeapKb: Long,
    val wallpaper: WallpaperStatus.State,
    val availKb: Long,
    val totalKb: Long,
) {
    companion object {
        const val WALLPAPER_PROCESS_SUFFIX = ":wallpaper"

        /** "VmRSS:	   84236 kB" → 84236. Null if absent or malformed. */
        fun parseVmRssKb(status: String): Long? {
            val line = status.lineSequence().firstOrNull { it.startsWith("VmRSS:") } ?: return null
            return line.removePrefix("VmRSS:").trim().removeSuffix("kB").trim().toLongOrNull()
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
            val wallRss = wallPid?.let(::rssKb)
            val rt = Runtime.getRuntime()
            val mem = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
            val state = if (wallRss == null) WallpaperStatus.State.Released
            else WallpaperStatus.read(context)?.state ?: WallpaperStatus.State.Released
            return Diagnostics(
                appRssKb = rssKb(Process.myPid()),
                wallpaperRssKb = wallRss,
                javaHeapKb = (rt.totalMemory() - rt.freeMemory()) / 1024,
                nativeHeapKb = Debug.getNativeHeapAllocatedSize() / 1024,
                wallpaper = state,
                availKb = mem.availMem / 1024,
                totalKb = mem.totalMem / 1024,
            )
        }

        private fun rssKb(pid: Int): Long? = try {
            parseVmRssKb(File("/proc/$pid/status").readText())
        } catch (_: Exception) {
            null
        }
    }
}
