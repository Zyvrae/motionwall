package com.motionwall.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The one decorative motif (DESIGN.md v5): soft topographic contour lines,
 * glacier-light at ~10% opacity, drawn BEHIND content (splash, Landing header
 * and the empty field around the hero). Never over video or content.
 *
 * Two "peaks", one off the top-right and one off the bottom-left, each a set of
 * nested, gently irregular rings. Deterministic, so it never shifts between frames;
 * paths are built once per size.
 */
fun Modifier.contours(): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val unit = minOf(w, h)
    val stroke = Stroke(width = 1.2.dp.toPx())
    val paths = buildList {
        addAll(peak(Offset(w * 0.92f, h * 0.10f), unit * 0.10f, unit * 0.085f, rings = 8, phase = 0.0f))
        addAll(peak(Offset(w * 0.02f, h * 0.78f), unit * 0.08f, unit * 0.09f, rings = 7, phase = 1.7f))
    }
    onDrawBehind {
        for (p in paths) drawPath(p, Motif, style = stroke)
    }
}

/** Nested closed rings around [c]: radius grows by [gap]; the wobble drifts ring to ring. */
private fun peak(c: Offset, r0: Float, gap: Float, rings: Int, phase: Float): List<Path> =
    List(rings) { k ->
        val r = r0 + gap * k
        val drift = k * 0.18f
        Path().apply {
            val steps = 96
            for (i in 0..steps) {
                val t = (i.toFloat() / steps) * 2f * PI.toFloat()
                val wobble = 1f +
                    0.10f * sin(2f * t + phase + drift) +
                    0.06f * sin(3f * t - phase * 1.3f + drift * 1.5f) +
                    0.03f * sin(5f * t + phase * 0.7f - drift)
                val x = c.x + cos(t) * r * wobble * 1.15f
                val y = c.y + sin(t) * r * wobble
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }
