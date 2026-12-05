package com.motionwall.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.FitMode

/** Segment labels, in [FitMode] order. Shared with the editor's Frame tab. */
val FitLabels = listOf("Fill", "Fit with blur", "Stretch")

fun fitDescription(m: FitMode) = when (m) {
    FitMode.Fill -> "Fills the screen and crops the edges."
    FitMode.FitBlur -> "Shows the whole video over a blurred copy of itself."
    FitMode.Stretch -> "Stretches the video to fill the screen, ignoring its shape."
}

/** Max dim the sliders reach (60%): darker than that and the video disappears. */
private const val MAX_DIM = 0.6f

/** Settings: four groups of cards on the field, plus live Performance numbers. Changes save immediately. */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onChange: (AppSettings) -> Unit,
    onMenu: () -> Unit,
    live: Live? = null,
    hasVideo: Boolean = false,
    onPutVideoStill: () -> Unit = {},
    onChooseLockImage: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 8.dp)) { TopBar("Settings", onMenu = onMenu) }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Gutter),
        ) {
            // ---- Fit & blur ---------------------------------------------------
            SectionTitle("Fit and blur", Modifier.padding(top = 0.dp))
            Card {
                BasicText("Fit for new videos", style = Type.body)
                Spacer(Modifier.height(10.dp))
                Segmented(
                    FitLabels,
                    settings.fitMode.ordinal,
                    { onChange(settings.copy(fitMode = FitMode.entries[it])) },
                )
                Spacer(Modifier.height(6.dp))
                BasicText(fitDescription(settings.fitMode), style = Type.label.copy(color = Navy62))
                HairlineDivider(Modifier.padding(vertical = 16.dp))
                SliderRow("Blur intensity", settings.blur, pct(settings.blur)) { onChange(settings.copy(blur = it)) }
                Spacer(Modifier.height(8.dp))
                SliderRow("Background dim", settings.backgroundDim / MAX_DIM, pct(settings.backgroundDim)) {
                    onChange(settings.copy(backgroundDim = it * MAX_DIM))
                }
            }

            // ---- Wallpaper dimming ------------------------------------------
            SectionTitle("Wallpaper dimming")
            Card {
                SliderRow(
                    "Dim the wallpaper", settings.wallpaperDim / MAX_DIM, pct(settings.wallpaperDim),
                    sub = "Darkens the video so your home-screen icons stay easy to read.",
                ) { onChange(settings.copy(wallpaperDim = it * MAX_DIM)) }
            }

            // ---- Playback ---------------------------------------------------
            SectionTitle("Playback")
            Card {
                BasicText("Default speed for new videos", style = Type.body)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Edit.Speeds.forEach { s ->
                        val label = if (s % 1f == 0f) "${s.toInt()}×" else "${s}×"
                        Chip(label, settings.defaultSpeed == s, { onChange(settings.copy(defaultSpeed = s)) })
                    }
                }
                HairlineDivider(Modifier.padding(vertical = 16.dp))
                BasicText("Loop", style = Type.body)
                Spacer(Modifier.height(10.dp))
                Segmented(
                    listOf("Trimmed section", "Whole video"),
                    if (settings.loopWhole) 1 else 0,
                    { onChange(settings.copy(loopWhole = it == 1)) },
                )
                HairlineDivider(Modifier.padding(top = 16.dp, bottom = 6.dp))
                SettingRow(
                    "Double-tap to pause",
                    "Double-tap the home screen to pause or play. Some launchers (HyperOS) use double-tap " +
                        "to lock the screen; turn one of them off if both happen.",
                ) {
                    Toggle(settings.doubleTapToPause, { onChange(settings.copy(doubleTapToPause = it)) }, "Double-tap to pause")
                }
            }

            // ---- Where it plays ---------------------------------------------
            SectionTitle("Where it plays")
            Card {
                Segmented(
                    listOf("Home screen only", "Home and lock screen"),
                    if (settings.lockScreen) 1 else 0,
                    { onChange(settings.copy(lockScreen = it == 1)) },
                )
                Spacer(Modifier.height(6.dp))
                BasicText(
                    if (settings.lockScreen) "Plays on the lock screen too, if your phone shows motionwall there. " +
                        "Uses a little more battery."
                    else "If your phone shows motionwall on the lock screen too, it stays still there and " +
                        "starts playing the moment you unlock.",
                    style = Type.label.copy(color = Navy62),
                )
                if (!settings.lockScreen) {
                    HairlineDivider(Modifier.padding(vertical = 16.dp))
                    BasicText("Lock screen picture", style = Type.body)
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "Optional. Each replaces your current lock-screen wallpaper (you'll be asked first).",
                        style = Type.label.copy(color = Navy62),
                    )
                    Spacer(Modifier.height(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasVideo) Pill("Put a still of this video on the lock screen", PillStyle.Frost, onPutVideoStill, compact = true)
                        Pill("Choose lock screen image", PillStyle.Frost, onChooseLockImage, compact = true)
                    }
                }
                HairlineDivider(Modifier.padding(top = 16.dp, bottom = 6.dp))
                SettingRow("Pause on low battery", "Shows a still frame when battery saver is on or the battery is at 15% or less.") {
                    Toggle(settings.pauseOnLowBattery, { onChange(settings.copy(pauseOnLowBattery = it)) }, "Pause on low battery")
                }
                HairlineDivider(Modifier.padding(top = 16.dp, bottom = 6.dp))
                SettingRow(
                    "Pause when the phone gets hot",
                    "Shows a still frame if your phone reports it's running very hot, and plays again once it has cooled down.",
                ) {
                    Toggle(settings.pauseWhenHot, { onChange(settings.copy(pauseWhenHot = it)) }, "Pause when the phone gets hot")
                }
            }

            // ---- Performance --------------------------------------------------
            SectionTitle("Performance")
            PerformanceCard(live?.ram)
            Spacer(Modifier.height(32.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, valueLabel: String, sub: String? = null, onChange: (Float) -> Unit) {
    Column {
        Row {
            BasicText(label, style = Type.body, modifier = Modifier.weight(1f))
            BasicText(valueLabel, style = Type.label.copy(color = Navy62))
        }
        if (sub != null) {
            Spacer(Modifier.height(2.dp))
            BasicText(sub, style = Type.label.copy(color = Navy62))
        }
        Spacer(Modifier.height(6.dp))
        Slider(value, onChange, label, valueLabel)
    }
}
