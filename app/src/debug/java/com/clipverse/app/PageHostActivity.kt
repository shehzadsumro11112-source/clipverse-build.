package com.clipverse.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import com.clipverse.app.core.theme.ClipVerseTheme

/** Debug builds only: shows one page alone, for the phone tests. */
class PageHostActivity : ComponentActivity() {
    companion object { @Volatile var page: (@Composable () -> Unit)? = null; @Volatile var now: PageHostActivity? = null }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); now = this; enableEdgeToEdge(); setContent { ClipVerseTheme { page?.invoke() } } }
}
