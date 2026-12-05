package com.motionwall.ui

import android.content.Context
import com.motionwall.edit.StillCache
import com.motionwall.edit.Look
import com.motionwall.edit.Framing
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import android.graphics.RectF
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
 * Landing: scrollable, ONE primary action. Body = hero frame (display-only:
 * a still of the current wallpaper, never a player; or the wordmark) + headline + "Choose a video" +
 * the Current-wallpaper card. How it works / Settings live in the drawer.
 * The contour motif sits behind the header and the field around the hero.
 */
@Composable
fun LandingScreen(
    screenAspect: Float,
    current: Edit?,
    settings: AppSettings,
    onMenu: () -> Unit,
    onPick: () -> Unit,
    onManage: () -> Unit,
    /** Set the current edit as the wallpaper; offered on the card while motionwall isn't active. */
    onSetWallpaper: () -> Unit = {},
    /** Live RAM + card status (refreshed by the caller while Landing is on screen). */
    live: Live? = null,
) {
    val scroll = rememberScrollState()
    val context = LocalContext.current
    // The cached first trimmed frame (StillCache, ~1 MB): extracted once per edit, then just read.
    val still by produceState<ImageBitmap?>(null, current?.uri, current?.trimStartMs) {
        value = current?.let { e ->
            withContext(Dispatchers.IO) {
                StillCache.ensure(context, e)
                StillCache.load(context, e)?.asImageBitmap()
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // Decorative layer: fixed behind everything, never over content.
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.75f).contours())
        Column(Modifier.fillMaxSize()) {
            LandingHeader(scrolled = scroll.value > 0, onMenu = onMenu)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val heroHeight = maxHeight * 0.58f
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(horizontal = Gutter),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(heroHeight).padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        DeviceFrame(screenAspect) {
                            if (current != null) {
                                // A still, never a player: Landing decodes no video at all.
                                still?.let { StillFrame(it, current, settings.look()) }
                            } else {
                                Wordmark(19.sp, Modifier.align(Alignment.Center), color = Snow)
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    BasicText("Live wallpapers.", style = Type.hero)
                    Spacer(Modifier.height(6.dp))
                    BasicText("Any video, framed how you want.", style = Type.body.copy(color = Navy62))
                    Spacer(Modifier.height(20.dp))
                    Pill("Choose a video", PillStyle.Primary, onPick)

                    if (current != null) {
                        SectionTitle("Current wallpaper", Modifier.padding(top = 8.dp))
                        CurrentWallpaperCard(
                            current, still, screenAspect, live?.status, onManage = onManage, onChange = onPick,
                            onSetWallpaper = onSetWallpaper.takeIf { live?.active == false },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    RamPill(live?.ram)
                    Spacer(Modifier.height(28.dp))
                    Spacer(Modifier.navigationBarsPadding())
                }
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
            Modifier.fillMaxWidth().height(68.dp).padding(start = Gutter, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(25.sp, Modifier.weight(1f))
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

/**
 * The current wallpaper, as a proper preview: a phone-shaped thumbnail of the
 * clip on the left; its name, a one-line status and two clear actions on the
 * right. A true content surface, so it's one of the few white cards.
 */
@Composable
fun CurrentWallpaperCard(
    edit: Edit,
    still: ImageBitmap?,
    screenAspect: Float,
    /** e.g. "Paused · battery saver"; null while it's being worked out. */
    status: String?,
    onManage: () -> Unit,
    onChange: () -> Unit,
    /** Non-null while motionwall isn't the wallpaper: a small "Set as wallpaper" text button. */
    onSetWallpaper: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val name by produceState("Your video", edit.uri) {
        value = withContext(Dispatchers.IO) { displayName(context, edit.parsedUri) }
    }
    val thumbW = 84.dp
    val thumbH = (thumbW / screenAspect).coerceIn(140.dp, 184.dp)
    Card(white = true, onClick = onManage, clickLabel = "Manage current wallpaper") {
        Row(Modifier.height(thumbH)) {
            Box(
                Modifier
                    .size(width = thumbW, height = thumbH)
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlacierDeep),
            ) {
                still?.let {
                    Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                BasicText("Your wallpaper", style = Type.label.copy(color = Navy62), maxLines = 1)
                Spacer(Modifier.height(4.dp))
                BasicText(name, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                BasicText(
                    summary(edit), style = Type.label.copy(color = Navy62),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (status != null) {
                    Spacer(Modifier.height(2.dp))
                    BasicText(status, style = Type.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Manage", PillStyle.Primary, onManage, compact = true)
                    Pill("Change", PillStyle.Frost, onChange, compact = true)
                }
            }
        }
        if (onSetWallpaper != null) {
            // Not set yet: the same "Set as wallpaper" as Preview (the system's own set screen).
            BasicText(
                "Set as wallpaper",
                style = Type.label.copy(color = GlacierDeep, textDecoration = TextDecoration.Underline),
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clickable(onClickLabel = "Set as wallpaper", role = Role.Button, onClick = onSetWallpaper)
                    .padding(vertical = 6.dp),
            )
        }
    }
}

/** One line, e.g. "Trimmed · Fit with blur · 0.75×". */
private fun summary(e: Edit): String {
    val parts = mutableListOf<String>()
    if (e.trimStartMs > 0 || e.trimEndMs > 0) parts += "Trimmed"
    parts += when {
        e.stretch -> "Stretched"
        e.zoom < 0.999f -> "Fit with blur"
        e.zoom > 1.001f -> String.format(Locale.US, "Zoomed %.1f×", e.zoom)
        else -> "Fill"
    }
    if (e.speed != 1f) parts += "${if (e.speed % 1f == 0f) e.speed.toInt() else e.speed}×"
    if (e.rotation != 0) parts += "Rotated ${e.rotation}°"
    return parts.joinToString(" · ")
}

private fun displayName(context: Context, uri: Uri): String = try {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
} catch (_: Exception) {
    null
}?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Your video"

/**
 * The wallpaper's look from one still: the same framing matrix as the renderer,
 * over a cover-scaled, dimmed (and on API 31+ blurred) copy where the video leaves
 * gaps, then the wallpaper dim. Pixels only; no decoder, no GL.
 */
@Composable
private fun StillFrame(still: ImageBitmap, edit: Edit, look: Look) {
    val bmp = remember(still) { still.asAndroidBitmap() }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    Box(Modifier.fillMaxSize()) {
        Image(
            still, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.1f; scaleY = 1.1f }.blur((look.blur * 40).dp),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = look.backgroundDim)))
        Canvas(Modifier.fillMaxSize()) {
            val m = Framing.contentMatrix(RectF(0f, 0f, size.width, size.height), bmp.width, bmp.height, edit)
            drawIntoCanvas { it.nativeCanvas.drawBitmap(bmp, m, paint) }
        }
        if (look.wallpaperDim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = look.wallpaperDim)))
    }
}
