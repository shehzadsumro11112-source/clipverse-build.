package com.clipverse.app.studio

/* Captions, translation and dubbing on the timeline. Pure Kotlin (no Android imports) so it can be tested on a PC/JVM. */

const val CAPTION_STYLE = "Caption"

/** A word (or a whole line, [isWord] false) heard at [start]..[end] seconds of the timeline. */
class Spoken(val text: String, val start: Float, val end: Float, val isWord: Boolean = true)

/** One caption on screen. [wordTimes] = when each word starts, in seconds from [start] (empty = no highlight). */
class Caption(val text: String, val start: Float, val end: Float, val wordTimes: List<Float> = emptyList())

/** A sentence for the voice (AI Dub), placed at [start]. */
class DubLine(val start: Float, val text: String)

private const val PAUSE = 0.7f

fun wordsIn(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Spoken words -> captions of [perGroup] words (a pause also starts a new one). Captions never overlap. */
fun captionGroups(spoken: List<Spoken>, perGroup: Int): List<Caption> {
    val out = ArrayList<Caption>()
    val group = ArrayList<Spoken>()
    fun add(text: String, start: Float, end: Float, starts: List<Float>) {
        val s = Math.max(0f, Math.max(start, out.lastOrNull()?.end ?: 0f))
        val e = Math.max(end, s + MIN_CLIP)
        out.add(Caption(text, s, e, starts.map { Math.max(0f, it - s) }))
    }
    fun flush() {
        if (group.isEmpty()) return
        add(group.joinToString(" ") { it.text }, group.first().start, group.last().end, group.map { it.start })
        group.clear()
    }
    for (w in spoken.sortedBy { it.start }) {
        val text = w.text.trim()
        if (text.isEmpty()) continue
        if (!w.isWord) {
            flush()
            add(text, w.start, w.end, emptyList())
            continue
        }
        if (group.isNotEmpty() && (group.size >= Math.max(1, perGroup) || w.start - group.last().end > PAUSE)) flush()
        group.add(Spoken(text, w.start, Math.max(w.end, w.start)))
    }
    flush()
    return out
}

private fun rightToLeft(c: Char) = c in '\u0590'..'\u08FF' || c in '\uFB1D'..'\uFDFF' || c in '\uFE70'..'\uFEFF'

/**
 * The order in which the words of one line stand on screen, from left to right (indexes into [words]).
 * Words are drawn one by one for the highlight, so Urdu has to be turned around here.
 */
fun visualOrder(words: List<String>): List<Int> {
    // true = right to left, false = left to right, null = only numbers or signs
    val direction = words.map { w ->
        val first = w.firstOrNull { it.isLetter() || rightToLeft(it) }
        if (first == null) null else rightToLeft(first)
    }
    val base = direction.firstOrNull { it != null } ?: false
    val runs = ArrayList<Pair<Boolean, ArrayList<Int>>>()
    var last = base
    for (i in words.indices) {
        val d = direction[i] ?: last
        if (runs.isEmpty() || runs.last().first != d) runs.add(d to ArrayList())
        runs.last().second.add(i)
        last = d
    }
    val inOrder = if (base) runs.asReversed() else runs
    return inOrder.flatMap { (rtl, run) -> if (rtl) run.asReversed() else run }
}

/** Word start times spread evenly (used after the text was translated or edited). */
fun evenTimes(text: String, duration: Float): List<Float> {
    val n = wordsIn(text).size
    return (0 until n).map { duration * it / n }
}

/** Which word is being spoken [local] seconds into a caption; -1 = none yet. */
fun spokenWord(wordTimes: List<Float>, local: Float, words: Int): Int {
    if (wordTimes.isEmpty() || words <= 0) return -1
    var index = -1
    for (i in wordTimes.indices) if (local >= wordTimes[i] - 0.001f) index = i
    return Math.min(index, words - 1)
}

/** Captions and imported subtitles, in time order. */
fun Project.captionClips(): List<Clip> =
    clips.filter { it.assetId == -1 && (it.titleStyle == CAPTION_STYLE || it.titleStyle == "Subtitle") }.sortedBy { it.start }

/**
 * Replaces the old automatic captions with [list] on the first video track that has room for all of them.
 * Returns the track, or -1 (then nothing is changed).
 */
fun Project.putCaptions(list: List<Caption>, look: String, highlight: Boolean, size: Float = 0.075f, posY: Float = 0.8f,
    font: String = "Sans", pop: Boolean = false): Int {
    if (list.isEmpty()) return -1
    fun old(c: Clip) = c.assetId == -1 && c.titleStyle == CAPTION_STYLE && !locked[c.track]
    val track = (0 until VIDEO_TRACKS).firstOrNull { t ->
        !locked[t] && list.all { s -> clips.none { it.track == t && !old(it) && s.start < it.end - 0.001f && s.end > it.start + 0.001f } }
    } ?: return -1
    clips.removeAll { old(it) }
    for (c in list) {
        clips.add(Clip(newClipId(), -1, track, c.start, c.end - c.start, title = c.text, titleStyle = CAPTION_STYLE,
            size = size, posY = posY, outline = true, look = look, wordTimes = if (highlight) c.wordTimes else emptyList(),
            font = font, pop = highlight && pop))
    }
    return track
}

/** Puts new text in captions (after translation). Times of the captions stay. */
fun Project.setCaptionTexts(texts: Map<Int, String>) {
    for (clip in clips) {
        val text = texts[clip.id]?.trim() ?: continue
        if (text.isEmpty()) continue
        clip.title = text
        if (clip.wordTimes.isNotEmpty()) clip.wordTimes = evenTimes(text, clip.duration)
    }
}

/** Joins short captions into sentences, so a dubbed voice does not stop after every few words. */
fun dubLines(captions: List<Clip>, maxWords: Int = 14): List<DubLine> {
    val out = ArrayList<DubLine>()
    var start = 0f
    var end = 0f
    var text = ""
    for (c in captions.sortedBy { it.start }) {
        val next = c.title.replace('\n', ' ').trim()
        if (next.isEmpty()) continue
        val finished = text.isNotEmpty() && (text.last() in ".?!۔؟" || c.start - end > 0.35f || wordsIn(text).size + wordsIn(next).size > maxWords)
        if (text.isEmpty() || finished) {
            if (text.isNotEmpty()) out.add(DubLine(start, text))
            start = c.start
            text = next
        } else text = "$text $next"
        end = c.end
    }
    if (text.isNotEmpty()) out.add(DubLine(start, text))
    return out
}

/** The language tag for a voice that has to read [text]; [language] is what the captions were made or translated to. */
fun localeFor(text: String, language: String): String {
    val sample = text.filter { !it.isWhitespace() }.take(40)
    return when {
        sample.any { it in 'ऀ'..'ॿ' } -> "hi-IN"
        sample.any { it in '؀'..'ۿ' } -> if (language == "Arabic") "ar-SA" else if (language == "Persian") "fa-IR" else "ur-PK"
        sample.any { it in 'ঀ'..'৿' } -> "bn-IN"
        else -> when (language) {
            "Roman Urdu", "Hindi", "Urdu" -> "hi-IN"
            "Spanish" -> "es-ES"
            "Turkish" -> "tr-TR"
            "French" -> "fr-FR"
            "Indonesian" -> "id-ID"
            else -> "en-US"
        }
    }
}

const val SOUND_OF_VIDEO = 0
const val SOUND_OF_TRACKS = 1
const val SOUND_OF_ALL = 2

/** The same timeline with only the sound the person wants to have written down. */
fun speechScene(scene: Scene, source: Int): Scene = Scene(
    scene.clips.filter {
        it.assetId != -1 && (source == SOUND_OF_ALL || isVideoTrack(it.track) == (source == SOUND_OF_VIDEO))
    },
    scene.assets, scene.volume, scene.muted, scene.pan, scene.master, scene.hidden, scene.aspect, scene.proxy, scene.nested
)

/** The server takes short files, so a long timeline is sent in pieces. */
fun speechRanges(length: Float, piece: Float = 150f): List<Pair<Float, Float>> {
    val out = ArrayList<Pair<Float, Float>>()
    var from = 0f
    while (from < length - 0.05f) {
        val to = Math.min(length, from + piece)
        out.add(from to to)
        from = to
    }
    return out
}

/** Puts a sound on an audio track at [at]: a track that is free there, otherwise the next gap. Null if all are locked. */
fun Project.addSound(asset: Asset, at: Float, duration: Float = asset.duration): Clip? {
    val open = intArrayOf(A1 + 1, A1, A1 + 2, A1 + 3).filter { !locked[it] }
    if (open.isEmpty()) return null
    val track = open.firstOrNull { freeStart(it, at, duration) == at } ?: open[0]
    return add(asset, track, at, 0f, duration)
}

/**
 * Size of a word when captions "pop": the word being spoken grows to [GROW] times its size in [POP_TIME] s,
 * the others stay at 1.
 */
const val GROW = 1.35f
const val POP_TIME = 0.12f
fun popScale(wordTimes: List<Float>, local: Float, index: Int, spoken: Int): Float {
    if (index != spoken || index < 0 || index >= wordTimes.size) return 1f
    val t = Math.max(0f, Math.min(1f, (local - wordTimes[index]) / POP_TIME))
    val ease = 1f - (1f - t) * (1f - t)
    return 1f + (GROW - 1f) * ease
}

const val NASTALEEQ = "Nastaleeq"
const val FONT_FILE = "file:"           // imported fonts are saved as "file:<name>"

/** Nastaleeq and imported fonts reach far above and below the line, so they get more room. */
fun tallFont(font: String) = font == NASTALEEQ || font.startsWith(FONT_FILE)
fun lineFactor(font: String) = if (tallFont(font)) 1.75f else 1.2f
fun riseFactor(font: String) = if (tallFont(font)) 0.2f else 0.35f
fun boxTopFactor(font: String) = if (tallFont(font)) 1.45f else 1.2f
fun boxBottomFactor(font: String) = if (tallFont(font)) 0.75f else 0.5f
