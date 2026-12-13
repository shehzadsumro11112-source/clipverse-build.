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
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Plays 4 split clips of a phone-like video straight through and logs how long the playhead stands still at the cuts. */
@RunWith(AndroidJUnit4::class)
class StallTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun say(s: String) { println(s); Log.e("ANIMTEST", s) }
    private fun main(b: () -> Unit) = inst.runOnMainSync(b)

    private var custom: List<androidx.media3.common.Effect>? = null
    private fun run(label: String, effects: Boolean, transitions: Boolean) {
        val host = inst.startActivitySync(Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TestHostActivity
        val f = File(ctx.cacheDir, "phone.mp4"); inst.context.assets.open("phone.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        val u = Uri.fromFile(f)
        var clips = (0 until 4).map { Clip(it + 1L, u, 10_000L, it * 2500L, (it + 1) * 2500L, 360, 640, transition = if (transitions && it < 3) 2 else 0, transitionMs = 500L) }
        clips = normalizeOverlaps(clips)
        lateinit var c: PreviewController
        val live = LiveClips()
        main {
            c = PreviewController(ctx); c.player.setVideoTextureView(host.tv); c.onPlayerChanged = { np -> np.setVideoTextureView(host.tv) }
            c.setClips(clips); c.setHeads(clips)
            live.update(clips)
            val cu = custom
            if (cu != null) c.setEffects(cu)
            else if (effects) c.setEffects(previewEffects(EditorState(clips = clips), { c.positionMs }, emptyList(), c.overlapFrames(), null, null, live))
        }
        Thread.sleep(4000)          // transition pictures + player ready
        main { c.seekToGlobal(0) }
        Thread.sleep(800)
        main { c.togglePlay() }
        val total = clips.sumOf { it.timelineMs }
        val tr = ArrayList<String>()
        val tStart = System.currentTimeMillis()
        main { c.player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) { tr += "item@${System.currentTimeMillis() - tStart}" }
            override fun onPositionDiscontinuity(o: androidx.media3.common.Player.PositionInfo, n: androidx.media3.common.Player.PositionInfo, reason: Int) { tr += "disc$reason@${System.currentTimeMillis() - tStart}" }
        }) }
        val t0 = System.currentTimeMillis()
        var lastPos = -1L; var lastMove = t0
        val stalls = ArrayList<String>()
        while (System.currentTimeMillis() - t0 < total + 8000) {
            var p = 0L; main { c.refreshPosition(); p = c.positionMs }
            val now = System.currentTimeMillis()
            if (p != lastPos) {
                val still = now - lastMove
                if (still > 150 && lastPos >= 0) stalls += "${still}ms@${lastPos}"
                lastPos = p; lastMove = now
            }
            if (p >= total - 100) break
            Thread.sleep(20)
        }
        val wall = System.currentTimeMillis() - t0
        var info = ""; main { info = c.debugInfo() }
        say("STALL $label: timeline=${total}ms wall=${wall}ms stalls>150ms=${stalls.joinToString()}  end=$lastPos  events=${tr.joinToString()}  $info")
        main { c.release(); host.finish() }
        Thread.sleep(1000)
    }

    @Test fun d_builtinEffect_cuts() { custom = listOf(androidx.media3.effect.Brightness(0.1f)); run("built-in Brightness + plain cuts", effects = true, transitions = false) }
    @Test fun e_builtinEffect_transitions() { custom = listOf(androidx.media3.effect.Brightness(0.1f)); run("built-in Brightness + transition overlaps (no overlap shader)", effects = true, transitions = true) }
    @Test fun a_noEffects_cuts() = run("no effects, plain cuts", effects = false, transitions = false)
    @Test fun b_effects_transitions() = run("effects + 3 transitions", effects = true, transitions = true)
    @Test fun c_effects_noTransitions() = run("effects (fx only) + plain cuts", effects = true, transitions = false)
}
