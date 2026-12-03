package com.motionwall

import com.motionwall.wallpaper.SetFlow
import com.motionwall.wallpaper.SetFlow.Outcome
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Set as wallpaper": the live-wallpaper list is never opened automatically. */
class SetFlowTest {
    private val clock = FakeScheduler()
    private var active = false
    private var changeExists = true
    private var listExists = true
    private var changeOpened = 0
    private var listOpened = 0
    private val outcomes = mutableListOf<Outcome>()
    private val flow = SetFlow(
        clock,
        isActive = { active },
        openChange = { changeOpened++; changeExists },
        openList = { if (listExists) listOpened++; listExists },
        report = { outcomes += it },
    )

    @Test fun opensTheSystemPreviewNotTheList() {
        flow.start()
        assertEquals(1, changeOpened)
        assertEquals(0, listOpened)
        assertEquals(emptyList<Outcome>(), outcomes)
    }

    @Test fun quickReturnNeverOpensTheList() {
        // HyperOS can return at once; that used to trigger the chooser. Not any more.
        flow.start()
        flow.returned()
        clock.advanceBy(10_000)
        assertEquals(0, listOpened)
        assertEquals(listOf(Outcome.NotYet), outcomes)
        assertEquals(0, clock.pending)
    }

    @Test fun engineStartingLateStillCountsAsSet() {
        flow.start()
        flow.returned()
        clock.advanceBy(SetFlow.RECHECK_MS) // not yet
        active = true                       // engine onCreate lands a moment later
        clock.advanceBy(SetFlow.LAST_CHECK_MS)
        assertEquals(listOf(Outcome.Set), outcomes)
        assertEquals(0, listOpened)
    }

    @Test fun setRightAway() {
        flow.start()
        active = true
        flow.returned()
        clock.advanceBy(SetFlow.RECHECK_MS)
        assertEquals(listOf(Outcome.Set), outcomes)
        assertEquals(0, clock.pending)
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

    @Test fun listOpensOnlyOnTheUsersTap() {
        flow.start(); flow.returned(); clock.advanceBy(10_000)
        assertEquals(0, listOpened)
        flow.openListByUser()
        assertEquals(1, listOpened)
    }

    @Test fun repeatedReturnsCheckOnce() {
        flow.start(); flow.returned(); flow.returned()
        clock.advanceBy(10_000)
        assertEquals(listOf(Outcome.NotYet), outcomes)
    }
}
