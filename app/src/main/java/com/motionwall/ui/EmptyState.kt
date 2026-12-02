package com.motionwall.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private class Dot(
    val x: Float, val y: Float,     // home position, 0..1
    val r: Float,                   // radius, px-ish (scaled by density later)
    val ax: Float, val ay: Float,   // drift amplitude, 0..1 of size
    val speed: Float, val phase: Float,
    val alpha: Float,
)

/**
 * A slow, drifting dot field under a breathing lime-tinted glow.
 * Purely time-driven: one frame clock, one Canvas, no allocations per frame.
 */
@Composable
fun EmptyState(modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val dots = remember {
        val rnd = Random(7)
        List(46) {
            Dot(
                x = rnd.nextFloat(), y = rnd.nextFloat(),
                r = 0.8f + rnd.nextFloat() * 1.8f,
                ax = 0.01f + rnd.nextFloat() * 0.03f,
                ay = 0.01f + rnd.nextFloat() * 0.04f,
                speed = 0.05f + rnd.nextFloat() * 0.10f,
                phase = rnd.nextFloat() * 2f * PI.toFloat(),
                alpha = 0.12f + rnd.nextFloat() * 0.38f,
            )
        }
    }

    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(motion.reduced) {
        if (motion.reduced) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { t = (it - start) / 1_000_000_000f }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Breathing glow, drifting slowly around the lower third.
            val breath = 0.5f + 0.5f * sin(t * 0.35f)
            val gx = w * (0.5f + 0.18f * sin(t * 0.11f))
            val gy = h * (0.62f + 0.06f * cos(t * 0.09f))
            drawRect(
                Brush.radialGradient(
                    0f to Lime.copy(alpha = 0.10f + 0.06f * breath),
                    0.45f to Lime.copy(alpha = 0.03f),
                    1f to Color.Transparent,
                    center = Offset(gx, gy),
                    radius = w * (0.85f + 0.1f * breath),
                )
            )
            // Faint top-down falloff so the dots fade into black at the edges.
            drawRect(
                Brush.verticalGradient(
                    0f to Color(0x14FFFFFF), 0.35f to Color.Transparent,
                )
            )
            val d = density
            for (dot in dots) {
                val a = t * dot.speed * 2f * PI.toFloat() + dot.phase
                val x = (dot.x + dot.ax * sin(a)) * w
                val y = (dot.y + dot.ay * cos(a * 0.8f)) * h
                val twinkle = 0.6f + 0.4f * sin(a * 1.7f)
                drawCircle(Paper.copy(alpha = dot.alpha * twinkle), dot.r * d, Offset(x, y))
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            // A small hollow "play" ring — the only glyph on the screen.
            Canvas(Modifier.size(44.dp)) {
                drawCircle(PaperFaint, style = Stroke(width = 1.5.dp.toPx()))
                val s = size.minDimension
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(s * 0.43f, s * 0.35f)
                    lineTo(s * 0.43f, s * 0.65f)
                    lineTo(s * 0.67f, s * 0.5f)
                    close()
                }
                drawPath(path, PaperMuted)
            }
            Spacer(Modifier.height(18.dp))
            BasicText("Choose a video", style = Type.lead)
        }
    }
}
