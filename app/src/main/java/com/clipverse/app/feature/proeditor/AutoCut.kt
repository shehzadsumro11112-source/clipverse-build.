package com.clipverse.app.feature.proeditor

import android.content.Context
import android.net.Uri
import kotlin.math.ceil
import kotlin.math.max

/**
 * AutoCut: finds the silent gaps of a clip (the sound is decoded on the phone, no server) and says which parts to keep.
 * Pauses longer than [MIN_SILENCE_MS] are cut out; a little breathing room ([PAD_MS]) stays on both sides of every cut.
 */
object AutoCut {
    private const val MIN_SILENCE_MS = 600f
    private const val PAD_MS = 150f
    private const val MIN_PART_MS = 300L

    /** The parts (source ms, start to end) of [startMs, endMs] to KEEP, or null when there is no sound or nothing to cut. */
    fun keepParts(ctx: Context, uri: Uri, startMs: Long, endMs: Long): List<Pair<Long, Long>>? {
        val (rms, hop) = BeatDetector.loudness(ctx, uri, startMs, endMs - startMs) ?: return null
        if (rms.size < 60 || hop <= 0f) return null
        val sorted = rms.sortedArray()
        val loud = sorted[(sorted.size * 0.9f).toInt().coerceAtMost(sorted.size - 1)]
        if (loud < 0.01f) return null                                // nothing but quiet: no clear speech or music
        val threshold = max(0.006f, loud * 0.10f)
        val minRun = ceil(MIN_SILENCE_MS / hop).toInt()

        // silent runs -> cut regions (shrunk by the padding)
        val cuts = ArrayList<Pair<Long, Long>>()
        var i = 0
        while (i < rms.size) {
            if (rms[i] >= threshold) { i++; continue }
            var j = i
            while (j < rms.size && rms[j] < threshold) j++
            if (j - i >= minRun) {
                val a = startMs + (i * hop + PAD_MS).toLong()
                val b = startMs + (j * hop - PAD_MS).toLong().coerceAtMost(endMs - startMs)
                if (b - a >= 250L) cuts += a to b
            }
            i = j
        }
        if (cuts.isEmpty()) return null

        val keep = ArrayList<Pair<Long, Long>>()
        var from = startMs
        for ((a, b) in cuts) {
            if (a - from >= MIN_PART_MS) keep += from to a
            from = b
        }
        if (endMs - from >= MIN_PART_MS) keep += from to endMs
        return keep.takeIf { it.isNotEmpty() && it != listOf(startMs to endMs) }
    }
}
