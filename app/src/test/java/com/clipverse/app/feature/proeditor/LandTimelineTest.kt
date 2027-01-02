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
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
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
 * The timeline of the landscape editor under a finger: the edges of the chosen clip, a carried clip, the menu, a film of three hours.
 * UI_TEST=1 and one test per run, like [UprightEditorTest].
 */
@RunWith(RobolectricTestRunner::class)
class LandTimelineTest {
    private val out = System.getenv("SHOTS_OUT")?.let { File(it).apply { mkdirs() } }
    private val names = listOf("lights", "gold", "food", "henna")
    private fun uri(n: String) = Uri.parse("file:///pretend/$n.mp4")
    private fun clip(id: Long, n: String, ms: Long, from: Long = 0L, source: Long = 12_000L) = Clip(id, uri(n), source, from, from + ms, 1280, 720)
    private val three = listOf(clip(1, "lights", 2000), clip(2, "gold", 1800, from = 1000), clip(3, "food", 2000))
    private var state by mutableStateOf(EditorState())
    private var pos by mutableLongStateOf(0L)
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

    private fun open(size: String = "w880dp-h400dp-land-320dpi") {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        RuntimeEnvironment.setQualifiers("+$size"); fillStore()
        a = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        a.setContent { ClipVerseTheme { Column(Modifier.fillMaxSize().background(Color(0xFF0B0B14))) {
            androidx.compose.foundation.layout.Spacer(Modifier.weight(0.4f))
            androidx.compose.foundation.layout.Row(Modifier.weight(0.6f).fillMaxWidth()) {
                TrackLabels(state, Modifier.width(LABEL.dp))
                TimelineView(
                    state.clips, state.selectedClipId, { pos }, state.totalMs, { said += "scrub" }, { pos = it }, { said += "scrub end" },
                    { said += "clip $it"; state = state.copy(selectedClipId = it, selectedOverlayId = null) }, { act, c -> said += "$act ${c.id}" }, Modifier.weight(1f), { said += "add" }, { said += "cut $it" },
                    overlays = state.overlays, selectedOverlayId = state.selectedOverlayId, onSelectOverlay = { said += "layer $it"; state = state.copy(selectedOverlayId = it, selectedClipId = null) },
                    onResizeOverlay = { id, s, e -> said += "layer $s..$e"; state = state.copy(overlays = state.overlays.map { if (it.id == id) it.copy(timelineStartMs = s, endMs = it.startMs + (e - s)) else it }) },
                    audio = state.audio, texts = state.texts,
                    clipMoves = ClipMoves(
                        begin = { said += "scrub" }, end = { said += "scrub end" },
                        trim = { id, f, t, p -> said += "trim $id $f $t $p"; pos = p; state = state.copy(clips = state.clips.map { if (it.id == id) it.copy(startMs = f, endMs = t) else it }) },
                        look = { u, ms -> said += "look ${u?.lastPathSegment} $ms" },
                        move = { id, to -> said += "move $id $to"; state = state.copy(clips = state.clips.toMutableList().apply { val c = first { it.id == id }; remove(c); add(to, c) }) }
                    )
                )
            }
        } } }
        live(900)
    }
    private val LABEL = 64
    private val x0 get() = LABEL * px
    private val ppm get() = DP_PER_SECOND * px / 1000f
    private val y get() = at("VIDEO 1").exactCenterY()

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

    private fun trim() = said.first { it.startsWith("trim") }.split(" ").map { it.toLongOrNull() }

