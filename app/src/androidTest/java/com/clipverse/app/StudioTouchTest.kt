package com.clipverse.app

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.studio.*
import java.io.File
import java.io.FileInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Moving and sizing with fingers and buttons, portrait, and the video picker, on the phone (emulator). */
@RunWith(AndroidJUnit4::class)
class StudioTouchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shell(command: String) {
        val out = instrumentation.uiAutomation.executeShellCommand(command)
        FileInputStream(out.fileDescriptor).use { it.readBytes() }
        out.close()
    }

    private fun report(line: String) = File(context.filesDir, "report.txt").appendText(line + "\n")

    /** A green screen with a red button right of and below the middle. */
    private fun greenScreen(): Uri {
        val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.GREEN)
        val p = Paint()
        p.color = Color.RED
        c.drawRect(768f, 468f, 1024f, 540f, p)    // 0.6..0.8 x 0.65..0.75
        return save(b, "touch_button.png")
    }

    private fun blue(): Uri {
        val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        b.eraseColor(Color.BLUE)
        return save(b, "touch_back.png")
    }

    private fun save(b: Bitmap, name: String): Uri {
        val file = File(context.filesDir, name)
        file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    private fun waitFor(scenario: ActivityScenario<StudioActivity>, what: String, check: (StudioActivity) -> Boolean) {
        for (i in 0 until 150) {
            var ok = false
            scenario.onActivity { ok = check(it) }
            if (ok) return
            Thread.sleep(200)
        }
        throw AssertionError("timed out: $what")
    }

    private fun preview(a: StudioActivity) = a.findViewById<PreviewView>(com.clipverse.app.R.id.recorder)

    /** The picture area inside the preview, in the view's pixels: left, top, width, height. */
    private fun frame(a: StudioActivity): FloatArray {
        val v = preview(a)
        var w = v.width.toFloat()
        var h = w / a.project.aspect
        if (h > v.height) {
            h = v.height.toFloat()
            w = h * a.project.aspect
        }
        return floatArrayOf((v.width - w) / 2, (v.height - h) / 2, w, h)
    }

    private fun send(view: View, down: Long, action: Int, vararg at: Pair<Float, Float>) {
        val properties = Array(at.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(at.size) { i -> MotionEvent.PointerCoords().apply { x = at[i].first; y = at[i].second; pressure = 1f; size = 1f } }
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.size, properties, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun tap(a: StudioActivity, id: Int) {
        val view = a.findViewById<View>(id)
        val down = SystemClock.uptimeMillis()
        send(view, down, MotionEvent.ACTION_DOWN, Pair(2f, 2f))
        send(view, down, MotionEvent.ACTION_UP, Pair(2f, 2f))
    }

    @Test
    fun movesSizesAndTurnsThePhone() {
        File(context.filesDir, "studio/projects").deleteRecursively()
        context.getSharedPreferences("studio", 0).edit().clear().commit()
        val button = greenScreen()
        val back = blue()
        var id = -1
        try {
            ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
                Thread.sleep(3000)
                scenario.onActivity {
                    it.project.clips.clear()
                    val under = it.project.addAsset("back", PHOTO, 8f, 6)
                    under.uri = back.toString()
                    val over = it.project.addAsset("button", PHOTO, 8f, 6)
                    over.uri = button.toString()
                    it.project.add(under, V1, 0f)
                    val layer = it.project.add(over, TRACK_NAMES.indexOf("V3"), 0f)
                    layer.key = "Chroma"
                    layer.keyColor = Color.GREEN
                    id = layer.id
                    it.timeline.selectedId = id
                    it.timeline.playhead = 1f
                    it.changed()
                }
                waitFor(scenario, "box of the button") { a -> preview(a).boxes.any { it.id == id && it.box.width() < 0.5f } }
                scenario.onActivity {
                    val box = preview(it).boxes.first { b -> b.id == id }.box
                    report("button box $box")
                    assertTrue("$box", box.left in 0.57f..0.62f && box.right in 0.78f..0.83f && box.top in 0.62f..0.67f && box.bottom in 0.73f..0.78f)
                }

                // one finger drags it
                scenario.onActivity {
                    val f = frame(it)
                    val v = preview(it)
                    val x = f[0] + f[2] * 0.7f
                    val y = f[1] + f[3] * 0.7f
                    val down = SystemClock.uptimeMillis()
                    send(v, down, MotionEvent.ACTION_DOWN, Pair(x, y))
                    send(v, down, MotionEvent.ACTION_MOVE, Pair(x - f[2] * 0.1f, y))
                    send(v, down, MotionEvent.ACTION_MOVE, Pair(x - f[2] * 0.4f, y - f[3] * 0.4f))
                    send(v, down, MotionEvent.ACTION_UP, Pair(x - f[2] * 0.4f, y - f[3] * 0.4f))
                    val clip = it.project.clip(id)!!
                    report("after drag x=${clip.x} y=${clip.y}")
                    assertEquals(-0.4f, clip.x, 0.01f)
                    assertEquals(-0.4f, clip.y, 0.01f)
                }
                waitFor(scenario, "box follows") { a -> preview(a).boxes.any { it.id == id && it.box.centerX() in 0.27f..0.33f } }

                // two fingers make it bigger, and it stays where it is
                scenario.onActivity {
                    val f = frame(it)
                    val v = preview(it)
                    val x = f[0] + f[2] * 0.3f
                    val y = f[1] + f[3] * 0.3f
                    val s = f[2] * 0.05f
                    val down = SystemClock.uptimeMillis()
                    val second = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                    val secondUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                    send(v, down, MotionEvent.ACTION_DOWN, Pair(x - s, y))
                    send(v, down, second, Pair(x - s, y), Pair(x + s, y))
                    send(v, down, MotionEvent.ACTION_MOVE, Pair(x - 2 * s, y), Pair(x + 2 * s, y))
                    send(v, down, secondUp, Pair(x - 2 * s, y), Pair(x + 2 * s, y))
                    send(v, down, MotionEvent.ACTION_UP, Pair(x - 2 * s, y))
                    val clip = it.project.clip(id)!!
                    report("after pinch scale=${clip.scale} rotation=${clip.rotation}")
                    assertEquals(2f, clip.scale, 0.05f)
                    assertEquals(0f, clip.rotation, 0.5f)
                }
                waitFor(scenario, "bigger box") { a -> preview(a).boxes.any { it.id == id && it.box.width() > 0.35f && it.box.centerX() in 0.27f..0.33f } }
                shell("screencap -p /sdcard/touch.png")

                // undo takes back one gesture at a time
                scenario.onActivity {
                    it.findViewById<View>(com.clipverse.app.R.id.toolUndo).performClick()
                    assertEquals(1f, it.project.clips.first { c -> c.id == id }.scale, 0.01f)
                    it.timeline.selectedId = id
                    it.changed()
                }

                // the big screen with buttons
                scenario.onActivity { it.findViewById<View>(com.clipverse.app.R.id.tbSize).performClick() }
                waitFor(scenario, "big preview") { a -> preview(a).boxes.any { it.id == id } && a.findViewById<View>(com.clipverse.app.R.id.placeBar).isShown }
                Thread.sleep(800)
                scenario.onActivity {
                    tap(it, com.clipverse.app.R.id.placeBigger)
                    tap(it, com.clipverse.app.R.id.placeRight)
                }
                Thread.sleep(800)
                scenario.onActivity {
                    val clip = it.project.clip(id)!!
                    report("after buttons scale=${clip.scale} x=${clip.x}")
                    assertEquals(1.05f, clip.scale, 0.01f)
                    assertTrue("x ${clip.x}", clip.x > -0.405f)
                    val from = clip.track
                    it.findViewById<View>(com.clipverse.app.R.id.placeBack).performClick()
                    assertEquals(from + 1, it.project.clip(id)!!.track)
                    it.findViewById<View>(com.clipverse.app.R.id.placeFront).performClick()
                    assertEquals(from, it.project.clip(id)!!.track)
                }
                Thread.sleep(800)
                shell("screencap -p /sdcard/big.png")
                scenario.onActivity { it.findViewById<View>(com.clipverse.app.R.id.placeDone).performClick() }

                // movie looks really change the picture
                for (name in MOVIE_LOOKS) {
                    val px = IntArray(64 * 36) { Color.rgb(60, 150, 90) }
                    StudioLooks.apply(name, 1f, px, 64, 36)
                    assertTrue(name, px[64 * 18 + 32] != Color.rgb(60, 150, 90))
                }
                scenario.onActivity {
                    it.openGroups.add("Movie")
                    it.showEffects()
                }

                // portrait, and back
                scenario.onActivity { it.findViewById<View>(com.clipverse.app.R.id.menuRotate).performClick() }
                waitFor(scenario, "portrait") { a ->
                    a.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
                        a.findViewById<View>(com.clipverse.app.R.id.screenTabs) != null && preview(a).boxes.any { it.id == id }
                }
                Thread.sleep(2000)
                shell("screencap -p /sdcard/portrait.png")
                scenario.onActivity {
                    assertEquals(2, it.project.clips.size)
                    assertEquals(id, it.timeline.selectedId)
                    // fingers work the same way upright
                    val f = frame(it)
                    val v = preview(it)
                    val box = v.boxes.first { b -> b.id == id }.box
                    val before = it.project.clip(id)!!.y
                    val x = f[0] + f[2] * box.centerX()
                    val y = f[1] + f[3] * box.centerY()
                    val down = SystemClock.uptimeMillis()
                    send(v, down, MotionEvent.ACTION_DOWN, Pair(x, y))
                    send(v, down, MotionEvent.ACTION_MOVE, Pair(x, y + f[3] * 0.2f))
                    send(v, down, MotionEvent.ACTION_UP, Pair(x, y + f[3] * 0.2f))
                    assertEquals(before + 0.2f, it.project.clip(id)!!.y, 0.02f)
                    it.findViewById<View>(com.clipverse.app.R.id.tabEffects).performClick()
                }
                Thread.sleep(1500)
                shell("screencap -p /sdcard/portrait_effects.png")
                scenario.onActivity {
                    it.findViewById<View>(com.clipverse.app.R.id.screenPlayer).performClick()
                    assertTrue(it.findViewById<View>(com.clipverse.app.R.id.player).isShown)
                    it.findViewById<View>(com.clipverse.app.R.id.screenRecorder).performClick()
                    it.findViewById<View>(com.clipverse.app.R.id.tbSize).performClick()
                }
                Thread.sleep(1500)
                shell("screencap -p /sdcard/portrait_big.png")
                scenario.onActivity {
                    it.findViewById<View>(com.clipverse.app.R.id.placeDone).performClick()
                    it.findViewById<View>(com.clipverse.app.R.id.menuRotate).performClick()
                }
                waitFor(scenario, "landscape again") { a ->
                    a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                        a.findViewById<View>(com.clipverse.app.R.id.screenTabs) == null && preview(a).boxes.any { it.id == id }
                }

                // what the picker returns is imported and laid on top
                scenario.onActivity {
                    val data = Intent().putParcelableArrayListExtra(StudioPickerActivity.PICKED, arrayListOf(greenScreen()))
                    it.galleryResult(true, Activity.RESULT_OK, data)
                }
                waitFor(scenario, "layer added") { a -> a.project.clips.size == 3 }
                scenario.onActivity {
                    val added = it.project.clips.maxByOrNull { c -> c.id }!!
                    report("picked layer on " + TRACK_NAMES[added.track] + " scale " + added.scale)
                    assertTrue(added.track < V1)
                    assertEquals(0.5f, added.scale, 0.001f)
                }
            }
        } finally {
            context.getSharedPreferences("studio", 0).edit().clear().commit()
        }
    }

    /** Landscape with the phone's 3 buttons at the side: pick a video with real taps and press Add. */
    @Test
    fun pickerAddWorksInLandscape() {
        val device = androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        shell("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton")
        Thread.sleep(3000)
        // a real 3 second video in the phone's gallery
        val source = Project()
        source.add(source.addAsset("pictures", VIDEO, 3f, 1), V1, 0f)
        val file = File(context.filesDir, "picker_source.mp4")
        val done = java.util.concurrent.CountDownLatch(1)
        Exporter(context, source.scene(false), 640, 360, { _, _ -> }, { _ -> done.countDown() }, 0f, 3f, false, file, true).start()
        assertTrue(done.await(8, java.util.concurrent.TimeUnit.MINUTES) && file.length() > 0)
        val values = ContentValues()
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "picker_land_${System.currentTimeMillis()}.mp4")
        values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/ClipVerseTest")
        val video = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(video)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        // the phone reads the video's length a little later; the picker shows that length on the tile
        for (i in 0 until 120) {
            var length = 0L
            context.contentResolver.query(video, arrayOf(MediaStore.Video.Media.DURATION), null, null, null)?.use { c ->
                if (c.moveToFirst()) length = c.getLong(0)
            }
            if (length > 0) break
            Thread.sleep(500)
        }
        try {
            ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
                Thread.sleep(3000)
                var before = 0
                scenario.onActivity {
                    before = it.project.clips.size
                    it.findViewById<View>(com.clipverse.app.R.id.tbLayer).performClick()
                }
                val until = androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile("00:0[2-4]")))
                val tile = device.wait(until, 40000)
                assertNotNull("the video is not in the picker", tile)
                tile!!.click()
                val add = device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("Add (1)")), 10000)
                assertNotNull("no Add (1) button", add)
                Thread.sleep(1000)
                shell("screencap -p /sdcard/picker_land.png")
                report("picker Add at ${add!!.visibleBounds} on a ${device.displayWidth}x${device.displayHeight} screen")
                // a real tap on the screen, the same as a finger
                device.click(add.visibleBounds.centerX(), add.visibleBounds.centerY())
                waitFor(scenario, "video added from the picker") { a ->
                    a.project.clips.size > before && a.project.clips.any { c -> a.project.asset(c.assetId)?.uri == video.toString() }
                }
                report("OK  picker Add in landscape with 3-button navigation")
            }
        } finally {
            context.contentResolver.delete(video, null, null)
            shell("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural")
            Thread.sleep(2000)
        }
    }

    @Test
    fun pickerShowsTheVideos() {
        val values = ContentValues()
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "picker_test.png")
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        assertNotNull(uri)
        context.contentResolver.openOutputStream(uri!!)!!.use { out ->
            val b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.RED)
            b.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        ActivityScenario.launch<StudioPickerActivity>(Intent(context, StudioPickerActivity::class.java)).use { scenario ->
            Thread.sleep(5000)
            shell("screencap -p /sdcard/picker.png")
            scenario.onActivity { assertTrue(!it.isFinishing) }
        }
        context.contentResolver.delete(uri, null, null)
    }
}
