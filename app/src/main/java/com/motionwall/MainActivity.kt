package com.motionwall

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.motionwall.ui.MotionwallApp
import com.motionwall.ui.MotionwallTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Glacier field: navy (dark) system-bar icons over transparent bars.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            MotionwallTheme {
                MotionwallApp(
                    // Next phase: VideoWallpaperService + ACTION_CHANGE_LIVE_WALLPAPER.
                    // The edit is already saved by the time this is reachable.
                    onSetWallpaper = { },
                )
            }
        }
    }
}
