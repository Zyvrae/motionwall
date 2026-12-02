package com.motionwall.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.motionwall.edit.Edit

/**
 * Landing: a product, not a placeholder. One glowing device frame as the hero;
 * an editorial text block and one confident action below it.
 *
 * If a wallpaper is already saved, it plays quietly inside the frame as the
 * sample; otherwise the frame shows a still "ready" state.
 */
@Composable
fun LandingScreen(
    screenAspect: Float,
    sample: Edit?,
    onPick: () -> Unit,
    onHelp: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        TopBar(leading = { Wordmark() }, onHelp = onHelp)

        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 40.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            DeviceFrame(
                aspect = screenAspect,
                settle = true,
                onClick = onPick,
                clickLabel = "Choose a video",
            ) {
                if (sample != null) {
                    val player = rememberEditedPlayer(sample.parsedUri)
                    VideoTexture(player, sample, Modifier.fillMaxSize(), forceMuted = true)
                } else {
                    PlayGlyph(Modifier.size(48.dp).align(Alignment.Center))
                }
            }
        }

        BasicText("Live wallpapers.", style = Type.hero)
        Spacer(Modifier.height(8.dp))
        BasicText("Any video, framed how you want.", style = Type.body.copy(color = Frost))
        Spacer(Modifier.height(28.dp))
        Pill("Choose a video", PillStyle.Primary, onPick)
        Spacer(Modifier.height(24.dp))
    }
}
