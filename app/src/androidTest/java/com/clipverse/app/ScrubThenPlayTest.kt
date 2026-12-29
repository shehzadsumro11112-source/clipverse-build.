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
 * (Five pictures may wait between the decoder and the effects, on Android 10 only one: with five it still stood still there 1 to 2 times of 14, see PreviewController.picturesGetLost.)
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

    private fun waiting(one: Boolean, b: () -> Unit) { val old = PreviewController.picturesGetLost; PreviewController.picturesGetLost = one; try { b() } finally { PreviewController.picturesGetLost = old } }
    private fun fine(r: Pair<Int, Int>, mostErrors: Int = 0) = assertTrue("the picture stood still ${r.first} times, ${r.second} errors", r.first == 0 && r.second <= mostErrors)

    @Test fun a_everyPlaceAtOnce() = fine(run("every place at once", all = true, effects = true))
    @Test fun b_likeTheApp() = fine(run("one at a time", all = false, effects = true))
    @Test fun c_oneMayWait() = waiting(true) { fine(run("one at a time, one may wait", all = false, effects = true)) }
    @Test fun d_withoutEffects() = fine(run("one at a time, no effects", all = false, effects = false))
}
