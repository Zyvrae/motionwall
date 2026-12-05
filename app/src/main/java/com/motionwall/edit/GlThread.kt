package com.motionwall.edit

import android.os.Handler
import android.os.HandlerThread

/**
 * The one GL thread shared by every [GlVideoRenderer] in the process. All EGL
 * setup, drawing and teardown is serialised here, so a renderer that is being
 * released always finishes before the next one creates its surface: sessions
 * can't overlap, however fast the wallpaper is shown and hidden. It idles (no
 * work, no wakeups) when nothing is rendering.
 */
internal object GlThread {
    private val thread = HandlerThread("motionwall-gl").apply { start() }
    val handler = Handler(thread.looper)

    /** The renderer whose EGL context is current on this thread (GL thread only). */
    var current: GlVideoRenderer? = null
}
