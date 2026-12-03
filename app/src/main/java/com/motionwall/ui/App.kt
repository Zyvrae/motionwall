package com.motionwall.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import com.motionwall.edit.AppSettings
import com.motionwall.edit.Edit
import com.motionwall.edit.EditStore
import com.motionwall.edit.SettingsStore
import com.motionwall.edit.StillCache
import com.motionwall.wallpaper.LockScreen
import com.motionwall.wallpaper.LockScreenWriter
import com.motionwall.wallpaper.PlayPolicy
import com.motionwall.wallpaper.SetAction
import com.motionwall.wallpaper.WallpaperApply
import androidx.activity.result.PickVisualMediaRequest
import kotlinx.coroutines.delay
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.mutableLongStateOf

/**
 * Navigation. Always connected, never a one-way door:
 *
 *   Splash (fixed 900 ms, then cross-fade) ─▶ Landing ──Choose a video──▶ Editor ──Done──▶ Preview
 *               ▲  │ ☰ drawer (from the right): Home · My wallpaper · How it works · Settings · About
 *               │  │ Current wallpaper card: Manage ──▶ Preview · Change ──▶ picker ▶ Editor
 *               │  └─▶ How it works / Settings / About (☰, back → Landing)
 *               │                     Editor ◀──Edit── Preview ──Change video──▶ picker ▶ Editor
 *               └──────────────── Back ───────────────── Preview
 *
 * Launch rule (DESIGN.md v4): the app ALWAYS opens to Landing. Navigation state
 * is plain `remember`, never saved/restored, so a fresh process can't reopen a
 * Preview or Editor, and nothing old flashes up. The saved wallpaper is only
 * reached by a deliberate tap (card / drawer).
 */
sealed interface Screen {
    data object Landing : Screen
    data object HowItWorks : Screen
    data object Settings : Screen
    data object About : Screen
    data class Preview(val edit: Edit) : Screen
    /** [fresh] = just picked (fit-mode default applies); [returnToPreview] = where Back goes. */
    data class Editor(val draft: Edit, val returnToPreview: Boolean, val fresh: Boolean) : Screen
}

private fun Screen.dest(): Dest? = when (this) {
    Screen.Landing -> Dest.Home
    is Screen.Preview -> Dest.MyWallpaper
    Screen.HowItWorks -> Dest.HowItWorks
    Screen.Settings -> Dest.Settings
    Screen.About -> Dest.About
    is Screen.Editor -> null
}

