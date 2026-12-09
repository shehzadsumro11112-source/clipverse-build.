package com.clipverse.app

import android.graphics.PixelFormat
import android.media.ImageReader
import android.net.Uri
import android.os.HandlerThread
import android.os.Handler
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
    private lateinit var thread: HandlerThread
    private lateinit var reader: ImageReader
    private var player: ExoPlayer? = null
    private val noir = gradeLooks.first { it.name == "Noir Flash" }

    private fun videoUri(): Uri {
        val f = File(ctx.cacheDir, "test.mp4")
        inst.context.assets.open("test.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }

    private fun setup(playing: Boolean, withEffects: Boolean, live: LiveGrade) {
        thread = HandlerThread("img").also { it.start() }
        reader = ImageReader.newInstance(320, 240, PixelFormat.RGBA_8888, 4)
        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val p = img.planes[0]
                val b = p.buffer
                var sr = 0L; var sg = 0L; var sb = 0L; var n = 0
                var y = 20
                while (y < img.height - 20) {
                    var x = 20
                    while (x < img.width - 20) {
                        val o = y * p.rowStride + x * p.pixelStride
                        sr += b.get(o).toInt() and 255; sg += b.get(o + 1).toInt() and 255; sb += b.get(o + 2).toInt() and 255; n++
                        x += 8
                    }
                    y += 8
                }
                if (n > 0) { mean = floatArrayOf(sr / n / 255f, sg / n / 255f, sb / n / 255f); frames++ }
            } finally { img.close() }
        }, Handler(thread.looper))
        inst.runOnMainSync {
            val pl = ExoPlayer.Builder(ctx).build()
            if (withEffects) pl.setVideoEffects(listOf(LiveGradeEffect(live)))
            pl.setVideoSurface(reader.surface)
            pl.repeatMode = ExoPlayer.REPEAT_MODE_ALL
            pl.setMediaItem(MediaItem.fromUri(videoUri()))
            pl.playWhenReady = playing
            pl.prepare()
            player = pl
        }
    }

    private fun teardown() { inst.runOnMainSync { player?.release() }; reader.close(); thread.quitSafely() }

    private fun colour() = abs(mean[0] - mean[1]) + abs(mean[1] - mean[2])

    private fun waitFor(ms: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(40) }
        return cond()
    }

    /** same as PreviewController.redrawPaused(): seek to where we already are, so a paused picture is drawn again */
    private fun redraw() = inst.runOnMainSync { player?.let { it.seekTo(it.currentMediaItemIndex, it.currentPosition) } }

    private fun report(stage: String) = "$stage: frames=$frames mean=${mean.joinToString { "%.2f".format(it) }} colour=${"%.3f".format(colour())}"

    /** Exactly the editor flow: paused video, NO effect chain yet -> the Filters panel opens (chain installed) -> a filter is tapped. */
    @Test fun a_paused_chain_installed_later_then_filter_changes() {
        val live = LiveGrade().also { it.clock = { 0L } }
        setup(playing = false, withEffects = false, live = live)
        try {
            assertTrue("no first frame", waitFor(20000) { frames > 0 })
            val before = colour()
            assertTrue("test video must be colourful, " + report("before"), before > 0.04f)
            inst.runOnMainSync { player!!.setVideoEffects(listOf(LiveGradeEffect(live))) }   // panel opened
            redraw(); Thread.sleep(1500)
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
}
