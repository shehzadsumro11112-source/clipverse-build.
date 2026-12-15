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

    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        val e = android.view.MotionEvent.obtain(now, now, action, x, y, 0)
        view.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun tap(a: StudioActivity, clipId: Int) {
        val box = a.timeline.clipBox(clipId)!!
        touch(a.timeline, android.view.MotionEvent.ACTION_DOWN, box.centerX(), box.centerY())
        touch(a.timeline, android.view.MotionEvent.ACTION_UP, box.centerX(), box.centerY())
    }

    @Test
    fun tapBarSelectGroupMoveSplitDelete() {
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        File(context.filesDir, "studio/projects").deleteRecursively()
        context.getSharedPreferences("studio_settings", 0).edit().clear().commit()
        ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
            Thread.sleep(3000)
            var ids = IntArray(3)
            scenario.onActivity {
                it.project.clips.clear()
                val v = it.project.assets.first { a -> a.type == VIDEO }
                v.hasAudio = false
                val c1 = it.project.add(v, V1, 0f, 0f, 4f)
                val c2 = it.project.add(v, V1, 6f, 0f, 4f)
                val c3 = it.project.add(v, TRACK_NAMES.indexOf("V2"), 2f, 0f, 4f)
                ids = intArrayOf(c1.id, c2.id, c3.id)
                it.changed()
                it.timeline.showTrack(V1)
                it.timeline.invalidate()
            }
            Thread.sleep(1000)
            // a tap on clip 1 opens its bar at the clip
            scenario.onActivity { tap(it, ids[0]) }
            val select = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("Select")), 10000)
            assertTrue("no bar at the clip", select != null)
            Thread.sleep(800)
            shell("screencap -p /sdcard/clip_bar.png")
            select!!.click()
            Thread.sleep(800)
            // Select: tap clip 3, leave clip 2 out
            scenario.onActivity {
                assertTrue(it.timeline.picking && ids[0] in it.timeline.picked)
                tap(it, ids[2])
            }
            val group = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("✓ Group (2)")), 10000)
            assertTrue("no Group button", group != null)
            Thread.sleep(800)
            shell("screencap -p /sdcard/group_pick.png")
            group!!.click()
            Thread.sleep(800)
            scenario.onActivity {
                val c1 = it.project.clip(ids[0])!!
                val c2 = it.project.clip(ids[1])!!
                val c3 = it.project.clip(ids[2])!!
                assertTrue("not grouped", c1.group != 0 && c1.group == c3.group && c2.group == 0 && !it.timeline.picking)
                // drag clip 1 two seconds to the right with a finger
                val box = it.timeline.clipBox(c1.id)!!
                val perSec = box.width() / c1.duration
                touch(it.timeline, android.view.MotionEvent.ACTION_DOWN, box.centerX(), box.centerY())
                for (i in 1..10) touch(it.timeline, android.view.MotionEvent.ACTION_MOVE, box.centerX() + perSec * 0.2f * i, box.centerY())
                touch(it.timeline, android.view.MotionEvent.ACTION_UP, box.centerX() + perSec * 2f, box.centerY())
                report("group drag: clip 1 at ${c1.start}, clip 3 at ${c3.start}, clip 2 at ${c2.start}")
                assertTrue("clip 1 did not move", c1.start > 1f)
                assertEquals("clip 3 did not move with clip 1", c1.start + 2f, c3.start, 0.01f)
                assertEquals("clip 2 moved", 6f, c2.start, 0.01f)
                tap(it, c1.id)
            }
            val settings = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("⚙ Settings")), 10000)
            assertTrue(device.findObject(androidx.test.uiautomator.By.text("Ungroup")) != null)
            Thread.sleep(800)
            shell("screencap -p /sdcard/group_bar.png")
            settings!!.click()
            assertTrue("no settings list", device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("Colour Correction")), 10000) != null)
            Thread.sleep(800)
            shell("screencap -p /sdcard/clip_settings.png")
            shell("input keyevent 4")
            Thread.sleep(800)
            scenario.onActivity {
                val c1 = it.project.clip(ids[0])!!
                // Split at 1 s into clip 1 cuts clip 1 and clip 3 (both under the playhead), not clip 2
                it.timeline.selectedId = c1.id
                it.timeline.playhead = c1.start + 3f
                it.findViewById<View>(com.clipverse.app.R.id.toolSplit).performClick()
                assertEquals(5, it.project.clips.size)
                val halves = it.project.clips.filter { c -> Math.abs(c.start - (c1.start + 3f)) < 0.01f }
                assertTrue("split did not cut the group", halves.size == 2 && halves[0].group != 0 && halves[0].group == halves[1].group)
                // Delete takes the whole group
                it.timeline.selectedId = c1.id
                it.findViewById<View>(com.clipverse.app.R.id.btnDelete).performClick()
                assertEquals(3, it.project.clips.size)
                assertTrue(it.project.clip(ids[1]) != null && it.project.clip(ids[2]) == null)
                report("OK  tap bar, Select 1 and 3, Group, move together, Settings, split and delete together")
            }
        }
    }
}
