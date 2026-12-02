package com.motionwall.ui

import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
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
 * All motion is springs. Two characters:
 *  - [calm]   layout, fades, content swaps. No bounce, unhurried.
 *  - [lively] the primary button. A touch of bounce.
 * When the user has turned animations off, both collapse to [snap].
 */
class Motion(val reduced: Boolean) {
    fun <T> calm(): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow)

    fun <T> calmFast(): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)

    fun <T> lively(): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)
}

val LocalMotion = compositionLocalOf { Motion(reduced = false) }

/** Reads (and follows) Settings > Developer options > Animator duration scale. */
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

/** Scales to ~0.96 while pressed, springing back. */
@Composable
fun Modifier.pressScale(
    interaction: MutableInteractionSource,
    pressed: Float = 0.96f,
    bouncy: Boolean = false,
): Modifier {
    val motion = LocalMotion.current
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressed else 1f,
        animationSpec = if (bouncy) motion.lively() else motion.calmFast(),
        label = "pressScale",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

object Haptics {
    fun tick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun confirm(view: View) {
        val c = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.LONG_PRESS
        view.performHapticFeedback(c)
    }
}
