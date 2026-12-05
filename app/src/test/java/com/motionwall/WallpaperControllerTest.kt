package com.motionwall

import com.motionwall.wallpaper.Show
import com.motionwall.wallpaper.WallpaperController
import com.motionwall.wallpaper.WallpaperSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The engine lifecycle against a fake player/renderer session, on virtual time. */
class WallpaperControllerTest {

    /** What a released session hands the next one (frame + position). */
    private data class Resume(val from: Int, val positionMs: Long)

    /** Stands in for EditedPlayer + GlVideoRenderer on the wallpaper surface. */
    private inner class FakeSession(val id: Int, val config: String, val resume: Resume?) : WallpaperSession<Resume> {
        var live: Boolean? = null
        var playing = false
        var size = 0 to 0
        var released = 0
        var positionMs = 0L
        override fun showLive(on: Boolean) { check(released == 0) { "used after release" }; live = on }
        override fun setShown(shown: Boolean) { check(released == 0) { "used after release" }; playing = shown }
        override fun resize(width: Int, height: Int) { size = width to height }
        override fun release(): Resume {
            released++
            check(open.isEmpty() || open.single() !== this) // the controller forgot it first
            return Resume(id, positionMs)
        }
    }

    private var config = "edit-1"
    private var decision = Show.Live
    private val sessions = mutableListOf<FakeSession>()
    private val open get() = sessions.filter { it.released == 0 }
    private val clock = FakeScheduler()
    private val c = WallpaperController<String, Resume>(
        config = { config },
        open = { k, w, h, r ->
            check(open.isEmpty()) { "a second session while one is open" }
            FakeSession(sessions.size, k, r).also { it.size = w to h; sessions += it }
        },
        decide = { paused -> if (paused) Show.Still else decision },
        scheduler = clock,
        onOpened = { openedEvents++ },
        onReleased = { releasedEvents++ },
    )
    private var openedEvents = 0
    private var releasedEvents = 0
    private val grace = WallpaperController.GRACE_MS

    private fun assertNoLeaks() {
        assertTrue("at most one session", open.size <= 1)
        sessions.forEach { assertTrue("released at most once", it.released <= 1) }
    }

    private fun show() { c.surfaceChanged(1080, 2400); c.visibilityChanged(true) }

    @Test fun visibleCreatesAndPlays() {
        show()
        assertEquals(1, sessions.size)
        assertEquals(true, sessions[0].live)
        assertTrue(sessions[0].playing)
        assertEquals(1080 to 2400, sessions[0].size)
        assertNull(sessions[0].resume)                    // cold start
    }

    @Test fun hiddenPausesAtOnceAndReleasesAfterTheGracePeriod() {
        show()
        c.visibilityChanged(false)
        assertFalse(sessions[0].playing)                    // paused immediately
        assertEquals(0, sessions[0].released)
        assertTrue(c.isPaused)
        clock.advanceBy(grace - 1)
        assertEquals(0, sessions[0].released)
        clock.advanceBy(1)
        assertEquals(1, sessions[0].released)             // everything let go
        assertFalse(c.isOpen)
        assertEquals(0, clock.pending)                    // nothing left scheduled while hidden
    }

    @Test fun shownAgainWithinTheGracePeriodJustResumes() {
        show()
        c.visibilityChanged(false)
        clock.advanceBy(grace / 2)
        c.visibilityChanged(true)
        assertEquals(1, sessions.size)                    // same session, no rebuild
        assertTrue(sessions[0].playing)
        clock.advanceBy(grace * 4)
        assertEquals(0, sessions[0].released)             // the pending release was cancelled
        assertEquals(0, clock.pending)
    }

    @Test fun nextSessionResumesFromTheLastFrameAndPosition() {
        show()
        sessions[0].positionMs = 4_321
        c.visibilityChanged(false)
        clock.advanceBy(grace)
        c.visibilityChanged(true)
        assertEquals(2, sessions.size)
        assertEquals(Resume(from = 0, positionMs = 4_321), sessions[1].resume)
    }

    @Test fun changedEditStartsCold() {
        show()
        c.visibilityChanged(false)
        clock.advanceBy(grace)
        config = "edit-2"
        c.visibilityChanged(true)
        assertEquals("edit-2", sessions[1].config)
        assertNull(sessions[1].resume)                    // old frame belongs to another edit
    }

    @Test fun rapidShowHideStorm() {
        c.surfaceChanged(1080, 2400)
        var expectedSessions = 0
        var wasOpen = false
        repeat(500) { i ->
            val gap = longArrayOf(0, 16, 120, 700, grace - 1, grace, grace + 300)[i % 7]
            c.visibilityChanged(true)
            if (!wasOpen) expectedSessions++
            c.visibilityChanged(true)                     // duplicate visible: no second session
            assertTrue(open.single().playing)
            c.visibilityChanged(false)
            c.visibilityChanged(false)                    // duplicate hidden: no double release
            clock.advanceBy(gap)
            wasOpen = c.isOpen
            assertNoLeaks()
            assertTrue("at most one pending release", clock.pending <= 1)
        }
        assertEquals(expectedSessions, sessions.size)
        clock.advanceBy(grace)
        assertFalse(c.isOpen)
        assertTrue(sessions.all { it.released == 1 })
        // Every warm session got the previous one's resume state.
        sessions.drop(1).forEachIndexed { i, s -> assertEquals(i, s.resume?.from) }
    }

