package com.motionwall.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Splash wordmark is the top-bar wordmark at exactly 2×, so the morph is a pure scale. */
private const val SPLASH_SCALE = 2f
private const val HOLD_MS = 380L

/**
 * Poster-style splash: the mark and a big navy wordmark on the glacier field.
 * After a short hold the wordmark shrinks and travels into the Landing top bar
 * ([target] = that wordmark's bounds in root), the mark fades and the field
 * dissolves to reveal Landing, which has been composing underneath (warming
 * up the hero) the whole time. ~0.8–1s. Not shown at all with reduced motion.
 */
@Composable
fun Splash(target: Rect?, onDone: () -> Unit) {
    var source by remember { mutableStateOf<Rect?>(null) }
    val p = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        delay(HOLD_MS)
        val (s, t) = snapshotFlow { source to target }.first { it.first != null && it.second != null }
        if (s == null || t == null) { onDone(); return@LaunchedEffect }
        p.animateTo(1f, spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow, visibilityThreshold = 0.002f))
        onDone()
    }

    Box(Modifier.fillMaxSize()) {
        // Field: dissolves during the second half of the morph.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - (p.value - 0.35f) / 0.65f).coerceIn(0f, 1f) }
                .background(Field)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}, // block taps
        )
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Mark(
                Modifier
                    .size(84.dp)
                    .graphicsLayer {
                        val v = p.value
                        alpha = (1f - v * 2.2f).coerceIn(0f, 1f)
                        scaleX = 1f - 0.25f * v; scaleY = scaleX
                        translationY = -40.dp.toPx() * v
                    },
            )
            Spacer(Modifier.height(20.dp))
            val big = Type.title.copy(
                fontSize = Type.title.fontSize * SPLASH_SCALE,
                lineHeight = Type.title.lineHeight * SPLASH_SCALE,
                letterSpacing = Type.title.letterSpacing * SPLASH_SCALE,
            )
            BasicText(
                "motionwall",
                style = big,
                modifier = Modifier
                    .onGloballyPositioned { if (source == null) source = it.boundsInRoot() }
                    .graphicsLayer {
                        val s = source
                        val t = target
                        if (s != null && t != null) {
                            val v = p.value
                            translationX = (t.center.x - s.center.x) * v
                            translationY = (t.center.y - s.center.y) * v
                            val k = 1f + (1f / SPLASH_SCALE - 1f) * v
                            scaleX = k; scaleY = k
                        }
                    },
            )
            // Optical balance for the mark above.
            Spacer(Modifier.height(104.dp))
        }
    }
}
