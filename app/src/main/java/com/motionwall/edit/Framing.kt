package com.motionwall.edit

import android.graphics.Matrix
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The one place that turns an [Edit] into pixels. Pure math, no views or GL.
 * [GlVideoRenderer] uses [contentMatrix] for both the in-app preview and (Phase 2)
 * the wallpaper, so the wallpaper matches the preview exactly.
 *
 * zoom = 1 means "just covers the frame". Below 1 the video is smaller than the
 * frame and the renderer fills the whole surface behind it with a blurred copy.
 */
object Framing {

    /** Display size after rotation. */
    fun rotated(videoW: Int, videoH: Int, rotation: Int): Pair<Float, Float> =
        if (rotation % 180 == 0) videoW.toFloat() to videoH.toFloat()
        else videoH.toFloat() to videoW.toFloat()

    /**
     * Maps video display pixels (0..videoW, 0..videoH; y down) to output pixels:
     * centre, rotate, scale to cover [frame] times zoom, then centre in [frame]
     * plus the offset.
     */
    fun contentMatrix(frame: RectF, videoW: Int, videoH: Int, e: Edit): Matrix {
        val m = Matrix()
        m.setTranslate(-videoW / 2f, -videoH / 2f)
        m.postRotate(e.rotation.toFloat())
        val (rw, rh) = rotated(videoW, videoH, e.rotation)
        if (e.stretch) {
            // Stretch to fill: each axis scaled to the frame on its own. No zoom/offset.
            m.postScale(frame.width() / rw, frame.height() / rh)
            m.postTranslate(frame.centerX(), frame.centerY())
            return m
        }
        val s = max(frame.width() / rw, frame.height() / rh) * e.zoom
        m.postScale(s, s)
        m.postTranslate(
            frame.centerX() + e.offsetX * frame.width(),
            frame.centerY() + e.offsetY * frame.height(),
        )
        return m
    }

    /** Output-pixel bounds of the video under [contentMatrix]. */
    fun contentBounds(frame: RectF, videoW: Int, videoH: Int, e: Edit): RectF {
        val r = RectF(0f, 0f, videoW.toFloat(), videoH.toFloat())
        contentMatrix(frame, videoW, videoH, e).mapRect(r)
        return r
    }

    /** True when the video leaves part of [frame] uncovered (needs the blurred fill). */
    fun leavesGaps(frame: RectF, videoW: Int, videoH: Int, e: Edit): Boolean {
        if (videoW == 0 || videoH == 0) return false
        val b = contentBounds(frame, videoW, videoH, e)
        val eps = 0.5f
        return b.left > frame.left + eps || b.top > frame.top + eps ||
            b.right < frame.right - eps || b.bottom < frame.bottom - eps
    }

    /**
     * Largest |offset| per axis. Larger than the frame: the frame stays covered.
     * Smaller than the frame (shrunk): the video stays inside the frame.
     */
    fun maxOffset(e: Edit, videoW: Int, videoH: Int, frameAspect: Float): Pair<Float, Float> {
        if (videoW == 0 || videoH == 0 || e.stretch) return 0f to 0f
        val (cw, ch) = contentSize(e, videoW, videoH, frameAspect)
        return abs(cw - 1f) / 2f to abs(ch - 1f) / 2f
    }

    /** Content size in frame widths / frame heights. */
    fun contentSize(e: Edit, videoW: Int, videoH: Int, frameAspect: Float): Pair<Float, Float> {
        if (videoW == 0 || videoH == 0 || e.stretch) return 1f to 1f
        val (rw, rh) = rotated(videoW, videoH, e.rotation)
        // Units where the frame is (aspect x 1).
        val s = max(frameAspect / rw, 1f / rh) * e.zoom
        return (rw * s) / frameAspect to rh * s
    }

