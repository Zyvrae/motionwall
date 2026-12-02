package com.motionwall.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun AboutScreen(onMenu: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName } catch (_: Exception) { null } ?: "1.0"
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 12.dp)) { TopBar(Lead.Menu, onMenu, title = "About") }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(Modifier.size(56.dp))
                Spacer(Modifier.width(14.dp))
                BasicText("motionwall", style = Type.hero)
            }
            Spacer(Modifier.height(8.dp))
            BasicText("Version $version", style = Type.label.copy(color = Navy62))
            Spacer(Modifier.height(24.dp))
            Card {
                BasicText(
                    "motionwall turns any video into a living wallpaper. It's small, open source, " +
                        "and built to save battery: it only plays while you can see it.",
                    style = Type.body,
                )
                HairlineDivider(Modifier.padding(vertical = 14.dp))
                BasicText(
                    "Your videos stay on your phone. Edits are saved as settings, never as new files. " +
                        "No accounts, no tracking, no network access.",
                    style = Type.label.copy(color = Navy62),
                )
            }
            SectionTitle("Credits")
            Card {
                BasicText("Space Grotesk", style = Type.body)
                Spacer(Modifier.height(2.dp))
                BasicText(
                    "© 2020 The Space Grotesk Project Authors. Licensed under the SIL Open Font License 1.1.",
                    style = Type.label.copy(color = Navy62),
                )
            }
            Spacer(Modifier.height(32.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}
