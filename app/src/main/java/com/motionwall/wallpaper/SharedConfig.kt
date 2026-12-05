package com.motionwall.wallpaper

import android.content.Context
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.FitMode
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * The wallpaper runs in its own process (":wallpaper"), and SharedPreferences
 * don't sync across processes. So the app publishes the saved [Edit] +
 * [AppSettings] to one small file, written atomically (temp file + rename),
 * and the wallpaper reads it fresh every time it becomes visible.
 */
object SharedConfig {
    private const val FILE = "wallpaper.conf"
    private const val VERSION = "motionwall-config 1"

    data class Snapshot(val edit: Edit?, val settings: AppSettings)

    // ---- Pure encoding (unit-tested) ------------------------------------------

    fun encode(edit: Edit?, s: AppSettings): String = buildString {
        appendLine(VERSION)
        appendLine("fit=${s.fitMode.name}")
        appendLine("blur=${s.blur}")
        appendLine("bgDim=${s.backgroundDim}")
        appendLine("wallDim=${s.wallpaperDim}")
        appendLine("speed=${s.defaultSpeed}")
        appendLine("loopWhole=${s.loopWhole}")
        appendLine("doubleTap=${s.doubleTapToPause}")
        appendLine("lock=${s.lockScreen}")
        appendLine("lowBattery=${s.pauseOnLowBattery}")
        appendLine("hot=${s.pauseWhenHot}")
        // A URI can't hold a raw tab or newline, so the edit's lines fit on one.
        if (edit != null) appendLine("edit=" + edit.encode().replace('\n', '\t'))
    }

    /** Unknown or missing keys fall back to defaults; garbage → defaults, no edit. */
    fun decode(text: String?): Snapshot {
        val d = AppSettings()
        val lines = text?.lines().orEmpty()
        if (lines.firstOrNull() != VERSION) return Snapshot(null, d)
        val kv = lines.drop(1).mapNotNull { l ->
            val i = l.indexOf('=')
            if (i <= 0) null else l.substring(0, i) to l.substring(i + 1)
        }.toMap()
        fun f(k: String, def: Float) = kv[k]?.toFloatOrNull() ?: def
        fun b(k: String, def: Boolean) = kv[k]?.toBooleanStrictOrNull() ?: def
        val settings = AppSettings(
            fitMode = FitMode.entries.firstOrNull { it.name == kv["fit"] } ?: d.fitMode,
            blur = f("blur", d.blur),
            backgroundDim = f("bgDim", d.backgroundDim),
            wallpaperDim = f("wallDim", d.wallpaperDim),
            defaultSpeed = f("speed", d.defaultSpeed),
            loopWhole = b("loopWhole", d.loopWhole),
            doubleTapToPause = b("doubleTap", d.doubleTapToPause),
            lockScreen = b("lock", d.lockScreen),
            pauseOnLowBattery = b("lowBattery", d.pauseOnLowBattery),
            pauseWhenHot = b("hot", d.pauseWhenHot),
        )
        return Snapshot(Edit.decode(kv["edit"]?.replace('\t', '\n')), settings)
    }

    // ---- App side: publish ------------------------------------------------------

    private val pending = AtomicReference<String?>(null)
    private val writer by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "motionwall-config").apply { isDaemon = true } }
    }

    /**
     * Publish off the main thread. Rapid calls (a slider drag) coalesce: only
     * the latest snapshot is written.
     */
    fun publish(context: Context, edit: Edit?, settings: AppSettings) {
        val app = context.applicationContext
        if (pending.getAndSet(encode(edit, settings)) != null) return // a write is already queued
        writer.execute { pending.getAndSet(null)?.let { write(app, it) } }
    }

    /** Synchronous publish (first launch after an update, tests). */
    fun publishNow(context: Context, edit: Edit?, settings: AppSettings) =
        write(context.applicationContext, encode(edit, settings))

    fun exists(context: Context) = file(context).exists()

    private fun write(context: Context, text: String) {
        val f = file(context)
        val tmp = File(f.parentFile, "$FILE.${System.nanoTime()}.tmp")
        try {
            tmp.writeText(text)
            if (!tmp.renameTo(f)) tmp.delete()
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    // ---- Wallpaper side: read ---------------------------------------------------

    /** The published config; the edit only if its video is still readable by us. */
    fun read(context: Context): Snapshot {
        val snap = decode(try { file(context).readText() } catch (_: Exception) { null })
        val e = snap.edit ?: return snap
        val granted = try {
            context.contentResolver.persistedUriPermissions.any { it.uri == e.parsedUri && it.isReadPermission }
        } catch (_: Exception) {
            false
        }
        return if (granted) snap else snap.copy(edit = null)
    }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)
}

/**
 * What the wallpaper is doing, written by the wallpaper process whenever it
 * changes (a few bytes, only on lifecycle events) and read by the app's
 * Performance panel and Current-wallpaper card.
 */
object WallpaperStatus {
    private const val FILE = "wallpaper.status"

    /** Paused = hidden, inside the grace period before the full release. */
    enum class State { Live, Still, Paused, Released }

    data class Status(
        val state: State,
        val reason: StillReason?,
        val userPaused: Boolean,
        /**
         * A real (non-preview) engine is alive: motionwall IS the wallpaper. Ground
         * truth from the engine itself, because some systems (HyperOS) don't report
         * it through WallpaperManager.getWallpaperInfo().
         */
        val active: Boolean = false,
        /** The wallpaper process that wrote this; a dead pid means the claim is stale. */
        val pid: Int = 0,
        /** The wallpaper process's own PSS (Debug.getMemoryInfo), kB; null = not measured yet. */
        val pssKb: Long? = null,
        /** Highest [pssKb] measured while playing. */
        val peakPssKb: Long? = null,
        /**
         * When this was written (wall clock, ms). Stamped on EVERY write (create,
         * show/hide, state changes) and every ~10 s while playing (heartbeat).
         */
        val beatMs: Long = 0L,
        /** When the non-preview engine that wrote this was created (wall clock, ms). */
        val bornMs: Long = 0L,
        /** The video decoder in use now (null = none). */
        val decoder: String? = null,
        val hardware: Boolean? = null,
        /** The last finished wallpaper session. */
        val last: Session? = null,
    )

