package com.clipverse.app.feature.proeditor

/** Voice effects: a pitch change that keeps the speed. Index 0 = off. Same list for video sound and voice-over. */
val voiceFxNames = listOf("None", "Chipmunk", "Squirrel", "Deep", "Monster", "Young")
val voiceFxPitch = listOf(1f, 1.45f, 1.8f, 0.78f, 0.6f, 1.2f)
fun voiceFxPitchOf(i: Int): Float = voiceFxPitch.getOrElse(i) { 1f }

/** Camera motion over one clip (export only): 0 none. */
val motionNames = listOf("None", "Zoom in", "Zoom out", "Pan left", "Pan right", "Pop")

/** Speed curve presets: a list of (share of the clip, speed). The clip is cut into these parts, each with its own speed. */
data class SpeedCurve(val name: String, val parts: List<Pair<Float, Float>>)

val speedCurves = listOf(
    SpeedCurve("Hero", listOf(0.25f to 1.5f, 0.5f to 0.4f, 0.25f to 1.5f)),
    SpeedCurve("Bullet", listOf(0.35f to 1f, 0.3f to 0.25f, 0.35f to 1f)),
    SpeedCurve("Montage", listOf(0.2f to 2f, 0.2f to 1f, 0.2f to 2f, 0.2f to 1f, 0.2f to 2f)),
    SpeedCurve("Ramp up", listOf(0.3f to 0.5f, 0.3f to 1f, 0.4f to 2f)),
    SpeedCurve("Ramp down", listOf(0.4f to 2f, 0.3f to 1f, 0.3f to 0.5f)),
    SpeedCurve("Jump cut", listOf(0.3f to 1f, 0.2f to 3f, 0.3f to 1f, 0.2f to 3f))
)
