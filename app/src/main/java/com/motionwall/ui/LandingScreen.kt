package com.motionwall.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** Landing / empty. Still. One placeholder, one line, one hint. Tap → picker. */
@Composable
fun LandingScreen(screenAspect: Float, onPick: () -> Unit) {
    val view = LocalView.current
    val tap = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        TopBar("motionwall", onBack = null)
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .aspectRatio(screenAspect, matchHeightConstraintsFirst = true)
                    .pressScale(tap, pressed = 0.985f)
                    .clip(RoundedCornerShape(ViewportRadius))
                    .background(GlacierSoft)
                    .border(1.dp, Hairline, RoundedCornerShape(ViewportRadius))
                    .clickable(tap, indication = null, role = Role.Button, onClickLabel = "Choose a video") {
                        Haptics.tick(view); onPick()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PlayGlyph(Modifier.size(44.dp))
                    Spacer(Modifier.height(20.dp))
                    BasicText("Choose a video", style = Type.lead)
                    Spacer(Modifier.height(6.dp))
                    BasicText("Tap to pick from your gallery", style = Type.label.copy(color = InkMuted))
                }
            }
        }
    }
}
