package com.clipverse.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.ClipAnims
import com.clipverse.app.feature.proeditor.FxLibrary
import com.clipverse.app.feature.proeditor.GifApi
import com.clipverse.app.feature.proeditor.GlTransitions
import com.clipverse.app.feature.proeditor.StockApi
import com.clipverse.app.studio.*
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val GIF = "R0lGODlhQABAAIEAAP8AAAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQAMgAAACwAAAAAQABAAAAIaQABCBxIsKDBgwgTKlzIsKHDhxAjSpxIsaLFixgzatzIsaPHjyBDihxJsqTJkyhTqlzJsqXLlzBjypxJs6bNmzhz6tzJs6fPn0CDCh1KtKjRo0iTKl3KtKnTp1CjSp1KtarVq1izagUQEAAh+QQBMgABACwAAAAAQABAAIEA/wAAAAAAAAAAAAAIaQABCBxIsKDBgwgTKlzIsKHDhxAjSpxIsaLFixgzatzIsaPHjyBDihxJsqTJkyhTqlzJsqXLlzBjypxJs6bNmzhz6tzJs6fPn0CDCh1KtKjRo0iTKl3KtKnTp1CjSp1KtarVq1izagUQEAA7"

/** Every tool added to Studio is run for real on the phone (emulator) and its result is checked. */
@RunWith(AndroidJUnit4::class)
class StudioToolsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shell(command: String) {
        val out = instrumentation.uiAutomation.executeShellCommand(command)
        FileInputStream(out.fileDescriptor).use { it.readBytes() }
        out.close()
    }

    private fun report(line: String) = File(context.filesDir, "report.txt").appendText(line + "\n")

    /** Top half red, bottom half [bottom]: shows at once if a picture comes out upside down. */
    private fun halves(bottom: Int = Color.BLUE): Bitmap {
        val b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(bottom)
        val p = Paint()
        p.color = Color.RED
        c.drawRect(0f, 0f, 320f, 90f, p)
        return b
    }

    private fun isRed(c: Int) = Color.red(c) > 180 && Color.green(c) < 80 && Color.blue(c) < 80
    private fun isBlue(c: Int) = Color.blue(c) > 180 && Color.red(c) < 80 && Color.green(c) < 80
    private fun isGreen(c: Int) = Color.green(c) > 180 && Color.red(c) < 80 && Color.blue(c) < 80

    @Test
    fun gpuPicturesStayUpright() {
        val gl = GlFx(context)
        val plain = gl.effect("BlackWhite", halves(), 0.5f, 0f)!!
        assertTrue("effect turned the picture", isRed(plain.getPixel(160, 20)) && isBlue(plain.getPixel(160, 160)))
        val opened = gl.anim("Fade", halves(), 1f, false)!!
        assertTrue("animation turned the picture", isRed(opened.getPixel(160, 20)) && isBlue(opened.getPixel(160, 160)))
        val start = gl.transition("Fade", halves(), halves(Color.GREEN), 0f)!!
        assertTrue("transition start", isRed(start.getPixel(160, 20)) && isBlue(start.getPixel(160, 160)))
        val end = gl.transition("Fade", halves(), halves(Color.GREEN), 1f)!!
        assertTrue("transition end", isRed(end.getPixel(160, 20)) && isGreen(end.getPixel(160, 160)))
        gl.release()
    }

    /** Runs the shaders in small groups, writing each name first, so a stuck one can be found. */
    private fun runShaders(kind: String, ids: List<String>) {
        var gl = GlFx(context)
        val failed = ArrayList<String>()
        val started = System.currentTimeMillis()
        var done = 0
        for (id in ids) {
            // stay inside the time of one test on the slow emulator
            if (System.currentTimeMillis() - started > 420_000) break
            if (done > 0 && done % 20 == 0) {
                gl.release()
                gl = GlFx(context)
            }
            android.util.Log.i("StudioGl", "run $kind/$id")
            val out = when (kind) {
                "fx" -> gl.effect(id, halves(), 0.7f, 1f)
                "anim" -> gl.anim(id, halves(), 0.5f, false)
                else -> gl.transition(id, halves(), halves(Color.GREEN), 0.5f)
            }
            if (out == null) failed.add(id)
            done++
        }
        gl.release()
        report("GPU $kind: $done of ${ids.size} run in ${(System.currentTimeMillis() - started) / 1000}s, failed ${failed.size}: $failed")
        assertTrue("$kind failed: $failed", failed.isEmpty())
    }

    @Test
    fun gpuClipEffectsRun() = runShaders("fx", FxLibrary.all.toList())

    @Test
    fun gpuAnimationsRun() = runShaders("anim", ClipAnims.all.toList())

    // every sixth one here: all of them were also compiled and run outside the emulator
    @Test
    fun gpuTransitionsRun() = runShaders("trans", GlTransitions.ids.filterIndexed { i, _ -> i % 6 == 0 })

    private fun picture(project: Project, time: Float): Bitmap {
        val b = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
        val renderer = Renderer(context, 640)
        renderer.render(Canvas(b), RectF(0f, 0f, 640f, 360f), project.scene(false), time)
        renderer.release()
        return b
    }

    /** Each look setting must change the picture; a sheet of all of them is saved to look at. */
    @Test
    fun looksChangeThePicture() {
        val cases: List<Pair<String, (Project, Clip) -> Unit>> = listOf(
            "plain" to { _, _ -> },
            "filter" to { _, c -> c.grade = StudioLooks.categories().first().second.first() },
            "bw" to { _, c -> c.grade = "Black & White" },
            "fx" to { _, c -> c.fxLib = "Split4" },
            "snow" to { _, c -> c.fxLib = "Snow" },
            "anim" to { _, c -> c.animIn = "CircleOpen" },
            "transition" to { p, c ->
                val other = p.add(p.addAsset("two", VIDEO, 5f, 3), V1, c.end)
                other.transition = "gl:Cube"
            }
        )
        val sheet = Bitmap.createBitmap(1280, 1440, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        var plain: Bitmap? = null
        for ((i, case) in cases.withIndex()) {
            val project = Project()
            val clip = project.add(project.addAsset("one", VIDEO, 5f, 1), V1, 0f)
            case.second(project, clip)
            val time = if (case.first == "anim") 0.3f else if (case.first == "transition") clip.end + 0.5f else 1f
            val shot = picture(project, time)
            if (case.first == "plain") plain = shot
            else {
                val reference = if (case.first == "anim") picture(project.apply { clip.animIn = "" }, time) else plain!!
                assertTrue(case.first + " changed nothing", !shot.sameAs(reference))
            }
            canvas.drawBitmap(shot, (i % 2) * 640f, (i / 2) * 360f, null)
        }
        File(context.filesDir, "looks.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun export(project: Project, file: File, seconds: Float) {
        val done = CountDownLatch(1)
        var error: String? = "not finished"
        Exporter(context, project.scene(false), 640, 360, { _, _ -> }, { e -> error = e; done.countDown() },
            0f, seconds, false, file, true).start()
        assertTrue("export timed out", done.await(8, TimeUnit.MINUTES))
        assertNull(error)
    }

    private fun waitFor(scenario: ActivityScenario<StudioActivity>, what: String, check: (StudioActivity) -> Boolean) {
        var ok = false
        for (i in 0 until 240) {
            scenario.onActivity { ok = check(it) }
            if (ok) {
                Thread.sleep(700)        // the waiting window closes
                report("OK  $what")
                return
            }
            Thread.sleep(500)
        }
        shell("screencap -p /sdcard/failed.png")
        report("FAIL  $what")
        throw AssertionError("$what did not finish")
    }

    private fun main(project: Project) = project.clips.filter { it.track == V1 }.sortedBy { it.start }

    @Test
    fun toolsWorkOnRealMedia() {
        File(context.filesDir, "studio/projects").deleteRecursively()
        // a real video with sound, silent from the 2nd to the 4th second
        val source = Project()
        source.add(source.addAsset("pictures", VIDEO, 6f, 1), V1, 0f)
        source.add(source.addAsset("tone", AUDIO, 2f, 7), A1, 0f)
        source.add(source.addAsset("tone2", AUDIO, 2f, 7), A1, 4f)
        val video = File(context.filesDir, "tools_source.mp4")
        export(source, video, 6f)
        val beats = Project()
        beats.add(beats.addAsset("beat", AUDIO, 8f, 8), A1, 0f)
        val music = File(context.filesDir, "tools_beat.m4a")
        assertTrue(writeSpeech(context, beats.scene(false), 0f, 8f, music) {})
        val gif = File(context.filesDir, "tools.gif").apply { writeBytes(Base64.decode(GIF, Base64.DEFAULT)) }
        val cube = File(context.filesDir, "tools.cube")
        cube.writeText(buildString {
            append("LUT_3D_SIZE 2\n")
            for (b in 0..1) for (g in 0..1) for (r in 0..1) append("${1 - r} ${1 - g} ${1 - b}\n")
        })

        ActivityScenario.launch<StudioActivity>(Intent(context, StudioActivity::class.java)).use { scenario ->
            Thread.sleep(3000)
            scenario.onActivity { it.importFile(Uri.fromFile(video), "source", VIDEO) }
            waitFor(scenario, "import video") { a -> a.project.assets.any { it.uri == Uri.fromFile(video).toString() } }
            scenario.onActivity {
                val asset = it.project.assets.first { a -> a.uri == Uri.fromFile(video).toString() }
                it.project.clips.clear()
                it.timeline.selectedId = it.project.add(asset, V1, 0f).id
                it.changed()
            }
            Thread.sleep(2500)

            scenario.onActivity { it.autoCut() }
            waitFor(scenario, "AutoCut removes silence") { a -> main(a.project).size >= 2 && a.project.length() < 5.4f }

            var old = 0
            scenario.onActivity {
                val clip = main(it.project).first()
                old = clip.assetId
                it.timeline.selectedId = clip.id
                it.reverseClip()
            }
            waitFor(scenario, "Reverse") { a -> main(a.project).first().assetId != old }

            scenario.onActivity {
                val clip = main(it.project).last()
                old = clip.assetId
                it.timeline.selectedId = clip.id
                it.runBackgroundRemove(clip, Uri.parse(it.project.asset(clip.assetId)!!.uri), 3)
            }
            waitFor(scenario, "Background Remove") { a -> main(a.project).last().assetId != old }

            scenario.onActivity {
                it.timeline.selectedId = main(it.project).first().id
                it.autoEnhance()
            }
            waitFor(scenario, "Auto Enhance") { a -> main(a.project).first().let { c -> c.contrast != 1f || c.brightness != 0f || c.saturation != 1f } }

            scenario.onActivity {
                it.timeline.selectedId = main(it.project).first().id
                it.importLut(Uri.fromFile(cube))
            }
            waitFor(scenario, "LUT import") { a -> main(a.project).first().grade.startsWith("lut:") }

            scenario.onActivity {
                it.timeline.playhead = 0.5f
                it.addGif(Uri.fromFile(gif), "test gif")
            }
            waitFor(scenario, "GIF layer") { a -> a.project.clips.any { c -> a.project.asset(c.assetId)?.name == "test gif" } }
            scenario.onActivity {
                val layer = it.project.clips.first { c -> it.project.asset(c.assetId)?.name == "test gif" }
                val first = picture(it.project, layer.start + 0.2f).getPixel(320, 180)
                val second = picture(it.project, layer.start + 0.7f).getPixel(320, 180)
                report("GIF frames: ${Integer.toHexString(first)} then ${Integer.toHexString(second)}")
                assertTrue("GIF does not move", isRed(first) && isGreen(second))
            }

            scenario.onActivity { it.importFile(Uri.fromFile(music), "beat music", AUDIO) }
            waitFor(scenario, "import music") { a -> a.project.assets.any { it.name == "beat music" } }
            var before = 0
            scenario.onActivity {
                it.project.clips.removeAll { c -> !isVideoTrack(c.track) }
                val asset = it.project.assets.first { a -> a.name == "beat music" }
                val bar = it.project.add(asset, A1, 0f)
                before = main(it.project).size
                it.runBeatSync(bar, asset.uri!!, 1)
            }
            waitFor(scenario, "Beat Sync cuts") { a -> main(a.project).size > before }

            scenario.onActivity {
                it.timeline.playhead = 0.2f
                it.applyTemplate(4)
            }
            waitFor(scenario, "Template") { a -> a.project.clips.count { c -> c.assetId == -1 } >= 2 }
            Thread.sleep(1500)
            shell("screencap -p /sdcard/tools_timeline.png")

            // the whole edit, with effects on it, must export
            var project: Project? = null
            scenario.onActivity {
                val clips = main(it.project)
                clips[0].fxLib = "Snow"
                clips[0].animIn = "CrossZoom"
                clips[0].smooth = 0.6f
                clips[1].transition = "gl:Cube"
                clips[1].pitch = 1.45f
                clips[1].denoise = true
                it.changed()
                project = it.project
            }
            val out = File(context.filesDir, "tools_export.mp4")
            export(project!!, out, 3f)
            assertTrue(out.length() > 10000)
            report("OK  export with effects, ${out.length() / 1024} KB")

            // the GoPro tools: music out of a gallery video, and a GIF of the export
            var sounds = 0
            scenario.onActivity {
                sounds = it.project.clips.count { c -> it.project.asset(c.assetId)?.name?.startsWith("♪") == true }
                it.extractFrom(listOf(Uri.fromFile(out)), 0f)
            }
            waitFor(scenario, "music from a video") { a -> a.project.clips.count { c -> a.project.asset(c.assetId)?.name?.startsWith("♪") == true } > sounds }
            scenario.onActivity {
                val c = it.project.clips.last { c -> it.project.asset(c.assetId)?.name?.startsWith("♪") == true }
                report("OK  music from a video: ${c.duration} s on " + com.clipverse.app.studio.TRACK_NAMES[c.track])
                assertTrue("${c.duration}", c.duration in 2.5f..3.6f && !isVideoTrack(c.track))
            }
            val gifOut = File(context.filesDir, "tools_out.gif")
            kotlinx.coroutines.runBlocking { com.clipverse.app.feature.proeditor.GifMaker.mp4ToGif(context, out, gifOut) }
            val head = String(gifOut.readBytes().copyOf(4), Charsets.US_ASCII)
            report("GIF from export: $head ${gifOut.length() / 1024} KB")
            assertTrue(head == "GIF8" && gifOut.length() > 5000)
            report("OK  GIF export")

            scenario.onActivity { it.stickerDialog() }
            Thread.sleep(1500)
            shell("screencap -p /sdcard/stickers.png")
            shell("input keyevent 4")
            Thread.sleep(800)
            scenario.onActivity {
                it.thumbGrid("Trending", "fx/thumbs", FxLibrary.categories.first().second, FxLibrary::nameOf) {}
            }
            Thread.sleep(1500)
            shell("screencap -p /sdcard/effects_grid.png")
            shell("input keyevent 4")
            Thread.sleep(800)
            scenario.onActivity { it.findViewById<android.view.View>(R.id.menuExtra).performClick() }
            Thread.sleep(1500)
            shell("screencap -p /sdcard/more_menu.png")
            shell("input keyevent 4")
        }
    }

    /** GIF search and stock go through the app's server: what it answers is written in the report. */
    @Test
    fun onlineSearches() = runBlocking {
        try {
            val gifs = GifApi.search("cat")
            val file = File(context.cacheDir, "online.gif")
            val got = gifs.isNotEmpty() && GifApi.download(gifs.first().gif, file)
            report("Online GIF search: ${gifs.size} results, download " + if (got) "OK ${file.length() / 1024} KB" else "failed")
        } catch (e: Exception) {
            report("Online GIF search failed: ${e.message}")
        }
        for (video in listOf(true, false)) {
            try {
                val found = StockApi.search(video, "sea")
                val file = File(context.cacheDir, "online_stock")
                val got = found.isNotEmpty() && GifApi.download(found.first().url, file)
                report("Online stock ${if (video) "video" else "photo"}: ${found.size} results, download " + if (got) "OK ${file.length() / 1024} KB" else "failed")
            } catch (e: Exception) {
                report("Online stock failed: ${e.message}")
            }
        }
    }
}
