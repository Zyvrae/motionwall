package com.motionwall

import com.motionwall.wallpaper.Show
import com.motionwall.wallpaper.WallpaperController
import com.motionwall.wallpaper.WallpaperSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The engine lifecycle against a fake player/renderer session. */
class WallpaperControllerTest {

    /** Stands in for EditedPlayer + GlVideoRenderer on the wallpaper surface. */
    private class FakeSession(val config: String) : WallpaperSession {
        var live: Boolean? = null
        var size = 0 to 0
        var released = 0
        override fun showLive(on: Boolean) { check(released == 0) { "used after release" }; live = on }
        override fun resize(width: Int, height: Int) { size = width to height }
        override fun release() { released++ }
    }

    private var config = "edit-1"
    private var decision = Show.Live
    private val sessions = mutableListOf<FakeSession>()
    private val open get() = sessions.filter { it.released == 0 }
    private val c = WallpaperController(
        config = { config },
        open = { k, w, h -> FakeSession(k).also { it.size = w to h; sessions += it } },
        decide = { paused -> if (paused) Show.Still else decision },
    )

    private fun assertNoLeaks() {
        assertTrue("at most one session", open.size <= 1)
        sessions.forEach { assertTrue("released at most once", it.released <= 1) }
    }

    @Test fun visibleCreatesAndPlays_hiddenReleasesEverything() {
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        assertEquals(1, sessions.size)
        assertEquals(true, sessions[0].live)
        assertEquals(1080 to 2400, sessions[0].size)
        c.visibilityChanged(false)
        assertEquals(1, sessions[0].released)
        assertFalse(c.isOpen)
    }

    @Test fun nothingOpensWithoutASurfaceOrWhileHidden() {
        c.visibilityChanged(true)
        assertTrue(sessions.isEmpty())          // visible but no surface yet
        c.visibilityChanged(false)
        c.surfaceChanged(1080, 2400)
        assertTrue(sessions.isEmpty())          // surface but hidden
        c.visibilityChanged(true)
        assertEquals(1, sessions.size)
    }

    @Test fun flappingNeverLeaksOrDoubleCreates() {
        c.surfaceChanged(1080, 2400)
        repeat(50) {
            c.visibilityChanged(true)
            c.visibilityChanged(true)   // duplicate visible: no second session
            c.visibilityChanged(false)
            c.visibilityChanged(false)  // duplicate hidden: no double release
            assertNoLeaks()
        }
        assertEquals(50, sessions.size)
        assertTrue(sessions.all { it.released == 1 })
        assertFalse(c.isOpen)
    }

    @Test fun surfaceDestroyedReleasesAndComesBack() {
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        c.surfaceDestroyed()
        assertEquals(1, sessions[0].released)
        c.surfaceChanged(1080, 2400)          // new surface while still visible
        assertEquals(2, sessions.size)
        assertEquals(true, sessions[1].live)
        assertNoLeaks()
    }

    @Test fun resizeGoesToTheOpenSession() {
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        c.surfaceChanged(2400, 1080)
        assertEquals(1, sessions.size)
        assertEquals(2400 to 1080, sessions[0].size)
    }

    @Test fun destroyReleasesAndStaysClosed() {
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        c.destroy()
        assertEquals(1, sessions[0].released)
        c.visibilityChanged(true)
        c.surfaceChanged(1080, 2400)
        assertEquals(1, sessions.size)
    }

    @Test fun stillDecisionNeverDecodes() {
        decision = Show.Still
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        assertEquals(false, sessions[0].live)
        decision = Show.Live                   // e.g. unlocked
        c.refresh()
        assertEquals(true, sessions[0].live)
    }

    @Test fun reloadsChangedEditOnNextVisible() {
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        c.visibilityChanged(false)
        c.visibilityChanged(true)
        assertEquals(2, sessions.size)          // hidden always releases; same config reopens
        config = "edit-2"                      // the user edited while the app was open
        c.visibilityChanged(true)              // still visible + changed config → rebuilt now
        assertEquals("edit-2", open.single().config)
        assertNoLeaks()
    }

    @Test fun doubleTapTogglesStillAndLive() {
        assertFalse(c.doubleTap())             // nothing showing: ignored
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        assertTrue(c.doubleTap())
        assertEquals(false, sessions[0].live)
        assertTrue(c.doubleTap())
        assertEquals(true, sessions[0].live)
        assertEquals(1, sessions.size)         // toggling never rebuilds
    }

    @Test fun lostSurfaceRebuildsOncePerShowing() {
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        assertTrue(c.sessionLost(sessions[0]))
        assertEquals(2, sessions.size)
        assertEquals(1, sessions[0].released)
        assertEquals(true, sessions[1].live)
        // Lost again in the same showing: released, not rebuilt (no loop).
        assertFalse(c.sessionLost(sessions[1]))
        assertEquals(2, sessions.size)
        assertFalse(c.isOpen)
        assertNoLeaks()
        // Next showing gets a fresh session and a fresh rebuild allowance.
        c.visibilityChanged(false)
        c.visibilityChanged(true)
        assertEquals(3, sessions.size)
        assertTrue(c.sessionLost(sessions[2]))
        assertEquals(4, sessions.size)
        assertNoLeaks()
    }

    @Test fun staleLossReportIsIgnored() {
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        val old = sessions[0]
        c.visibilityChanged(false)
        c.visibilityChanged(true)
        assertFalse(c.sessionLost(old))        // that session is already gone
        assertEquals(2, sessions.size)
        assertTrue(c.isOpen)
    }
}
