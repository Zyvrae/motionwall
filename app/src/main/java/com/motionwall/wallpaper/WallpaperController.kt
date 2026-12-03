package com.motionwall.wallpaper

/** One live rendering of the wallpaper: renderer + (maybe) decoder on one surface. */
interface WallpaperSession {
    /** true = decode and show video; false = release the decoder and show the still. */
    fun showLive(on: Boolean)
    fun resize(width: Int, height: Int)
    /** Free EVERYTHING: decoder, GL/EGL, bitmaps. Must be synchronous. */
    fun release()
}

/**
 * The wallpaper engine's lifecycle, free of Android so it can be unit-tested.
 * All calls on one thread (the engine's main thread).
 *
 * - A session exists only while the engine is visible AND has a sized surface.
 *   Hidden, surface destroyed or engine destroyed → it is fully released.
 * - Quick visible/hidden flapping is safe: at most one session, never a double
 *   create, every create matched by exactly one release.
 * - Reload: on each becoming-visible the saved config ([config], e.g. Edit +
 *   settings) is compared with the session's; if it changed, the session is
 *   rebuilt. No need to re-apply the wallpaper after editing.
 * - [doubleTap] toggles a user pause; [refresh] re-runs the decision (e.g. on unlock).
 * - [sessionLost]: the session's output broke (EGL surface lost). Rebuilt once
 *   per showing; a second loss in the same showing releases it until the next
 *   visible or new surface, so a broken surface can't cause a rebuild loop.
 */
class WallpaperController<K>(
    private val config: () -> K,
    private val open: (config: K, width: Int, height: Int) -> WallpaperSession,
    private val decide: (userPaused: Boolean) -> Show,
) {
    var userPaused = false
        private set
    val isOpen: Boolean get() = session != null

    private var visible = false
    private var width = 0
    private var height = 0
    private var destroyed = false
    private var session: WallpaperSession? = null
    private var sessionConfig: K? = null
    private var rebuiltThisShowing = false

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
        close()
    }

    fun visibilityChanged(v: Boolean) {
        visible = v
        if (v) sync() else { rebuiltThisShowing = false; close() }
    }

    /**
     * [from] can't render any more. Returns true if it was rebuilt; false if it
     * was stale (already replaced) or this showing already used its rebuild.
     */
    fun sessionLost(from: WallpaperSession): Boolean {
        if (session !== from) return false
        close()
        if (rebuiltThisShowing) return false
        rebuiltThisShowing = true
        sync()
        return session != null
    }

    /** Toggle the user pause. Returns false (and does nothing) while not showing. */
    fun doubleTap(): Boolean {
        if (session == null) return false
        userPaused = !userPaused
        apply()
        return true
    }

    /** Conditions changed while visible (e.g. the user unlocked): decide again. */
    fun refresh() = apply()

    fun destroy() {
        destroyed = true
        visible = false
        close()
    }

    private fun sync() {
        if (destroyed || !visible || width <= 0 || height <= 0) return
        val now = config()
        if (session != null && now != sessionConfig) close() // edited since: rebuild
        if (session == null) {
            session = open(now, width, height)
            sessionConfig = now
        }
        apply()
    }

    private fun apply() {
        session?.showLive(decide(userPaused) == Show.Live)
    }

    private fun close() {
        val s = session ?: return
        session = null
        sessionConfig = null
        s.release()
    }
}
