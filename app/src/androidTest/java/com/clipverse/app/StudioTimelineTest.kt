package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.studio.*
import java.io.File
import java.io.FileInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Sound on its own A track (linked), added tracks, MIX line, Color Matte and Create Still Image. */
@RunWith(AndroidJUnit4::class)
class StudioTimelineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shell(command: String) {
        val out = instrumentation.uiAutomation.executeShellCommand(command)
        FileInputStream(out.fileDescriptor).use { it.readBytes() }
        out.close()
    }

    private fun report(line: String) = File(context.filesDir, "report.txt").appendText(line + "\n")

    private fun waitFor(scenario: ActivityScenario<StudioActivity>, what: String, check: (StudioActivity) -> Boolean) {
        for (i in 0 until 150) {
            var ok = false
            scenario.onActivity { ok = check(it) }
            if (ok) return
            Thread.sleep(200)
        }
        throw AssertionError("timed out: $what")
    }

    private fun brightness(scene: Scene, time: Float): Int {
        val b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val r = Renderer(context, 320)
        r.render(Canvas(b), RectF(0f, 0f, 320f, 180f), scene, time)
        r.release()
        var sum = 0
        for (y in 20 until 160 step 10) for (x in 20 until 300 step 10) {
            val c = b.getPixel(x, y)
            sum += Color.red(c) + Color.green(c) + Color.blue(c)
        }
        return sum
    }

    @Test
    fun linkedSoundTracksMixMatteAndStill() {
        File(context.filesDir, "studio/projects").deleteRecursively()
        context.getSharedPreferences("studio_settings", 0).edit().clear().commit()
        ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
            Thread.sleep(3000)
            var videoId = -1
            scenario.onActivity {
                it.project.clips.clear()
                val v = it.project.assets.first { a -> a.type == VIDEO }
                v.hasAudio = true
                it.onDropAsset(v.id, V1, 0f)
                assertEquals(2, it.project.clips.size)
                val video = it.project.clips.first { c -> isVideoTrack(c.track) }
                val sound = it.project.clips.first { c -> !isVideoTrack(c.track) }
                report("dropped video: picture on " + TRACK_NAMES[video.track] + ", sound on " + TRACK_NAMES[sound.track] + ", link " + video.link)
                assertTrue(video.muted && video.link != 0 && video.link == sound.link && sound.track == A1)
                videoId = video.id
                // moving the picture moves its sound
                video.start = 2f
                it.timeline.selectedId = video.id
                it.changed()
                assertEquals(2f, sound.start, 0.001f)
                // Split cuts both
                it.timeline.playhead = 4f
                it.findViewById<View>(com.clipverse.app.R.id.toolSplit).performClick()
                assertEquals(4, it.project.clips.size)
                val right = it.project.clips.first { c -> isVideoTrack(c.track) && c.start == 4f }
                val rightSound = it.project.clips.first { c -> !isVideoTrack(c.track) && c.start == 4f }
                assertTrue(right.link != 0 && right.link == rightSound.link && right.link != video.link)
                // Delete takes the sound too
                it.timeline.selectedId = right.id
                it.findViewById<View>(com.clipverse.app.R.id.btnDelete).performClick()
                assertEquals(2, it.project.clips.size)
                // Unlink, then link again
                it.timeline.selectedId = video.id
                it.unlinkSelected()
                assertTrue(video.link == 0 && sound.link == 0)
                video.start = 3f
                it.changed()
                assertEquals(2f, sound.start, 0.001f)
                it.linkSelected()
                assertTrue(video.link != 0 && video.link == sound.link && sound.start == 3f)
                // Undo goes back to unlinked
                it.findViewById<View>(com.clipverse.app.R.id.toolUndo).performClick()
                assertEquals(0, it.project.clip(video.id)!!.link)
                it.findViewById<View>(com.clipverse.app.R.id.toolRedo).performClick()
                report("OK  linked sound: move, split, delete, unlink, link, undo")

                // tracks
                it.trackMenu(2)
                assertTrue(it.project.present[TRACK_NAMES.indexOf("V5")] && it.project.present[TRACK_NAMES.indexOf("A5")])
                it.trackMenu(0)
                assertTrue(it.project.present[TRACK_NAMES.indexOf("V6")])
                report("tracks shown: " + it.project.shownTracks().joinToString(" ") { t -> TRACK_NAMES[t] })

                // MIX line on the picture: from full to nothing
                val pic = it.project.clip(video.id)!!
                pic.mixKeys = listOf(Point(0f, 1f), Point(pic.duration, 0f))
                it.toggleMix()
                it.timeline.playhead = pic.start + 0.2f
                it.changed()
            }
            Thread.sleep(2000)
            shell("screencap -p /sdcard/timeline_mix.png")
            scenario.onActivity {
                val pic = it.project.clip(videoId)!!
                val scene = it.project.scene(false)
                val early = brightness(scene, pic.start + 0.1f)
                val late = brightness(scene, pic.end - 0.05f)
                report("MIX line: brightness at the start $early, at the end $late")
                assertTrue("the line does not fade the picture", late < early / 4)
                it.toggleMix()
                // Color Matte window
                it.colorMatte()
            }
            Thread.sleep(1500)
            shell("screencap -p /sdcard/matte.png")
            shell("input keyevent 4")
            Thread.sleep(800)
            var matte: Asset? = null
            var still: Asset? = null
            scenario.onActivity {
                val b = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888)
                drawMatte(Canvas(b), 192, 108, intArrayOf(Color.YELLOW, Color.BLUE), 0f)
                assertTrue(Color.red(b.getPixel(2, 54)) > 200 && Color.blue(b.getPixel(189, 54)) > 200)
                it.addPicture(b, "matte", "Color Matte") { a -> matte = a }
                it.timeline.playhead = 2.5f
                it.createStill { a -> still = a }
            }
            waitFor(scenario, "matte and still in the bin") { matte != null && still != null }
            scenario.onActivity {
                assertTrue(matte!!.type == PHOTO && still!!.type == PHOTO && still!!.name.startsWith("Still"))
                assertEquals(StudioPrefs.still(context), matte!!.duration, 0.01f)
                report("OK  tracks, MIX line, Color Matte (${matte!!.name}), Create Still Image (${still!!.name})")
            }
        }
    }
}
