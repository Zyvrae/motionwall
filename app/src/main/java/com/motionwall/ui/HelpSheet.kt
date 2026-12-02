package com.motionwall.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val Steps = listOf(
    Triple("1", "Pick a video", "Choose any clip from your gallery."),
    Triple("2", "Frame and trim it", "Zoom, move, cut it to the loop you want."),
    Triple("3", "Set as wallpaper", "It plays on your home screen, muted."),
)

private val Notes = listOf(
    "It pauses in apps and fully stops when hidden, to save battery.",
    "On this phone, allow motionwall to autostart so it keeps running.",
)

/** How-to sheet: a Navy panel rising over a dimmed Abyss. Tap outside, Got it, or Back closes it. */
@Composable
fun HelpSheet(visible: Boolean, onClose: () -> Unit) {
    val motion = LocalMotion.current
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(motion.calm()), exit = fadeOut(motion.calm())) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Scrim)
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button,
                        onClickLabel = "Close", onClick = onClose),
            )
        }
        AnimatedVisibility(
            visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(motion.calm()) { it } + fadeIn(motion.calm()),
            exit = slideOutVertically(motion.calm()) { it } + fadeOut(motion.calm()),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = PanelRadius, topEnd = PanelRadius))
                    .background(Navy)
                    // Swallow taps so they don't reach the scrim.
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                BasicText("How motionwall works", style = Type.title)
                Spacer(Modifier.height(20.dp))
                Steps.forEachIndexed { i, (n, title, body) ->
                    if (i > 0) Hairline()
                    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                        BasicText(n, style = Type.title.copy(color = Glacier), modifier = Modifier.width(36.dp))
                        Column {
                            BasicText(title, style = Type.body)
                            Spacer(Modifier.height(2.dp))
                            BasicText(body, style = Type.label.copy(color = Frost))
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                BasicText("Good to know", style = Type.body.copy(color = Glacier200))
                Spacer(Modifier.height(10.dp))
                Notes.forEach { note ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        BasicText("•", style = Type.label.copy(color = Frost), modifier = Modifier.width(18.dp))
                        BasicText(note, style = Type.label.copy(color = Frost))
                    }
                }
                Spacer(Modifier.height(24.dp))
                Pill("Got it", PillStyle.Quiet, onClose, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(com.motionwall.ui.Hairline))
}
