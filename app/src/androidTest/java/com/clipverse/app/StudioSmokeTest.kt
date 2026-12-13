package com.clipverse.app

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.studio.Exporter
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
}
