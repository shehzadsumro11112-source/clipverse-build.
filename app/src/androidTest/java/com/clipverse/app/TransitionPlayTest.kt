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
    private var kinds = intArrayOf(2, 5, 9)

    private val live = com.clipverse.app.feature.proeditor.LiveClips()
    private var lastStructure = ""
    /** Like the editor: the clip data goes to [live]; the effect chain is set again only when its structure changes. */
    private fun apply(st: EditorState) = main {
        c.setClips(st.clips); if (withHeads) c.setHeads(st.clips)
        c.syncBlend(emptyList(), emptyList())
        live.update(st.clips)
        val cu = custom
        if (cu != null) c.setEffects(cu)
        else if (withEffects && live.structure() != lastStructure) {
            lastStructure = live.structure()
            c.setEffects(previewEffects(st, { c.positionMs }, c.blendSources(), c.overlapFrames(), null, null, live))
        }
        c.redrawPaused()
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

    /** The new GL Transitions (gl-transitions.com shaders): the user's "Play stops after a transition". */
    @Test fun g_gl_transitions() {
        val g = com.clipverse.app.feature.proeditor.GlTransitions
        kinds = intArrayOf(g.kindOf("CrossZoom"), g.kindOf("Cube"), g.kindOf("GlitchMemories"))
        run(effects = true, heads = true)
    }
    /** GL transition right after a built-in one on the same cut (kind change GL <-> classic). */
    @Test fun h_gl_and_classic_mixed() {
        val g = com.clipverse.app.feature.proeditor.GlTransitions
        kinds = intArrayOf(2, g.kindOf("Dreamy"), g.kindOf("CrossZoom"))
        run(effects = true, heads = true)
    }
    @Test fun d_plain_effect_only() { custom = listOf(androidx.media3.effect.ScaleAndRotateTransformation.Builder().setRotationDegrees(0f).build()); run(effects = true, heads = false) }
    /** The user's crash video: transitions + a green-screen overlay with Chroma key + split clips + play, many times. */
    @Test fun f_overlay_chroma_split_play() {
        val host0 = inst.startActivitySync(Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TestHostActivity
        host = host0
        val uri = file()
        val g = File(ctx.cacheDir, "tr_green.mp4"); inst.context.assets.open("greenscreen.mp4").use { i -> g.outputStream().use { o -> i.copyTo(o) } }
        val gu = Uri.fromFile(g)
        fun meta(u: Uri): Triple<Long, Int, Int> { val m = MediaMetadataRetriever(); m.setDataSource(ctx, u)
            val t = Triple(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(), m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt(), m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()); m.release(); return t }
        val (dur, w, h) = meta(uri); val (gd, gw, gh) = meta(gu)
        main { c = PreviewController(ctx); c.player.setVideoTextureView(host0.tv); c.onPlayerChanged = { np -> np.setVideoTextureView(host0.tv) } }
        ticking = true
        val ticker = Thread { while (ticking) { inst.runOnMainSync { c.refreshPosition() }; Thread.sleep(33) } }.also { it.start() }
        try {
            var clips = normalizeOverlaps((1..3).map { Clip(it.toLong(), uri, dur, 0L, dur, w, h, transition = if (it < 3) 2 else 0, transitionMs = 600L) })
            val ov = com.clipverse.app.feature.proeditor.OverlayClip(100L, gu, gd, 0L, gd, gw, gh, timelineStartMs = 1000L, chroma = true)
            main { c.setOverlays(listOf(ov)) }
            var st = EditorState(clips = clips, overlays = listOf(ov))
            apply(st); main { c.syncBlend(listOf(ov), emptyList()) }
            Thread.sleep(1500)
            playCheck("overlay + 2 transitions")
            var nextId = 10L
            for (k in 1..6) {
                // split the clip under the playhead (like Split in the clip menu)
                val at = pos()
                var acc = 0L; var idx = 0
                for ((i, x) in clips.withIndex()) { if (at < acc + x.timelineMs) { idx = i; break }; acc += x.timelineMs }
                idx = clips.indices.maxByOrNull { clips[it].endMs - clips[it].startMs } ?: idx      // split the longest clip
                val x = clips[idx]; val cut = x.startMs + (x.endMs - x.startMs) / 2
                clips = normalizeOverlaps(clips.toMutableList().apply { removeAt(idx); addAll(idx, listOf(x.copy(endMs = cut, transition = 0), x.copy(id = nextId++, startMs = cut, ovSrcMs = 0L))) })
                st = EditorState(clips = clips, overlays = listOf(ov)); apply(st); main { c.syncBlend(listOf(ov), emptyList()) }
                Thread.sleep(600)
                main { c.seekToGlobal((k * 1700L) % (clips.sumOf { it.timelineMs } - 1000L)) }
                playCheck("split #$k")
            }
        } finally {
            ticking = false; runCatching { ticker.join(1000) }
            main { runCatching { c.release() }; host0.finish() }
        }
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
            clips = normalizeOverlaps(clips.mapIndexed { i, x -> if (i == 0) x.copy(transition = kinds[0], transitionMs = 600L) else x })
            st = EditorState(clips = clips); apply(st)
            Thread.sleep(800)
            main { c.seekToGlobal((clips[0].timelineMs - 700L).coerceAtLeast(0L)) }
            Thread.sleep(400)
            playCheck("after transition 1")

            // transition on cut 2
            clips = normalizeOverlaps(clips.mapIndexed { i, x -> if (i == 1) x.copy(transition = kinds[1], transitionMs = 600L) else x })
            st = EditorState(clips = clips); apply(st)
            Thread.sleep(800)
            main { c.seekToGlobal((clips[0].timelineMs + clips[1].timelineMs - 700L).coerceAtLeast(0L)) }
            Thread.sleep(400)
            playCheck("after transition 2")

            // a third one, and a change of kind on the first (more effect rebuilds)
            clips = normalizeOverlaps(clips.mapIndexed { i, x -> if (i == 0) x.copy(transition = kinds[2]) else x })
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
