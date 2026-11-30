package com.clipverse.app.core.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** ClipVerse palette: deep black/purple background with a purple-to-pink accent. */
object CvColors {
    val Background = Color(0xFF0B0614)
    val Surface = Color(0xFF151021)
    val SurfaceHigh = Color(0xFF1E1730)
    val Pink = Color(0xFFD13FC8)
    val Purple = Color(0xFF8B3DF0)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB9B0CC)
    val Outline = Color(0x33FFFFFF)
    val Error = Color(0xFFFF5C7A)

    /** The signature gradient (pink -> purple). */
    val Gradient = Brush.linearGradient(listOf(Pink, Purple))
}