    @Test fun edges() {
        state = EditorState(clips = three, selectedClipId = 2L, overlays = listOf(OverlayClip(9, uri("henna"), 12_000, 0, 2400, 1280, 720))); pos = 500L; open(); shot("land_edges"); said.clear()
        val s = x0 + 2000 * ppm; val e = s + 1800 * ppm
        drag(e - 8 * px, y, e - 8 * px + 1000 * ppm, y) { shot("land_pull"); assertTrue("only looked at so far: $said", said.none { it.startsWith("trim") } && said.any { it.startsWith("look gold.mp4") }) }
        trim().let { assertEquals(1000L, it[2]); assertTrue("one second longer: $it", abs(it[3]!! - 3800L) < 90); assertEquals("the playhead stays", 500L, it[4]) }
        assertEquals("look null 0", said.last { it.startsWith("look") }); assertEquals("the time did not run", 500L, pos)
        // shorter from the left, then longer again: not before the start of the file
        said.clear(); drag(s + 8 * px, y, s + 8 * px + 600 * ppm, y); trim().let { assertTrue("$it", abs(it[2]!! - 1600L) < 90 && it[3]!! > 3700) }
        said.clear(); drag(s + 8 * px, y, s + 8 * px - 1900 * ppm, y, steps = 40); assertEquals(0L, trim()[2]); shot("land_after")
        // the first clip has its left edge at the side of the card, and it works there too
        tap(x0 + 900 * ppm, y); assertEquals("clip 1", said.last()); said.clear(); drag(x0 + 6 * px, y, x0 + 6 * px + 700 * ppm, y); trim().let { assertEquals(1L, it[1]); assertTrue("$it", it[2]!! in 600L..800L) }
        // the layer below still has its own edges
        said.clear(); val ly = at("Overlay").exactCenterY(); tap(x0 + 1200 * ppm, ly); assertEquals("layer 9", said.last()); drag(x0 + 2400 * ppm - 6 * px, ly, x0 + 1600 * ppm, ly); assertTrue("$said", said.last().startsWith("layer 0..16") || said.any { it.startsWith("layer 0..1") })
    }

    @Test fun carryAndMenu() {
        state = EditorState(clips = three); pos = 500L; open(); said.clear(); val cell = (StripHeight + Up.Gap).value * px
        drag(x0 + 1000 * ppm, y, x0 + 1000 * ppm + 2 * cell + 8, y, holdMs = 650) { shot("land_carry") }
        assertTrue("$said", "move 1 2" in said); assertEquals(listOf(2L, 3L, 1L), state.clips.map { it.id }); assertEquals(500L, pos)
        // held and let go: the menu
        val t = android.os.SystemClock.uptimeMillis(); send(MotionEvent.ACTION_DOWN, x0 + 600 * ppm, y, t); live(700); send(MotionEvent.ACTION_UP, x0 + 600 * ppm, y, t); live(700)
        assertTrue("no clip moved: $said", said.count { it.startsWith("move") } == 1)
        fun words(v: View): List<String> { val f = ArrayList<String>(); fun sem(n: androidx.compose.ui.semantics.SemanticsNode) { n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.forEach { f += it.text }; n.children.forEach(::sem) }
            fun walk(w: View) { if (w.javaClass.name.endsWith("AndroidComposeView")) sem((w as androidx.compose.ui.node.RootForTest).semanticsOwner.unmergedRootSemanticsNode); if (w is ViewGroup) for (i in 0 until w.childCount) walk(w.getChildAt(i)) }; walk(v); return f }
        @Suppress("UNCHECKED_CAST") val views = Class.forName("android.view.WindowManagerGlobal").let { g -> val o = g.getMethod("getInstance").invoke(null); g.getDeclaredField("mViews").apply { isAccessible = true }.get(o) as List<View> }
        val w = views.flatMap(::words); assertTrue("$w", "Duplicate" in w && "Speed" in w)
    }

    @Test fun threeHours() {
        val h = 3 * 3_600_000L
        state = EditorState(clips = listOf(clip(1, "lights", h, source = h), clip(2, "gold", 3000)), audio = AudioItem(20, uri("song"), "Film music", h), texts = List(6000) { TextItem(100L + it, "word $it", TextKind.CAPTION, it * 1800L, it * 1800L + 1700, sizeFrac = .05f, y = .8f) })
        pos = 0L; open(); val t0 = System.currentTimeMillis(); shot("land_3h_start"); said.clear()
        // the whole time can be reached and the clip at the end can be made shorter
        pos = h + 1000; live(500); tap(a.window.decorView.width - 60 * px - 2000 * ppm, y); shot("land_3h_end"); println("SHOT said $said words ${nodes().map { it.first }.take(40)}")
        pos = 5_400_000L; live(500); shot("land_3h_middle"); println("SHOT middle ${nodes().map { it.first }.filter { it.startsWith("word") }.take(12)} ${nodes().size} nodes, ${System.currentTimeMillis() - t0} ms")
        assertTrue("only the words near the screen exist", nodes().size < 400); assertTrue(nodes().any { it.first == "word 3000" })
        drag(x0 + 300 * px, y, x0 + 300 * px - 2000 * ppm - slop, y); assertTrue("two seconds on: $pos", abs(pos - 5_402_000L) < 130)
    }
}
