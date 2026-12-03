package com.motionwall.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.style.TextDecoration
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import kotlinx.coroutines.delay

private const val CONTROLS_IDLE_MS = 3000L

/**
 * Preview: the edited video live in the device frame, cropped, blurred-filled
 * and dimmed exactly as the wallpaper will be. Back ‹ → Landing.
 */
@Composable
fun PreviewScreen(
    edit: Edit,
    settings: AppSettings,
    screenAspect: Float,
    onBack: () -> Unit,
    onChangeVideo: () -> Unit,
    onEdit: () -> Unit,
    onSetWallpaper: () -> Unit,
    /** Non-null after "Set as wallpaper" came back without motionwall active. */
    onOpenList: (() -> Unit)? = null,
) {
    val motion = LocalMotion.current
    val player = rememberEditedPlayer(edit.parsedUri)
    val note = rememberVideoNote(player)

    var controlsVisible by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    fun wake() { controlsVisible = true; poke++ }
    LaunchedEffect(poke) {
        if (controlsVisible) { delay(CONTROLS_IDLE_MS); controlsVisible = false }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 8.dp)) { TopBar("Preview", onBack = onBack) }
        VideoNoteText(note, Modifier.padding(horizontal = 32.dp))
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            DeviceFrame(screenAspect) {
                // Honours the edit's sound toggle so you can hear the clip here.
                // (The live wallpaper itself is always silent.)
                VideoTexture(
                    player, edit, Modifier.fillMaxSize(),
                    look = settings.look(), ignoreTrim = settings.loopWhole,
                )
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
                            Pill("Change video", PillStyle.Snow, { wake(); onChangeVideo() }, Modifier.weight(1f))
                            Pill("Edit", PillStyle.Snow, { wake(); onEdit() }, Modifier.weight(0.6f))
                        }
                        Pill("Set as wallpaper", PillStyle.Primary, { wake(); onSetWallpaper() }, Modifier.fillMaxWidth())
                        if (onOpenList != null) {
                            BasicText(
                                "Not set as your wallpaper yet \u00b7 Open wallpaper list",
                                style = Type.label.copy(color = Snow, textDecoration = TextDecoration.Underline),
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clickable(onClickLabel = "Open the system live wallpaper list", role = Role.Button) {
                                        wake(); onOpenList()
                                    }
                                    .padding(4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
