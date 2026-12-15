package com.clipverse.app.studio

/* Pure Kotlin (no Android imports) so the editing logic can be tested on a PC/JVM. */

const val VIDEO = 0
const val PHOTO = 1
const val AUDIO = 2

/**
 * Track order from top to bottom: 0=T1, 1=V8 … 8=V1, 9=A1 … 16=A8.
 * T1 is the title track: it is drawn over all V tracks, and clips on it play without sound.
 * A new project shows T1, V4–V1 and A1–A4; V5–V8 and A5–A8 are added with "Add Track" (see [Project.present]).
 */
val TRACK_NAMES = arrayOf("T1", "V8", "V7", "V6", "V5", "V4", "V3", "V2", "V1",
    "A1", "A2", "A3", "A4", "A5", "A6", "A7", "A8")

const val T1 = 0
const val VIDEO_TRACKS = 9
const val AUDIO_TRACKS = 8
/** Tracks every project has: T1, V4–V1, A1–A4. */
fun baseTrack(track: Int) = track == 0 || track in 5..12
const val TRACKS = VIDEO_TRACKS + AUDIO_TRACKS
const val V1 = VIDEO_TRACKS - 1
const val A1 = VIDEO_TRACKS

const val MIN_CLIP = 0.3f

val SPEEDS = floatArrayOf(0.5f, 1f, 2f)

fun isVideoTrack(track: Int) = track < VIDEO_TRACKS
fun isTitleTrack(track: Int) = track == T1

