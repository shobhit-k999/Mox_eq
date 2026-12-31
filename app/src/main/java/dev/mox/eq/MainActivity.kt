package dev.mox.eq

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import dev.mox.eq.core.NowPlaying
import dev.mox.eq.core.Themes
import dev.mox.eq.engine.Analyzer
import dev.mox.eq.engine.LabEngine
import dev.mox.eq.features.App
import dev.mox.eq.ui.MoxTheme
import dev.mox.eq.ui.Splash

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
  dev.mox.eq.core.AppLog.add(0, "MainActivity created", "LIFE", detail = "savedInstanceState=${savedInstanceState != null}\norientation=${resources.configuration.orientation}\nsmallestScreenWidthDp=${resources.configuration.smallestScreenWidthDp}")
        NowPlaying.start(this)
        // Re-arm the intro for every fresh Activity launch; the process-level flag otherwise
        // remains false after the first visit even when the app is reopened from Recents.
        if (savedInstanceState == null) Splash.show = true
        setContent {
            val t = Themes.active
            LaunchedEffect(t.dark) {
                val tr = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(if (t.dark) SystemBarStyle.dark(tr) else SystemBarStyle.light(tr, tr), if (t.dark) SystemBarStyle.dark(tr) else SystemBarStyle.light(tr, tr))
            }
            MoxTheme(t) { App() }
        }
    }

    /** Asked from Settings, Notifications: the status notification needs this on Android 13 and newer. */
    fun askNotifications() { if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7) }

    override fun onStart() { super.onStart(); Analyzer.foreground = true }

    override fun onStop() {
        super.onStop()
        // Analysis is a foreground tool: stop microphone and output-mix taps when the app is not visible. Generators and the file player keep playing.
        if (!isChangingConfigurations) { Analyzer.foreground = false; if (LabEngine.mode == LabEngine.MIC) LabEngine.stop(); if (Analyzer.source == Analyzer.OUTPUT || Analyzer.source == Analyzer.MIC) Analyzer.select(Analyzer.NONE) }
    }
}