    /** One showing of the wallpaper, from first frame to release. */
    data class Session(
        val width: Int,
        val height: Int,
        val fps: Float,
        val decoder: String,
        val hardware: Boolean,
        /** motionwall's own average CPU over the session, % of all cores (the hardware decoder isn't in it). */
        val cpuPercent: Float,
        val seconds: Long,
    )

    /**
     * First line: the original positional fields (older readers still work).
     * Then key=value lines; missing keys → defaults.
     */
    fun encode(s: Status) = buildString {
        append("${s.state.name} ${s.reason?.name ?: "-"} ${s.userPaused} ${s.active} ${s.pid}")
        s.pssKb?.let { append("\npss=$it") }
        s.peakPssKb?.let { append("\npeak=$it") }
        if (s.beatMs > 0) append("\nbeat=${s.beatMs}")
        if (s.bornMs > 0) append("\nborn=${s.bornMs}")
        s.decoder?.let { append("\ndec=$it") }
        s.hardware?.let { append("\nhw=$it") }
        s.last?.let { l ->
            append("\nsess=${l.width} ${l.height} ${l.fps} ${l.decoder} ${l.hardware} ${l.cpuPercent} ${l.seconds}")
        }
    }

    fun decode(text: String?): Status? {
        val lines = text?.trim()?.lines() ?: return null
        val p = lines.first().trim().split(' ')
        val state = State.entries.firstOrNull { it.name == p.getOrNull(0) } ?: return null
        val reason = StillReason.entries.firstOrNull { it.name == p.getOrNull(1) }
        val kv = lines.drop(1).mapNotNull { l ->
            val i = l.indexOf('=')
            if (i <= 0) null else l.substring(0, i) to l.substring(i + 1)
        }.toMap()
        val sess = kv["sess"]?.split(' ')?.takeIf { it.size == 7 }?.let { q ->
            val w = q[0].toIntOrNull(); val h = q[1].toIntOrNull(); val fps = q[2].toFloatOrNull()
            val cpu = q[5].toFloatOrNull(); val sec = q[6].toLongOrNull()
            if (w == null || h == null || fps == null || cpu == null || sec == null) null
            else Session(w, h, fps, q[3], q[4] == "true", cpu, sec)
        }
        return Status(
            state, reason, p.getOrNull(2) == "true",
            active = p.getOrNull(3) == "true",
            pid = p.getOrNull(4)?.toIntOrNull() ?: 0,
            pssKb = kv["pss"]?.toLongOrNull(),
            peakPssKb = kv["peak"]?.toLongOrNull(),
            beatMs = kv["beat"]?.toLongOrNull() ?: 0L,
            bornMs = kv["born"]?.toLongOrNull() ?: 0L,
            decoder = kv["dec"]?.takeIf { it.isNotBlank() },
            hardware = kv["hw"]?.toBooleanStrictOrNull(),
            last = sess,
        )
    }

    /** Heartbeats are written every ~10 s while playing; older than this = not a sign of life. */
    const val BEAT_FRESH_MS = 25_000L

    /**
     * Is the wallpaper process running? Its pid still names our ":wallpaper"
     * process, or it wrote a heartbeat recently. Pure; no getRunningAppProcesses
     * (ColorOS hides other processes, even our own, from it).
     */
    fun running(status: Status?, nowMs: Long, processAlive: (pid: Int) -> Boolean): Boolean =
        status != null && status.pid > 0 &&
            (processAlive(status.pid) || (status.beatMs > 0 && nowMs - status.beatMs in 0..BEAT_FRESH_MS))

    /**
     * Is motionwall the wallpaper? The system says so (getWallpaperInfo), OR a
     * non-preview engine says it's alive (not destroyed) AND that claim is
     * current: its process still exists, OR it wrote less than [BEAT_FRESH_MS]
     * ago (a fresh engine counts even where /proc/<pid> isn't readable), OR it
     * was created after [changeLaunchedAtMs] (we opened the system set screen).
     * Pure (tested).
     */
    fun isActive(
        systemSaysUs: Boolean,
        status: Status?,
        nowMs: Long,
        changeLaunchedAtMs: Long,
        processAlive: (pid: Int) -> Boolean,
    ): Boolean {
        if (systemSaysUs) return true
        if (status == null || !status.active || status.pid <= 0) return false
        return processAlive(status.pid) ||
            (status.beatMs > 0 && nowMs - status.beatMs in 0..BEAT_FRESH_MS) ||
            (changeLaunchedAtMs > 0 && status.bornMs >= changeLaunchedAtMs)
    }

    /** True if [pid] is a live process of ours named "<package>:wallpaper" (readable: same uid). */
    fun wallpaperProcessAlive(context: Context, pid: Int): Boolean = try {
        File("/proc/$pid/cmdline").readText().trimEnd('\u0000') == context.packageName + ":wallpaper"
    } catch (_: Exception) {
        false
    }

    fun write(context: Context, s: Status) {
        val f = File(context.filesDir, FILE)
        val tmp = File(context.filesDir, "$FILE.tmp")
        try {
            tmp.writeText(encode(s))
            if (!tmp.renameTo(f)) tmp.delete()
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    fun read(context: Context): Status? = try {
        decode(File(context.filesDir, FILE).readText())
    } catch (_: Exception) {
        null
    }
}
