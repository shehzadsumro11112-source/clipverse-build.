package com.clipverse.app.feature.proeditor

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** What a film needs besides cutting: looks, cinema bars, black at the beginning and the end, rolling credits. */
object Movie {
    /** A look for the whole film: one of the filters with a little vignette, grain and haze. */
    class Look(val name: String, val filter: String, val amount: Float, val vignette: Float = 0f, val grain: Float = 0f, val haze: Float = 0f)
    val looks = listOf(
        Look("Hollywood", "Teal Orange", 0.75f, vignette = 0.25f, grain = 0.08f),
        Look("Blockbuster", "Blockbuster", 0.75f, vignette = 0.3f),
        Look("Night drama", "Cinema Dark", 0.85f, vignette = 0.4f, grain = 0.1f),
        Look("Romance", "Golden Hour", 0.7f, vignette = 0.12f, haze = 0.15f),
        Look("Thriller", "Moody Blue", 0.75f, vignette = 0.35f, grain = 0.1f),
        Look("War", "Bleach", 0.8f, vignette = 0.25f, grain = 0.2f),
        Look("Old film", "Vintage Film", 0.9f, vignette = 0.45f, grain = 0.4f, haze = 0.1f),
        Look("Black & white", "Mono", 1f, vignette = 0.3f, grain = 0.18f)
    )
    fun indexOf(l: Look): Int = filterDefs.indexOfFirst { it.name == l.filter }.coerceAtLeast(0)

    /** The look goes on every clip of the film; clips that had their own filter follow it too. Null = back to the plain picture. */
    fun wear(s: EditorState, l: Look?): EditorState = s.copy(
        filterIndex = l?.let(::indexOf) ?: 0, filterIntensity = l?.amount ?: 1f, clips = s.clips.map { if (it.filter == 0) it else it.copy(filter = 0, filterAmt = 1f) },
        adjVignette = l?.vignette ?: 0f, adjGrain = l?.grain ?: 0f, adjFade = l?.haze ?: 0f
    )
    fun worn(s: EditorState): Look? = looks.firstOrNull { indexOf(it) == s.filterIndex && s.filterIndex != 0 && abs(it.amount - s.filterIntensity) < 0.01f && abs(it.vignette - s.adjVignette) < 0.01f && s.clips.none { c -> c.filter != 0 } }

    // ------------------------------------------------------------ cinema bars
    val bars = listOf("Off" to 0f, "1.85 : 1" to 1.85f, "2.00 : 1" to 2f, "2.39 : 1" to 2.39f)

    /** How much of the height each black bar takes. An upright film has no place for the real shape: there the bars are only a frame. */
    fun barPart(bars: Float, frameAspect: Float): Float = when {
        bars <= 0f -> 0f
        frameAspect >= bars - 0.01f -> 0f
        frameAspect < 1.3f -> ((bars - 1f) * 0.09f).coerceIn(0.05f, 0.13f)
        else -> (1f - frameAspect / bars) / 2f
    }

    // ------------------------------------------------------------ from black / to black
    const val BLACK_MS = 1500L
    fun opensFromBlack(s: EditorState) = s.clips.firstOrNull()?.animIn == "Fade"
    fun endsInBlack(s: EditorState) = s.clips.lastOrNull()?.animOut == "Fade"
    fun fromBlack(s: EditorState, on: Boolean) = s.copy(clips = s.clips.mapIndexed { i, c -> if (i != 0) c else c.copy(animIn = if (on) "Fade" else null, animInMs = if (on) min(BLACK_MS, c.timelineMs / 2) else 0L) })
    fun toBlack(s: EditorState, on: Boolean) = s.copy(clips = s.clips.mapIndexed { i, c -> if (i != s.clips.lastIndex) c else c.copy(animOut = if (on) "Fade" else null, animOutMs = if (on) min(BLACK_MS, c.timelineMs / 2) else 0L) })

