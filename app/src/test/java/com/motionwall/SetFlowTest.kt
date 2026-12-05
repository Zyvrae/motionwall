package com.motionwall

import com.motionwall.wallpaper.SetFlow
import com.motionwall.wallpaper.SetFlow.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Set as wallpaper": re-checks until active, never sticky, never opens the list by itself. */
class SetFlowTest {
    private val clock = FakeScheduler()
    private var active = false
    private var changeExists = true
    private var listExists = true
    private var changeOpened = 0
    private var listOpened = 0
    private var checks = 0
    private val outcomes = mutableListOf<Outcome>()
    private val logs = mutableListOf<String>()
    private val flow = SetFlow(
        clock,
        isActive = { checks++; active },
        openChange = { changeOpened++; changeExists },
        openList = { if (listExists) listOpened++; listExists },
        report = { outcomes += it },
        log = { logs += it },
    )

    @Test fun opensTheSystemPreviewNotTheList() {
        flow.start()
        assertEquals(1, changeOpened)
        assertEquals(0, listOpened)
        assertEquals(emptyList<Outcome>(), outcomes)
    }

    @Test fun checksAtHalfOneAndAHalfThreeAndFiveSeconds() {
        flow.start()
        flow.returned()
        val at = mutableListOf<Long>()
        repeat(6_000) { clock.advanceBy(1); if (checks > at.size) at += clock.now }
        assertEquals(listOf(500L, 1_500L, 3_000L, 5_000L), at)
        assertEquals(listOf(Outcome.NotYet), outcomes)
        assertEquals(0, listOpened)                         // never auto-opens the list
        assertEquals(0, clock.pending)
        assertEquals(4, logs.count { it.contains("not active yet") }) // every check is logged
    }

    @Test fun engineStartingLateStillCountsAsSet() {
        flow.start()
        flow.returned()
        clock.advanceBy(2_000)                             // 0.5 s and 1.5 s: not yet
        active = true                                      // engine created a moment later
        clock.advanceBy(1_000)                             // 3 s check
        assertEquals(listOf(Outcome.Set), outcomes)
        assertEquals(0, clock.pending)                      // stops checking once active
        assertFalse(flow.pending)
    }

    @Test fun everyResumeChecksUntilActive_notSticky() {
        flow.start(); flow.returned(); clock.advanceBy(10_000)
        assertEquals(listOf(Outcome.NotYet), outcomes)
        assertTrue(flow.pending)
        flow.resumed()                                      // still not
        assertEquals(listOf(Outcome.NotYet), outcomes)
        active = true
        flow.resumed()                                      // e.g. the user set it from system settings
        assertEquals(listOf(Outcome.NotYet, Outcome.Set), outcomes)
        flow.resumed()                                      // done: no more checks or reports
        assertEquals(2, outcomes.size)
    }

    @Test fun resumeWithoutASetDoesNothing() {
        flow.resumed()
        assertEquals(0, checks)
    }

    @Test fun listOnlyWhenThePreviewScreenDoesNotExist() {
        changeExists = false
        flow.start()
        assertEquals(1, listOpened)
        assertEquals(listOf(Outcome.ListOpened), outcomes)
        listExists = false
        flow.start()
        assertEquals(listOf(Outcome.ListOpened, Outcome.NoPicker), outcomes)
    }

    @Test fun repeatedReturnsCheckOnceEach() {
        flow.start(); flow.returned(); flow.returned()
        clock.advanceBy(10_000)
        assertEquals(listOf(Outcome.NotYet), outcomes)
        assertEquals(4, checks)
    }
}
