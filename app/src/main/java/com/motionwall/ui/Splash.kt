package com.motionwall.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** How long the splash holds before it starts to dissolve. */
const val SPLASH_HOLD_MS = 900L
/** Cross-fade length. The overlay is removed after this (+ margin) no matter what. */
const val SPLASH_FADE_MS = 350L

enum class SplashPhase { Showing, Fading, Gone }

/**
 * Poster-style splash: the wordmark and tagline centred on the glacier field.
 *
 * It is purely a cover over Landing, which composes underneath from the first
 * frame. The timeline lives in [MotionwallApp] and runs on plain coroutine
 * `delay`s (main-thread message queue), NOT on animation completion, so it
 * advances even with system animations off or throttled. The fade is cosmetic:
 * if it never runs, the overlay is still removed at the Gone step.
 */
@Composable
fun Splash(phase: SplashPhase) {
    val motion = LocalMotion.current
    val alpha by animateFloatAsState(
        targetValue = if (phase == SplashPhase.Showing) 1f else 0f,
        animationSpec = if (motion.reduced) snap() else tween(SPLASH_FADE_MS.toInt()),
        label = "splashFade",
    )
    Box(
        Modifier
            .fillMaxSize()
            .testTag("splash")
            .graphicsLayer { this.alpha = alpha }
            .background(Field)
            .contours()
            // Block taps only while fully showing; never once it starts to go.
            .then(
                if (phase == SplashPhase.Showing)
                    Modifier.clickable(remember { MutableInteractionSource() }, indication = null) {}
                else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Wordmark(size = 46.sp)
            Spacer(Modifier.height(10.dp))
            BasicText("live video wallpapers", style = Type.body.copy(color = Navy62))
        }
    }
}
