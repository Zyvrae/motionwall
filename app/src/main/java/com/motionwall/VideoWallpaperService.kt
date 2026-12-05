package com.motionwall

import android.app.WallpaperColors
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.motionwall.diag.Diagnostics
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.EditedPlayer
import com.motionwall.edit.GlVideoRenderer
import com.motionwall.edit.Look
import com.motionwall.edit.StillCache
import com.motionwall.wallpaper.Conditions
import com.motionwall.wallpaper.PlayPolicy
import com.motionwall.wallpaper.Scheduler
import com.motionwall.wallpaper.SharedConfig
import com.motionwall.wallpaper.Show
import com.motionwall.wallpaper.StillReason
import com.motionwall.wallpaper.WallpaperController
import com.motionwall.wallpaper.WallpaperSession
import com.motionwall.wallpaper.WallpaperStatus

/**
 * The live wallpaper. Same pipeline as the in-app Preview ([EditedPlayer] on
 * Media3 ExoPlayer → [GlVideoRenderer] with the saved [Edit] + [Look]) rendered
 * into the wallpaper's surface, so it matches Preview exactly. Always muted (the
 * audio track is disabled, never decoded).
 *
 * Runs in its own process (":wallpaper") and reads the app's choices from
 * [SharedConfig] (a small file) every time it becomes visible.
 *
 * Lifecycle ([WallpaperController], unit-tested): "always release", but never
 * visibly.
 * - Hidden → paused at once; player + GL fully released [WallpaperController.GRACE_MS]
 *   later. Shown again inside that window (screen flicked off/on) → it just resumes.
 * - Before releasing, the last frame (half size, RGB_565, ~1–2 MB in memory) and
 *   the position are kept. The next showing draws that frame first, starts the
 *   decoder at exactly the same position and cross-fades to it.
 *   The cached first-trim still is only for a true cold start.
 * - No frame is ever presented without content; the clear colour is black.
 * - All GL work for every session runs on one shared thread, in order, so two
 *   sessions can never overlap on the surface.
 * - Where it plays: "Home and lock screen" plays wherever the system shows it.
 *   "Home screen only" (default): if the keyguard is up when it becomes visible
 *   (or 300 ms later), it shows the resume frame / still with NO decoder, and
 *   goes live from the exact position on USER_PRESENT. That receiver exists
 *   only while visible + locked; no polling.
 *
 * Self-healing (each step logged as a "motionwall" warning): the player retries
 * decoder errors with backoff and watches for stalls ([EditedPlayer]); a lost
 * EGL surface rebuilds the session once ([WallpaperController.sessionLost]).
 */
class VideoWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = VideoEngine()

    /** What a session was built from; a change → rebuild on next visible. */
    private data class Config(val edit: Edit?, val settings: AppSettings)

    /** What a released session leaves for the next one: the picture on screen and where it was. */
    private class Resume(val frame: Bitmap?, val positionMs: Long)

    private inner class VideoEngine : Engine() {
        private val app: Context get() = this@VideoWallpaperService
        private val main = Handler(Looper.getMainLooper())
        private var settings = AppSettings()
        private var hasVideo = false
        private var colors: WallpaperColors? = null
        /** Why the last decision was "still" (null = live). */
        private var reason: StillReason? = null
        private var lastStatus: WallpaperStatus.Status? = null
        private var destroyed = false
        /** Phone too hot to decode ([PlayPolicy.hot]); tracked only while visible. */
        private var hot = false
        private var thermal: Any? = null // PowerManager.OnThermalStatusChangedListener (API 29+)
        /** Our own PSS (kB), measured on show/hide, state changes and every [BEAT_MS] while live. */
        private var pssKb: Long? = null
        private var peakPssKb: Long? = null
        private var lastSession: WallpaperStatus.Session? = null
        private var video: VideoSession? = null
        /** Keyguard up (tracked only while visible; read at visible, 300 ms later, and on USER_PRESENT / SCREEN_OFF). */
        private var locked = false
        private var lockWatch: BroadcastReceiver? = null
        private val lockRecheck = Runnable { updateLocked("300 ms after visible") }
        /** Engine creation time, for the app's "created after Set as wallpaper" check. */
        private val bornMs = System.currentTimeMillis()
        /** One follow-up measurement after a release (drivers can free memory a moment later). */
        private val settleMeasure = Runnable { measure() }
        private var beating = false
        private val beat = object : Runnable {
            override fun run() {
                measure(force = true)
                main.postDelayed(this, BEAT_MS)
            }
        }

        private val controller = WallpaperController<Config, Resume>(
            config = {
                val snap = SharedConfig.read(app) // fresh on every becoming-visible
                settings = snap.settings
                hasVideo = snap.edit != null
                Config(snap.edit, snap.settings)
            },
            open = ::openSession,
            decide = ::decide,
            onOpened = {
                main.removeCallbacks(settleMeasure)
                publishStatus()
                measure()
            },
            onReleased = {
                // The live figure is stale now: measure the idle footprint right away, and once more shortly after.
                publishStatus()
                measure()
                main.removeCallbacks(settleMeasure)
                if (!destroyed) main.postDelayed(settleMeasure, SETTLE_MS)
            },
            scheduler = object : Scheduler {
                override fun post(delayMs: Long, task: Runnable) {
                    main.postDelayed(Runnable { task.run(); publishStatus() }.also { wrapped[task] = it }, delayMs)
                }
                override fun cancel(task: Runnable) {
                    wrapped.remove(task)?.let(main::removeCallbacks)
                }
            },
        )
        private val wrapped = HashMap<Runnable, Runnable>(2)

        private val gestures by lazy {
            GestureDetector(app, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    val handled = settings.doubleTapToPause && !isPreview && controller.doubleTap()
                    if (handled) publishStatus()
                    return handled
                }
            }, main)
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            if (!isPreview) liveEngines++
            publishStatus() // "a real engine is alive" = motionwall is the wallpaper
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            controller.surfaceChanged(width, height)
            publishStatus()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            // Must let go of the surface (EGL) before returning.
            controller.surfaceDestroyed()
            publishStatus()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            if (visible) {
                watchHeat(true) // know the temperature and the keyguard before deciding
                locked = keyguardLocked()
                controller.visibilityChanged(true)
                watchLock()
                // The keyguard state can lag the screen turning on: one more look, no loop.
                main.removeCallbacks(lockRecheck)
                main.postDelayed(lockRecheck, LOCK_RECHECK_MS)
            } else {
                main.removeCallbacks(lockRecheck)
                controller.visibilityChanged(false)
                watchHeat(false)
                watchLock()
            }
            publishStatus()
            measure()
        }

        private fun keyguardLocked(): Boolean = try {
            (app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
        } catch (_: Exception) {
            false
        }

        /** Home screen only: is the keyguard still up? Live again the moment it isn't. */
        private fun updateLocked(why: String) {
            if (!isVisible || destroyed) return
            val l = keyguardLocked()
            if (l != locked) {
                locked = l
                Log.w(TAG, "wallpaper: keyguard ${if (l) "locked" else "unlocked"} ($why)")
                controller.refresh()
                publishStatus()
            }
            watchLock()
        }

        /**
         * USER_PRESENT / SCREEN_OFF receiver, registered only while it matters:
         * visible, Home screen only, and locked. Never while hidden.
         */
        private fun watchLock() {
            val want = isVisible && !destroyed && !isPreview && !settings.lockScreen && locked
            if (want == (lockWatch != null)) return
            if (want) {
                val r = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) =
                        updateLocked(if (i.action == Intent.ACTION_USER_PRESENT) "unlocked" else "screen off")
                }
                val f = IntentFilter(Intent.ACTION_USER_PRESENT).apply { addAction(Intent.ACTION_SCREEN_OFF) }
                // System broadcasts: no export flag needed (and the flag-taking overload is API 26+).
                app.registerReceiver(r, f)
                lockWatch = r
            } else {
                try { app.unregisterReceiver(lockWatch) } catch (_: Exception) {}
                lockWatch = null
            }
        }

        /**
         * Thermal status (Android 10+), only while visible: SEVERE or worse → the
         * still, until it's back to MODERATE ([PlayPolicy.hot]).
         */
        private fun watchHeat(on: Boolean) {
            if (Build.VERSION.SDK_INT < 29) return
            val pm = app.getSystemService(PowerManager::class.java) ?: return
            if (on) {
                if (thermal != null) return
                hot = PlayPolicy.hot(hot, pm.currentThermalStatus)
                val l = PowerManager.OnThermalStatusChangedListener { status ->
                    val h = PlayPolicy.hot(hot, status)
                    if (h != hot) {
                        hot = h
                        Log.w(TAG, "wallpaper: thermal status $status, ${if (h) "showing the still to cool down" else "cooled, playing again"}")
                        controller.refresh()
                        publishStatus()
                    }
                }
                pm.addThermalStatusListener(app.mainExecutor, l)
                thermal = l
            } else {
                (thermal as? PowerManager.OnThermalStatusChangedListener)?.let(pm::removeThermalStatusListener)
                thermal = null
            }
        }

        /** Measure our own PSS off the main thread, then publish it. [force] = heartbeat write. */
        private fun measure(force: Boolean = false) {
            if (isPreview) return
            memThread.execute {
                val kb = Diagnostics.selfPssKb()
                main.post {
                    if (destroyed) return@post
                    pssKb = kb ?: pssKb
                    if (kb != null && lastStatus?.state == WallpaperStatus.State.Live) {
                        peakPssKb = maxOf(peakPssKb ?: 0L, kb)
                    }
                    publishStatus(force)
                }
            }
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (settings.doubleTapToPause) gestures.onTouchEvent(event)
        }

        override fun onDestroy() {
            controller.destroy()
            watchHeat(false)
            main.removeCallbacks(lockRecheck)
            main.removeCallbacks(settleMeasure)
            main.removeCallbacks(beat); beating = false
            if (!isPreview) liveEngines--
            destroyed = true
            watchLock()
            publishStatus()
            super.onDestroy()
        }

        override fun onComputeColors(): WallpaperColors? = colors

        // ---- Decision ---------------------------------------------------------

        private fun decide(userPaused: Boolean): Show {
            val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) // sticky read, no receiver
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val c = Conditions(
                hasVideo = hasVideo,
                pauseOnLowBattery = settings.pauseOnLowBattery,
                batteryLow = PlayPolicy.isBatteryLow(level, scale, plugged),
                powerSave = power.isPowerSaveMode,
                userPaused = userPaused && settings.doubleTapToPause && !isPreview,
                pauseWhenHot = settings.pauseWhenHot,
                hot = hot,
                homeOnly = !settings.lockScreen && !isPreview,
                locked = locked,
            )
            reason = PlayPolicy.reason(c)
            return PlayPolicy.decide(c)
        }

        /**
         * Tell the app what we're doing (only when it changes, or [force] for the
         * heartbeat; never for the chooser preview).
         */
        private fun publishStatus(force: Boolean = false) {
            if (isPreview) return
            val state = when {
                !controller.isOpen -> WallpaperStatus.State.Released
                controller.isPaused -> WallpaperStatus.State.Paused
                reason == null -> WallpaperStatus.State.Live
                else -> WallpaperStatus.State.Still
            }
            val s = WallpaperStatus.Status(
                state, if (state == WallpaperStatus.State.Still) reason else null, controller.userPaused,
                // Another real engine (e.g. a separate lock-screen one) may still be alive.
                active = !destroyed || liveEngines > 0,
                pid = android.os.Process.myPid(),
                bornMs = bornMs,
                pssKb = pssKb,
                peakPssKb = peakPssKb,
                decoder = video?.decoder,
                hardware = video?.decoder?.let { video?.hardware },
                last = lastSession,
            )
            // Heartbeat: every BEAT_MS only while live (no timers otherwise).
            val live = state == WallpaperStatus.State.Live && !destroyed
            if (live != beating) {
                beating = live
                if (live) main.postDelayed(beat, BEAT_MS) else main.removeCallbacks(beat)
            }
            val changed = s != lastStatus
            if (!changed && !force) return
            if (changed && lastStatus?.state != s.state) measure() // the new state's footprint
            lastStatus = s
            WallpaperStatus.write(app, s.copy(beatMs = System.currentTimeMillis()))
        }

        // ---- Sessions ---------------------------------------------------------

        private fun openSession(config: Config, width: Int, height: Int, resume: Resume?): WallpaperSession<Resume> {
            val edit = config.edit ?: return BlankSession(width, height)
            return VideoSession(edit, config.settings, width, height, resume)
        }

        /** The session's output broke: rebuild it (once per showing). */
        private fun lost(session: WallpaperSession<Resume>) {
            if (controller.sessionLost(session)) Log.w(TAG, "wallpaper: surface lost, session rebuilt")
            else Log.w(TAG, "wallpaper: surface lost again; released until next shown")
            publishStatus()
        }

        /** Match the display to the video's frame rate (API 30+): smoother on 90/120 Hz, and cheaper. */
        private fun setFrameRate(fps: Float) {
            if (Build.VERSION.SDK_INT < 30 || isPreview) return
            try {
                val s = surfaceHolder.surface
                if (s.isValid) s.setFrameRate(fps.coerceAtLeast(0f), Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            } catch (e: Exception) {
                Log.w(TAG, "wallpaper: setFrameRate($fps) failed (${e.javaClass.simpleName})")
            }
        }

        /** No video saved (e.g. picked from the system list first): plain black, presented once. */
        private inner class BlankSession(w: Int, h: Int) : WallpaperSession<Resume> {
            private val renderer = GlVideoRenderer(
                surfaceHolder.surface, BLACK, onInputReady = {}, onFirstFrame = {},
                onLost = { main.post { lost(this@BlankSession) } }, presentEmpty = true,
            )
            init { resize(w, h) }
            override fun showLive(on: Boolean) = Unit
            override fun setShown(shown: Boolean) = Unit
            override fun resize(width: Int, height: Int) =
                renderer.update(Edit(""), RectF(0f, 0f, width.toFloat(), height.toFloat()), 0, 0, Look())
            override fun release(): Resume? { renderer.release(); return null }
        }

        private inner class VideoSession(
            edit: Edit, s: AppSettings, w: Int, h: Int, resume: Resume?,
        ) : WallpaperSession<Resume> {
            private var released = false
            private val cpuAtStart = Diagnostics.selfCpuTicks()
            private val startedAt = SystemClock.elapsedRealtime()
            val decoder: String? get() = if (player.decoding) player.decoderName else null
            val hardware: Boolean get() = player.decoderHardware
            private val player = EditedPlayer(app, edit.parsedUri, audible = false, clearColor = BLACK, compactBuffers = false).apply {
                // Always muted; same framing, look (incl. wallpaper dim) and loop rule as Preview.
                configure(edit.copy(muted = true), s.look(includeWallpaperDim = true), ignoreTrim = s.loopWhole)
                setLive(false) // decide first; the controller turns it on
                onRendererLost = { if (!released) lost(this@VideoSession) }
                onFrameRate = { fps -> if (!released) setFrameRate(fps) }
                onVideoInfo = { if (!released) publishStatus() }
            }

            init {
                if (resume != null) {
                    // Warm start: what was on screen, then live from the same spot.
                    player.setResume(resume.frame, resume.positionMs)
                } else {
                    // Cold start: the first frame of the trimmed loop.
                    val cached = StillCache.load(app, edit)
                    if (cached != null) useStill(cached) else extractStill(edit)
                }
                player.attachSurface(surfaceHolder.surface, w, h)
                video = this
            }

            private fun useStill(b: Bitmap) {
                player.setStill(b)
                if (Build.VERSION.SDK_INT >= 27) {
                    colors = try { WallpaperColors.fromBitmap(b) } catch (_: Exception) { null }
                    notifyColorsChanged()
                }
            }

            /** Cache miss: extract on a short-lived thread (only ever started while visible). */
            private fun extractStill(edit: Edit) {
                Thread({
                    val ok = StillCache.ensure(app, edit)
                    val b = if (ok) StillCache.load(app, edit) else null
                    if (b != null) main.post { if (!released) useStill(b) }
                }, "motionwall-still").start()
            }

            /** Settings → Performance's "Last session": what played, and what it cost us in CPU. */
            private fun recordSession() {
                val name = player.decoderName ?: return // never decoded: nothing to report
                val ms = SystemClock.elapsedRealtime() - startedAt
                val cpu = cpuAtStart?.let { a -> Diagnostics.selfCpuTicks()?.let { it - a } } ?: return
                lastSession = WallpaperStatus.Session(
                    player.videoW, player.videoH, player.videoFps, name, player.decoderHardware,
                    Diagnostics.cpuPercent(cpu, CLOCK_TICKS, ms, Runtime.getRuntime().availableProcessors()),
                    ms / 1000,
                )
            }

            override fun showLive(on: Boolean) = player.setLive(on)
            override fun setShown(shown: Boolean) { if (shown) player.resume() else player.pause() }
            override fun resize(width: Int, height: Int) = player.resize(width, height)
            override fun release(): Resume {
                released = true
                if (video === this) video = null
                recordSession()
                val frame = player.snapshot()
                val pos = player.positionMs
                setFrameRate(0f)
                player.release() // decoder + GL/EGL + bitmaps, synchronously
                return Resume(frame, pos)
            }
        }
    }

    private companion object {
        const val TAG = "motionwall"
        /** Non-preview engines alive in this process (main thread only). */
        var liveEngines = 0
        /** Heartbeat + memory reading while live. */
        const val BEAT_MS = 10_000L
        /** Follow-up memory reading after a release. */
        const val SETTLE_MS = 2_000L
        /** The one extra keyguard check after becoming visible. */
        const val LOCK_RECHECK_MS = 300L
        /** USER_HZ; 100 on Android. */
        val CLOCK_TICKS: Long by lazy {
            try { android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK) } catch (_: Exception) { 100L }
        }
        /** One idle thread for the occasional Debug.getMemoryInfo (slow-ish; never on main). */
        val memThread: java.util.concurrent.ExecutorService by lazy {
            java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "motionwall-mem").apply { isDaemon = true } }
        }
        /** Behind/without a video: black, never a coloured flash. */
        const val BLACK = 0xFF000000.toInt()
    }
}
