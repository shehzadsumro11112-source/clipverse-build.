package com.clipverse.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.clipverse.app.core.navigation.AppNavigation
import com.clipverse.app.core.theme.ClipVerseTheme

/** The only native Activity. All screens are Compose screens inside AppNavigation. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen() // logo splash, then the normal theme
        super.onCreate(savedInstanceState)
        com.clipverse.app.core.push.PendingOpen.fromIntent(intent)
        com.clipverse.app.vexora.SharedVideo.fromIntent(intent)
        enableEdgeToEdge()
        setContent {
            ClipVerseTheme {
                AppNavigation()
            }
        }
        com.clipverse.app.core.util.CrashReport.showIfAny(this)
    }

    /** A notification was tapped while the app was already open. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.clipverse.app.core.push.PendingOpen.fromIntent(intent)
        com.clipverse.app.vexora.SharedVideo.fromIntent(intent)
    }
}
