package com.clipverse.app.core.ui

import android.os.Build
import android.view.View
import android.view.ViewParent
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** Android 15 and newer: the size that an app is told is the whole screen, with the clock and the buttons of the phone. */
private val whole = Build.VERSION.SDK_INT >= 35

private fun windowOf(v: View): Window? { var p: ViewParent? = v.parent; while (p != null) { if (p is DialogWindowProvider) return p.window; p = p.parent }; return null }

@RequiresApi(30) private fun cover(w: Window) {
    WindowCompat.setDecorFitsSystemWindows(w, false)
    val a = w.attributes; if (a.fitInsetsTypes == 0 && a.fitInsetsSides == 0) return
    a.fitInsetsTypes = 0; a.fitInsetsSides = 0; a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS; w.attributes = a
}

/**
 * For the first line inside a page that has a window of its own (a Compose Dialog in full width). On Android 15 such a window is as tall as the whole screen but starts
 * under the clock, so its lower end lies under the buttons of the phone or outside: on the camera page the record button was half covered (27 December, a real phone).
 * Here the window covers the screen, and the page keeps its distance itself (statusBarsPadding, navigationBarsPadding). Older phones: nothing to do.
 */
@Composable fun WholeScreen() { if (!whole) return; val v = LocalView.current; SideEffect { windowOf(v)?.let { cover(it) } } }

/** The same for a page that does not know about the clock and the buttons: it stays between them. */
@Composable fun Modifier.betweenBars(): Modifier { if (!whole) return this; WholeScreen(); return this.windowInsetsPadding(WindowInsets.systemBars) }