    // ------------------------------------------------------------ rolling credits
    const val SAMPLE = "THE END\n\nA film by\nYour name\n\nActors\nName one\nName two\n\nMusic\nName\n\nMade with ClipVerse"
    private const val SIZE = 0.055f; private const val PITCH = 1.24f; private const val PER_BLOCK = 14

    class Roll(val items: List<TextItem>, val lengthMs: Long)

    /**
     * The names come in from below and leave at the top, [startMs] = when the first one comes in. They are put into a few blocks of lines that move together:
     * one picture with all of them would be too tall for the graphics chip of many phones.
     */
    fun credits(text: String, startMs: Long, aspect: Float, newId: () -> Long): Roll {
        val wide = if (aspect < 1f) 28 else 52
        val lines = text.trim().lines().take(200).flatMap { wrap(it.trim(), wide) }
        if (lines.all { it.isBlank() }) return Roll(emptyList(), 0L)
        val line = SIZE * PITCH * min(1f, aspect)                     // height of one line, as a part of the frame
        val perMs = (if (aspect < 1f) 0.10f else 0.15f) / 1000f       // parts of the frame per ms: slow enough to read
        val out = ArrayList<TextItem>()
        var from = 0
        while (from < lines.size) {
            while (from < lines.size && lines[from].isBlank()) from++
            if (from >= lines.size) break
            var to = min(lines.size, from + PER_BLOCK)
            if (to < lines.size) (to downTo from + PER_BLOCK / 2).firstOrNull { lines[it].isBlank() }?.let { to = it }      // rather between two groups of names
            while (to > from + 1 && lines[to - 1].isBlank()) to--
            val h = (to - from) * line + 0.04f; val mid = (from + to) / 2f * line
            val a = ((mid - h / 2f).coerceAtLeast(0f) / perMs).roundToLong(); val b = ((1f + mid + h / 2f) / perMs).roundToLong()
            fun y(ms: Long) = 1f + mid - ms * perMs
            out += TextItem(newId(), lines.subList(from, to).joinToString("\n"), TextKind.TEXT, startMs + a, startMs + b, sizeFrac = SIZE, y = 0.5f, center = true,
                track = listOf(TrackPt(0L, 0f, y(a) - 0.5f), TrackPt(b - a, 0f, y(b) - 0.5f)))
            from = to
        }
        return Roll(out, out.maxOf { it.endMs } - startMs)
    }

    private fun wrap(s: String, wide: Int): List<String> {
        if (s.length <= wide) return listOf(s)
        val out = ArrayList<String>(); var now = ""
        for (w in s.split(' ')) { if (now.isNotEmpty() && now.length + 1 + w.length > wide) { out += now; now = w } else now = if (now.isEmpty()) w else "$now $w" }
        return out + now
    }

    // ------------------------------------------------------------ helpers of the export

    /**
     * Media3 accepts anchors only from -1 to 1 and ends the export with an error otherwise, but a layer that slides in begins outside of the picture.
     * [center] = where the middle of the layer is (-1..1 = inside), [part] = size of the layer / size of the picture. Returns the anchor in the picture and the one in the layer.
     */
    fun anchor(center: Float, part: Float): Pair<Float, Float> {
        val c = if (center.isNaN()) 0f else center
        val a = c.coerceIn(-1f, 1f)
        return if (a == c) c to 0f else a to ((a - c) / max(part, 1e-4f)).coerceIn(-1f, 1f)
    }

    /** Texts that are not on the screen together share one lane, as long as what lay above stays above. */
    fun lanes(texts: List<TextItem>): List<List<TextItem>> {
        val lanes = ArrayList<ArrayList<TextItem>>()
        val placed = ArrayList<Pair<TextItem, Int>>()
        for (t in texts) {
            val lane = (placed.filter { (o, _) -> o.startMs < t.endMs && t.startMs < o.endMs }.maxOfOrNull { it.second } ?: -1) + 1
            while (lanes.size <= lane) lanes += ArrayList<TextItem>()
            lanes[lane] += t; placed += t to lane
        }
        return lanes
    }
}
