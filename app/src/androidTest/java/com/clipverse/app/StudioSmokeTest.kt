package com.clipverse.app

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import com.clipverse.app.studio.Caption
import com.clipverse.app.studio.Clip
import com.clipverse.app.studio.Exporter
import com.clipverse.app.studio.SOUND_OF_ALL
import com.clipverse.app.studio.aiMenu
import com.clipverse.app.studio.AI_MENU
import com.clipverse.app.studio.captionClips
import com.clipverse.app.studio.drawStyledText
import com.clipverse.app.studio.putCaptions
import com.clipverse.app.studio.speechScene
import com.clipverse.app.studio.textLooks
import com.clipverse.app.studio.writeSpeech
import com.clipverse.app.studio.Project
import com.clipverse.app.studio.StudioActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The Studio editor opens, draws, and writes a real video file. */
@RunWith(AndroidJUnit4::class)
class StudioSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shell(command: String) {
        val out = instrumentation.uiAutomation.executeShellCommand(command)
        FileInputStream(out.fileDescriptor).use { it.readBytes() }
        out.close()
    }

    @Test
    fun opensAndDraws() {
        ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
            Thread.sleep(6000)
            shell("screencap -p /sdcard/studio.png")
            scenario.onActivity { assertTrue(!it.isFinishing) }
        }
    }

    @Test
    fun exportsVideo() {
        val file = File(context.filesDir, "studio_test.mp4")
        file.delete()
        val project = Project()
        project.loadDemo()
        val done = CountDownLatch(1)
        var error: String? = "not finished"
        Exporter(context, project.scene(false), 1280, 720, { _, _ -> }, { e -> error = e; done.countDown() },
            0f, 2f, false, file, true).start()
        assertTrue("export timed out", done.await(10, TimeUnit.MINUTES))
        assertNull(error)
        val info = MediaMetadataRetriever()
        info.setDataSource(file.absolutePath)
        assertEquals("1280", info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH))
        assertEquals("yes", info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
        val ms = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        assertTrue("length $ms", ms in 1700..2400)
        info.release()
        file.delete()
    }

    private val captions = listOf(
        Caption("aap kaise hain", 0f, 2f, listOf(0f, 0.6f, 1.2f)),
        Caption("\u0622\u067e \u06a9\u06cc\u0633\u06d2 \u06c1\u06cc\u06ba", 2f, 4f, listOf(0f, 0.6f, 1.2f))
    )

    /** Every text style can be drawn, and each one leaves something on the picture. */
    @Test
    fun drawsEveryTextStyle() {
        for (look in textLooks().map { it.name }) {
            val picture = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
            val clip = Clip(1, -1, 0, 0f, 2f, title = "aap kaise hain", look = look, wordTimes = listOf(0f, 0.6f, 1.2f), size = 0.1f)
            drawStyledText(Canvas(picture), RectF(0f, 0f, 640f, 360f), clip, 0.7f)
            val pixels = IntArray(640 * 360)
            picture.getPixels(pixels, 0, 640, 0, 0, 640, 360)
            assertTrue("style $look drew nothing", pixels.any { it != 0 })
        }
    }

    /** A picture of Urdu and English captions in a few styles, to look at. */
    @Test
    fun drawsCaptionSamples() {
        val sheet = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFF2A4A6A.toInt())
        val urdu = "\u0622\u067e \u06a9\u06cc\u0633\u06d2 \u06c1\u06cc\u06ba"
        val styles = listOf("Yellow Pop", "Karaoke", "Hormozi", "Gold Luxe")
        for ((row, look) in styles.withIndex()) {
            for ((column, text) in listOf(urdu, "aap kaise hain").withIndex()) {
                val clip = Clip(1, -1, 0, 0f, 2f, title = text, look = look, wordTimes = listOf(0f, 0.6f, 1.2f),
                    size = 0.09f, posX = 0.25f + 0.5f * column, posY = 0.14f + 0.24f * row)
                drawStyledText(canvas, RectF(0f, 0f, 1280f, 720f), clip, 0.1f)
            }
        }
        // the same Urdu words drawn whole by Android, to compare the word order
        val whole = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        whole.color = -1
        whole.textSize = 40f
        whole.textAlign = android.graphics.Paint.Align.CENTER
        canvas.drawText(urdu, 320f, 705f, whole)
        File(context.filesDir, "samples.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun mixesSpeechForCaptions() {
        val project = Project()
        project.loadDemo()
        val file = File(context.cacheDir, "speech_test.m4a")
        val scene = speechScene(project.scene(false), SOUND_OF_ALL)
        assertTrue("demo sound is silent", writeSpeech(context, scene, 0f, 3f, file) {})
        val info = MediaMetadataRetriever()
        info.setDataSource(file.absolutePath)
        val ms = info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        assertTrue("length $ms", ms in 2700..3300)
        info.release()
        file.delete()
    }

    @Test
    fun showsCaptionsAndAiWindows() {
        // without this the "restore your last editing" question covers the picture
        File(context.filesDir, "studio/projects").deleteRecursively()
        ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
            Thread.sleep(4000)
            scenario.onActivity {
                assertTrue(it.project.putCaptions(captions, "Yellow Pop", true) >= 0)
                it.timeline.selectedId = it.project.captionClips().first().id
                it.timeline.playhead = 0.8f
                it.changed()
            }
            Thread.sleep(2000)
            shell("screencap -p /sdcard/captions.png")
            scenario.onActivity {
                it.timeline.playhead = 2.8f
                it.changed()
            }
            Thread.sleep(2000)
            shell("screencap -p /sdcard/urdu.png")
            scenario.onActivity { it.aiMenu(0) }
            Thread.sleep(2000)
            shell("screencap -p /sdcard/auto_captions.png")
            shell("input keyevent 4")
            Thread.sleep(1000)
            scenario.onActivity { it.aiMenu(AI_MENU.indexOf("Text to Speech")) }
            Thread.sleep(2000)
            shell("screencap -p /sdcard/tts.png")
        }
    }
}
