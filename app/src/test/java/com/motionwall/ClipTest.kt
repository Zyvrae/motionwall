package com.motionwall

import com.motionwall.edit.Clip
import com.motionwall.edit.Edit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The trimmed section ExoPlayer clips to, and where a resumed session starts inside it. */
class ClipTest {
    private val e = Edit("content://v/1", trimStartMs = 2_000, trimEndMs = 7_000)

    @Test fun trimBecomesAClip() {
        assertEquals(Clip(2_000, 7_000), Clip.of(e, ignoreTrim = false, durationMs = 10_000))
        assertNull(Clip.of(Edit("content://v/1"), ignoreTrim = false))          // untrimmed: whole file
        assertNull(Clip.of(e, ignoreTrim = true))                                // Loop: whole video
        // An end at (or past) the real duration is no end at all.
        assertEquals(Clip(2_000, null), Clip.of(e.copy(trimEndMs = 10_000), ignoreTrim = false, durationMs = 10_000))
    }

    @Test fun resumeStartsAtTheSavedPosition() {
        val c = Clip(2_000, 7_000)
        assertEquals(3_500L, Clip.startWithin(c, resumeMs = 5_500))              // clip-relative
        assertEquals(5_500L, Clip.startWithin(null, resumeMs = 5_500, durationMs = 10_000))
    }

    @Test fun resumeOutsideTheClipStartsOver() {
        val c = Clip(2_000, 7_000)
        assertEquals(0L, Clip.startWithin(c, resumeMs = null))                   // cold start
        assertEquals(0L, Clip.startWithin(c, resumeMs = 1_000))                  // before the trim
        assertEquals(0L, Clip.startWithin(c, resumeMs = 7_500))                  // after it (trim changed)
        assertEquals(0L, Clip.startWithin(c, resumeMs = 7_000 - Clip.END_GUARD_MS)) // would loop at once
        assertEquals(4_899L, Clip.startWithin(c, resumeMs = 6_899))
    }
}