@Composable
fun MotionwallApp(
    /** The only door to the lock screen (explicit, confirmed taps in Settings). Tests pass a fake. */
    lockWriter: LockScreenWriter? = null,
) {
    val context = LocalContext.current
    val lock = lockWriter ?: remember { LockScreen.Writer(context) }
    val store = remember { EditStore(context) }
    val settingsStore = remember { SettingsStore(context) }
    val motion = rememberMotion()

    // Every frame (hero, editor crop, preview) has the device's own shape.
    val window = LocalWindowInfo.current.containerSize
    val aspect = if (window.width > 0 && window.height > 0)
        window.width.toFloat() / window.height else 9f / 19.5f

    var screen by remember { mutableStateOf<Screen>(Screen.Landing) }
    var current by remember { mutableStateOf(store.load()) }
    var settings by remember { mutableStateOf(settingsStore.load()) }
    var drawerOpen by remember { mutableStateOf(false) }
    // RAM + card status, ticking once a second only while Landing or Settings is showing.
    val live = rememberLive(
        enabled = screen == Screen.Landing || screen == Screen.Settings,
        settings = settings,
        hasVideo = current != null,
    )

    // Splash timeline: FIXED TIME on plain coroutine delays (main-thread message
    // queue), never tied to an animation finishing. It always advances, with
    // system animations on, off (scale 0) or throttled. Landing composes under
    // the splash from the first frame, so "going to Landing" = uncovering it.
    var splash by remember { mutableStateOf(SplashPhase.Showing) }
    LaunchedEffect(Unit) {
        delay(SPLASH_HOLD_MS)
        splash = SplashPhase.Fading          // stops blocking taps; cross-fade starts
        delay(SPLASH_FADE_MS + 100L)
        splash = SplashPhase.Gone            // removed, whether or not the fade ran
    }

    // ---- Set as wallpaper ------------------------------------------------------
    // Active already → the running engine reloads the saved edit on its next
    // visible; just confirm. Otherwise ask the system to preview motionwall
    // (ACTION_CHANGE_LIVE_WALLPAPER). If that's missing, or the system ignores
    // it (HyperOS can return at once without showing anything), fall back to the
    // live-wallpaper list with a hint.
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    fun openChooser() {
        try {
            chooser.launch(WallpaperApply.chooserIntent())
            toast("Pick motionwall from the list to set it.")
        } catch (_: ActivityNotFoundException) {
            toast("This phone has no live wallpaper picker.")
        }
    }
    var setterLaunchedAt by remember { mutableLongStateOf(0L) }
    val setter = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        when {
            WallpaperApply.isActive(context) -> toast("Wallpaper set")
            SystemClock.elapsedRealtime() - setterLaunchedAt < WallpaperApply.IGNORED_WITHIN_MS -> openChooser()
            else -> Unit // the user looked and backed out: stay on Preview
        }
    }
    fun setWallpaper(e: Edit) {
        store.save(e)
        current = e
        warmStill(context, e)
        // Home screen (default): never looks at or touches the lock screen.
        // Home and lock: only reads whether the lock screen already shows motionwall.
        val active = WallpaperApply.isActive(context)
        val lockShowsUs = settings.lockScreen && LockScreen.showsMotionwall(context)
        when (PlayPolicy.setAction(active, settings.lockScreen, lockShowsUs)) {
            SetAction.Saved -> toast("Wallpaper updated")
            SetAction.OpenSystem, SetAction.OpenSystemForLock -> {
                if (settings.lockScreen) toast("Tap Set wallpaper, then choose \u201cHome and lock screen\u201d.")
                try {
                    setterLaunchedAt = SystemClock.elapsedRealtime()
                    setter.launch(WallpaperApply.changeIntent(context))
                } catch (_: ActivityNotFoundException) {
                    openChooser()
                }
            }
        }
    }

    var pickFromPreview by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            store.hold(uri)
            screen = Screen.Editor(
                Edit(uri.toString(), speed = settings.defaultSpeed),
                returnToPreview = pickFromPreview,
                fresh = true,
            )
        }
        // Cancelled: stay exactly where we were.
    }
    fun pick(fromPreview: Boolean) {
        pickFromPreview = fromPreview
        picker.launch(arrayOf("video/*"))
    }

    fun discardEditor(returnToPreview: Boolean) {
        store.pruneGrants()
        val saved = current
        screen = if (returnToPreview && saved != null) Screen.Preview(saved) else Screen.Landing
    }

    fun updateSettings(s: AppSettings) {
        settings = s
        settingsStore.save(s)
    }

    // ---- Lock screen: explicit, confirmed actions only -----------------------
    // Nothing else in the app writes to the lock screen (no automatic sync on
    // open, on edits or on settings changes).
    fun confirmLock(then: () -> Unit) {
        android.app.AlertDialog.Builder(context)
            .setTitle("Change your lock screen?")
            .setMessage("This replaces your current lock-screen wallpaper.")
            .setPositiveButton("Replace") { _, _ -> then() }
            .setNegativeButton("Cancel", null)
            .show()
    }
    val lockPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        lock.putPicture(uri) { ok -> toast(if (ok) "Lock screen updated" else "Couldn't use that picture.") }
    }
    fun chooseLockImage() = confirmLock {
        lockPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun putVideoStillOnLock() {
        val e = current ?: return toast("Choose a video first.")
        val s = settings
        confirmLock {
            lock.putVideoStill(e, s) { ok -> toast(if (ok) "Lock screen updated" else "Couldn't update the lock screen.") }
        }
    }

    fun go(d: Dest) {
        drawerOpen = false
        screen = when (d) {
            Dest.Home -> Screen.Landing
            Dest.MyWallpaper -> current?.let { Screen.Preview(it) } ?: Screen.Landing
            Dest.HowItWorks -> Screen.HowItWorks
            Dest.Settings -> Screen.Settings
            Dest.About -> Screen.About
        }
    }

    BackHandler(enabled = screen != Screen.Landing) {
        when (val s = screen) {
            is Screen.Editor -> discardEditor(s.returnToPreview)
            else -> screen = Screen.Landing
        }
    }
    // Registered after the screen handler, so it wins while the drawer is open.
    BackHandler(enabled = drawerOpen) { drawerOpen = false }

    CompositionLocalProvider(LocalMotion provides motion) {
        Box(Modifier.fillMaxSize().background(Field)) {
            AnimatedContent(
                targetState = screen,
                contentKey = { it::class },
                transitionSpec = {
                    (fadeIn(motion.calm()) + scaleIn(motion.calm(), initialScale = 0.98f))
                        .togetherWith(fadeOut(motion.calm()))
                },
                label = "screen",
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
            ) { s ->
                when (s) {
                    Screen.Landing -> LandingScreen(
                        screenAspect = aspect,
                        current = current,
                        settings = settings,
                        onMenu = { drawerOpen = true },
                        onPick = { pick(fromPreview = false) },
                        onManage = { current?.let { screen = Screen.Preview(it) } },
                        live = live,
                    )
                    Screen.HowItWorks -> HowItWorksScreen(onMenu = { drawerOpen = true })
                    Screen.Settings -> SettingsScreen(
                        settings, ::updateSettings, onMenu = { drawerOpen = true }, live = live,
                        hasVideo = current != null,
                        onPutVideoStill = ::putVideoStillOnLock, onChooseLockImage = ::chooseLockImage,
                    )
                    Screen.About -> AboutScreen(onMenu = { drawerOpen = true })
                    is Screen.Editor -> Box(Modifier.navigationBarsPadding()) {
                        EditorScreen(
                            initial = s.draft,
                            screenAspect = aspect,
                            openFit = if (s.fresh) settings.fitMode else null,
                            defaultFit = settings.fitMode,
                            look = settings.look(includeWallpaperDim = false),
                            onBack = { discardEditor(s.returnToPreview) },
                            onDone = { e ->
                                store.save(e)
                                warmStill(context, e)
                                current = e
                                screen = Screen.Preview(e)
                            },
                        )
                    }
                    is Screen.Preview -> Box(Modifier.navigationBarsPadding()) {
                        PreviewScreen(
                            edit = s.edit,
                            settings = settings,
                            screenAspect = aspect,
                            onBack = { screen = Screen.Landing },
                            onChangeVideo = { pick(fromPreview = true) },
                            onEdit = { screen = Screen.Editor(s.edit, returnToPreview = true, fresh = false) },
                            onSetWallpaper = { setWallpaper(s.edit) },
                        )
                    }
                }
            }

            Drawer(
                open = drawerOpen,
                current = screen.dest(),
                hasWallpaper = current != null,
                onClose = { drawerOpen = false },
                onSelect = ::go,
            )

            if (splash != SplashPhase.Gone) Splash(splash)
        }
    }
}

/** Cache the wallpaper's still frame for [e] now, so the wallpaper never has to wait for it. */
private fun warmStill(context: Context, e: Edit) {
    val app = context.applicationContext
    Thread({ StillCache.ensure(app, e) }, "motionwall-still").start()
}
