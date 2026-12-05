package com.motionwall.edit

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A gentle heads-up in Preview / the Editor when a clip is heavier than this
 * phone can show: resolution above the SCREEN's (not a fixed 1080p), or more than
 * 30 fps. Advice only: the video is never changed. Pure (tested).
 */
object VideoNote {
    /** "4K" / "1440p" / "1080p" / "720p" / "540p" from the short side. */
    fun label(shortSide: Int): String = when {
        shortSide >= 2000 -> "4K"
        shortSide >= 1400 -> "1440p"
        shortSide >= 1000 -> "1080p"
        shortSide >= 700 -> "720p"
        else -> "${shortSide}p"
    }

    fun text(videoW: Int, videoH: Int, fps: Float, screenW: Int, screenH: Int): String? {
        if (videoW <= 0 || videoH <= 0 || screenW <= 0 || screenH <= 0) return null
        val v = min(videoW, videoH)
        val s = min(screenW, screenH)
        val big = v > s * 1.15f && label(v) != label(s) // clearly more pixels than the screen has
        val fast = fps > 31f
        val rate = "${fps.roundToInt()}fps"
        val screen = label(s)
        return when {
            big && fast -> "This video is ${label(v)} $rate, but your screen is $screen. It will look the same in $screen " +
                "and use far less battery and heat; $rate also warms your phone more than 30fps."
            big -> "This video is ${label(v)}, but your screen is $screen. It will look the same in $screen " +
                "and use far less battery and heat."
            fast -> "This video is $rate: it uses more battery and can warm your phone. A 30fps clip is lighter."
            else -> null
        }
    }
}
