package com.clipverse.app.feature.proeditor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.clipverse.app.core.theme.ClipVerseTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * The upright editor under a finger: the time, the edges, a carried clip, a held layer, the cut button, the bar at the bottom.
 * UI_TEST=1 and one test per run (Compose keeps its clock for the whole process). SHOTS_OUT = a folder for pictures, SHOTS_CLIPS = folders with pictures (lights, gold, food, henna).
 */
@RunWith(RobolectricTestRunner::class)
class UprightEditorTest {
    private val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }
    private val names = listOf("lights", "gold", "food", "henna")
    private fun uri(n: String) = Uri.parse("file:///pretend/$n.mp4")
    private fun clip(id: Long, n: String, ms: Long, from: Long = 0L, source: Long = 12_000L) = Clip(id, uri(n), source, from, from + ms, 720, 1280)
    private val four = listOf(clip(1, "lights", 3000), clip(2, "gold", 2400), clip(3, "food", 4000), clip(4, "henna", 2600))

    private var state by mutableStateOf(EditorState())
    private var pos by mutableLongStateOf(0L)
    private var part by mutableStateOf<String?>(null)
    private var tool by mutableStateOf<String?>(null)
    private val said = ArrayList<String>()
    private lateinit var a: ComponentActivity

    @org.junit.Before fun alone() = assumeTrue(System.getenv("UI_TEST") != null)

    private fun picture(n: String, i: Int): Bitmap {
        val dir = System.getenv("SHOTS_CLIPS")?.let { File(it, n) }
        val f = dir?.listFiles()?.filter { it.extension in setOf("jpg", "png") }?.sorted()?.let { it.getOrNull(i * 6 % it.size) }
        return f?.let { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 2; inScaled = false }) }
            ?: Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.HSVToColor(floatArrayOf(names.indexOf(n) * 80f + i * 4, 0.6f, 0.8f))) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun fillStore() {
        val f = ThumbnailStore::class.java.getDeclaredField("cache").apply { isAccessible = true }
        val cache = f.get(ThumbnailStore) as LruCache<String, Bitmap>
        cache.resize(400)
        names.forEach { n -> for (i in 0..24) cache.put("${uri(n)}@${i * 500}", picture(n, i)) }
    }

    private fun live(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { Snapshot.sendApplyNotifications(); ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS); Thread.sleep(4) } }

    private val act = UprightActions(
        scrubStart = { said += "scrub" }, scrub = { pos = it.coerceIn(0L, state.totalMs) }, scrubEnd = { said += "scrub end" },
        selectClip = { said += "clip $it"; state = state.copy(selectedClipId = it, selectedOverlayId = null, selectedTextId = null, selectedAudio = false) },
        trimClip = { id, from, to, at -> said += "trim $id $from $to $at"; pos = at; state = state.copy(clips = state.clips.map { if (it.id == id) it.copy(startMs = from, endMs = to) else it }) },
        edgeLook = { u, ms -> said += "look ${u?.lastPathSegment} $ms" },
        moveClip = { id, to -> said += "move $id $to"; state = state.copy(clips = state.clips.toMutableList().apply { val c = first { it.id == id }; remove(c); add(to, c) }) },
        addClip = { said += "add" }, cut = { said += "cut $it" }, muteAll = { said += "mute"; state = state.copy(clips = state.clips.map { it.copy(volume = 0f) }) }, cover = { said += "cover" },
        addAudio = { said += "audio" }, addText = { said += "text" }, gestureStart = { said += "gesture" },
        selectLayer = { said += "layer $it"; state = state.copy(selectedOverlayId = it, selectedClipId = null) },
        moveLayer = { id, ms -> said += "layer at $ms"; state = state.copy(overlays = state.overlays.map { if (it.id == id) it.copy(timelineStartMs = ms.coerceAtLeast(0)) else it }) },
        resizeLayer = { id, s, e -> said += "layer $s..$e"; state = state.copy(overlays = state.overlays.map { if (it.id == id) it.copy(timelineStartMs = s, endMs = it.startMs + (e - s)) else it }) },
        selectSound = { said += "sound $it" }, selectText = { said += "words $it" }, selectPhoto = { said += "photo $it" }
    )

    private fun open(size: String = "w393dp-h852dp-420dpi", letters: Float = 1f) {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        RuntimeEnvironment.setQualifiers("+$size"); RuntimeEnvironment.setFontScale(letters)
        fillStore()
        a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        a.setContent {
            ClipVerseTheme {
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxSize().background(Up.Bg)) {
                    UprightTopBar("1080p", { said += "close" }, { said += "landscape" }, { said += "quality" }, { said += "export" })
                    Box(Modifier.weight(0.6f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
                        var acc = 0L
                        val c = state.clips.firstOrNull { acc += it.timelineMs; pos < acc } ?: state.clips.lastOrNull()
                        if (c != null) Image(picture(names[(c.id - 1).toInt() % 4], (pos / 500).toInt() % 20).asImageBitmap(), null, Modifier.aspectRatio(9f / 16f).fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    UprightPlayRow({ pos }, state.totalMs, false, true, false, false, { said += "play" }, {}, { said += "undo" }, {}, { said += "big" })
                    UprightTimeline(state, { pos }, scroll, act, Modifier.weight(0.4f).fillMaxWidth())
                    val sel = state.clips.firstOrNull { it.id == state.selectedClipId }
                    UprightToolbar(
                        when {
                            sel != null -> UprightTools("clip", uprightClip(sel, noActions, {}, {}, {})) { act.selectClip(null) }
                            part == "audio" -> UprightTools("audio", uprightAudio(noActions)) { part = null }
                            part == "effects" -> UprightTools("effects", uprightEffects(noActions, false)) { part = null }
                            else -> UprightTools("root", uprightRoot({ said += "edit" }, { said += "part $it"; part = it }, {}, {}, {}, {}, {}, {}, {}, {}))
                        }
                    )
                }
                val c = state.clips.first(); val o = OverlayClip(9, uri("henna"), 12_000, 0, 3000, 720, 1280)
                when (tool) {
                    "speed" -> SpeedDialog(c, { said += "speed $it"; tool = null }, { tool = null })
                    "volume" -> VolumeDialog(c, { said += "volume $it"; tool = null }, { tool = null })
                    "layer" -> OverlayAnimDialog(o, {}, {}, {}, { tool = null })
                    "adjust" -> OverlayAdjustDialog(o, {}, {}, {}, {}, { tool = null })
                    "clipfx" -> ClipFxDialog(c, false, 0, {}, {}, {}, {}, {}, {}, {}, {}, { tool = null })
                    "transition" -> TransitionSheet(c, state.clips[1], false, { said += "transition $it" }, {}, {}, {}, {}, { tool = null })
                }
            }
        }
        live(900)
    }

    private val noActions: EditorActions by lazy {
        java.lang.reflect.Proxy.newProxyInstance(EditorActions::class.java.classLoader, arrayOf(EditorActions::class.java)) { _, m, _ -> said += "do ${m.name}"; null } as EditorActions
    }

    private fun shot(name: String, w: android.view.Window = a.window) {
        val v = w.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(w, b, {}, Handler(Looper.getMainLooper())); ShadowLooper.idleMainLooper()
        File(out ?: return, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        println("SHOT $name ${v.width}x${v.height}")
    }

    /** words / descriptions on the page and where they are */
    private fun nodes(): List<Pair<String, android.graphics.Rect>> {
        val found = ArrayList<Pair<String, android.graphics.Rect>>()
        fun walk(v: View) {
            if (v.javaClass.name.endsWith("AndroidComposeView")) {
                fun sem(n: androidx.compose.ui.semantics.SemanticsNode) {
                    val r = n.boundsInWindow
                    val t = (n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString(" ") { it.text }.orEmpty() + " " +
                        n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }?.joinToString(" ").orEmpty()).trim()
                    if (t.isNotEmpty()) found += t to android.graphics.Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
                    n.children.forEach(::sem)
                }
                sem((v as androidx.compose.ui.node.RootForTest).semanticsOwner.unmergedRootSemanticsNode)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(a.window.decorView); return found
    }
    private fun at(text: String) = nodes().firstOrNull { it.first == text }?.second ?: throw AssertionError("\"$text\" is not on the page: ${nodes().map { it.first }}")
    private val px get() = a.resources.displayMetrics.density
    private val midX get() = a.window.decorView.width / 2f
    /** middle of the main track */
    private fun stripY() = at("Add clip").exactCenterY()
    private fun ppm() = Up.DpPerSecond * px / 1000f
    private val slop get() = android.view.ViewConfiguration.get(a).scaledTouchSlop.toFloat()

    private fun send(what: Int, x: Float, y: Float, t0: Long) { a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t0, android.os.SystemClock.uptimeMillis(), what, x, y, 0)); live(20) }
    private fun tap(x: Float, y: Float) { val t = android.os.SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, x, y, t); send(MotionEvent.ACTION_UP, x, y, t); live(400) }
    private fun tap(text: String) = at(text).let { tap(it.exactCenterX(), it.exactCenterY()) }
    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float, holdMs: Long = 0L, steps: Int = 24, rest: Boolean = true, middle: (() -> Unit)? = null) {
        val t = android.os.SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, x0, y0, t); if (holdMs > 0) live(holdMs)          // (the page's clock runs faster than ours, the wait for a held finger uses ours)
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, t)
        if (rest) repeat(8) { send(MotionEvent.ACTION_MOVE, x1, y1, t) }                     // stands still before it is let go: no run on
        middle?.invoke(); send(MotionEvent.ACTION_UP, x1, y1, t); live(700)
    }

    @Test fun aFingerMovesTheTime() {
        state = EditorState(clips = four); open(); said.clear()
        drag(midX + 100, stripY(), midX + 100 - ppm() * 2000 - slop, stripY())
        assertTrue("two seconds on, not $pos", abs(pos - 2000) < 130); assertEquals(listOf("scrub", "scrub end"), said)
        drag(midX, stripY(), midX + ppm() * 5000, stripY()); assertEquals("not before the start", 0L, pos)
        // a quick finger: the time runs on after it is let go, and ends by itself
        said.clear(); drag(midX + 150, stripY(), midX - 150, stripY(), steps = 5, rest = false); val after = pos; assertTrue("it ran on: $after", after > (300 - slop) / ppm() * 1.08f); assertEquals("scrub end", said.last())
    }

    @Test fun edgesMakeAClipShorterAndLonger() {
        state = EditorState(clips = four.map { if (it.id == 2L) it.copy(startMs = 1000, endMs = 3400) else it }, selectedClipId = 2L); pos = 4000L; open(); said.clear()
        val x0 = midX - pos * ppm(); val start = x0 + 3000 * ppm(); val end = start + 2400 * ppm(); val y = stripY()
        // the right edge, half a second in
        drag(end + 8 * px, y, end + 8 * px - 500 * ppm(), y) { assertTrue("only looked at so far: $said", said.none { it.startsWith("trim") } && said.any { it.startsWith("look gold.mp4") }) }
        val r = said.first { it.startsWith("trim") }.split(" ").map { it.toLongOrNull() }; assertEquals(1000L, r[2]); assertTrue("$r", abs(r[3]!! - 2900L) < 90); assertEquals("the playhead stays", 4000L, r[4])
        assertTrue("the preview is given back: $said", said.last { it.startsWith("look") } == "look null 0")
        // the left edge, 0.4 s in: what is under the playhead stays there, so the time gets smaller by the same
        said.clear(); val before = pos; val s2 = midX - before * ppm() + 3000 * ppm()
        drag(s2 - 8 * px, y, s2 - 8 * px + 400 * ppm(), y); val l = said.first { it.startsWith("trim") }.split(" ").map { it.toLongOrNull() }
        assertTrue("$l", abs(l[2]!! - 1400L) < 90); assertEquals(before - (l[2]!! - 1000L), l[4])
        // longer again, but never longer than the file and never before its start
        said.clear(); val s3 = midX - pos * ppm() + 3000 * ppm(); drag(s3 - 8 * px, y, s3 - 8 * px - 3000 * ppm(), y, steps = 40); assertEquals(0L, said.first { it.startsWith("trim") }.split(" ")[2].toLong())
        // almost nothing left: 0.3 s stays
        said.clear(); val c = state.clips[1]; val e4 = midX - pos * ppm() + (3000 + c.timelineMs) * ppm(); if (e4 < a.window.decorView.width - 10) { drag(e4 + 8 * px, y, 4f, y, steps = 60); val t = said.first { it.startsWith("trim") }.split(" ").map { it.toLongOrNull() }; assertTrue("$t", t[3]!! - t[2]!! >= 300L) }
    }

    @Test fun aHeldClipGoesToAnotherPlace() {
        state = EditorState(clips = four); pos = 3500L; open(); said.clear(); val y = stripY(); val x = midX - 100
        // under x is the first clip (3.5 s - 100 px); it is carried two places to the right
        drag(x, y, x + 2 * (Up.StripH + Up.Gap).value * px + 6, y, holdMs = 650) { shot("carry") }
        assertTrue("$said", "move 1 2" in said); assertEquals(listOf(2L, 3L, 1L, 4L), state.clips.map { it.id }); assertTrue("the time did not run: $pos", pos == 3500L); shot("carried")
    }

    @Test fun tapsDoWhatTheyShow() {
        state = EditorState(clips = four, overlays = listOf(OverlayClip(9, uri("henna"), 12_000, 0, 3000, 720, 1280, timelineStartMs = 2500))); pos = 3000L; open(); said.clear()
        tap(midX, stripY()); assertEquals("the button on the cut", "cut 1", said.last()); said.clear()
        tap(midX - 90, stripY()); assertEquals("clip 1", said.last()); shot("chosen"); tap(midX - 90, stripY()); assertEquals("a second tap lets it go", "clip null", said.last())
        tap("Add clip"); assertEquals("add", said.last()); tap("+ Add audio"); assertEquals("audio", said.last())
        tap("Export"); assertEquals("export", said.last()); tap("Close editor"); assertEquals("close", said.last()); tap("Play"); assertEquals("play", said.last())
        tap("Audio"); assertEquals("part audio", said.last()); live(500); shot("audio"); assertTrue("${nodes().map { it.first }}", nodes().any { it.first == "Record" }); tap("Done"); live(500); assertTrue(nodes().any { it.first == "Captions" })
        // to the start: mute and cover stand left of the first clip
        drag(60f, stripY(), 60f + 4000 * ppm(), stripY()); tap("Mute"); assertEquals("mute", said.last { it != "scrub end" && it != "scrub" }); live(300); assertTrue(nodes().any { it.first == "Unmute" }); tap("Cover"); assertEquals("cover", said.last()); shot("start")
    }

    @Test fun aHeldLayerMovesAndHoldsOnToTheCut() {
        state = EditorState(clips = four, overlays = listOf(OverlayClip(9, uri("henna"), 12_000, 0, 2000, 720, 1280, timelineStartMs = 1000))); pos = 2000L; open(); val y = at("Overlay  2.0s").exactCenterY(); said.clear()
        // without holding it the time moves, not the layer
        drag(midX, y, midX - 400 * ppm() - slop, y); assertTrue("$said $pos", said.none { it.startsWith("layer at") } && pos > 2200)
        said.clear(); val p = pos; val x = midX - (p - 2000) * ppm(); drag(x, y, x + 1980 * ppm(), y, holdMs = 650) { shot("layer_held") }
        assertTrue("$said", "layer 9" in said && "gesture" in said); assertEquals("it holds on to the cut at 3 s", 3000L, state.overlays[0].timelineStartMs); assertEquals(p, pos)
        // its edges
        said.clear(); val o = state.overlays[0]; val e = midX + (o.timelineEndMs - pos) * ppm(); drag(e + 7 * px, y, e + 7 * px - 700 * ppm(), y); assertTrue("$said", abs(state.overlays[0].lengthMs - 1300) < 130)
    }

    /** the page of a tool is a panel at the bottom: what lies above it can still be seen */
    @Test fun toolsOpenAtTheBottom() {
        state = EditorState(clips = four, selectedClipId = 1L); open()
        for (t in listOf("speed", "volume", "layer", "adjust", "clipfx", "transition")) {
            tool = t; live(1500); val w = org.robolectric.shadows.ShadowDialog.getShownDialogs().last { it.isShowing }.window!!; shot("tool_$t", w); tool = null; live(900)
        }
    }

    /** pictures of the page in its different states */
    @Test fun pages() {
        assumeTrue(out != null); val which = System.getenv("PAGE") ?: "root"
        val layers = EditorState(
            clips = four.map { if (it.id == 1L) it.copy(transition = 2) else it },
            overlays = listOf(OverlayClip(9, uri("henna"), 12_000, 0, 3200, 720, 1280, timelineStartMs = 1800), OverlayClip(10, uri("lights"), 12_000, 0, 2600, 720, 1280, timelineStartMs = 4200)),
            audio = AudioItem(20, uri("song"), "Desi beat 04", 9000, startMs = 600, fadeInMs = 800, fadeOutMs = 900),
            texts = listOf(TextItem(30, "Eid Mubarak", TextKind.TEXT, 900, 3600, sizeFrac = 0.08f, y = 0.3f), TextItem(31, "✨", TextKind.STICKER, 4300, 6200, sizeFrac = 0.1f, y = 0.5f))
        )
        // a drum at 100 beats a minute with softer hits between them
        SoundPicture.put(uri("song"), FloatArray(9 * SoundPicture.PerSecond) { i -> val t = i / 40f; val b = t % 0.6f; val h = t % 0.3f; (0.95f * kotlin.math.exp(-b * 9f) + 0.4f * kotlin.math.exp(-h * 14f) + 0.1f).coerceAtMost(1f) })
        when (which) {
            "root" -> { state = EditorState(clips = four); pos = 0L; open() }
            "clip" -> { state = EditorState(clips = four, selectedClipId = 2L); pos = 4100L; open() }
            "layers" -> { state = layers.copy(selectedOverlayId = 9L); pos = 3700L; open() }
            "effects" -> { state = layers; pos = 3000L; part = "effects"; open() }
            "small" -> { state = layers; pos = 3000L; open("w320dp-h600dp-320dpi") }
            "big" -> { state = layers.copy(selectedClipId = 2L); pos = 3900L; open("w360dp-h740dp-420dpi", 1.35f) }
            "long" -> { state = EditorState(clips = listOf(clip(1, "lights", 45 * 60_000L, source = 60 * 60_000L), clip(2, "gold", 2400))); pos = 60_000L; open() }
        }
        shot("page_$which"); println("SHOT words ${nodes().map { it.first }}")
    }
}