fun timecode(seconds: Float): String {
    val frames = Math.round(seconds * 30)
    val s = frames / 30
    return String.format(java.util.Locale.US, "%02d:%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60, frames % 30)
}

/** Returns the closest of [points] if it is within [tolerance], otherwise [value]. */
fun snapTo(value: Float, points: List<Float>, tolerance: Float): Float {
    var best = value
    var distance = tolerance
    for (p in points) {
        val d = Math.abs(p - value)
        if (d <= distance) {
            distance = d
            best = p
        }
    }
    return best
}

/** Scene number of the adjustment clip: it changes everything on the tracks under it. */
const val ADJUSTMENT = 40

fun Asset.isAdjustment() = uri == null && scene == ADJUSTMENT && type == PHOTO

/** Scene number of a nested sequence: a whole other timeline of the project used as one clip. */
const val NESTED = 41

fun Asset.isNested() = uri == null && scene == NESTED

class Asset(
    val id: Int,
    var name: String,
    val type: Int,
    var duration: Float,
    val scene: Int
) {
    /** null for the built-in demo media */
    var uri: String? = null
    var hasAudio: Boolean = type == AUDIO
    /** small copy of a video used for smoother preview */
    var proxy: String? = null
    /** for a nested sequence: the id of that sequence */
    var sequence: Int = 0
}

data class Clip(
    val id: Int,
    var assetId: Int,            // -1 = title
    var track: Int,
    var start: Float,
    var duration: Float,
    var offset: Float = 0f,      // where the clip starts inside its source (seconds)
    var speed: Float = 1f,
    var filter: String = "None",
    var brightness: Float = 0f,  // -0.5 .. 0.5
    var contrast: Float = 1f,    // 0.5 .. 1.5
    var saturation: Float = 1f,  // 0 .. 2
    var transition: String = "None",
    var volume: Float = 1f,      // 0 .. 2
    var fadeIn: Float = 0f,
    var fadeOut: Float = 0f,
    var muted: Boolean = false,
    var title: String = "",
    var titleStyle: String = "",
    var font: String = "Sans",
    var color: Int = -1,
    var size: Float = 0.15f,     // fraction of frame height
    var posX: Float = 0.5f,
    var posY: Float = 0.5f,
    // layouter
    var scale: Float = 1f,
    var x: Float = 0f,           // offset of the picture, fraction of frame width
    var y: Float = 0f,
    var rotation: Float = 0f,
    var opacity: Float = 1f,
    var cropL: Float = 0f,
    var cropR: Float = 0f,
    var cropT: Float = 0f,
    var cropB: Float = 0f,
    var border: Float = 0f,
    var shadow: Boolean = false,
    var blend: String = "Normal",
    // keyer
    var key: String = "None",    // None, Chroma, Luma
    var keyColor: Int = -16718336,
    var keyTolerance: Float = 0.35f,
    var keySoft: Float = 0.12f,
    var keySpill: Float = 0.6f,
    var keyInvert: Boolean = false,
    // video filter and colour correction
    var fx: String = "None",
    var fxAmount: Float = 0.5f,
    var hue: Float = 0f,         // degrees
    var red: Float = 1f,
    var green: Float = 1f,
    var blue: Float = 1f,
    // audio filters
    var pan: Float = 0f,         // -1 left .. 1 right
    var bass: Float = 0f,        // dB
    var treble: Float = 0f,      // dB
    var compressor: Float = 0f,
    var gate: Float = 0f,
    var lowCut: Boolean = false,
    var highCut: Boolean = false,
    // title animation and freeze frame
    var motion: String = "None",
    var outline: Boolean = false,
    var boxed: Boolean = false,
    var frozen: Boolean = false,
    // keyframes (lists are replaced, never changed in place, so undo copies stay correct)
    var keys: List<Key> = emptyList(),
    var volumeKeys: List<Point> = emptyList(),
    // opacity line drawn on the timeline (MIX): value 0..1 at seconds from the clip start
    var mixKeys: List<Point> = emptyList(),
    // a video clip and its sound on an A track share a link number (0 = not linked)
    var link: Int = 0,
    // clips the user grouped together share a group number (0 = not in a group)
    var group: Int = 0,
    // colour label on the timeline (0 = none) and a name the user gave the clip ("" = file name)
    var label: Int = 0,
    var name: String = "",
    var safeColor: Boolean = false,     // keeps colours TV-safe (broadcast safe)
    // mask
    var maskShape: String = "None",
    var maskX: Float = 0.5f,
    var maskY: Float = 0.5f,
    var maskW: Float = 0.3f,
    var maskH: Float = 0.4f,
    var maskFeather: Float = 0.2f,
    var maskOutside: Boolean = false,
    var maskEffect: String = "Blur",
    var maskColor: Int = -16777216,
    var maskKeys: List<Point> = emptyList(),
    var shake: List<Point> = emptyList(),   // stabiliser correction
    var tiltX: Float = 0f,       // 3D layouter, degrees
    var tiltY: Float = 0f,
    // three-way colour and tone curve
    var shadowHue: Float = 0f,
    var shadowAmount: Float = 0f,
    var midHue: Float = 0f,
    var midAmount: Float = 0f,
    var highHue: Float = 0f,
    var highAmount: Float = 0f,
    var curve0: Float = 0f,
    var curve1: Float = 0.25f,
    var curve2: Float = 0.5f,
    var curve3: Float = 0.75f,
    var curve4: Float = 1f,
    var crossfade: Float = 0f,   // audio crossfade with the clip before, seconds
    var look: String = "",       // text style of a title or caption ("" = plain title)
    var wordTimes: List<Float> = emptyList(),  // captions: when each word starts, seconds from the clip start
    var pop: Boolean = false,    // captions: the spoken word grows instead of changing colour
    var grade: String = "",      // colour filter name, or "lut:<file>" (.cube)
    var gradeAmount: Float = 1f,
    var smooth: Float = 0f,      // retouch of skin
    var bright: Float = 0f,
    var rosy: Float = 0f,
    var pitch: Float = 1f,       // voice effect: pitch without changing the length
    var denoise: Boolean = false,
    var fxLib: String = "",      // GPU effect of the app (assets/fx)
    var fxLibAmount: Float = 1f,
    var animIn: String = "",     // clip animations
    var animOut: String = ""
) {
    val end: Float get() = start + duration

    fun sourceTime(timelineTime: Float) = if (frozen) offset else offset + (timelineTime - start) * speed

    fun transitionLength() = Math.min(1f, duration / 2f)

    fun hasLayout() = scale != 1f || x != 0f || y != 0f || rotation != 0f || opacity != 1f ||
            cropL != 0f || cropR != 0f || cropT != 0f || cropB != 0f || border != 0f || shadow || blend != "Normal" || keys.isNotEmpty() || shake.isNotEmpty() ||
            tiltX != 0f || tiltY != 0f

    fun hasEffects() = hasLayout() || key != "None" || fx != "None" || filter != "None" || brightness != 0f ||
            contrast != 1f || saturation != 1f || hue != 0f || red != 1f || green != 1f || blue != 1f || maskShape != "None" || hasGrade() ||
            grade.isNotEmpty() || fxLib.isNotEmpty() || smooth > 0f || bright > 0f || rosy > 0f || safeColor

    fun hasAudioEffects() = pan != 0f || bass != 0f || treble != 0f || compressor > 0f || gate > 0f || lowCut || highCut || denoise

    /** Puts every effect back to normal, keeping position in time and title text. */
    fun cleared() = Clip(
        id, assetId, track, start, duration, offset, speed, title = title, titleStyle = titleStyle,
        font = font, color = color, size = size, posX = posX, posY = posY, frozen = frozen,
        look = look, wordTimes = wordTimes
    )
}

/** Everything undo/redo has to restore. */
class State(
    val clips: List<Clip>, val volume: FloatArray, val muted: BooleanArray,
    val pan: FloatArray, val master: Float, val hidden: BooleanArray, val markers: List<Float>,
    val present: BooleanArray = BooleanArray(TRACKS) { baseTrack(it) }
) {
    fun sameAs(o: State) =
        clips == o.clips && volume.contentEquals(o.volume) && muted.contentEquals(o.muted) &&
                pan.contentEquals(o.pan) && master == o.master && hidden.contentEquals(o.hidden) && markers == o.markers &&
                present.contentEquals(o.present)
}

/** A read-only copy of the timeline that background threads can use safely. */
class Scene(
    val clips: List<Clip>,
    val assets: Map<Int, Asset>,
    val volume: FloatArray,   // [A1, A2, A3, A4]
    val muted: BooleanArray,
    val pan: FloatArray = FloatArray(AUDIO_TRACKS),
    val master: Float = 1f,
    val hidden: BooleanArray = BooleanArray(TRACKS),
    val aspect: Float = 16f / 9f,
    val proxy: Boolean = false,
    /** the timelines of nested sequences used in this one, by sequence id */
    val nested: Map<Int, Scene> = emptyMap()
) {
    /** Sound of nested sequences, made once per scene (see [nestedSources]). */
    val sounds = HashMap<Int, PcmSource>()

    fun length(): Float {
        var max = 0f
        for (c in clips) if (c.end > max) max = c.end
        return max
    }

    fun clipAt(track: Int, time: Float): Clip? =
        clips.firstOrNull { it.track == track && time >= it.start && time < it.end }

    fun previous(clip: Clip): Clip? =
        clips.firstOrNull { it.track == clip.track && it.id != clip.id && Math.abs(it.end - clip.start) < 0.06f }
}

/** One timeline of the project. The open one lives in the [Project] fields; the others are kept here. */
class Sequence(val id: Int, var name: String) {
    val clips = ArrayList<Clip>()
    val trackVolume = FloatArray(AUDIO_TRACKS) { 1f }
    val trackMuted = BooleanArray(AUDIO_TRACKS)
    val trackPan = FloatArray(AUDIO_TRACKS)
    var master = 1f
    val hidden = BooleanArray(TRACKS)
    val present = BooleanArray(TRACKS) { baseTrack(it) }
    val locked = BooleanArray(TRACKS) { !baseTrack(it) }
    val markers = ArrayList<Float>()
    val markerNotes = HashMap<Float, String>()
    var inPoint = -1f
    var outPoint = -1f
    var playhead = 0f
    internal val undo = ArrayList<State>()
    internal val redo = ArrayList<State>()

    fun length(): Float {
        var max = 0f
        for (c in clips) if (c.end > max) max = c.end
        return max
    }
}

class Project {
    val assets = ArrayList<Asset>()
    val clips = ArrayList<Clip>()
    val trackVolume = FloatArray(AUDIO_TRACKS) { 1f }
    val trackMuted = BooleanArray(AUDIO_TRACKS)
    val trackPan = FloatArray(AUDIO_TRACKS)
    var master = 1f
    val hidden = BooleanArray(TRACKS)
    /** A track that is not present is not shown and nothing can be put on it (it is kept locked). */
    val present = BooleanArray(TRACKS) { baseTrack(it) }
    val locked = BooleanArray(TRACKS) { !baseTrack(it) }
    val markers = ArrayList<Float>()
    var inPoint = -1f
    var outPoint = -1f
    /** frame width divided by height */
    var aspect = 16f / 9f
    var useProxy = false
    var fps = 30            // frame rate of the export (Project Settings)
    val markerNotes = HashMap<Float, String>()
    private val undoStack = ArrayList<State>()
    private val redoStack = ArrayList<State>()
    private var nextAsset = 1
    private var nextClip = 1
    var clipboard: Clip? = null
    /** Every timeline of the project; the open one is [current] (its clips are in [clips]). */
    val sequences = arrayListOf(Sequence(1, "Sequence 1"))
    var current = 1
        private set
    private var nextSequence = 2

    fun addAsset(name: String, type: Int, duration: Float, scene: Int): Asset {
        val asset = Asset(nextAsset++, name, type, duration, scene)
        assets.add(asset)
        return asset
    }

    /** Used when a saved project is opened. */
    fun restoreAsset(asset: Asset) {
        assets.add(asset)
        nextAsset = Math.max(nextAsset, asset.id + 1)
    }

    fun restoreClip(clip: Clip) {
        clips.add(clip)
        nextClip = Math.max(nextClip, clip.id + 1)
    }

    /** Used when a saved project is opened: the sequences that are not open, with their clips. */
    fun restoreSequences(list: List<Sequence>, open: Int) {
        sequences.clear()
        sequences.addAll(list)
        if (sequences.none { it.id == open }) sequences.add(0, Sequence(open, "Sequence " + open))
        current = open
        for (q in sequences) {
            nextSequence = Math.max(nextSequence, q.id + 1)
            for (c in q.clips) nextClip = Math.max(nextClip, c.id + 1)
        }
    }

    // ---------- sequences (more than one timeline, and timelines used as clips) ----------

    fun sequence(id: Int): Sequence? = sequences.firstOrNull { it.id == id }

    fun currentSequence(): Sequence = sequence(current) ?: sequences[0]

    /** The asset that puts sequence [id] on another timeline as one clip. */
    fun nestAsset(id: Int): Asset? = assets.firstOrNull { it.isNested() && it.sequence == id }

    /** Clips of sequence [id] as they are now (the open one included). */
    fun clipsOf(id: Int): List<Clip> = if (id == current) clips else sequence(id)?.clips ?: emptyList()

    fun lengthOf(id: Int): Float {
        var max = 0f
        for (c in clipsOf(id)) if (c.end > max) max = c.end
        return max
    }

    /** True when sequence [id] has [target] inside it, directly or through other nested sequences. */
    fun containsSequence(id: Int, target: Int, depth: Int = 0): Boolean {
        if (depth > 16) return true
        for (c in clipsOf(id)) {
            val a = asset(c.assetId) ?: continue
            if (!a.isNested()) continue
            if (a.sequence == target || containsSequence(a.sequence, target, depth + 1)) return true
        }
        return false
    }

    /** A sequence can go on the open timeline when that makes no loop. */
    fun canNest(id: Int) = id != current && sequence(id) != null && !containsSequence(id, current)

    /** Length and sound of the nested-sequence assets follow their sequences. */
    fun refreshNested() {
        for (a in assets) {
            if (!a.isNested()) continue
            val q = sequence(a.sequence) ?: continue
            a.duration = Math.max(MIN_CLIP, lengthOf(q.id))
            a.name = q.name
            a.hasAudio = clipsOf(q.id).any { c -> !isTitleTrack(c.track) && !c.muted && (asset(c.assetId)?.hasAudio == true) }
        }
    }

    private fun store(q: Sequence) {
        q.clips.clear()
        q.clips.addAll(clips)
        System.arraycopy(trackVolume, 0, q.trackVolume, 0, AUDIO_TRACKS)
        System.arraycopy(trackMuted, 0, q.trackMuted, 0, AUDIO_TRACKS)
        System.arraycopy(trackPan, 0, q.trackPan, 0, AUDIO_TRACKS)
        q.master = master
        System.arraycopy(hidden, 0, q.hidden, 0, TRACKS)
        System.arraycopy(present, 0, q.present, 0, TRACKS)
        System.arraycopy(locked, 0, q.locked, 0, TRACKS)
        q.markers.clear()
        q.markers.addAll(markers)
        q.markerNotes.clear()
        q.markerNotes.putAll(markerNotes)
        q.inPoint = inPoint
        q.outPoint = outPoint
        q.undo.clear()
        q.undo.addAll(undoStack)
        q.redo.clear()
        q.redo.addAll(redoStack)
    }

    private fun load(q: Sequence) {
        clips.clear()
        clips.addAll(q.clips)
        System.arraycopy(q.trackVolume, 0, trackVolume, 0, AUDIO_TRACKS)
        System.arraycopy(q.trackMuted, 0, trackMuted, 0, AUDIO_TRACKS)
        System.arraycopy(q.trackPan, 0, trackPan, 0, AUDIO_TRACKS)
        master = q.master
        System.arraycopy(q.hidden, 0, hidden, 0, TRACKS)
        System.arraycopy(q.present, 0, present, 0, TRACKS)
        System.arraycopy(q.locked, 0, locked, 0, TRACKS)
        markers.clear()
        markers.addAll(q.markers)
        markerNotes.clear()
        markerNotes.putAll(q.markerNotes)
        inPoint = q.inPoint
        outPoint = q.outPoint
        undoStack.clear()
        undoStack.addAll(q.undo)
        redoStack.clear()
        redoStack.addAll(q.redo)
        // the open sequence keeps its data in the project fields only
        q.clips.clear()
        q.undo.clear()
        q.redo.clear()
    }

    /** Opens sequence [id] on the timeline; the one that was open is kept as it is. */
    fun switchTo(id: Int, playhead: Float = 0f): Boolean {
        val next = sequence(id) ?: return false
        if (id == current) return false
        val open = currentSequence()
        store(open)
        open.playhead = playhead
        current = id
        load(next)
        refreshNested()
        return true
    }

    /** Copy of sequence [id] as it is now (the open one from the project fields). */
    fun snapshot(id: Int): Sequence? {
        val q = sequence(id) ?: return null
        if (id != current) return q
        val copy = Sequence(q.id, q.name)
        store(copy)
        copy.undo.clear()
        copy.redo.clear()
        return copy
    }

    /** A new empty sequence with its asset in the media bin (it does not open). */
    fun newSequence(name: String = ""): Sequence {
        val id = nextSequence++
        val q = Sequence(id, if (name.isBlank()) "Sequence $id" else name.trim())
        sequences.add(q)
        val a = addAsset(q.name, VIDEO, MIN_CLIP, NESTED)
        a.sequence = id
        a.hasAudio = false
        return q
    }

    /** The asset of sequence [id], made when it has none yet (the first sequence starts without one). */
    fun ensureNestAsset(id: Int): Asset? {
        nestAsset(id)?.let { return it }
        val q = sequence(id) ?: return null
        val a = addAsset(q.name, VIDEO, MIN_CLIP, NESTED)
        a.sequence = id
        refreshNested()
        return a
    }

    fun renameSequence(id: Int, name: String) {
        val q = sequence(id) ?: return
        if (name.isBlank()) return
        q.name = name.trim()
        nestAsset(id)?.name = q.name
    }

    /** Sequences whose clip is used on sequence [id]'s timeline or inside any other sequence. */
    fun sequenceInUse(id: Int): Boolean {
        val a = nestAsset(id) ?: return false
        return sequences.any { q -> clipsOf(q.id).any { it.assetId == a.id } }
    }

    /** Removes a sequence that is not open and not used anywhere. */
    fun deleteSequence(id: Int): Boolean {
        if (id == current || sequences.size < 2 || sequenceInUse(id)) return false
        sequences.removeAll { it.id == id }
        nestAsset(id)?.let { assets.remove(it) }
        return true
    }

    /**
     * Moves [ids] (with their groups and linked clips) into a new sequence and puts that sequence
     * in their place as one clip. Returns the new clip on a video track (or the sound clip), null when nothing moved.
     */
    fun nestClips(ids: Collection<Int>, name: String = ""): Clip? {
        val chosen = LinkedHashMap<Int, Clip>()
        for (id in ids) {
            val c = clip(id) ?: continue
            for (m in family(c)) chosen[m.id] = m
        }
        val moving = chosen.values.filter { !locked[it.track] }
        if (moving.isEmpty()) return null
        var start = Float.MAX_VALUE
        var end = 0f
        for (c in moving) {
            if (c.start < start) start = c.start
            if (c.end > end) end = c.end
        }
        val q = newSequence(name)
        for (c in moving) {
            clips.remove(c)
            c.start -= start
            c.group = 0
            q.clips.add(c)
        }
        // the new sequence shows the same tracks
        for (c in q.clips) {
            q.present[c.track] = true
            q.locked[c.track] = false
        }
        val a = nestAsset(q.id) ?: return null
        refreshNested()
        val pictures = moving.filter { isVideoTrack(it.track) }
        val sounds = moving.filter { !isVideoTrack(it.track) }
        val length = end - start
        fun freeOn(t: Int) = present[t] && !locked[t] && freeStart(t, start, length) == start
        // the place the clips left, or another free track of the same kind (a new one when all are taken)
        fun pick(first: Int?, kind: List<Int>): Int? {
            if (first == null) return null
            if (freeOn(first)) return first
            kind.firstOrNull { freeOn(it) }?.let { return it }
            val added = addTracks(isVideoTrack(first), !isVideoTrack(first)).firstOrNull()
            return if (added != null && freeOn(added)) added else first
        }
        val pictureTrack = pick(pictures.maxOfOrNullCompat { if (isTitleTrack(it.track)) V1 else it.track }, (V1 downTo 1).toList())
        val soundTrack = pick(sounds.minOfOrNullCompat { it.track }, (A1 until TRACKS).toList())
        val made: Clip
        if (pictureTrack != null) {
            made = Clip(newClipId(), a.id, pictureTrack, start, end - start)
            clips.add(made)
            if (soundTrack != null && a.hasAudio) {
                val sound = Clip(newClipId(), a.id, soundTrack, start, end - start)
                clips.add(sound)
                made.muted = true
                val link = newLink()
                made.link = link
                sound.link = link
            } else made.muted = true
        } else {
            made = Clip(newClipId(), a.id, soundTrack ?: A1, start, end - start)
            clips.add(made)
        }
        return made
    }

    private inline fun List<Clip>.maxOfOrNullCompat(f: (Clip) -> Int): Int? {
        var best: Int? = null
        for (c in this) { val v = f(c); if (best == null || v > best) best = v }
        return best
    }

    private inline fun List<Clip>.minOfOrNullCompat(f: (Clip) -> Int): Int? {
        var best: Int? = null
        for (c in this) { val v = f(c); if (best == null || v < best) best = v }
        return best
    }

    /** The scene of sequence [id] with its own nested sequences (for drawing and sound). */
    private fun sequenceScene(id: Int, map: Map<Int, Asset>, proxy: Boolean, depth: Int): Scene {
        val q = snapshot(id)
        val nested = if (depth > 8) emptyMap() else nestedScenes(id, map, proxy, depth + 1)
        if (q == null) return Scene(emptyList(), map, FloatArray(AUDIO_TRACKS) { 1f }, BooleanArray(AUDIO_TRACKS), aspect = aspect)
        return Scene(q.clips.map { it.copy() }, map, q.trackVolume.copyOf(), q.trackMuted.copyOf(),
            q.trackPan.copyOf(), q.master, q.hidden.copyOf(), aspect, proxy, nested)
    }

    /** Sequence [id] alone, ready to draw as a nested clip (for the Player). */
    fun sequenceScenes(id: Int, proxy: Boolean = useProxy): Map<Int, Scene> {
        refreshNested()
        val map = HashMap<Int, Asset>()
        for (a in assets) map[a.id] = a
        if (sequence(id) == null) return emptyMap()
        return mapOf(id to sequenceScene(id, map, proxy, 1))
    }

    private fun nestedScenes(id: Int, map: Map<Int, Asset>, proxy: Boolean, depth: Int): Map<Int, Scene> {
        val out = HashMap<Int, Scene>()
        for (c in clipsOf(id)) {
            val a = map[c.assetId] ?: continue
            if (!a.isNested() || a.sequence == id || out.containsKey(a.sequence) || sequence(a.sequence) == null) continue
            out[a.sequence] = sequenceScene(a.sequence, map, proxy, depth)
        }
        return out
    }

    fun asset(id: Int): Asset? = assets.firstOrNull { it.id == id }

    fun clip(id: Int): Clip? = clips.firstOrNull { it.id == id }

    fun newClipId() = nextClip++

    fun length(): Float {
        var max = 0f
        for (c in clips) if (c.end > max) max = c.end
        return max
    }

    fun scene(proxy: Boolean = useProxy): Scene {
        refreshNested()
        val map = HashMap<Int, Asset>()
        for (a in assets) map[a.id] = a
        return Scene(clips.map { it.copy() }, map, trackVolume.copyOf(), trackMuted.copyOf(),
            trackPan.copyOf(), master, hidden.copyOf(), aspect, proxy, nestedScenes(current, map, proxy, 1))
    }

    /** First position at or after [wanted] where a clip of this size does not overlap. */
    fun freeStart(track: Int, wanted: Float, duration: Float, ignoreId: Int = -1): Float {
        var start = if (wanted < 0f) 0f else wanted
        val others = clips.filter { it.track == track && it.id != ignoreId }.sortedBy { it.start }
        for (o in others) {
            if (start < o.end - 0.001f && start + duration > o.start + 0.001f) start = o.end
        }
        return start
    }

    /** Audio goes to A tracks, pictures to V tracks. */
    fun trackFor(asset: Asset, track: Int): Int =
        if (asset.type == AUDIO) (if (isVideoTrack(track)) A1 else track)
        else (if (isVideoTrack(track)) track else V1)

    fun add(asset: Asset, track: Int, at: Float, offset: Float = 0f, duration: Float = asset.duration): Clip {
        val t = trackFor(asset, track)
        val clip = Clip(newClipId(), asset.id, t, freeStart(t, at, duration), duration, offset)
        clips.add(clip)
        return clip
    }

    /** Insert mode: the clip goes exactly at [at] and everything after it moves right. */
    fun insert(asset: Asset, track: Int, at: Float, offset: Float = 0f, duration: Float = asset.duration): Clip {
        val t = trackFor(asset, track)
        var start = Math.max(0f, at)
        val under = clips.firstOrNull { it.track == t && start > it.start + 0.001f && start < it.end - 0.001f }
        if (under != null && split(under, start) == null) {
            start = if (start - under.start < under.end - start) under.start else under.end
        }
        shift(t, start - 0.001f, duration)
        val clip = Clip(newClipId(), asset.id, t, start, duration, offset)
        clips.add(clip)
        return clip
    }

    /** Overwrite mode: the clip goes exactly at [at] and replaces whatever is there. */
    fun overwrite(asset: Asset, track: Int, at: Float, offset: Float = 0f, duration: Float = asset.duration): Clip {
        val t = trackFor(asset, track)
        val start = Math.max(0f, at)
        val end = start + duration
        for (c in clips.filter { it.track == t }) {
            if (c.end <= start + 0.001f || c.start >= end - 0.001f) continue
            val keepLeft = start - c.start
            val keepRight = c.end - end
            if (keepRight >= MIN_CLIP) {
                val cut = end - c.start
                val right = c.copy(
                    id = newClipId(), start = end, duration = keepRight,
                    offset = if (limited(c) != null) c.offset + cut * c.speed else c.offset,
                    transition = "None", fadeIn = 0f, crossfade = 0f
                )
                right.moveKeys(-cut)
                clips.add(right)
            }
            if (keepLeft >= MIN_CLIP) {
                c.duration = keepLeft
                c.fadeOut = 0f
            } else clips.remove(c)
        }
        val clip = Clip(newClipId(), asset.id, t, start, duration, offset)
        clips.add(clip)
        return clip
    }

    /** Moves every clip on [track] that starts at or after [from]. */
    fun shift(track: Int, from: Float, delta: Float, ignoreId: Int = -1) {
        for (c in clips) {
            if (c.track == track && c.id != ignoreId && c.start >= from) c.start = Math.max(0f, c.start + delta)
        }
    }

    /** Deletes the clip and its linked sound (or picture); with [whole] its group too. */
    fun delete(clip: Clip, ripple: Boolean, whole: Boolean = true) {
        val gone = if (whole) family(clip) else listOf(clip) + partners(clip)
        for (c in gone.sortedBy { -it.start }) {
            clips.remove(c)
            if (ripple) shift(c.track, c.end - 0.001f, -c.duration)
        }
    }

    // ---------- groups ----------

    fun groupMembers(clip: Clip): List<Clip> =
        if (clip.group == 0) emptyList() else clips.filter { it.group == clip.group && it.id != clip.id }

    /** The clip, the clips of its group and the clips linked to any of them. */
    fun family(clip: Clip): List<Clip> {
        val all = LinkedHashMap<Int, Clip>()
        for (c in listOf(clip) + groupMembers(clip)) {
            all[c.id] = c
            for (p in partners(c)) all[p.id] = p
        }
        return all.values.toList()
    }

    fun newGroup(): Int {
        var top = 0
        for (c in clips) if (c.group > top) top = c.group
        return top + 1
    }

    /** Puts the clips (and the groups they are already in) into one new group. 0 when fewer than 2 clips. */
    fun makeGroup(ids: Collection<Int>): Int {
        val chosen = ids.mapNotNull { clip(it) }
        if (chosen.size < 2) return 0
        val old = chosen.map { it.group }.filter { it != 0 }.toSet()
        val group = newGroup()
        for (c in clips) if (c.group in old) c.group = group
        for (c in chosen) c.group = group
        return group
    }

    fun ungroup(clip: Clip): Boolean {
        val group = clip.group
        if (group == 0) return false
        for (c in clips) if (c.group == group) c.group = 0
        return true
    }

    /** Moves the other clips of [leader]'s group by the same time as the leader moved. [old] holds their starts before. */
    fun moveGroup(leader: Clip, leaderOld: Float, old: Map<Int, Float>) {
        if (old.isEmpty()) return
        var lowest = leaderOld
        for (v in old.values) if (v < lowest) lowest = v
        if (leader.start - leaderOld < -lowest) leader.start = leaderOld - lowest
        val delta = leader.start - leaderOld
        for ((id, start) in old) {
            val m = clip(id) ?: continue
            m.start = Math.max(0f, start + delta)
            followLinks(m.id)
        }
        followLinks(leader.id)
    }

    /** True when no clip of the group (or a linked clip) lies on a clip outside it. */
    fun groupFits(clip: Clip): Boolean {
        val mine = family(clip).map { it.id }.toSet()
        for (m in family(clip)) for (o in clips) {
            if (o.id in mine || o.track != m.track) continue
            if (o.start < m.end - 0.001f && m.start < o.end - 0.001f) return false
        }
        return true
    }

    // ---------- linked picture and sound ----------

    fun partners(clip: Clip): List<Clip> =
        if (clip.link == 0) emptyList() else clips.filter { it.link == clip.link && it.id != clip.id }

    fun newLink(): Int {
        var top = 0
        for (c in clips) if (c.link > top) top = c.link
        return top + 1
    }

    /**
     * Moves the clips linked to [leaderId] to the same place, length and part of the source.
     * A partner that would sit on another clip goes to a free track of its kind.
     */
    fun followLinks(leaderId: Int) {
        val leader = clip(leaderId) ?: return
        for (p in partners(leader)) {
            p.start = leader.start
            p.duration = leader.duration
            p.offset = leader.offset
            p.speed = leader.speed
            p.frozen = leader.frozen
            if (freeStart(p.track, p.start, p.duration, p.id) != p.start) {
                val kind = if (isVideoTrack(p.track)) (1 until A1) else (A1 until TRACKS)
                kind.firstOrNull { !locked[it] && freeStart(it, p.start, p.duration, p.id) == p.start }?.let { p.track = it }
            }
        }
    }

    /** The video's sound goes to a free A track and stays linked to it. Null when there is no sound or no room. */
    fun soundBelow(clip: Clip): Clip? {
        if (isTitleTrack(clip.track)) return null
        val sound = separateAudio(clip) ?: return null
        val group = newLink()
        clip.link = group
        sound.link = group
        return sound
    }

    fun unlink(clip: Clip): Boolean {
        val group = clip.link
        if (group == 0) return false
        for (c in clips) if (c.link == group) c.link = 0
        return true
    }

    /**
     * Links a video clip with the sound of the same media under it (or a sound clip with its picture).
     * Returns the partner, or null when there is none.
     */
    fun linkWithPartner(clip: Clip): Clip? {
        if (clip.assetId == -1) return null
        val wantVideo = !isVideoTrack(clip.track)
        val partner = clips.filter {
            it.id != clip.id && it.link == 0 && it.assetId == clip.assetId && isVideoTrack(it.track) == wantVideo &&
                it.start < clip.end && clip.start < it.end
        }.sortedBy { Math.abs(it.start - clip.start) }.firstOrNull() ?: return null
        unlink(clip)
        val group = newLink()
        clip.link = group
        partner.link = group
        followLinks(clip.id)
        return partner
    }

    /** Video and audio are limited by their source length; photos, titles and freeze frames are not. */
    private fun limited(clip: Clip): Asset? {
        val a = asset(clip.assetId) ?: return null
        return if (a.type == PHOTO || clip.frozen) null else a
    }

    fun trimStart(clip: Clip, newStart: Float) {
        var previousEnd = 0f
        for (o in clips) {
            if (o.track == clip.track && o.id != clip.id && o.end <= clip.start + 0.001f && o.end > previousEnd) {
                previousEnd = o.end
            }
        }
        var lowest = previousEnd
        if (limited(clip) != null) lowest = Math.max(lowest, clip.start - clip.offset / clip.speed)
        val end = clip.end
        val start = Math.max(lowest, Math.min(newStart, end - MIN_CLIP))
        if (limited(clip) != null) clip.offset = Math.max(0f, clip.offset + (start - clip.start) * clip.speed)
        clip.moveKeys(clip.start - start)
        clip.start = start
        clip.duration = end - start
    }

    /** With [ripple] the following clips do not block the trim (they are moved afterwards). */
    fun trimEnd(clip: Clip, newEnd: Float, ripple: Boolean = false) {
        var highest = 36000f
        if (!ripple) for (o in clips) {
            if (o.track == clip.track && o.id != clip.id && o.start >= clip.end - 0.001f && o.start < highest) {
                highest = o.start
            }
        }
        val a = limited(clip)
        if (a != null) highest = Math.min(highest, clip.start + (a.duration - clip.offset) / clip.speed)
        val end = Math.min(highest, Math.max(newEnd, clip.start + MIN_CLIP))
        clip.duration = end - clip.start
    }

    /** Changes speed; later clips on the track are pushed right if the clip grows into them. */
    fun setSpeed(clip: Clip, speed: Float) {
        val span = clip.duration * clip.speed
        clip.stretchKeys(clip.speed / speed)
        clip.speed = speed
        clip.duration = span / speed
        var edge = clip.end
        val later = clips.filter { it.track == clip.track && it.id != clip.id && it.start > clip.start }
            .sortedBy { it.start }
        for (o in later) {
            if (o.start < edge - 0.001f) o.start = edge
            edge = o.end
        }
    }

    /**
     * Splits the clip, its linked partner and the clips of its group at the same time.
     * The right halves are linked and grouped the same way.
     */
    fun split(clip: Clip, time: Float): Clip? {
        val pieces = ArrayList<Pair<Clip, Clip>>()
        val second = splitLinked(clip, time, pieces) ?: return null
        val old = clip.group
        if (old != 0) {
            for (m in groupMembers(clip)) if (pieces.none { it.first.id == m.id }) splitLinked(m, time, pieces)
            val group = newGroup()
            var count = 0
            for ((left, right) in pieces) if (left.group == old) {
                right.group = group
                count++
            }
            if (count < 2) for ((_, right) in pieces) if (right.group == group) right.group = 0
        }
        return second
    }

    private fun splitLinked(clip: Clip, time: Float, pieces: MutableList<Pair<Clip, Clip>>): Clip? {
        val partners = partners(clip)
        val second = splitOne(clip, time) ?: return null
        pieces.add(Pair(clip, second))
        if (clip.link != 0) {
            val group = newLink()
            second.link = group
            for (p in partners) {
                val other = splitOne(p, time)
                if (other != null) {
                    other.link = group
                    pieces.add(Pair(p, other))
                }
            }
            if (partners.isEmpty()) second.link = 0
        }
        return second
    }

    private fun splitOne(clip: Clip, time: Float): Clip? {
        if (time <= clip.start + 0.1f || time >= clip.end - 0.1f) return null
        val first = time - clip.start
        val second = clip.copy(
            id = newClipId(), start = time, duration = clip.duration - first,
            offset = if (limited(clip) != null) clip.offset + first * clip.speed else clip.offset,
            transition = "None", fadeIn = 0f, crossfade = 0f, group = 0
        )
        second.moveKeys(-first)
        clip.duration = first
        clip.fadeOut = 0f
        clips.add(second)
        return second
    }

    /** Puts the sound of a video clip on an audio track and mutes the picture clip. */
    fun separateAudio(clip: Clip): Clip? {
        val a = asset(clip.assetId) ?: return null
        if (a.type != VIDEO || !a.hasAudio || clip.muted || clip.frozen || !isVideoTrack(clip.track)) return null
        var track = -1
        for (t in A1 until TRACKS) if (!locked[t] && freeStart(t, clip.start, clip.duration) == clip.start) {
            track = t
            break
        }
        if (track < 0) return null
        val sound = Clip(newClipId(), clip.assetId, track, clip.start, clip.duration, clip.offset, clip.speed,
            volume = clip.volume, fadeIn = clip.fadeIn, fadeOut = clip.fadeOut, volumeKeys = clip.volumeKeys)
        clips.add(sound)
        clip.muted = true
        return sound
    }

    /** Holds the picture at [time] for [seconds]; the rest of the clip continues afterwards. */
    fun freeze(clip: Clip, time: Float, seconds: Float): Clip? {
        unlink(clip)
        val a = asset(clip.assetId) ?: return null
        if (a.type != VIDEO || clip.frozen || time < clip.start || time >= clip.end) return null
        clip.group = 0
        val source = clip.sourceTime(time)
        var at = time
        if (time - clip.start <= 0.1f) at = clip.start
        else if (split(clip, time) == null) at = clip.end
        val local = at - clip.start
        shift(clip.track, at - 0.001f, seconds)
        val still = clip.copy(id = newClipId(), start = at, duration = seconds, offset = source,
            frozen = true, transition = "None", fadeIn = 0f, fadeOut = 0f, crossfade = 0f)
        // the still keeps the look the clip had at this moment
        if (clip.keys.isNotEmpty()) still.keys = listOf(keyAt(clip.keys, local).copy(t = 0f))
        if (clip.maskKeys.isNotEmpty()) still.maskKeys = listOf(pointAt(clip.maskKeys, local).copy(t = 0f))
        if (clip.shake.isNotEmpty()) still.shake = listOf(pointAt(clip.shake, local).copy(t = 0f))
        clips.add(still)
        return still
    }

    /** Swaps the media of a clip and keeps its effects. */
    fun replace(clip: Clip, asset: Asset): Boolean {
        if (clip.assetId == -1 || (asset.type == AUDIO) != !isVideoTrack(clip.track)) return false
        unlink(clip)
        clip.assetId = asset.id
        clip.offset = 0f
        clip.frozen = false
        if (asset.type != PHOTO) clip.duration = Math.min(clip.duration, asset.duration / clip.speed)
        return true
    }

    private fun before(clip: Clip) = clips.firstOrNull {
        it.track == clip.track && it.id != clip.id && Math.abs(it.end - clip.start) < 0.06f
    }

    private fun after(clip: Clip) = clips.firstOrNull {
        it.track == clip.track && it.id != clip.id && Math.abs(it.start - clip.end) < 0.06f
    }

    /** Slip: the clip stays where it is, but shows an earlier or later part of its source. */
    fun slip(clip: Clip, delta: Float): Boolean {
        val a = limited(clip) ?: return false
        val highest = Math.max(0f, a.duration - clip.duration * clip.speed)
        val offset = Math.max(0f, Math.min(highest, clip.offset + delta))
        if (offset == clip.offset) return false
        clip.moveKeys((clip.offset - offset) / clip.speed)
        clip.offset = offset
        return true
    }

    /** Roll: moves the cut between this clip and the one before it; the total length stays. */
    fun roll(clip: Clip, delta: Float): Boolean {
        val left = before(clip) ?: return false
        var low = -(left.duration - MIN_CLIP)
        var high = clip.duration - MIN_CLIP
        if (limited(clip) != null) low = Math.max(low, -clip.offset / clip.speed)
        val a = limited(left)
        if (a != null) high = Math.min(high, (a.duration - left.offset) / left.speed - left.duration)
        val d = Math.max(low, Math.min(high, delta))
        if (Math.abs(d) < 0.001f) return false
        left.duration += d
        if (limited(clip) != null) clip.offset = Math.max(0f, clip.offset + d * clip.speed)
        clip.moveKeys(-d)
        clip.start += d
        clip.duration -= d
        return true
    }

    /** Slide: the clip moves, and its neighbours get longer or shorter to make room. */
    fun slide(clip: Clip, delta: Float): Boolean {
        val left = before(clip) ?: return false
        val right = after(clip) ?: return false
        var low = -(left.duration - MIN_CLIP)
        var high = right.duration - MIN_CLIP
        val la = limited(left)
        if (la != null) high = Math.min(high, (la.duration - left.offset) / left.speed - left.duration)
        if (limited(right) != null) low = Math.max(low, -right.offset / right.speed)
        val d = Math.max(low, Math.min(high, delta))
        if (Math.abs(d) < 0.001f) return false
        left.duration += d
        clip.start += d
        if (limited(right) != null) right.offset = Math.max(0f, right.offset + d * right.speed)
        right.moveKeys(-d)
        right.start += d
        right.duration -= d
        return true
    }

    /** Removes the empty spaces on a track; returns how many were closed. */
    fun closeGaps(track: Int): Int {
        var at = 0f
        var closed = 0
        for (c in clips.filter { it.track == track }.sortedBy { it.start }) {
            if (c.start > at + 0.001f) {
                c.start = at
                closed++
            }
            at = c.end
        }
        return closed
    }

    /** Puts subtitles on the first video track that has room for all of them; returns it or -1. */
    fun addSubtitles(list: List<Subtitle>, height: Float = 0.9f): Int {
        val free = (0 until VIDEO_TRACKS).firstOrNull { t ->
            !locked[t] && list.all { s -> clips.none { it.track == t && s.start < it.end && s.end > it.start } }
        } ?: return -1
        var at = 0f
        for (s in list) {
            val start = Math.max(at, s.start)
            val length = Math.max(MIN_CLIP, s.end - start)
            clips.add(Clip(newClipId(), -1, free, start, length, title = s.text, titleStyle = "Subtitle",
                size = 0.065f, posY = height, outline = true))
            at = start + length
        }
        return free
    }

    /**
     * Multicam: [cuts] are (time, camera) pairs; [offsets] say how many seconds into each
     * camera's file the common time zero is. Replaces V1 from [at] for [length] seconds.
     */
    fun multicam(cameras: List<Asset>, offsets: List<Float>, cuts: List<Pair<Float, Int>>, length: Float, at: Float): Int {
        val ordered = cuts.sortedBy { it.first }
        var made = 0
        for (i in ordered.indices) {
            val from = ordered[i].first
            val to = Math.min(length, if (i + 1 < ordered.size) ordered[i + 1].first else length)
            val camera = ordered[i].second
            var offset = offsets[camera] + from
            var start = from
            if (offset < 0f) {
                start -= offset
                offset = 0f
            }
            val duration = Math.min(to - start, cameras[camera].duration - offset)
            if (duration < MIN_CLIP) continue
            val clip = overwrite(cameras[camera], V1, at + start, offset, duration)
            // one steady sound track instead of switching microphones
            clip.muted = true
            made++
        }
        val master = cameras[0]
        if (made > 0 && master.hasAudio) {
            var offset = offsets[0]
            var start = 0f
            if (offset < 0f) {
                start = -offset
                offset = 0f
            }
            val duration = Math.min(length - start, master.duration - offset)
            val track = (A1 until TRACKS).firstOrNull { !locked[it] && freeStart(it, at + start, duration) == at + start }
            if (duration >= MIN_CLIP && track != null) {
                clips.add(Clip(newClipId(), master.id, track, at + start, duration, offset))
            } else for (c in clips) if (c.track == V1 && c.assetId == master.id) c.muted = false
        }
        return made
    }

    fun toggleMarker(time: Float): Boolean {
        val near = markers.firstOrNull { Math.abs(it - time) < 0.1f }
        if (near != null) {
            markers.remove(near)
            markerNotes.remove(near)
            return false
        }
        markers.add(time)
        markers.sort()
        return true
    }

    fun nextMarker(time: Float): Float? = markers.firstOrNull { it > time + 0.02f }

    fun previousMarker(time: Float): Float? = markers.lastOrNull { it < time - 0.02f }

    /** Places a moved or trimmed edge can stick to. */
    fun snapPoints(ignoreId: Int, playhead: Float): List<Float> {
        val points = ArrayList<Float>()
        points.add(0f)
        points.add(playhead)
        points.addAll(markers)
        for (c in clips) if (c.id != ignoreId) {
            points.add(c.start)
            points.add(c.end)
        }
        return points
    }

    fun state() = State(clips.map { it.copy() }, trackVolume.copyOf(), trackMuted.copyOf(),
        trackPan.copyOf(), master, hidden.copyOf(), ArrayList(markers), present.copyOf())

    fun restore(state: State) {
        clips.clear()
        clips.addAll(state.clips.map { it.copy() })
        for (i in 0 until AUDIO_TRACKS) {
            trackVolume[i] = state.volume[i]
            trackMuted[i] = state.muted[i]
            trackPan[i] = state.pan[i]
        }
        master = state.master
        for (i in 0 until TRACKS) hidden[i] = state.hidden[i]
        for (i in 0 until TRACKS) setPresent(i, state.present[i])
        markers.clear()
        markers.addAll(state.markers)
    }

    /** Shows or removes a track; a removed track is kept locked so nothing lands on it. */
    fun setPresent(track: Int, on: Boolean) {
        if (present[track] == on) return
        present[track] = on
        locked[track] = !on
        hidden[track] = false
    }

    /** Tracks shown on the timeline, top to bottom. */
    fun shownTracks(): IntArray = (0 until TRACKS).filter { present[it] }.toIntArray()

    /**
     * Adds a video track above the top one, an audio track below the last one, or both.
     * Returns the tracks added (empty when all 8 are there).
     */
    fun addTracks(video: Boolean, audio: Boolean): List<Int> {
        val added = ArrayList<Int>()
        if (video) (V1 downTo 1).firstOrNull { !present[it] }?.let { setPresent(it, true); added.add(it) }
        if (audio) (A1 until TRACKS).firstOrNull { !present[it] }?.let { setPresent(it, true); added.add(it) }
        return added
    }

    /** Added tracks (V5–V8, A5–A8) that are empty and can be removed. */
    fun removableTracks(): List<Int> = (0 until TRACKS).filter { present[it] && !baseTrack(it) && clips.none { c -> c.track == it } }

    /** Call with the state from before a change. */
    fun remember(before: State = state()) {
        undoStack.add(before)
        if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear()
    }

    fun undo(): Boolean = swap(undoStack, redoStack)

    fun redo(): Boolean = swap(redoStack, undoStack)

    private fun swap(from: ArrayList<State>, to: ArrayList<State>): Boolean {
        if (from.isEmpty()) return false
        to.add(state())
        restore(from.removeAt(from.size - 1))
        return true
    }

    fun reset() {
        // a new project has one empty sequence
        if (sequences.size != 1 || current != 1) {
            assets.removeAll { it.isNested() }
            sequences.clear()
            sequences.add(Sequence(1, "Sequence 1"))
            current = 1
            nextSequence = 2
        }
        clips.clear()
        markers.clear()
        markerNotes.clear()
        undoStack.clear()
        redoStack.clear()
        inPoint = -1f
        outPoint = -1f
        master = 1f
        for (i in 0 until AUDIO_TRACKS) {
            trackVolume[i] = 1f
            trackMuted[i] = false
            trackPan[i] = 0f
        }
        for (i in 0 until TRACKS) {
            hidden[i] = false
            present[i] = baseTrack(i)
            locked[i] = !present[i]
        }
    }

    /** Removes the media list too (before opening a saved project). */
    fun clearAll() {
        reset()
        sequences.clear()
        sequences.add(Sequence(1, "Sequence 1"))
        current = 1
        nextSequence = 2
        assets.clear()
        clipboard = null
        aspect = 16f / 9f
        useProxy = false
    }

    /** Takes over the whole content of a freshly loaded project. */
    fun takeFrom(other: Project) {
        clearAll()
        for (a in other.assets) restoreAsset(a)
        for (c in other.clips) restoreClip(c)
        restore(other.state())
        for (i in 0 until TRACKS) {
            present[i] = other.present[i]
            locked[i] = other.locked[i] || !present[i]
        }
        inPoint = other.inPoint
        outPoint = other.outPoint
        aspect = other.aspect
        useProxy = other.useProxy
        fps = other.fps
        markerNotes.putAll(other.markerNotes)
        restoreSequences(other.sequences.map { q -> if (q.id == other.current) Sequence(q.id, q.name) else q }, other.current)
        refreshNested()
    }

    fun loadDemo() {
        val a = addAsset("Sunset_Intro.mp4", VIDEO, 6f, 0)
        val b = addAsset("Mountain_View.mp4", VIDEO, 7f, 1)
        val c = addAsset("City_Night.mp4", VIDEO, 5f, 2)
        addAsset("Beach_Walk.mp4", VIDEO, 8f, 3)
        addAsset("Forest_Road.mp4", VIDEO, 6f, 4)
        val p = addAsset("Flower.jpg", PHOTO, 4f, 5)
        addAsset("Poster.jpg", PHOTO, 4f, 6)
        val music = addAsset("Background_Music.wav", AUDIO, 18f, 7)
        val voice = addAsset("Voice_Beeps.wav", AUDIO, 7f, 8)
        addAsset("Whoosh_SFX.wav", AUDIO, 2f, 9)
        addAsset("Green_Screen.mp4", VIDEO, 6f, 10)
        addAsset("Colour_Bars", PHOTO, 5f, 11)

        add(a, V1, 0f)
        add(b, V1, 6f).transition = "Dissolve"
        add(c, V1, 13f).transition = "Wipe"
        add(p, V1 - 1, 9f)
        clips.add(Clip(newClipId(), -1, V1 - 2, 1f, 4f, title = "CLIPVERSE", titleStyle = "Center Title"))
        add(music, A1, 0f)
        add(voice, A1 + 1, 3f)
    }
}

/** Track names of a saved project, from its number of tracks. */
fun oldTrackNames(count: Int): List<String> = when (count) {
    5 -> listOf("V3", "V2", "V1", "A1", "A2")
    8 -> listOf("V4", "V3", "V2", "V1", "A1", "A2", "A3", "A4")
    9 -> listOf("T1", "V4", "V3", "V2", "V1", "A1", "A2", "A3", "A4")
    else -> TRACK_NAMES.toList()
}
