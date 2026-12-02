package com.motionwall.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Landing: scrollable, ONE action. The hero frame is display-only (current
 * wallpaper, muted, or the mark). "Choose a video" is the only picker trigger.
 */
@Composable
fun LandingScreen(
    screenAspect: Float,
    current: Edit?,
    settings: AppSettings,
    onMenu: () -> Unit,
    onPick: () -> Unit,
    onManage: () -> Unit,
    onHowItWorks: () -> Unit,
    onSettings: () -> Unit,
) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        LandingHeader(scrolled = scroll.value > 0, onMenu = onMenu)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val heroHeight = maxHeight * 0.6f
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = 24.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(heroHeight).padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    DeviceFrame(screenAspect) {
                        if (current != null) {
                            val player = rememberEditedPlayer(current.parsedUri)
                            VideoTexture(
                                player, current, Modifier.fillMaxSize(), forceMuted = true,
                                look = settings.look(), ignoreTrim = settings.loopWhole,
                            )
                        } else {
                            Wordmark(22.sp, Modifier.align(Alignment.Center), color = Snow)
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                BasicText("Live wallpapers.", style = Type.hero)
                Spacer(Modifier.height(8.dp))
                BasicText("Any video, framed how you want.", style = Type.body.copy(color = Navy62))
                Spacer(Modifier.height(24.dp))
                Pill("Choose a video", PillStyle.Primary, onPick)

                if (current != null) {
                    SectionTitle("Current wallpaper", Modifier.padding(top = 20.dp))
                    CurrentWallpaperCard(current, onManage)
                }

                SectionTitle("Learn and tune", Modifier.padding(top = 8.dp))
                Card(onClick = onHowItWorks, clickLabel = "Open How it works") {
                    BasicText("How it works", style = Type.body)
                    Spacer(Modifier.height(2.dp))
                    BasicText("Three steps, tips for battery, and quick answers.", style = Type.label.copy(color = Navy62))
                }
                Spacer(Modifier.height(12.dp))
                Card(onClick = onSettings, clickLabel = "Open Settings") {
                    BasicText("Settings", style = Type.body)
                    Spacer(Modifier.height(2.dp))
                    BasicText("Fit and blur, dimming, playback, where it plays.", style = Type.label.copy(color = Navy62))
                }
                Spacer(Modifier.height(32.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

/**
 * Pinned Landing header: the wordmark, top-left at a confident size, and ☰.
 * It sits on the top tone of the field; once the page scrolls beneath it, a
 * hairline and a soft blue shadow fade in so the content passes cleanly under.
 */
@Composable
private fun LandingHeader(scrolled: Boolean, onMenu: () -> Unit) {
    val motion = LocalMotion.current
    val lift by animateFloatAsState(if (scrolled) 1f else 0f, motion.calm(), label = "headerLift")
    Box(
        Modifier
            .fillMaxWidth()
            .zIndex(1f)
            .shadow((8 * lift).dp, RectangleShape, clip = false, ambientColor = ShadowTint, spotColor = ShadowTint)
            // Transparent over the field at rest; solid top tone once content runs under it.
            .background(FieldTop.copy(alpha = lift)),
    ) {
        Row(
            Modifier.fillMaxWidth().height(84.dp).padding(start = 24.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(30.sp, Modifier.weight(1f))
            MenuButton(onMenu)
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(1.dp)
                .graphicsLayer { alpha = lift }
                .background(Hairline),
        )
    }
}

/** Thumbnail + file name + edit summary. Tap → Preview ("Manage"). */
@Composable
fun CurrentWallpaperCard(edit: Edit, onManage: () -> Unit) {
    val context = LocalContext.current
    val info by produceState<Pair<String, ImageBitmap?>>("Your video" to null, edit.uri, edit.trimStartMs) {
        value = withContext(Dispatchers.IO) { describe(context, edit.parsedUri, edit.trimStartMs) }
    }
    Card(onClick = onManage, clickLabel = "Manage current wallpaper") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(width = 52.dp, height = 76.dp).clip(RoundedCornerShape(12.dp)).background(Frost),
            ) {
                info.second?.let {
                    Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                BasicText(info.first, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                BasicText(summary(edit), style = Type.label.copy(color = Navy62), maxLines = 1)
            }
            Spacer(Modifier.width(12.dp))
            BasicText("Manage", style = Type.label)
        }
    }
}

private fun summary(e: Edit): String {
    val parts = mutableListOf<String>()
    if (e.trimStartMs > 0 || e.trimEndMs > 0) parts += "Trimmed"
    if (e.zoom < 0.999f) parts += "Fit with blur" else if (e.zoom > 1.001f) parts += String.format(Locale.US, "%.1f× zoom", e.zoom)
    if (e.speed != 1f) parts += "${if (e.speed % 1f == 0f) e.speed.toInt() else e.speed}× speed"
    if (e.rotation != 0) parts += "${e.rotation}°"
    return if (parts.isEmpty()) "Full frame, as shot" else parts.joinToString(" · ")
}

private fun describe(context: Context, uri: Uri, atMs: Long): Pair<String, ImageBitmap?> {
    val name = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    } ?: "Your video"
    val r = MediaMetadataRetriever()
    val thumb: Bitmap? = try {
        r.setDataSource(context, uri)
        val us = atMs * 1000L
        if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 240)
        else r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (_: Exception) {
        null
    } finally {
        try { r.release() } catch (_: Exception) {}
    }
    return name to thumb?.asImageBitmap()
}
