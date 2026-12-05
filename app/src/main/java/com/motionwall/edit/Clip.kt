package com.motionwall.edit

/**
 * The part of the file the player plays, in file time: [startMs] up to [endMs]
 * (null = to the end). A null Clip means the whole file. Pure, unit-tested.
 */
data class Clip(val startMs: Long, val endMs: Long?) {
    companion object {
        /** The clip for [e]; null when nothing is trimmed (or Loop: whole video). */
        fun of(e: Edit, ignoreTrim: Boolean, durationMs: Long = 0L): Clip? {
            if (ignoreTrim) return null
            val start = e.trimStartMs.coerceAtLeast(0L)
            val end = e.trimEndMs.takeIf { it > 0L && (durationMs <= 0L || it < durationMs) }
            if (start == 0L && end == null) return null
            return Clip(start, end)
        }

        /**
         * Where to start, relative to the clip, to resume at file position [resumeMs].
         * Outside the clip (or at its very end) → its start.
         */
        fun startWithin(clip: Clip?, resumeMs: Long?, durationMs: Long = 0L): Long {
            if (resumeMs == null || resumeMs <= 0L) return 0L
            val s = clip?.startMs ?: 0L
            val e = clip?.endMs ?: durationMs.takeIf { it > 0L }
            if (resumeMs < s) return 0L
            if (e != null && resumeMs >= e - END_GUARD_MS) return 0L
            return resumeMs - s
        }

        /** Resuming this close to the end would just loop at once: start over instead. */
        const val END_GUARD_MS = 100L
    }
}
