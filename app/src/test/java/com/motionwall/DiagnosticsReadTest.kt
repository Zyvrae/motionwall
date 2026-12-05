package com.motionwall

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.motionwall.diag.Diagnostics
import com.motionwall.wallpaper.WallpaperStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The wallpaper's self-reported PSS reaches Performance through the status file; liveness by pid/heartbeat. */
@RunWith(AndroidJUnit4::class)
class DiagnosticsReadTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val session = WallpaperStatus.Session(1920, 1080, 30f, "c2.mtk.avc.decoder", true, 2.4f, 95)

    @Test fun wallpaperFiguresComeFromItsOwnReport() {
        // A pid we can't see in /proc (as on ColorOS), but a fresh heartbeat.
        WallpaperStatus.write(context, WallpaperStatus.Status(
            WallpaperStatus.State.Live, null, false, active = true, pid = 999_999,
            pssKb = 41_000, peakPssKb = 52_000, beatMs = System.currentTimeMillis(),
            decoder = "c2.mtk.avc.decoder", hardware = true, last = session,
        ))
        val d = Diagnostics.read(context)
        assertTrue(d.wallpaperRunning)
        assertEquals(WallpaperStatus.State.Live, d.wallpaper)
        assertEquals(41_000L, d.wallpaperKb)
        assertFalse(d.wallpaperApprox)
        assertEquals(52_000L, d.wallpaperPeakKb)
        assertEquals("c2.mtk.avc.decoder", d.decoder)
        assertEquals(session, d.lastSession)
    }

    @Test fun staleReportMeansNotRunning() {
        WallpaperStatus.write(context, WallpaperStatus.Status(
            WallpaperStatus.State.Released, null, false, active = true, pid = 999_999,
            pssKb = 18_000, beatMs = System.currentTimeMillis() - 10 * 60_000L, last = session,
        ))
        val d = Diagnostics.read(context)
        assertFalse(d.wallpaperRunning)
        assertNull(d.wallpaper)
        assertNull(d.wallpaperKb)
        assertFalse(d.wallpaperUnreadable)
        assertEquals(session, d.lastSession) // the last session is still worth showing
    }
}