    @Test fun nothingOpensWithoutASurfaceOrWhileHidden() {
        c.visibilityChanged(true)
        assertTrue(sessions.isEmpty())                    // visible but no surface yet
        c.visibilityChanged(false)
        c.surfaceChanged(1080, 2400)
        assertTrue(sessions.isEmpty())                    // surface but hidden
        c.visibilityChanged(true)
        assertEquals(1, sessions.size)
    }

    @Test fun surfaceDestroyedReleasesImmediately() {
        show()
        c.visibilityChanged(false)
        c.surfaceDestroyed()                              // no waiting: the surface is going away
        assertEquals(1, sessions[0].released)
        assertEquals(0, clock.pending)
        c.surfaceChanged(1080, 2400)
        c.visibilityChanged(true)
        assertEquals(2, sessions.size)
        assertEquals(0, sessions[1].resume?.from)         // still resumes where it was
        assertNoLeaks()
    }

    @Test fun newSurfaceWhileVisibleComesBack() {
        show()
        c.surfaceDestroyed()
        c.surfaceChanged(1080, 2400)
        assertEquals(2, sessions.size)
        assertEquals(true, sessions[1].live)
        assertNoLeaks()
    }

    @Test fun resizeGoesToTheOpenSession() {
        show()
        c.surfaceChanged(2400, 1080)
        assertEquals(1, sessions.size)
        assertEquals(2400 to 1080, sessions[0].size)
    }

    @Test fun destroyReleasesAndStaysClosed() {
        show()
        c.visibilityChanged(false)
        c.destroy()
        assertEquals(1, sessions[0].released)
        assertEquals(0, clock.pending)
        c.visibilityChanged(true)
        c.surfaceChanged(1080, 2400)
        assertEquals(1, sessions.size)
    }

    @Test fun stillDecisionNeverDecodes() {
        decision = Show.Still
        show()
        assertEquals(false, sessions[0].live)
        decision = Show.Live
        c.refresh()
        assertEquals(true, sessions[0].live)
    }

    @Test fun reloadsChangedEditOnNextVisible() {
        show()
        config = "edit-2"                                 // edited while the app was open
        c.visibilityChanged(true)                         // still visible + changed config → rebuilt now
        assertEquals("edit-2", open.single().config)
        assertNoLeaks()
    }

    @Test fun doubleTapTogglesStillAndLive() {
        assertFalse(c.doubleTap())                        // nothing showing: ignored
        show()
        assertTrue(c.doubleTap())
        assertEquals(false, sessions[0].live)
        assertTrue(c.doubleTap())
        assertEquals(true, sessions[0].live)
        c.visibilityChanged(false)
        assertFalse(c.doubleTap())                        // hidden (grace window): ignored
        assertEquals(1, sessions.size)                    // toggling never rebuilds
    }

    @Test fun lostSurfaceRebuildsOncePerShowing() {
        show()
        assertTrue(c.sessionLost(sessions[0]))
        assertEquals(2, sessions.size)
        assertEquals(1, sessions[0].released)
        assertEquals(true, sessions[1].live)
        assertFalse(c.sessionLost(sessions[1]))           // again in the same showing: released, no loop
        assertEquals(2, sessions.size)
        assertFalse(c.isOpen)
        assertNoLeaks()
        c.visibilityChanged(false)
        c.visibilityChanged(true)                         // next showing: fresh allowance
        assertEquals(3, sessions.size)
        assertTrue(c.sessionLost(sessions[2]))
        assertEquals(4, sessions.size)
        assertNoLeaks()
    }

    @Test fun staleLossReportIsIgnored() {
        show()
        val old = sessions[0]
        c.visibilityChanged(false)
        clock.advanceBy(grace)
        c.visibilityChanged(true)
        assertFalse(c.sessionLost(old))                   // that session is already gone
        assertEquals(2, sessions.size)
        assertSame(sessions[1], open.single())
    }

    @Test fun unlockWhileVisibleGoesLiveWithoutANewSession() {
        // Home screen only, keyguard up: the still, no decoder.
        decision = Show.Still
        show()
        assertEquals(false, sessions[0].live)
        // USER_PRESENT → the engine re-decides.
        decision = Show.Live
        c.refresh()
        assertEquals(true, sessions[0].live)
        assertEquals(1, sessions.size)                    // same session: no double create
        assertEquals(1, openedEvents)
        assertNoLeaks()
    }

    @Test fun refreshWhileHiddenDoesNothing() {
        decision = Show.Still
        show()
        c.visibilityChanged(false)
        decision = Show.Live
        c.refresh()
        assertEquals(false, sessions[0].live)
        clock.advanceBy(grace)
        c.refresh()
        assertEquals(1, sessions.size)
    }

    @Test fun openAndFullReleaseAreReported() {
        show()
        assertEquals(1 to 0, openedEvents to releasedEvents)
        c.visibilityChanged(false)
        assertEquals(0, releasedEvents)                   // paused only
        clock.advanceBy(grace)
        assertEquals(1, releasedEvents)                   // → the service re-measures its idle memory
        show()
        assertEquals(2 to 1, openedEvents to releasedEvents) // resumed session reported too
        c.surfaceDestroyed()
        assertEquals(2, releasedEvents)
    }
}
