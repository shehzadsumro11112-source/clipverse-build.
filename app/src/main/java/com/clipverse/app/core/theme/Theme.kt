package com.clipverse.app.core.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val CvDarkScheme = darkColorScheme(
    primary = CvColors.Pink,
    secondary = CvColors.Purple,
    background = CvColors.Background,
    surface = CvColors.Surface,
    surfaceVariant = CvColors.SurfaceHigh,
    onPrimary = CvColors.TextPrimary,
    onSecondary = CvColors.TextPrimary,
    onBackground = CvColors.TextPrimary,
    onSurface = CvColors.TextPrimary,
    onSurfaceVariant = CvColors.TextSecondary,
    outline = CvColors.Outline,
    error = CvColors.Error
)

/** The app is always dark (like TikTok). */
@Composable
fun ClipVerseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CvDarkScheme,
        typography = CvTypography,
        content = content
    )
}
