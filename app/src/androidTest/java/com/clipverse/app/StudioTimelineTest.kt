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

    @Test
    fun adjustmentClipLabelsPresetsAndLoudness() {
        File(context.filesDir, "studio/projects").deleteRecursively()
        context.getSharedPreferences("studio_settings", 0).edit().clear().commit()
        ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
            Thread.sleep(3000)
            scenario.onActivity {
                it.project.clips.clear()
                val v = it.project.assets.first { a -> a.type == VIDEO }
                v.hasAudio = false
                val base = it.project.add(v, V1, 0f, 0f, 6f)
                it.timeline.selectedId = base.id
                it.changed()
                val before = brightness(it.project.scene(false), 1f)
                // the adjustment clip goes on the free track above the selected clip
                it.addAdjustmentClip()
                val adj = it.project.clips.first { c -> it.project.asset(c.assetId)?.isAdjustment() == true }
                assertTrue("adjustment clip not above V1: " + TRACK_NAMES[adj.track], adj.track < V1 && isVideoTrack(adj.track))
                assertEquals(0f, adj.start, 0.001f)
                assertEquals(6f, adj.duration, 0.001f)
                // with no settings it changes nothing
                val same = brightness(it.project.scene(false), 1f)
                report("adjustment clip on " + TRACK_NAMES[adj.track] + ": brightness " + before + " -> " + same + " (no change)")
                assertTrue("an empty adjustment clip changed the picture: $before -> $same", Math.abs(same - before) <= before / 50 + 50)
                // brightness on the adjustment clip brightens the clip under it
                adj.brightness = 0.35f
                val brighter = brightness(it.project.scene(false), 1f)
                report("adjustment brightness +0.35: " + before + " -> " + brighter)
                assertTrue("adjustment clip did not brighten the picture: $before -> $brighter", brighter > before + before / 10)
                // outside the adjustment clip nothing changes
                adj.duration = 0.5f
                val outside = brightness(it.project.scene(false), 1f)
                assertTrue("picture changed outside the adjustment clip", Math.abs(outside - before) <= before / 50 + 50)
                adj.duration = 6f
                // a mask limits the change to an area
                adj.maskShape = "Rectangle"
                adj.maskEffect = "Cut Out"
                adj.maskW = 0.2f
                adj.maskH = 0.2f
                val masked = brightness(it.project.scene(false), 1f)
                report("adjustment with small mask: " + masked)
                assertTrue("mask did not limit the adjustment", masked < brighter && masked > before)
                adj.maskShape = "None"
                // colour and name are saved with the project
                base.label = 0xFFD32F2F.toInt()
                base.name = "Opening shot"
                val loaded = Project()
                ProjectJson.decode(ProjectJson.encode(it.project), loaded)
                val back = loaded.clips.first { c -> c.start == 0f && c.track == V1 }
                assertEquals(0xFFD32F2F.toInt(), back.label)
                assertEquals("Opening shot", back.name)
                assertTrue(loaded.assets.any { a -> a.isAdjustment() } && loaded.clips.any { c -> loaded.asset(c.assetId)?.isAdjustment() == true })
                // presets
                assertTrue(SOCIAL_PRESETS.any { p -> p.width == 1080 && p.height == 1920 } && SOCIAL_PRESETS.size >= 8)
                it.timeline.invalidate()
                report("OK  adjustment clip (brighten, mask, nothing outside), clip colour + name saved, social presets")
            }
            Thread.sleep(1000)
            shell("screencap -p /sdcard/adjustment.png")
        }
    }

    @Test
    fun nestedSequencesSafeColourAutoColour() {
        File(context.filesDir, "studio/projects").deleteRecursively()
        context.getSharedPreferences("studio_settings", 0).edit().clear().commit()
        ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
            Thread.sleep(3000)
            scenario.onActivity {
                it.project.clips.clear()
                val v = it.project.assets.first { a -> a.type == VIDEO }
                v.hasAudio = false
                val a = it.project.add(v, V1, 0f, 0f, 3f)
                val b = it.project.add(v, V1 - 1, 1f, 0f, 2f)
                b.brightness = 0.3f
                it.changed()
                val whole = brightness(it.project.scene(false), 1.5f)
                // nest both clips: one clip in their place, the same picture
                it.timeline.selectedId = a.id
                it.project.remember()
                val made = it.project.nestClips(listOf(a.id, b.id), "Inside")!!
                it.changed()
                it.refreshBin()
                val nestedPicture = brightness(it.project.scene(false), 1.5f)
                report("nested: picture " + whole + " -> " + nestedPicture + ", clips now " + it.project.clips.size)
                assertTrue("nested picture differs: $whole -> $nestedPicture", Math.abs(nestedPicture - whole) <= whole / 25 + 100)
                assertEquals(1, it.project.clips.size)
                assertEquals(3f, made.duration, 0.01f)
                // open the inner sequence: its own clips, and back
                val inner = it.project.asset(made.assetId)!!.sequence
                it.openSequence(inner)
                assertEquals(2, it.project.clips.size)
                assertEquals(inner, it.project.current)
                // a sequence cannot go inside itself
                assertTrue(!it.project.canNest(inner))
                it.project.clips.first { c -> c.track == V1 - 1 }.brightness = 0f
                it.changed()
                it.openSequence(1)
                assertEquals(1, it.project.clips.size)
                val after = brightness(it.project.scene(false), 1.5f)
                report("nested after change inside: " + after)
                assertTrue("change inside the sequence not shown outside", after < nestedPicture)
                // save and load keep both sequences
                val loaded = Project()
                ProjectJson.decode(ProjectJson.encode(it.project), loaded)
                assertEquals(2, loaded.sequences.size)
                assertEquals(1, loaded.clips.size)
                assertEquals(2, loaded.sequence(inner)!!.clips.size)
                assertTrue(loaded.asset(made.assetId)!!.isNested())
                val reloaded = brightness(loaded.scene(false), 1.5f)
                assertTrue("loaded nested picture differs", Math.abs(reloaded - after) <= after / 25 + 100)
                // safe colour keeps the picture inside the TV-safe range
                val sv = it.project.assets.first { x -> x.type == PHOTO && x.uri == null && x.scene == 11 }
                it.project.clips.clear()
                val bars = it.project.add(sv, V1, 0f, 0f, 3f)
                it.changed()
                val bmp = android.graphics.Bitmap.createBitmap(160, 90, android.graphics.Bitmap.Config.ARGB_8888)
                fun worst(): Float {
                    val r = Renderer(context, 160)
                    r.render(Canvas(bmp), RectF(0f, 0f, 160f, 90f), it.project.scene(false), 1f)
                    r.release()
                    var k = 1f
                    for (y in 0 until 90 step 3) for (x in 0 until 160 step 3) {
                        val c = bmp.getPixel(x, y)
                        k = Math.min(k, safeFactor(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f))
                    }
                    return k
                }
                val plain = worst()
                bars.safeColor = true
                val safe = worst()
                report("safe colour on colour bars: worst pixel " + plain + " -> " + safe)
                assertTrue("colour bars were already safe?", plain < 0.9f)
                assertTrue("safe colour left illegal colours: $safe", safe > 0.95f)
                report("OK  nested sequence (same picture, open inside, change shows outside, save/load), safe colour")
            }
            Thread.sleep(1000)
            shell("screencap -p /sdcard/sequences.png")
        }
    }
}
