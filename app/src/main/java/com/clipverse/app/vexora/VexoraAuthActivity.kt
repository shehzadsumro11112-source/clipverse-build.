package com.clipverse.app.vexora

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.clipverse.app.core.theme.ClipVerseTheme
import com.clipverse.app.feature.auth.AuthScreen

/** VEXORA: log in with the ClipVerse account (the same login screen as the ClipVerse app). */
class VexoraAuthActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ClipVerseTheme {
                AuthScreen(onDone = { finish() })
            }
        }
    }
}
