package com.motionwall.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val CONTROLS_IDLE_MS = 3200L

/**
 * The one screen. A tall device viewport on black, holding either the live
 * preview or the drifting empty state, with controls that float over it and
 * get out of the way.
 */
@Composable
fun MotionwallScreen(
    onPickVideo: () -> Unit,
    onSetWallpaper: (Uri) -> Unit,
    video: Uri?,
) {
    val motion = rememberMotion()
    val view = LocalView.current

    // Controls: shown on tap / after a new pick, fade away when idle.
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    fun wake() { controlsVisible = true; poke++ }

    LaunchedEffect(video) { if (video != null) wake() }
    LaunchedEffect(poke, video) {
        if (video != null && controlsVisible) {
            delay(CONTROLS_IDLE_MS)
            controlsVisible = false
        }
    }

    // The viewport has the device's own aspect ratio: it IS the wallpaper, smaller.
    val window = LocalWindowInfo.current.containerSize
    val ratio = if (window.width > 0 && window.height > 0)
        window.width.toFloat() / window.height else 9f / 19.5f

    CompositionLocalProvider(LocalMotion provides motion) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Ink)
                .systemBarsPadding()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterStart) {
                BasicText("motionwall", style = Type.title)
            }

            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val viewportTap = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .aspectRatio(ratio, matchHeightConstraintsFirst = true)
                        .pressScale(viewportTap, pressed = 0.985f)
                        .clip(RoundedCornerShape(ViewportRadius))
                        .background(Color(0xFF070707))
                        .clickable(
                            interactionSource = viewportTap,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = if (video == null) "Choose a video" else "Show controls",
                        ) {
                            if (video == null) {
                                Haptics.tick(view); onPickVideo()
                            } else if (controlsVisible) {
                                controlsVisible = false
                            } else {
                                wake()
                            }
                        },
                ) {
                    // New video scales up and fades in over the old one: a crossfade, never a cut.
                    AnimatedContent(
                        targetState = video,
                        transitionSpec = {
                            (fadeIn(motion.calm()) +
                                scaleIn(motion.calm(), initialScale = 0.92f, transformOrigin = TransformOrigin.Center))
                                .togetherWith(fadeOut(motion.calm()))
                        },
                        contentKey = { it?.toString() },
                        label = "hero",
                        modifier = Modifier.fillMaxSize(),
                    ) { uri ->
                        if (uri == null) EmptyState(Modifier.fillMaxSize())
                        else VideoPreview(uri, Modifier.fillMaxSize())
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = video != null && controlsVisible,
                        enter = fadeIn(motion.calm()) + slideInVertically(motion.calm()) { it / 3 },
                        exit = fadeOut(motion.calm()) + slideOutVertically(motion.calm()) { it / 3 },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        Controls(
                            onChange = { Haptics.tick(view); wake(); onPickVideo() },
                            onSet = {
                                Haptics.confirm(view); wake()
                                video?.let(onSetWallpaper)
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Controls(onChange: () -> Unit, onSet: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            // Soft scrim so labels read over any video; it leaves with the controls.
            .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0x99000000)))
            .padding(start = 14.dp, end = 14.dp, top = 56.dp, bottom = 14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill(
                text = "Change video",
                background = Glass,
                content = Paper,
                bouncy = false,
                onClick = onChange,
            )
            Pill(
                text = "Set as wallpaper",
                background = Lime,
                content = Ink,
                bouncy = true,
                onClick = onSet,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Pill(
    text: String,
    background: Color,
    content: Color,
    bouncy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction, pressed = 0.96f, bouncy = bouncy)
            .height(52.dp)
            .clip(RoundedCornerShape(PillRadius))
            .background(background)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = Type.label.copy(color = content, textAlign = TextAlign.Center),
            maxLines = 1,
        )
    }
}