    /**
     * Zoom at which the whole video fits inside the frame ("Fit with blur").
     * 1 = already exactly covers; < 1 for anything that has to shrink to fit.
     */
    fun containZoom(videoW: Int, videoH: Int, rotation: Int, frameAspect: Float): Float {
        if (videoW == 0 || videoH == 0) return 1f
        val (rw, rh) = rotated(videoW, videoH, rotation)
        val cover = max(frameAspect / rw, 1f / rh)
        val contain = min(frameAspect / rw, 1f / rh)
        return contain / cover
    }

    /** Lowest allowed zoom: 0.5×, or lower if that's what it takes to fit the whole video. */
    fun minZoom(videoW: Int, videoH: Int, rotation: Int, frameAspect: Float): Float =
        min(Edit.MinZoom, containZoom(videoW, videoH, rotation, frameAspect))

    fun clamp(e: Edit, videoW: Int, videoH: Int, frameAspect: Float): Edit {
        if (e.stretch) return e.copy(zoom = 1f, offsetX = 0f, offsetY = 0f)
        val lo = minZoom(videoW, videoH, e.rotation, frameAspect)
        val zoomed = e.copy(zoom = e.zoom.coerceIn(lo, Edit.MaxZoom))
        val (mx, my) = maxOffset(zoomed, videoW, videoH, frameAspect)
        return zoomed.copy(offsetX = e.offsetX.coerceIn(-mx, mx), offsetY = e.offsetY.coerceIn(-my, my))
    }

    /**
     * Pinch/drag step. [cx],[cy] = gesture centroid relative to the frame centre,
     * as a fraction of frame size, so zoom pivots under the fingers.
     */
    fun gesture(
        e: Edit, panX: Float, panY: Float, zoomBy: Float, cx: Float, cy: Float,
        minZoom: Float = Edit.MinZoom,
    ): Edit {
        val z = (e.zoom * zoomBy).coerceIn(minZoom, Edit.MaxZoom)
        val k = z / e.zoom
        return e.copy(
            zoom = z,
            offsetX = cx - (cx - e.offsetX) * k + panX,
            offsetY = cy - (cy - e.offsetY) * k + panY,
        )
    }

    /** Which guides a snapped edit lines up with (for drawing them). */
    data class Snapped(
        val edit: Edit,
        val centreX: Boolean = false,
        val centreY: Boolean = false,
        /** Content edge sits on a frame edge, per axis. */
        val edgeX: Boolean = false,
        val edgeY: Boolean = false,
    )

    /**
     * Alignment snapping. Pulls the content centre onto the frame centre lines
     * and the content edges onto the frame edges when within [tolX]/[tolY]
     * (fractions of the frame), and the zoom onto "just covers" (1×) and
     * "whole video fits" when within 3%. Apply it to an unsnapped working
     * value, so small moves can always pull back out of a snap.
     */
    fun snap(e: Edit, videoW: Int, videoH: Int, frameAspect: Float, tolX: Float, tolY: Float): Snapped {
        if (e.stretch || videoW == 0 || videoH == 0) return Snapped(e)
        var z = e.zoom
        val fit = containZoom(videoW, videoH, e.rotation, frameAspect)
        for (target in listOf(1f, fit)) if (abs(z / target - 1f) < 0.03f) { z = target; break }
        val zoomed = clamp(e.copy(zoom = z), videoW, videoH, frameAspect)
        val (cw, ch) = contentSize(zoomed, videoW, videoH, frameAspect)
        fun axis(v: Float, size: Float, tol: Float): Triple<Float, Boolean, Boolean> {
            if (abs(v) < tol) return Triple(0f, true, false)
            val edge = abs(size - 1f) / 2f // offset that puts a content edge on a frame edge
            if (edge > tol && abs(abs(v) - edge) < tol) return Triple(if (v < 0) -edge else edge, false, true)
            return Triple(v, false, false)
        }
        val (x, cx, ex) = axis(zoomed.offsetX, cw, tolX)
        val (y, cy, ey) = axis(zoomed.offsetY, ch, tolY)
        return Snapped(zoomed.copy(offsetX = x, offsetY = y), cx, cy, ex, ey)
    }
}
