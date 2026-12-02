package com.motionwall.ui

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/**
 * Restrained motion: springs with no bounce. One orchestrated moment (the splash
 * morph); nothing else moves on its own. With animations off, everything snaps.
 * No haptics anywhere (DESIGN.md v4).
 */
class Motion(val reduced: Boolean) {
    /** Screens, drawer, fades, controls. */
    fun <T> calm(): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow)

    /** Small things that follow a finger: press scale, thumbs, toggles. */
    fun <T> quick(): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)
}

val LocalMotion = compositionLocalOf { Motion(reduced = false) }

/** Follows Settings > Developer options > Animator duration scale (0 = reduced). */
@Composable
fun rememberMotion(): Motion {
    val resolver = LocalContext.current.contentResolver
    fun read() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduced by remember { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = read() }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return remember(reduced) { Motion(reduced) }
}

/** Scales to ~0.97 while pressed. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = 0.97f): Modifier {
    val motion = LocalMotion.current
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) pressed else 1f, motion.quick(), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
