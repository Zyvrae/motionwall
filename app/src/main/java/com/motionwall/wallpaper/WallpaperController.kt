package com.motionwall.wallpaper

/** One live rendering of the wallpaper: renderer + (maybe) decoder on one surface. */
interface WallpaperSession<R> {
    /** true = decode and show video; false = release the decoder and show the still. */
    fun showLive(on: Boolean)
    /** Shown: play. Hidden: pause at once (the session stays, for a quick return). */
    fun setShown(shown: Boolean)
    fun resize(width: Int, height: Int)
    /**
     * Free EVERYTHING (decoder, GL/EGL, bitmaps), synchronously. Returns what the
     * next session needs to pick up seamlessly (last frame + position), if any.
     */
    fun release(): R?
}

/**
 * The wallpaper engine's lifecycle, free of Android so it can be unit-tested.
 * All calls on one thread (the engine's main thread), so creates and releases
 * are strictly ordered; the renderer's GL work is serialised on its own single
 * thread, so two sessions can never overlap on the surface.
 *
 * - A session exists only while the engine has a sized surface and is shown,
 *   or was hidden less than [graceMs] ago.
 * - Hidden → the session pauses at once and is fully released [graceMs] later.
 *   Shown again inside that window → it just resumes (rapid on/off never
 *   rebuilds). Surface destroyed or engine destroyed → released immediately.
 * - Every release hands back a resume state (last frame + position); the next
 *   session for the SAME config starts from it. A changed config starts cold.
 * - Reload: on each becoming-visible the saved config is compared with the
 *   session's; if it changed, the session is rebuilt.
 * - [doubleTap] toggles a user pause; [refresh] re-runs the decision.
 * - [sessionLost]: the output broke. Rebuilt once per showing; a second loss
 *   releases it until the next showing or surface.
 */
class WallpaperController<K, R>(
    private val config: () -> K,
    private val open: (config: K, width: Int, height: Int, resume: R?) -> WallpaperSession<R>,
    private val decide: (userPaused: Boolean) -> Show,
    private val scheduler: Scheduler,
    private val graceMs: Long = GRACE_MS,
    /** A session was just created (cold or resumed). */
    private val onOpened: () -> Unit = {},
    /** A session was just fully released (decoder, GL/EGL gone). */
    private val onReleased: () -> Unit = {},
) {
    var userPaused = false
        private set
    val isOpen: Boolean get() = session != null
    /** Hidden but not yet released (inside the grace window). */
    val isPaused: Boolean get() = session != null && !visible

    private var visible = false
    private var width = 0
    private var height = 0
    private var destroyed = false
    private var session: WallpaperSession<R>? = null
    private var sessionConfig: K? = null
    private var rebuiltThisShowing = false
    private var resume: R? = null
    private var resumeConfig: K? = null
    private var releasePending = false

    private val releaseLater = Runnable {
        releasePending = false
        if (!visible) close()
    }

    fun surfaceChanged(w: Int, h: Int) {
        width = w
        height = h
        session?.resize(w, h)
        sync()
    }

    fun surfaceDestroyed() {
        width = 0
        height = 0
        rebuiltThisShowing = false
        cancelRelease()
        close()
    }

    fun visibilityChanged(v: Boolean) {
        if (v == visible) { if (v) sync(); return }
        visible = v
        if (v) {
            cancelRelease()
            session?.setShown(true)
            sync()
        } else {
            rebuiltThisShowing = false
            val s = session ?: return
            s.setShown(false)
            releasePending = true
            scheduler.post(graceMs, releaseLater)
        }
    }

    /** Toggle the user pause. Returns false (and does nothing) while not showing. */
    fun doubleTap(): Boolean {
        if (session == null || !visible) return false
        userPaused = !userPaused
        apply()
        return true
    }

    /** Conditions changed while visible: decide again. */
    fun refresh() { if (visible) apply() }

    fun destroy() {
        destroyed = true
        visible = false
        cancelRelease()
        close()
    }

    /**
     * [from] can't render any more. Returns true if it was rebuilt; false if it
     * was stale (already replaced) or this showing already used its rebuild.
     */
    fun sessionLost(from: WallpaperSession<R>): Boolean {
        if (session !== from) return false
        close()
        if (rebuiltThisShowing) return false
        rebuiltThisShowing = true
        sync()
        return session != null
    }

    private fun cancelRelease() {
        if (!releasePending) return
        releasePending = false
        scheduler.cancel(releaseLater)
    }

    private fun sync() {
        if (destroyed || !visible || width <= 0 || height <= 0) return
        val now = config()
        if (session != null && now != sessionConfig) close() // edited since: rebuild
        if (session == null) {
            val r = if (resumeConfig == now) resume else null
            // Handed over (or stale): don't keep the frame alive alongside the new session.
            resume = null
            resumeConfig = null
            session = open(now, width, height, r).also { it.setShown(true) }
            sessionConfig = now
            apply()
            onOpened()
            return
        }
        apply()
    }

    private fun apply() {
        session?.showLive(decide(userPaused) == Show.Live)
    }

    private fun close() {
        val s = session ?: return
        val k = sessionConfig
        session = null
        sessionConfig = null
        resume = s.release()
        resumeConfig = if (resume != null) k else null
        onReleased()
    }

    companion object {
        /** Hidden this long before a full release; a quick return just resumes. */
        const val GRACE_MS = 1_500L
    }
}
