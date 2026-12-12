package com.clipverse.app

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.Clip
import com.clipverse.app.feature.proeditor.EditorState
import com.clipverse.app.feature.proeditor.PreviewController
import com.clipverse.app.feature.proeditor.normalizeOverlaps
import com.clipverse.app.feature.proeditor.previewEffects
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The editor flow with the REAL PreviewController: 3 clips, a transition on cut 1, then on cut 2,
 * each time the same calls the editor makes (setClips + setHeads + setEffects), then Play / Pause many times.
 * The playhead must move every time Play is pressed.
 */
@RunWith(AndroidJUnit4::class)
class TransitionPlayTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private var host: TestHostActivity? = null
    private lateinit var c: PreviewController
    @Volatile private var ticking = true

    private fun file(): Uri {
        val f = File(ctx.cacheDir, "tr_test.mp4")
        inst.context.assets.open("test.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }

    private fun main(block: () -> Unit) = inst.runOnMainSync(block)
    private fun pos(): Long { var p = 0L; main { p = c.positionMs }; return p }
    private fun playing(): Boolean { var p = false; main { p = c.player.isPlaying }; return p }
    private fun state(): String { var s = ""; main { s = "pos=${c.positionMs} playing=${c.player.isPlaying} " + c.debugInfo() }; return s }
    private var withEffects = true
    private var withHeads = true
    private var custom: List<androidx.media3.common.Effect>? = null

    private fun apply(st: EditorState) = main {
        c.setClips(st.clips); if (withHeads) c.setHeads(st.clips)
        c.syncBlend(emptyList(), emptyList())
        val cu = custom
        if (cu != null) c.setEffects(cu)
        else if (withEffects) c.setEffects(previewEffects(st, { c.positionMs }, c.blendSources(), c.overlapFrames(), null))
    }

    /** Press Play; the playhead must move within 8 s (the emulator draws with a software GPU, so the first frame is slow). */
    private fun playCheck(label: String) {
        val p0 = pos()
        val t0 = System.currentTimeMillis()
        main { if (!c.player.isPlaying) c.togglePlay() }
        var moved = false
        while (System.currentTimeMillis() - t0 < 8000) {
            Thread.sleep(100)
            val p1 = pos()
            if (p1 > p0 + 300 || (p0 > 0 && p1 < p0)) { moved = true; break }
        }
        val took = System.currentTimeMillis() - t0
        val info = state()
        android.util.Log.i("TransitionPlayTest", "$label: moved=$moved after ${took} ms  $info")
        println("TPT $label: moved=$moved after ${took} ms")
        Thread.sleep(700)
        main { c.pause() }
        Thread.sleep(300)
        assertTrue("$label: Play did NOT move the playhead in 8 s ($p0 -> ${pos()}). $info", moved)
    }

    @Test fun a_full_editor_flow() = run(effects = true, heads = true)
    @Test fun b_without_effect_chain() = run(effects = false, heads = true)
    @Test fun c_without_helper_players() = run(effects = true, heads = false)

    @Test fun d_plain_effect_only() { custom = listOf(androidx.media3.effect.ScaleAndRotateTransformation.Builder().setRotationDegrees(0f).build()); run(effects = true, heads = false) }
    @Test fun e_clock_shader_only() {
        // our own GL shader that reads the timeline clock (like the transition shaders), but does nothing visible
        custom = listOf(com.clipverse.app.feature.proeditor.TransitionEffect(emptyList()) { 0L }); run(effects = true, heads = false)
    }

    private fun run(effects: Boolean, heads: Boolean) {
        withEffects = effects; withHeads = heads; ticking = true
        val it0 = Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        host = inst.startActivitySync(it0) as TestHostActivity
        val uri = file()
        val mmr = MediaMetadataRetriever().apply { setDataSource(ctx, uri) }
        val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
        val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
        mmr.release()
        main {
            c = PreviewController(ctx)
            c.player.setVideoTextureView(host!!.tv)
            c.onPlayerChanged = { np -> np.setVideoTextureView(host!!.tv) }     // like the PlayerView in the editor
        }
        // the editor calls refreshPosition() ~30x a second (frame loop); do the same here
        val ticker = Thread { while (ticking) { inst.runOnMainSync { c.refreshPosition() }; Thread.sleep(33) } }.also { it.start() }
        try {
            var clips = (1..3).map { Clip(it.toLong(), uri, dur, 0L, dur, w, h) }
            var st = EditorState(clips = clips)
            apply(st)
            Thread.sleep(1500)
            playCheck("no transition")

            // transition on cut 1 (what the sheet does: set, then play the cut)
            clips = normalizeOverlaps(clips.mapIndexed { i, x -> if (i == 0) x.copy(transition = 2, transitionMs = 600L) else x })
            st = EditorState(clips = clips); apply(st)
            Thread.sleep(800)
            main { c.seekToGlobal((clips[0].timelineMs - 700L).coerceAtLeast(0L)) }
            Thread.sleep(400)
            playCheck("after transition 1")

            // transition on cut 2
            clips = normalizeOverlaps(clips.mapIndexed { i, x -> if (i == 1) x.copy(transition = 5, transitionMs = 600L) else x })
            st = EditorState(clips = clips); apply(st)
            Thread.sleep(800)
            main { c.seekToGlobal((clips[0].timelineMs + clips[1].timelineMs - 700L).coerceAtLeast(0L)) }
            Thread.sleep(400)
            playCheck("after transition 2")

            // a third one, and a change of kind on the first (more effect rebuilds)
            clips = normalizeOverlaps(clips.mapIndexed { i, x -> if (i == 0) x.copy(transition = 9) else x })
            st = EditorState(clips = clips); apply(st)
            Thread.sleep(800)

            // Play / Pause 10 times, from different places (also across the cuts)
            for (k in 1..10) {
                if (k % 3 == 0) main { c.seekToGlobal((clips[0].timelineMs - 500L).coerceAtLeast(0L)) }
                if (k % 4 == 0) main { c.seekToGlobal((clips[0].timelineMs + clips[1].timelineMs - 500L).coerceAtLeast(0L)) }
                Thread.sleep(250)
                playCheck("play/pause #$k")
            }
        } finally {
            ticking = false; runCatching { ticker.join(1000) }
            main { runCatching { c.release() }; host?.finish() }
        }
    }
}
