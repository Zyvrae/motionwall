package com.motionwall

import com.motionwall.edit.Edit
import com.motionwall.edit.Framing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure framing math: snapping, stretch, and edit persistence. */
class FramingTest {
    // A 1920x1080 landscape clip on a 9:19.5 phone.
    private val w = 1920
    private val h = 1080
    private val aspect = 9f / 19.5f
    private val tol = 0.03f

    @Test
    fun snapsNearCentreToExactCentre() {
        val e = Edit("x", zoom = 1.5f, offsetX = 0.02f, offsetY = -0.015f)
        val s = Framing.snap(e, w, h, aspect, tol, tol)
        assertEquals(0f, s.edit.offsetX, 0f)
        assertEquals(0f, s.edit.offsetY, 0f)
        assertTrue(s.centreX && s.centreY)
    }

    @Test
    fun leavesFarFromGuidesAlone() {
        val e = Edit("x", zoom = 1.5f, offsetX = 0.2f)
        val s = Framing.snap(e, w, h, aspect, tol, tol)
        assertEquals(0.2f, s.edit.offsetX, 1e-6f)
        assertFalse(s.centreX)
    }

    @Test
    fun snapsShrunkVideoEdgeOntoFrameEdge() {
        // Fit zoom: the video spans the full width, so only vertical travel exists.
        val fit = Framing.containZoom(w, h, 0, aspect)
        val (_, maxY) = Framing.maxOffset(Edit("x", zoom = fit), w, h, aspect)
        val e = Edit("x", zoom = fit, offsetY = maxY - 0.01f)
        val s = Framing.snap(e, w, h, aspect, tol, tol)
        assertEquals(maxY, s.edit.offsetY, 1e-5f)
        assertTrue(s.edgeY)
    }

    @Test
    fun snapsZoomToCoverAndToFit() {
        assertEquals(1f, Framing.snap(Edit("x", zoom = 1.02f), w, h, aspect, tol, tol).edit.zoom, 0f)
        val fit = Framing.containZoom(w, h, 0, aspect)
        assertEquals(fit, Framing.snap(Edit("x", zoom = fit * 1.02f), w, h, aspect, tol, tol).edit.zoom, 0f)
    }

    @Test
    fun stretchHasNoTravelAndNeverSnaps() {
        val e = Edit("x", stretch = true, zoom = 2f, offsetX = 0.3f)
        assertEquals(0f to 0f, Framing.maxOffset(e, w, h, aspect))
        val c = Framing.clamp(e, w, h, aspect)
        assertEquals(1f, c.zoom, 0f)
        assertEquals(0f, c.offsetX, 0f)
        assertEquals(e, Framing.snap(e, w, h, aspect, tol, tol).edit)
    }

    @Test
    fun editRoundTripsAndReadsOldSaves() {
        val e = Edit("content://v/1", zoom = 0.7f, rotation = 90, speed = 0.75f, muted = false, stretch = true)
        assertEquals(e, Edit.decode(e.encode()))
        // v4 saves had 9 fields (no stretch).
        val old = e.copy(stretch = false).encode().substringBeforeLast("\n")
        assertEquals(e.copy(stretch = false), Edit.decode(old))
    }
}
