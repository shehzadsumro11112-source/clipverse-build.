package com.clipverse.app.feature.proeditor

import android.content.Context
import android.net.Uri
import android.os.Process
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * How loud a sound is all along its file, for the picture of the sound in its bar (so a cut or a clip can be put on a beat by eye).
 * Every file is read once, on the phone, in the background; the first three hours of it.
 */
internal object SoundPicture {
    /** values for one second */
    const val PerSecond = 40
    private const val MOST_MS = 10_800_000L
    private val known = object : LinkedHashMap<String, FloatArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?) = size > 8
    }
    private val oneByOne = Mutex()          // a phone has only a few decoders for sound, and the player needs its own

    fun known(uri: Uri): FloatArray? = synchronized(known) { known[uri.toString()] }
    fun put(uri: Uri, loud: FloatArray) { synchronized(known) { known[uri.toString()] = loud } }

    /** 0..1 for every 1/40 second, or null when the file cannot be read. */
    suspend fun read(context: Context, uri: Uri): FloatArray? = withContext(Dispatchers.IO) {
        oneByOne.withLock {
            known(uri)?.let { return@withLock it }
            val before = Process.getThreadPriority(Process.myTid())
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                BeatDetector.loudness(context, uri, 0L, MOST_MS)?.let { (rms, hopMs) -> fromLoudness(rms, hopMs) }?.also { put(uri, it) }
            } catch (_: Exception) { null } finally { runCatching { Process.setThreadPriority(before) } }
        }
    }

    /** The loudest of each 1/40 second; quiet parts are lifted a little so that they can be seen. */
    fun fromLoudness(rms: FloatArray, hopMs: Float): FloatArray? {
        if (rms.isEmpty() || hopMs <= 0f) return null
        val out = FloatArray(max(1, (rms.size * hopMs * PerSecond / 1000f).toInt()))
        for (i in rms.indices) { val n = min(out.size - 1, (i * hopMs * PerSecond / 1000f).toInt()); if (rms[i] > out[n]) out[n] = rms[i] }
        val s = out.sortedArray()
        val top = maxOf(s[((s.size - 1) * 0.98f).toInt()], s.last() * 0.35f, 0.01f)          // one bang does not make the rest flat
        for (i in out.indices) out[i] = (out[i] / top).coerceIn(0f, 1f).pow(0.8f)
        return out
    }
}

/** The loudness of [uri] once it has been read (null before that). The editor opens first: the reading waits a moment. */
@Composable
internal fun rememberSoundPicture(uri: Uri): FloatArray? {
    val ctx = LocalContext.current.applicationContext
    val loud by produceState(SoundPicture.known(uri), uri) {
        value = SoundPicture.known(uri)
        if (value == null) { delay(900); value = SoundPicture.read(ctx, uri) }
    }
    return loud
}

/** One thin line every three dp, as high as the sound is loud there. Only the part of the bar between [left] and [right] (what is on the screen) is drawn. */
internal fun DrawScope.soundLines(loud: FloatArray, inMs: Long, ppm: Float, left: Float, right: Float, whole: Float = size.width) {
    val step = 3.dp.toPx(); val wide = 1.6.dp.toPx(); val k = SoundPicture.PerSecond / 1000f
    var x = floor(max(0f, left) / step) * step
    val end = min(whole, right)
    while (x < end) {
        val a = ((inMs + x / ppm) * k).toInt().coerceAtLeast(0); val b = ((inMs + (x + step) / ppm) * k).toInt()
        var m = 0f
        for (i in a..min(b, loud.size - 1)) if (loud[i] > m) m = loud[i]
        val h = max(wide, m * size.height * 0.74f)
        drawRoundRect(LineColor, Offset(x, (size.height - h) / 2f), Size(wide, h), CornerRadius(wide / 2f))
        x += step
    }
}

private val LineColor = Color(0x66FFFFFF)
