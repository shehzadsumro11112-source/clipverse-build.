package com.clipverse.app

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.Clip
import com.clipverse.app.feature.proeditor.EditorState
import com.clipverse.app.feature.proeditor.LiveClips
import com.clipverse.app.feature.proeditor.PreviewController
import com.clipverse.app.feature.proeditor.normalizeOverlaps
import com.clipverse.app.feature.proeditor.previewEffects
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A finger throws the time back over a cut with a transition, again and again, and then Play is pressed: the picture has to move, not only the clock.
 * (Android 8 emulator, 30 December 2026: the sound ran and the picture stood still, 13 times of 14; "glError: invalid value" on Android 10 and 14. See NoLostNotes.)
 * [a_everyPlaceAtOnce]: every place that the finger passes is a seek of its own, like until 5.10. The others: one seek after the other.
 * (Only one picture waits between the decoder and the effects, see PreviewController.onePictureWaits. With five it still stood still 1 to 2 times of 14 on Android 10.)
 */
@RunWith(AndroidJUnit4::class)
class ScrubThenPlayTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun main(b: () -> Unit) = inst.runOnMainSync(b)
    private fun say(s: String) { println(s); Log.e("ANIMTEST", s) }

    private fun run(label: String, all: Boolean, effects: Boolean): Pair<Int, Int> {
        val host = inst.startActivitySync(Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TestHostActivity
        val f = File(ctx.cacheDir, "scrub.mp4"); inst.context.assets.open("main.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        val u = Uri.fromFile(f)
        val clips = normalizeOverlaps(listOf(Clip(1, u, 13_990L, 0L, 4700L, 720, 1624, transition = 2, transitionMs = 600L), Clip(2, u, 13_990L, 4700L, 13_990L, 720, 1624)))
        lateinit var c: PreviewController
        val live = LiveClips().also { it.update(clips) }
        main {
            c = PreviewController(ctx); c.seekAll = all
            c.player.setVideoTextureView(host.tv); c.onPlayerChanged = { np -> np.setVideoTextureView(host.tv) }
            c.setClips(clips); c.setHeads(clips)
            if (effects) c.setEffects(previewEffects(EditorState(clips = clips), { c.positionMs }, emptyList(), c.overlapFrames(), null, null, live))
        }
        Thread.sleep(3500)
        fun print(): Int { var s = 0; main { host.tv.getBitmap(80, 60)?.let { b -> val p = IntArray(80 * 60); b.getPixels(p, 0, 80, 0, 0, 80, 60); s = p.contentHashCode(); b.recycle() } }; return s }
        var frozen = 0; var errors = 0; var shown = 0
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                errors++
                val root = generateSequence(error as Throwable) { it.cause }.last()
                if (errors <= 3) say("SCRUB error in $label: $root @ " + root.stackTrace.take(14).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" })
            }
        }
        for (round in 1..14) {
            main { c.player.removeListener(listener); c.player.addListener(listener) }
            // three quick throws back to the start, like a finger does it: 60 places a second
            for (fling in 0..2) {
                main { c.beginScrub() }
                val from = 9000L - fling * 3000L; val seen = HashSet<Int>()
                for (i in 0..24) { main { c.seekToGlobal(from - i * 125L) }; Thread.sleep(16); if (i % 6 == 5) seen += print() }
                main { c.endScrub() }; shown += seen.size; Thread.sleep(120)
            }
            main { c.seekToGlobal(0) }; Thread.sleep(500)
            main { if (!c.player.isPlaying) c.togglePlay() }
            Thread.sleep(2500)
            var p0 = 0L; main { c.refreshPosition(); p0 = c.positionMs }
            val pictures = HashSet<Int>(); for (i in 0..11) { pictures += print(); Thread.sleep(110) }
            var p1 = 0L; var info = ""; main { c.refreshPosition(); p1 = c.positionMs; info = c.debugInfo().take(120) }
            val stands = pictures.size <= 2
            if (stands) frozen++
            if (stands || round == 1) say("SCRUB $label round $round: clock $p0 -> $p1, ${pictures.size} different pictures${if (stands) "  <- STANDS STILL" else ""}  $info")
            main { c.pause() }; Thread.sleep(200)
        }
        say("SCRUB $label: 14 rounds, stood still $frozen times, player errors $errors, different pictures while scrubbing $shown, seeks shown ${c.seeksShown}, late ${c.seeksLate}")
        main { c.release(); host.finish() }
        Thread.sleep(800)
        return frozen to errors
    }

    // ---- what the inside of the pipeline looks like (names of Media3 1.8.1; only a build that is not shrunk has them)
    private fun field(o: Any?, name: String): Any? {
        var k: Class<*>? = o?.javaClass
        while (k != null) { runCatching { val f = k!!.getDeclaredField(name); f.isAccessible = true; return f.get(o) }; k = k.superclass }
        return null
    }
    private fun dump(title: String, o: Any?) {
        val b = StringBuilder(); var k: Class<*>? = o?.javaClass
        while (k != null && k != Any::class.java) {
            for (f in k.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                val v = runCatching { f.isAccessible = true; f.get(o) }.getOrNull()
                val t = when (v) { null -> "null"; is Number, is Boolean, is String -> "$v"; is Collection<*> -> "size ${v.size}"; is androidx.media3.common.util.ConditionVariable -> "open=${v.isOpen}"; else -> null }
                if (t != null) b.append(f.name).append('=').append(t).append(' ')
            }
            k = k.superclass
        }
        say("DUMP $title ${o?.javaClass?.simpleName}: $b".take(880))
    }
    private fun inside(c: PreviewController) {
        dump("counters", c.player.videoDecoderCounters)
        val p = com.clipverse.app.feature.proeditor.NoLostNotes.last?.get(); dump("processor", p)
        val sw = field(p, "inputSwitcher"); dump("textures", field(sw, "activeTextureManager"))
        val input = (field(sw, "inputs") as? android.util.SparseArray<*>)?.get(1); val sampler = field(input, "samplingGlShaderProgram")
        dump("sampler", sampler); dump("sampler pool", field(sampler, "outputTexturePool")); val gate = field(input, "gatedChainingListenerWrapper"); dump("sampler gate", gate); dump("sampler -> next", field(gate, "chainingGlShaderProgramListener"))
        (field(p, "intermediateGlShaderPrograms") as? List<*>)?.forEachIndexed { i, s -> dump("program $i", s); dump("program $i pool", field(s, "outputTexturePool")); dump("program $i -> next", field(s, "outputListener")) }
        dump("final", field(p, "finalShaderProgramWrapper"))
        val r = (field(c.player, "renderers") as? Array<*>)?.firstOrNull { it is androidx.media3.exoplayer.video.MediaCodecVideoRenderer }
        dump("renderer", r); val sink = field(r, "videoSink"); dump("sink", sink); val w = field(sink, "this\$0"); dump("wrapper", w)
        val d = field(w, "defaultVideoSink"); dump("shown by", d); val rc = field(d, "videoFrameRenderControl"); dump("control", rc); dump("waiting pictures", field(rc, "presentationTimestampsUs")); dump("release", field(rc, "videoFrameReleaseControl"))
    }

    /** Like a person does it: four throws back to the start that run on, with a video layer in the project; a rest; Play. */
    private fun throwsWithLayer(rounds: Int, one: Boolean = true): Pair<Int, Int> {
        PreviewController.onePictureWaits = one
        val host = inst.startActivitySync(Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TestHostActivity
        fun file(n: String): Uri { val f = File(ctx.cacheDir, "throw_$n"); inst.context.assets.open(n).use { i -> f.outputStream().use { o -> i.copyTo(o) } }; return Uri.fromFile(f) }
        val u = file("main.mp4")
        val clips = normalizeOverlaps(listOf(Clip(1, u, 13_990L, 0L, 4700L, 720, 1624, transition = 2, transitionMs = 600L), Clip(2, u, 13_990L, 4700L, 13_990L, 720, 1624)))
        val layer = com.clipverse.app.feature.proeditor.OverlayClip(9, file("layer.mp4"), 9000, 0, 9000, 1080, 1920, timelineStartMs = 1833)
        lateinit var c: PreviewController
        val live = LiveClips().also { it.update(clips) }; val state = EditorState(clips = clips, overlays = listOf(layer))
        main {
            val t2 = android.view.TextureView(host); (host.tv.parent as android.widget.FrameLayout).addView(t2, android.widget.FrameLayout.LayoutParams(160, 280).apply { leftMargin = 330 })
            c = PreviewController(ctx)
            c.player.setVideoTextureView(host.tv); c.onPlayerChanged = { np -> np.setVideoTextureView(host.tv) }
            // the player begins in the middle of the project: places before that had times below zero (see PreviewRenderers, ONE_DAY_US)
            c.setClips(clips); c.setHeads(clips); c.setOverlays(listOf(layer)); c.seekToGlobal(5000)
            c.setEffects(previewEffects(state, { c.positionMs }, emptyList(), c.overlapFrames(), null, null, live))
            c.overlayPlayerFor(9)?.setVideoTextureView(t2)
        }
        Thread.sleep(4000)
        fun print(): Int { var s = 0; main { host.tv.getBitmap(80, 60)?.let { b -> val p = IntArray(80 * 60); b.getPixels(p, 0, 80, 0, 0, 80, 60); s = p.contentHashCode(); b.recycle() } }; return s }
        var frozen = 0; var errors = 0; val rnd = java.util.Random(7)
        val listener = object : androidx.media3.common.Player.Listener { override fun onPlayerError(error: androidx.media3.common.PlaybackException) { errors++; if (errors <= 3) say("SCRUB layer error: " + generateSequence(error as Throwable) { it.cause }.last()) } }
        for (round in 1..rounds) {
            main { c.player.removeListener(listener); c.player.addListener(listener); c.seekToGlobal(7000L + rnd.nextInt(5000)) }; Thread.sleep(700)
            for (fling in 0..3) {
                var at = 0L; main { c.pause(); c.beginScrub(); at = c.positionMs }
                for (i in 0 until 10) { at = maxOf(0L, at - 380L); main { c.seekToGlobal(at) }; Thread.sleep(16) }
                var v = 380.0; while (v > 8 && at > 0L) { v *= 0.93; at = maxOf(0L, at - v.toLong()); main { c.seekToGlobal(at) }; Thread.sleep(16) }
                main { c.endScrub() }; Thread.sleep(if (fling < 3) 40L + rnd.nextInt(500) else 1200L + rnd.nextInt(1500))
            }
            main { if (!c.player.isPlaying) c.togglePlay() }
            Thread.sleep(2300)
            val pictures = HashSet<Int>(); for (i in 0..8) { pictures += print(); Thread.sleep(110) }
            var info = ""; main { c.refreshPosition(); info = c.debugInfo().take(220) }
            if (pictures.size <= 2) { frozen++; say("SCRUB layer round $round: STANDS STILL $info"); if (frozen <= 2) { inside(c); Thread.sleep(600); dump("counters 0.6 s later", c.player.videoDecoderCounters) } }
            main { c.pause() }; Thread.sleep(200)
        }
        say("SCRUB with a layer (${if (one) "one" else "five"} may wait): $rounds rounds, stood still $frozen times, player errors $errors, late ${c.seeksLate}")
        main { c.release(); host.finish() }; Thread.sleep(800); PreviewController.onePictureWaits = true
        return frozen to errors
    }

    private fun fine(r: Pair<Int, Int>) = assertTrue("the picture stood still ${r.first} times, ${r.second} errors", r.first == 0 && r.second == 0)

    @Test fun a_everyPlaceAtOnce() = fine(run("every place at once", all = true, effects = true))
    @Test fun b_likeTheApp() = fine(run("one at a time", all = false, effects = true))
    @Test fun c_withoutEffects() = fine(run("one at a time, no effects", all = false, effects = false))
    @Test fun d_withALayer() = fine(throwsWithLayer(45))
}
