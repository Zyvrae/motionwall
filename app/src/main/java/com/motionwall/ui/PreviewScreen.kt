package com.motionwall.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.motionwall.edit.Edit
import kotlinx.coroutines.delay

private const val CONTROLS_IDLE_MS = 3000L

/**
 * Preview: the edited video live in the glowing device frame, cropped exactly
 * as the wallpaper will be. Every way out is here: Back, Change video, Edit, (?).
 */
@Composable
fun PreviewScreen(
    edit: Edit,
    screenAspect: Float,
    onBack: () -> Unit,
    onHelp: () -> Unit,
    onChangeVideo: () -> Unit,
    onEdit: () -> Unit,
    onSetWallpaper: () -> Unit,
) {
    val motion = LocalMotion.current
    val view = LocalView.current
    val player = rememberEditedPlayer(edit.parsedUri)

    var controlsVisible by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    fun wake() { controlsVisible = true; poke++ }
    LaunchedEffect(poke) {
        if (controlsVisible) { delay(CONTROLS_IDLE_MS); controlsVisible = false }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        TopBar(title = "Preview", onBack = onBack, onHelp = onHelp)
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            DeviceFrame(aspect = screenAspect, glowStrength = 0.7f) {
                // Preview is always muted: it's a wallpaper.
                VideoTexture(player, edit, Modifier.fillMaxSize(), forceMuted = true)
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button,
                            onClickLabel = "Show controls") {
                            if (controlsVisible) controlsVisible = false else wake()
                        },
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(motion.calm()) + slideInVertically(motion.calm()) { it / 4 },
                    exit = fadeOut(motion.calm()) + slideOutVertically(motion.calm()) { it / 4 },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill("Change video", PillStyle.Glass, { wake(); onChangeVideo() }, Modifier.weight(1f))
                            Pill("Edit", PillStyle.Glass, { wake(); onEdit() }, Modifier.weight(0.6f))
                        }
                        Pill(
                            "Set as wallpaper",
                            PillStyle.Primary,
                            { Haptics.confirm(view); wake(); onSetWallpaper() },
                            Modifier.fillMaxWidth(),
                            haptic = false,
                        )
                    }
                }
            }
        }
    }
}
