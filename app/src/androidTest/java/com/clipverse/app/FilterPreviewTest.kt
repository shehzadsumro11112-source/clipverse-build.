package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.GradeRange
import com.clipverse.app.feature.proeditor.LiveGrade
import com.clipverse.app.feature.proeditor.LiveGradeEffect
import com.clipverse.app.feature.proeditor.gradeLooks
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Real test of the live filter preview, with the real ExoPlayer + the real LiveGradeEffect shader on an emulator.
 * The video is drawn into an ImageReader, so the test reads the real pixels that the player produces.
 * The test video is colourful; the "Noir Flash" look has saturation 0, so a filtered frame is (almost) grey.
 */
@RunWith(AndroidJUnit4::class)
class FilterPreviewTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    @Volatile private var mean = floatArrayOf(-1f, -1f, -1f)
    @Volatile private var frames = 0
    private var player: ExoPlayer? = null
    private var host: TestHostActivity? = null
    @Volatile private var running = true
    private lateinit var sampler: Thread
    private val noir = gradeLooks.first { it.name == "Noir Flash" }

    private fun videoUri(): Uri {
        val f = File(ctx.cacheDir, "test.mp4")
        inst.context.assets.open("test.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }

    private fun setup(playing: Boolean, withEffects: Boolean, live: LiveGrade) {
        val it0 = Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        host = inst.startActivitySync(it0) as TestHostActivity
        inst.runOnMainSync {
            val pl = ExoPlayer.Builder(ctx).build()
            if (withEffects) pl.setVideoEffects(listOf(LiveGradeEffect(live)))
            pl.setVideoTextureView(host!!.tv)
            pl.repeatMode = ExoPlayer.REPEAT_MODE_ALL
            pl.setMediaItem(MediaItem.fromUri(videoUri()))
            pl.playWhenReady = playing
            pl.prepare()
            player = pl
        }
        running = true
        sampler = Thread {
            while (running) {
                var bmp: Bitmap? = null
                inst.runOnMainSync { bmp = host?.tv?.getBitmap(64, 48) }
                val b = bmp
                if (b != null) {
                    var sr = 0L; var sg = 0L; var sb = 0L; var n = 0; var nz = 0
                    for (y in 4 until 44 step 4) for (x in 4 until 60 step 4) {
                        val c = b.getPixel(x, y)
                        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val bl = c and 255
                        sr += r; sg += g; sb += bl; n++; if (r + g + bl > 12) nz++
                    }
                    if (nz > n / 2) { mean = floatArrayOf(sr / n / 255f, sg / n / 255f, sb / n / 255f); frames++ }
                }
                Thread.sleep(80)
            }
        }.also { it.start() }
    }

    private fun teardown() {
        running = false; runCatching { sampler.join(2000) }
        inst.runOnMainSync { player?.release(); host?.finish() }
    }

    private fun colour() = abs(mean[0] - mean[1]) + abs(mean[1] - mean[2])

    private fun waitFor(ms: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(40) }
        return cond()
    }

    /** same as PreviewController.redrawPaused(): seek to where we already are, so a paused picture is drawn again */
    private fun redraw() = inst.runOnMainSync { player?.let { it.seekTo(it.currentMediaItemIndex, it.currentPosition + 1) } }

    private fun report(stage: String) = "$stage: frames=$frames mean=${mean.joinToString { "%.2f".format(it) }} colour=${"%.3f".format(colour())}"

    /** Exactly the editor flow: paused video, NO effect chain yet -> the Filters panel opens (chain installed) -> a filter is tapped. */
    @Test fun a_paused_chain_installed_later_then_filter_changes() {
        val live = LiveGrade().also { it.clock = { 0L } }
        setup(playing = false, withEffects = false, live = live)
        try {
            assertTrue("no first frame", waitFor(20000) { frames > 0 })
            val before = colour()
            assertTrue("test video must be colourful, " + report("before"), before > 0.04f)
            inst.runOnMainSync { val p = player!!; val pos = p.currentPosition; p.setVideoEffects(listOf(LiveGradeEffect(live))); p.stop(); p.seekTo(pos); p.prepare() }   // panel opened (same as PreviewController.setEffects)
            Thread.sleep(1500)
            live.ranges = listOf(GradeRange(0, Long.MAX_VALUE, noir, 1f))                    // filter tapped
            redraw()
            val ok = waitFor(8000) { colour() < 0.02f }
            assertTrue("PAUSED + chain installed later: picture did NOT turn grey. " + report("after tap") + " before=" + before, ok)
        } finally { teardown() }
    }

    /** Same, but the chain exists from the start. */
    @Test fun b_paused_chain_from_start_then_filter_changes() {
        val live = LiveGrade().also { it.clock = { 0L } }
        setup(playing = false, withEffects = true, live = live)
        try {
            assertTrue("no first frame", waitFor(20000) { frames > 0 })
            assertTrue("colourful before: " + report("before"), colour() > 0.04f)
            live.ranges = listOf(GradeRange(0, Long.MAX_VALUE, noir, 1f))
            redraw()
            assertTrue("PAUSED + chain from start: picture did NOT turn grey. " + report("after tap"), waitFor(8000) { colour() < 0.02f })
        } finally { teardown() }
    }

    /** A playing video: the very next frames must change, nothing restarts. */
    @Test fun c_playing_filter_changes_without_restart() {
        val live = LiveGrade().also { it.clock = { 0L } }
        setup(playing = true, withEffects = true, live = live)
        try {
            assertTrue("no frames", waitFor(20000) { frames > 5 })
            assertTrue("colourful before: " + report("before"), colour() > 0.04f)
            var pos0 = 0L
            inst.runOnMainSync { pos0 = player!!.currentPosition }
            Thread.sleep(700)
            live.ranges = listOf(GradeRange(0, Long.MAX_VALUE, noir, 1f))
            assertTrue("PLAYING: picture did NOT turn grey. " + report("after"), waitFor(5000) { colour() < 0.02f })
            var pos1 = 0L
            inst.runOnMainSync { pos1 = player!!.currentPosition }
            assertTrue("video restarted from 0 (pos0=$pos0 pos1=$pos1)", pos1 > 300L || pos1 > pos0)
        } finally { teardown() }
    }

    /** Strength: amount 0.5 is between the original and the grey one. */
    @Test fun d_strength_slider_changes_picture() {
        val live = LiveGrade().also { it.clock = { 0L } }
        setup(playing = true, withEffects = true, live = live)
        try {
            assertTrue("no frames", waitFor(20000) { frames > 5 })
            val orig = colour()
            live.ranges = listOf(GradeRange(0, Long.MAX_VALUE, noir, 0.5f))
            assertTrue("half strength: " + report("half"), waitFor(5000) { colour() < orig * 0.8f && colour() > 0.01f })
            live.ranges = listOf(GradeRange(0, Long.MAX_VALUE, noir, 1f))
            assertTrue("full strength: " + report("full"), waitFor(5000) { colour() < 0.02f })
        } finally { teardown() }
    }

    // ---- ways to make a PAUSED picture draw again with the new filter (found by trying them on the emulator) ----
    private fun pausedStrategy(name: String, act: (LiveGrade) -> Unit) {
        val live = LiveGrade().also { it.clock = { 1000L } }
        setup(playing = false, withEffects = true, live = live)
        try {
            assertTrue("$name: no first frame", waitFor(20000) { frames > 0 })
            inst.runOnMainSync { player!!.seekTo(1000) }
            Thread.sleep(1500)
            assertTrue("$name: colourful before " + report("before"), colour() > 0.04f)
            live.ranges = listOf(GradeRange(0, Long.MAX_VALUE, noir, 1f))
            act(live)
            val ok = waitFor(6000) { colour() < 0.02f }
            assertTrue("STRATEGY $name FAILED " + report("after"), ok)
        } finally { teardown() }
    }
    @Test fun s1_redraw_like_the_app() = pausedStrategy("s1_redraw_like_the_app") { redraw() }
    @Test fun s2_seek_plus1() = pausedStrategy("s2_seek_plus1") { inst.runOnMainSync { player!!.seekTo(player!!.currentPosition + 1) } }
    @Test fun s3_seek_away_and_back() = pausedStrategy("s3_seek_away_and_back") {
        inst.runOnMainSync { player!!.seekTo(1400) }; Thread.sleep(500); inst.runOnMainSync { player!!.seekTo(1000) }
    }
    @Test fun s4_play_briefly() = pausedStrategy("s4_play_briefly") {
        inst.runOnMainSync { player!!.playWhenReady = true }; Thread.sleep(250); inst.runOnMainSync { player!!.playWhenReady = false }
    }
    @Test fun s5_play_briefly_then_seek_back() = pausedStrategy("s5_play_then_back") {
        inst.runOnMainSync { player!!.playWhenReady = true }; Thread.sleep(250)
        inst.runOnMainSync { player!!.playWhenReady = false; player!!.seekTo(1000) }
    }

    // ---- chain installed LATER on a paused video (what happens when the Filters panel opens) ----
    private fun laterStrategy(name: String, activate: () -> Unit) {
        val live = LiveGrade().also { it.clock = { 1000L } }
        setup(playing = false, withEffects = false, live = live)
        try {
            assertTrue("$name: no first frame", waitFor(20000) { frames > 0 })
            inst.runOnMainSync { player!!.seekTo(1000) }
            Thread.sleep(1500)
            assertTrue("$name: colourful before " + report("before"), colour() > 0.04f)
            inst.runOnMainSync { player!!.setVideoEffects(listOf(LiveGradeEffect(live))) }
            activate()
            Thread.sleep(800)
            live.ranges = listOf(GradeRange(0, Long.MAX_VALUE, noir, 1f))
            redraw()
            assertTrue("LATER-STRATEGY $name FAILED " + report("after"), waitFor(6000) { colour() < 0.02f })
        } finally { teardown() }
    }
    @Test fun l1_nothing_extra() = laterStrategy("l1_nothing_extra") { }
    @Test fun l2_seek_plus1_twice() = laterStrategy("l2_seek_plus1_twice") { redraw(); Thread.sleep(500); redraw() }
    @Test fun l3_seek_away_and_back() = laterStrategy("l3_seek_away_and_back") {
        inst.runOnMainSync { player!!.seekTo(1500) }; Thread.sleep(600); inst.runOnMainSync { player!!.seekTo(1000) }
    }
    @Test fun l4_play_briefly() = laterStrategy("l4_play_briefly") {
        inst.runOnMainSync { player!!.playWhenReady = true }; Thread.sleep(300); inst.runOnMainSync { player!!.playWhenReady = false; player!!.seekTo(1000) }
    }
    @Test fun l5_stop_prepare() = laterStrategy("l5_stop_prepare") {
        inst.runOnMainSync { val p = player!!; val pos = p.currentPosition; p.stop(); p.seekTo(pos); p.prepare() }
    }
}
