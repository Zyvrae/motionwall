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
import com.motionwall.wallpaper.WallpaperApply
import androidx.activity.result.PickVisualMediaRequest
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.delay
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf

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
fun MotionwallApp() {
    val context = LocalContext.current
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
    // Bumped when motionwall was just set/updated, so the lock screen catches up at once.
    var lockSyncs by remember { mutableIntStateOf(0) }
    val setter = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        when {
            WallpaperApply.isActive(context) -> {
                toast("Wallpaper set")
                lockSyncs++
            }
            SystemClock.elapsedRealtime() - setterLaunchedAt < WallpaperApply.IGNORED_WITHIN_MS -> openChooser()
            else -> Unit // the user looked and backed out: stay on Preview
        }
    }
    fun setWallpaper(e: Edit) {
        store.save(e)
        current = e
        warmStill(context, e)
        if (WallpaperApply.isActive(context)) {
            toast("Wallpaper updated")
            lockSyncs++
            return
        }
        try {
            setterLaunchedAt = SystemClock.elapsedRealtime()
            setter.launch(WallpaperApply.changeIntent(context))
        } catch (_: ActivityNotFoundException) {
            openChooser()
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

    // ---- Where it plays --------------------------------------------------------
    // Home only: the lock screen gets its own still picture (a framed frame of the
    // video, or the user's photo), so the live engine is never shown there.
    // Re-rendered (debounced) whenever the edit or look changes; LockScreen skips
    // the work when the picture is already up to date.
    LaunchedEffect(current, settings, lockSyncs) {
        delay(if (lockSyncs > 0) 300L else 800L)
        val e = current
        val s = settings
        val app = context.applicationContext
        LockScreen.worker.execute { LockScreen.sync(app, e, s) }
    }
    val main = remember { Handler(Looper.getMainLooper()) }
    /** Home and lock, chosen just now: let the lock screen follow home; if the system won't, open its picker with a hint. */
    fun useHomeAndLock() {
        if (!WallpaperApply.isActive(context)) return // applies once it's set
        val app = context.applicationContext
        LockScreen.worker.execute {
            if (LockScreen.followHome(app)) return@execute
            main.post {
                try {
                    setterLaunchedAt = SystemClock.elapsedRealtime()
                    setter.launch(WallpaperApply.changeIntent(context))
                } catch (_: ActivityNotFoundException) {
                    openChooser()
                }
                toast("Tap Set wallpaper, then choose \u201cHome and lock screen\u201d.")
            }
        }
    }
    fun updateSettings(s: AppSettings) {
        val old = settings
        settings = s
        settingsStore.save(s)
        if (s.lockScreen && !old.lockScreen) useHomeAndLock()
    }

    val lockPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val app = context.applicationContext
        LockScreen.worker.execute {
            val ok = LockScreen.applyPicture(app, uri)
            main.post {
                if (ok) {
                    updateSettings(settings.copy(lockImageCustom = true))
                    toast("Lock screen image set")
                } else toast("Couldn't use that picture.")
            }
        }
    }
    fun chooseLockImage() =
        lockPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun useVideoFrameOnLock() {
        updateSettings(settings.copy(lockImageCustom = false))
        lockSyncs++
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
                        onChooseLockImage = ::chooseLockImage, onUseVideoFrame = ::useVideoFrameOnLock,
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
