package com.motionwall.edit

import android.graphics.Matrix
import android.graphics.RectF
import kotlin.math.max

/**
 * The one place that turns an [Edit] into pixels. Pure math, no Android views:
 * the app's TextureView uses [textureMatrix]; the WallpaperService will use the
 * same function so the wallpaper sits exactly as previewed.
 */
object Framing {

    /** Display size after rotation. */
    fun rotated(videoW: Int, videoH: Int, rotation: Int): Pair<Float, Float> =
        if (rotation % 180 == 0) videoW.toFloat() to videoH.toFloat()
        else videoH.toFloat() to videoW.toFloat()

    /**
     * Matrix for [android.view.TextureView.setTransform]. A TextureView first
     * stretches the video to its own bounds; this undoes that, rotates, scales
     * to cover [frame] (times zoom), and centres it in [frame] plus the offset.
     * [frame] is in the view's coordinates and may be smaller than the view
     * (the editor shows the video spilling past the crop frame).
     */
    fun textureMatrix(viewW: Int, viewH: Int, frame: RectF, videoW: Int, videoH: Int, e: Edit): Matrix {
        val m = Matrix()
        m.setScale(videoW / viewW.toFloat(), videoH / viewH.toFloat())
        m.postTranslate(-videoW / 2f, -videoH / 2f)
        m.postRotate(e.rotation.toFloat())
        val (rw, rh) = rotated(videoW, videoH, e.rotation)
        val s = max(frame.width() / rw, frame.height() / rh) * e.zoom
        m.postScale(s, s)
        m.postTranslate(
            frame.centerX() + e.offsetX * frame.width(),
            frame.centerY() + e.offsetY * frame.height(),
        )
        return m
    }

    /** Largest |offset| on each axis that still keeps the frame fully covered. */
    fun maxOffset(e: Edit, videoW: Int, videoH: Int, frameAspect: Float): Pair<Float, Float> {
        if (videoW == 0 || videoH == 0) return 0f to 0f
        val (rw, rh) = rotated(videoW, videoH, e.rotation)
        // Work in units where the frame is (aspect x 1).
        val s = max(frameAspect / rw, 1f / rh) * e.zoom
        val mx = ((rw * s) / frameAspect - 1f) / 2f
        val my = ((rh * s) - 1f) / 2f
        return max(0f, mx) to max(0f, my)
    }

    fun clamp(e: Edit, videoW: Int, videoH: Int, frameAspect: Float): Edit {
        val z = e.zoom.coerceIn(Edit.MinZoom, Edit.MaxZoom)
        val zoomed = e.copy(zoom = z)
        val (mx, my) = maxOffset(zoomed, videoW, videoH, frameAspect)
        return zoomed.copy(offsetX = e.offsetX.coerceIn(-mx, mx), offsetY = e.offsetY.coerceIn(-my, my))
    }

    /**
     * Pinch/drag step. [cx],[cy] = gesture centroid relative to the frame centre,
     * as a fraction of frame size, so zoom pivots under the fingers.
     */
    fun gesture(e: Edit, panX: Float, panY: Float, zoomBy: Float, cx: Float, cy: Float): Edit {
        val z = (e.zoom * zoomBy).coerceIn(Edit.MinZoom, Edit.MaxZoom)
        val k = z / e.zoom
        return e.copy(
            zoom = z,
            offsetX = cx - (cx - e.offsetX) * k + panX,
            offsetY = cy - (cy - e.offsetY) * k + panY,
        )
    }
}
