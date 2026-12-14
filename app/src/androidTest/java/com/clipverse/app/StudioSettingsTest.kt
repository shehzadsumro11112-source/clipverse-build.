package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.studio.*
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** ClipVerse Studio settings, the T1 title track and Hollywood VFX import, on the emulator. */
@RunWith(AndroidJUnit4::class)
class StudioSettingsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shell(command: String) {
        val out = instrumentation.uiAutomation.executeShellCommand(command)
        FileInputStream(out.fileDescriptor).use { it.readBytes() }
        out.close()
    }

    private fun report(line: String) = File(context.filesDir, "report.txt").appendText(line + "\n")

    private fun waitFor(scenario: ActivityScenario<StudioActivity>, what: String, check: (StudioActivity) -> Boolean) {
        for (i in 0 until 200) {
            var ok = false
            scenario.onActivity { ok = check(it) }
            if (ok) return
            Thread.sleep(200)
        }
        throw AssertionError("timed out: $what")
    }

    private fun png(name: String, back: Int, spot: Int): File {
        val b = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(back)
        val p = Paint()
        p.color = spot
        c.drawCircle(320f, 180f, 80f, p)
        val f = File(context.filesDir, name)
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    /** A project saved with an older track layout, written by hand the way that version wrote it. */
    private fun oldJson(count: Int, videoTrack: String, titleTrack: String, lockedTrack: String): String {
        val p = Project()
        val video = p.addAsset("clip", VIDEO, 5f, 1)
        p.add(video, V1, 0f)
        p.clips.add(Clip(p.newClipId(), -1, TRACK_NAMES.indexOf(titleTrack), 0f, 2f, title = "Hello", titleStyle = "Center Title"))
        val json = JSONObject(ProjectJson.encode(p))
        val names = oldTrackNames(count)
        json.put("tracks", count)
        json.remove("present")
        val clips = json.getJSONArray("clips")
        clips.getJSONObject(0).put("track", names.indexOf(videoTrack))
        clips.getJSONObject(1).put("track", names.indexOf(titleTrack))
        val hidden = org.json.JSONArray()
        val locked = org.json.JSONArray()
        for (n in names) {
            hidden.put(false)
            locked.put(n == lockedTrack)
        }
        json.put("hidden", hidden)
        json.put("locked", locked)
        val audio = count - names.count { it.startsWith("V") || it.startsWith("T") }
        for (key in listOf("volume", "pan")) json.put(key, org.json.JSONArray().also { a -> repeat(audio) { a.put(if (key == "volume") 1.0 else 0.0) } })
        json.put("muted", org.json.JSONArray().also { a -> repeat(audio) { a.put(false) } })
        return json.toString()
    }

    @Test
    fun oldProjectsKeepTheirTracks() {
        for ((count, title) in listOf(Pair(8, "V4"), Pair(9, "T1"), Pair(5, "V3"))) {
            val loaded = Project()
            ProjectJson.decode(oldJson(count, "V1", title, "V1"), loaded)
            val tracks = loaded.clips.map { TRACK_NAMES[it.track] }.sorted()
            report("old project ($count tracks) now: $tracks, V1 locked=${loaded.locked[V1]}")
            assertEquals(listOf(title, "V1").sorted(), tracks)
            assertTrue(loaded.locked[V1] && !loaded.locked[T1] && loaded.shownTracks().size == 9)
            // and saving and opening again keeps the places
            val again = Project()
            ProjectJson.decode(ProjectJson.encode(loaded), again)
            assertEquals(tracks, again.clips.map { TRACK_NAMES[it.track] }.sorted())
        }
        // an added track is saved too
        val p = Project()
        p.addTracks(true, true)
        val back = Project()
        ProjectJson.decode(ProjectJson.encode(p), back)
        assertTrue(back.present[TRACK_NAMES.indexOf("V5")] && back.present[TRACK_NAMES.indexOf("A5")] && back.shownTracks().size == 11)
        report("OK  old projects keep their tracks; added tracks are saved")
    }

    @Test
    fun urduCaptionsPopInNastaleeq() {
        Fonts.init(context)
        val urdu = "\u06c1\u0645 \u063a\u0631\u06cc\u0628 \u0644\u0648\u06af \u06c1\u06cc\u06ba"   // ہم غریب لوگ ہیں
        val nastaleeq = Fonts.special(NASTALEEQ, false)
        assertTrue("Nastaleeq font did not load", nastaleeq != null)
        val p = Paint()
        p.textSize = 60f
        val plainWidth = p.measureText(urdu)
        p.typeface = nastaleeq
        assertTrue("Nastaleeq draws like the normal font", Math.abs(p.measureText(urdu) - plainWidth) > 3f)

        // a font file from the phone (here: a copy of the Nastaleeq font) and a file that is not a font
        val fontFile = File(context.filesDir, "Jameel Test.ttf")
        context.assets.open("fonts/NotoNastaliqUrdu.ttf").use { input -> fontFile.outputStream().use { input.copyTo(it) } }
        val imported = Fonts.import(context, Uri.fromFile(fontFile))
        report("imported font: $imported")
        assertEquals(FONT_FILE + "Jameel Test", imported)
        assertTrue(Fonts.special(imported!!, false) != null && Fonts.all(context).contains(imported))
        assertEquals(null, Fonts.import(context, Uri.fromFile(png("not_a_font.png", Color.RED, Color.BLUE))))

        // captions: Nastaleeq with the spoken word growing, and the same with colour only
        val sheet = Bitmap.createBitmap(1080, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFF1E2B44.toInt())
        val times = listOf(0f, 0.5f, 1f, 1.5f)
        fun caption(font: String, pop: Boolean, look: String, y: Float) =
            Clip(1, -1, T1, 0f, 2f, title = urdu, look = look, wordTimes = times, size = 0.07f, posY = y, font = font, pop = pop)
        val rows = listOf(
            caption(NASTALEEQ, true, "Yellow Pop", 0.12f), caption(NASTALEEQ, true, "Yellow Pop", 0.3f),
            caption(NASTALEEQ, false, "Karaoke", 0.5f), caption(imported, true, "Gold Luxe", 0.7f), caption("Sans", true, "Hormozi", 0.88f))
        val at = listOf(0.2f, 0.7f, 0.7f, 1.2f, 1.7f)
        for ((i, clip) in rows.withIndex()) drawStyledText(canvas, RectF(0f, 0f, 1080f, 900f), clip, at[i])
        File(context.filesDir, "nastaleeq.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // the popping word really changes the picture
        fun picture(clip: Clip, time: Float): IntArray {
            val b = Bitmap.createBitmap(540, 300, Bitmap.Config.ARGB_8888)
            drawStyledText(Canvas(b), RectF(0f, 0f, 540f, 300f), clip.copy(posY = 0.5f), time)
            return IntArray(540 * 300).also { b.getPixels(it, 0, 540, 0, 0, 540, 300) }
        }
        val first = picture(rows[0], 0.3f)
        val second = picture(rows[0], 0.8f)
        val noPop = picture(rows[0].copy(pop = false), 0.3f)
        assertTrue("pop does not move", !first.contentEquals(second))
        assertTrue("pop looks like colour", !first.contentEquals(noPop))
        report("OK  Nastaleeq font, font import, popping captions")
    }

    @Test
    fun settingsTitleTrackAndVfx() {
        context.getSharedPreferences("studio_settings", 0).edit().clear().commit()
        try {
            ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
                Thread.sleep(3000)
                // User Settings › Duration
                StudioPrefs.set(context, "still", 7f)
                StudioPrefs.set(context, "title", 5f)
                scenario.onActivity {
                    it.project.clips.clear()
                    it.project.add(it.project.assets.first { a -> a.type == VIDEO }, V1, 0f)
                    it.timeline.playhead = 0.5f
                    it.addTitle("Center Title")
                    val title = it.project.clips.last()
                    report("new title on " + TRACK_NAMES[title.track] + ", " + title.duration + " s")
                    assertEquals(T1, title.track)
                    assertEquals(5f, title.duration, 0.01f)
                    it.importFile(Uri.fromFile(png("still.png", Color.YELLOW, Color.BLUE)), "still test")
                }
                waitFor(scenario, "photo import") { a -> a.project.assets.any { it.name == "still test" } }
                scenario.onActivity {
                    val d = it.project.assets.first { a -> a.name == "still test" }.duration
                    report("photo duration with the setting: $d s")
                    assertEquals(7f, d, 0.01f)
                }

                // Hollywood VFX: green screen is keyed with its own green, black background is blended with Screen
                val green = png("vfx_green.png", Color.rgb(20, 200, 40), Color.RED)
                val black = png("vfx_black.png", Color.BLACK, Color.rgb(255, 160, 40))
                scenario.onActivity { it.addVfx(listOf(Uri.fromFile(green)), 1, 0f) }
                waitFor(scenario, "green VFX") { a -> a.project.clips.any { it.key == "Chroma" } }
                scenario.onActivity { it.addVfx(listOf(Uri.fromFile(black)), 0, 0f) }
                waitFor(scenario, "black VFX") { a -> a.project.clips.any { it.blend == "Screen" } }
                scenario.onActivity {
                    val keyed = it.project.clips.first { c -> c.key == "Chroma" }
                    val screen = it.project.clips.first { c -> c.blend == "Screen" }
                    report("VFX green on " + TRACK_NAMES[keyed.track] + " key " + Integer.toHexString(keyed.keyColor) +
                        ", black on " + TRACK_NAMES[screen.track])
                    assertTrue(Color.green(keyed.keyColor) > 180 && Color.red(keyed.keyColor) < 50)
                    assertTrue(keyed.scale == 1f && screen.scale == 1f && keyed.track in 1 until V1 && screen.track in 1 until V1 && it.project.present[keyed.track] && it.project.present[screen.track])
                    it.timeline.playhead = 1f
                    it.changed()
                }
                Thread.sleep(2500)
                shell("screencap -p /sdcard/vfx.png")

                // Project Settings › Frame rate reaches the export
                var project: Project? = null
                scenario.onActivity {
                    it.project.fps = 24
                    project = it.project
                }
                val out = File(context.filesDir, "fps24.mp4")
                val done = CountDownLatch(1)
                var error: String? = "not finished"
                Exporter(context, project!!.scene(false), 320, 180, { _, _ -> }, { e -> error = e; done.countDown() },
                    0f, 2f, false, out, false, project!!.fps).start()
                assertTrue(done.await(5, TimeUnit.MINUTES))
                assertEquals(null, error)
                val ex = MediaExtractor()
                ex.setDataSource(out.absolutePath)
                var frames = 0
                for (i in 0 until ex.trackCount) if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")) {
                    ex.selectTrack(i)
                    while (ex.sampleTime >= 0) {
                        frames++
                        ex.advance()
                    }
                }
                ex.release()
                report("2 s export at 24 fps: $frames frames")
                assertTrue("$frames", frames in 46..50)

                // the settings windows
                scenario.onActivity { it.settingsMenu(1) }
                Thread.sleep(1200)
                shell("screencap -p /sdcard/settings.png")
                shell("input keyevent 4")
                Thread.sleep(800)
                report("OK  settings, T1 title track, Hollywood VFX, frame rate")
            }
        } finally {
            context.getSharedPreferences("studio_settings", 0).edit().clear().commit()
        }
    }
}
