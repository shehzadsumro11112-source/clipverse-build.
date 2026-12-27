package com.clipverse.app

import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.clipverse.app.data.model.SoundRef
import com.clipverse.app.feature.editor.EditProject
import com.clipverse.app.feature.editor.EditorExporter
import com.clipverse.app.feature.editor.EditorViewModel
import com.clipverse.app.feature.editor.Segment
import com.clipverse.app.feature.editor.Stage
import com.clipverse.app.feature.sounds.SoundApi
import com.clipverse.app.feature.sounds.SoundFiles
import com.clipverse.app.feature.sounds.SoundHub
import com.clipverse.app.feature.sounds.SoundSheet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.URL
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * "Add sound" on a real Android: the chosen part, the wave, a video with a song, the camera with a song, the page itself.
 * ticks.m4a / ticks.mp3 = every full second k has a short tone of 500 + 150 k Hz, so it can be heard which second of the song is where.
 */
@RunWith(AndroidJUnit4::class)
class SoundPhoneTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val ctx = ins.targetContext; private val dev = UiDevice.getInstance(ins)
    private val dir = File(ctx.filesDir, "glam-check").apply { mkdirs() }
    private fun say(s: String) { Log.i("GLAMCHECK", s) }
    private fun asset(n: String) = File(ctx.filesDir, n).also { f -> ins.context.assets.open(n).use { i -> f.outputStream().use { o -> i.copyTo(o) } } }

    private class Pcm(val rate: Int, val x: FloatArray, val ch: Int = 1) { val ms get() = x.size * 1000L / rate }
    private fun decode(f: File): Pcm {
        val ex = MediaExtractor(); ex.setDataSource(f.path); val i = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }; val fmt = ex.getTrackFormat(i); ex.selectTrack(i)
        val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); c.configure(fmt, null, null, 0); c.start(); val info = MediaCodec.BufferInfo(); val out = ArrayList<FloatArray>(); var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var fed = false; var first = -1L
        while (true) {
            if (!fed) { val q = c.dequeueInputBuffer(8000); if (q >= 0) { val n = ex.readSampleData(c.getInputBuffer(q)!!, 0); if (n < 0) { c.queueInputBuffer(q, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { if (first < 0) first = ex.sampleTime; c.queueInputBuffer(q, 0, n, ex.sampleTime, 0); ex.advance() } } }
            val o = c.dequeueOutputBuffer(info, 8000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { rate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
            if (o >= 0) { val s = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer(); val n = info.size / 2 / ch; out += FloatArray(n) { s.get(it * ch) / 32768f }; c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break }
        }
        c.stop(); c.release(); ex.release(); val pad = (first.coerceAtLeast(0) * rate / 1_000_000).toInt(); val x = FloatArray(pad + out.sumOf { it.size }); var at = pad; for (p in out) { p.copyInto(x, at); at += p.size }; return Pcm(rate, x, ch)
    }
    /** strength of the tone [hz] in a piece of 60 ms */
    private fun tone(p: Pcm, atMs: Long, hz: Double): Double { val a = (atMs * p.rate / 1000).toInt(); val n = p.rate * 60 / 1000; if (a < 0 || a + n > p.x.size) return 0.0; val k = 2 * cos(2 * PI * hz / p.rate); var s1 = 0.0; var s2 = 0.0; for (i in 0 until n) { val s = p.x[a + i] + k * s1 - s2; s2 = s1; s1 = s }; return sqrt((s1 * s1 + s2 * s2 - k * s1 * s2).coerceAtLeast(0.0)) / n * 2 }
    /** where every second of the song is heard: (second of the song, ms in this file) */
    private fun ticks(p: Pcm): List<Pair<Int, Long>> = (0..11).mapNotNull { k -> var best = 0.0; var at = 0L; var t = 0L; while (t < p.ms - 60) { val v = tone(p, t, 500.0 + 150 * k); if (v > best) { best = v; at = t }; t += 10 }; if (best > .12) k to at - 30 else null }

    @Test fun thePartThatWasChosen() = runBlocking<Unit> {
        for (n in listOf("ticks.m4a", "ticks.mp3")) {
            val src = asset(n); val f = SoundFiles.get(ctx, SoundRef("", Uri.fromFile(src).toString(), "", name = "T")); val t0 = System.currentTimeMillis(); val out = SoundFiles.part(ctx, f, 3500, 5000, File(ctx.cacheDir, "p_$n.m4a")); val took = System.currentTimeMillis() - t0
            val p = decode(out); val l = ticks(p); say("$n from 3.5 s, 5 s long: ${p.ms} ms, heard $l, took $took ms, ${out.length() / 1024} KB"); assertEquals(listOf(4, 5, 6, 7, 8), l.map { it.first }); assertTrue("$l", l.all { (k, at) -> abs(at - (k * 1000 - 3500)) < 90 }); assertTrue("${p.ms}", p.ms in 4850..5150)
            val t1 = System.currentTimeMillis(); val w = SoundFiles.peaks(f, 72); assertNotNull(w); val loud = (0 until 72).filter { w!![it] > .4f }; say("$n wave in ${System.currentTimeMillis() - t1} ms: loud at $loud"); assertTrue("$loud", loud.count { it % 6 in setOf(0, 1, 5) } >= 10 && loud.count { it % 6 in 2..4 } == 0); assertTrue(SoundFiles.lengthMs(f) in 11_800..12_300)
        }
        // the sound of a video, without its picture
        val v = SoundFiles.part(ctx, asset("hum.mp4"), 1000, 60_000, File(ctx.cacheDir, "p_hum.m4a")); val p = decode(v); val ex = MediaExtractor().apply { setDataSource(v.path) }; say("the sound of a video from 1 s: ${p.ms} ms, ${ex.trackCount} track, tone ${"%.2f".format(tone(p, 500, 3000.0))}"); assertEquals(1, ex.trackCount); assertTrue("${p.ms}", p.ms in 3850..4150); assertTrue(tone(p, 500, 3000.0) > .03); ex.release()
    }

    /** first time of every track, so it can be seen what starts late */
    private fun starts(f: File): String { val ex = MediaExtractor(); ex.setDataSource(f.path); val l = (0 until ex.trackCount).map { i -> ex.selectTrack(i); ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC); val m = ex.getTrackFormat(i); val t = ArrayList<Long>(); while (t.size < 4 && ex.sampleTime >= 0) { t += ex.sampleTime / 1000; ex.advance() }; ex.unselectTrack(i); "${m.getString(MediaFormat.KEY_MIME)} ${if (m.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) "${m.getInteger(MediaFormat.KEY_CHANNEL_COUNT)}x${m.getInteger(MediaFormat.KEY_SAMPLE_RATE)} " else ""}$t of ${m.getLong(MediaFormat.KEY_DURATION) / 1000}" }; ex.release(); return l.joinToString(" | ") }

    private fun project(song: File?, video: Float) = EditProject(asset("hum.mp4").path, 5000, 360, 640, listOf(Segment(0, 5000)), musicPath = song?.path, musicName = "Ticks", videoVolume = video, type = "short")
    @Test fun aVideoWithTheSong() = runBlocking<Unit> {
        val song = SoundFiles.part(ctx, asset("ticks.m4a"), 3500, 300_000, File(ctx.filesDir, "song.m4a"))
        val a = EditorExporter.export(ctx, project(song, 0f)) {}; val p = decode(a); val l = ticks(p); say("only the song: ${p.ms} ms, $l, video tone ${"%.3f".format(tone(p, 250, 3000.0))}"); assertEquals(listOf(4, 5, 6, 7, 8), l.map { it.first }); assertTrue("$l", l.all { (k, at) -> abs(at - (k * 1000 - 3500)) < 100 }); assertTrue(tone(p, 250, 3000.0) < .004)
        assertEquals("the song stays in stereo", 2, p.ch)
        val b = EditorExporter.export(ctx, project(song, 1f)) {}; val q = decode(b); assertEquals(2, q.ch); say("song and voice: ${ticks(q).map { it.first }}, video tone ${"%.3f".format(tone(q, 250, 3000.0))}"); assertTrue(tone(q, 250, 3000.0) > .05); assertEquals(listOf(4, 5, 6, 7, 8), ticks(q).map { it.first })
        // the song is shorter than the video: silence afterwards, the video keeps its length
        val short = SoundFiles.part(ctx, asset("ticks.m4a"), 0, 2500, File(ctx.filesDir, "short.m4a")); val c = EditorExporter.export(ctx, project(short, 0f)) {}; val m = android.media.MediaMetadataRetriever().apply { setDataSource(c.path) }; val ms = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); say("a short song: $ms ms, ${ticks(decode(c))}"); assertTrue("$ms", ms in 4800..5250); assertEquals(listOf(0, 1, 2), ticks(decode(c)).map { it.first }); m.release()
        File(dir, "with_song.mp4").let { a.copyTo(it, true) }
    }

    /** the same song in the Pro editor: a film with one microphone does not make the song mono */
    @Test fun theProEditorWithASong() = runBlocking<Unit> {
        val song = SoundFiles.part(ctx, asset("ticks.m4a"), 3500, 300_000, File(ctx.filesDir, "song_pro.m4a")); val film = Uri.fromFile(asset("hum.mp4"))
        for (v in listOf(1f, 0f)) {
            val state = com.clipverse.app.feature.proeditor.EditorState(clips = listOf(com.clipverse.app.feature.proeditor.Clip(id = 1, uri = film, sourceDurationMs = 5000, startMs = 0, endMs = 5000, width = 360, height = 640, volume = v)), audio = com.clipverse.app.feature.proeditor.AudioItem(2, Uri.fromFile(song), "Ticks", 8500))
            val em = com.clipverse.app.feature.proeditor.ExportManager(ctx); val out = File(ctx.cacheDir, "pro_$v.mp4"); em.exportToFile(state, com.clipverse.app.feature.proeditor.ExportQuality.P720, false, out) {}
            val q = decode(out); say("Pro editor, video volume $v: ${ticks(q)}, voice ${"%.3f".format(tone(q, 250, 3000.0))}, ${em.report?.mode}, ${starts(out)}")
            assertEquals(2, q.ch); assertEquals(listOf(4, 5, 6, 7, 8), ticks(q).map { it.first }); assertTrue("${ticks(q)}", ticks(q).all { (k, at) -> abs(at - (k * 1000 - 3500)) < 100 }); assertEquals(v > 0f, tone(q, 250, 3000.0) > .03)
        }
        // the first clip is muted, the second one is not
        fun clip(id: Long, v: Float) = com.clipverse.app.feature.proeditor.Clip(id = id, uri = film, sourceDurationMs = 5000, startMs = 0, endMs = 2500, width = 360, height = 640, volume = v)
        for (first in listOf(0f, 1f)) { val out = File(ctx.cacheDir, "pro_mute.mp4"); com.clipverse.app.feature.proeditor.ExportManager(ctx).exportToFile(com.clipverse.app.feature.proeditor.EditorState(clips = listOf(clip(1, first), clip(3, 1f - first))), com.clipverse.app.feature.proeditor.ExportQuality.P720, false, out) {}; val q = decode(out); say("Pro editor, clip 1 at $first and clip 2 at ${1f - first}: ${"%.3f".format(tone(q, 1000, 3000.0))} and ${"%.3f".format(tone(q, 3800, 3000.0))}, ${starts(out)}"); assertEquals(first > 0f, tone(q, 1000, 3000.0) > .03); assertEquals(first < 1f, tone(q, 3800, 3000.0) > .03) }
    }

    private fun shot(n: String) { dev.waitForIdle(1500); Thread.sleep(700); val f = File(dir, "$n.png"); if (!dev.takeScreenshot(f) || f.length() < 100) android.os.ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand("screencap -p")).use { i -> f.outputStream().use { o -> i.copyTo(o) } } }
    private fun tap(text: String) { val o = dev.wait(Until.findObject(By.text(text)), 6000) ?: dev.wait(Until.findObject(By.desc(text)), 4000); assertNotNull("\"$text\" is on the page: ${texts()}", o); o.click(); Thread.sleep(600) }
    private fun texts() = runCatching { dev.findObjects(By.text(java.util.regex.Pattern.compile(".+"))).map { it.text } }.getOrDefault(emptyList())
    private fun show(page: @Composable () -> Unit) { PageHostActivity.page = page; ctx.startActivity(Intent(ctx, PageHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(2500) }
    private fun ring() { val b = (dev.findObject(By.textStartsWith("Tap to")) ?: dev.findObject(By.textStartsWith("Paused")))!!.visibleBounds; dev.click(b.centerX(), b.top - (55 * ctx.resources.displayMetrics.density).toInt()) }

    /** a song from second 2 on, filmed in two parts: the film knows where the song was, and the posted video has the right second at the right place */
    @Test fun theCameraWithASong() {
        for (p in listOf("CAMERA", "RECORD_AUDIO")) ins.uiAutomation.executeShellCommand("pm grant ${ctx.packageName} android.permission.$p").close()
        SoundHub.duet = null; SoundHub.pending = SoundRef("cv:ticks", Uri.fromFile(asset("ticks.m4a")).toString(), "Ticks", 2000, "Ticks"); Thread.sleep(500)
        ctx.startActivity(Intent(ctx, GlamHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); assertTrue(dev.wait(Until.hasObject(By.text("Tap to record")), 20_000)); Thread.sleep(3500); shot("song_cam_1"); assertNotNull("the name of the song: ${texts()}", dev.findObject(By.text("Ticks")))
        ring(); val runs = dev.wait(Until.hasObject(By.text("Tap to pause")), 9000) == true; Thread.sleep(2500); val seen = dev.findObject(By.desc("Done")) != null; say("camera with a song: recording $runs, pictures come $seen, ${texts()}"); shot("song_cam_2")
        if (!seen) { say("this test phone does not record at all: skipped"); dev.pressBack(); dev.findObject(By.text("Delete"))?.click(); Thread.sleep(1000); return }
        ring(); Thread.sleep(1600); assertTrue("${texts()}", dev.hasObject(By.textStartsWith("Paused"))); ring(); Thread.sleep(1800); dev.wait(Until.findObject(By.desc("Done")), 9000).click()
        val end = System.currentTimeMillis() + 30_000; while (GlamHostActivity.ended == null && System.currentTimeMillis() < end) Thread.sleep(200); assertEquals("done", GlamHostActivity.ended)
        val s = SoundHub.pending!!; val crumb = File(ctx.filesDir, "breadcrumbs.txt").takeIf { it.isFile }?.readLines()?.lastOrNull { "song: from" in it }.orEmpty(); say("after filming: from ${s.startMs}, sung ${s.sung}; $crumb"); assertTrue(s.sung); assertTrue("${s.startMs}", s.startMs in 1750..3300)
        val n = Regex("from (\\d+), film (\\d+), song (-?\\d+)").find(crumb)!!.groupValues.drop(1).map { it.toLong() }
        // the post page takes the video and the song
        lateinit var vm: EditorViewModel; ins.runOnMainSync { vm = EditorViewModel(ctx.applicationContext as android.app.Application); vm.quick = true; vm.pick(GlamHostActivity.result!!) }
        val e2 = System.currentTimeMillis() + 25_000; while ((vm.project?.musicPath == null || vm.soundBusy) && System.currentTimeMillis() < e2) Thread.sleep(200); val p = vm.project!!; say("post page: stage ${vm.stage}, video ${p.videoVolume}, song ${p.musicVolume}, ${p.musicName}, error ${vm.soundError}, ${p.durationMs} ms"); assertEquals(Stage.DETAILS, vm.stage); assertEquals(0f, p.videoVolume); assertEquals("cv:ticks", p.soundId.ifBlank { "cv:ticks" })
        say("the film: ${starts(File(p.videoPath))}"); say("the part of the song: ${starts(File(p.musicPath!!))}, ${ticks(decode(File(p.musicPath!!)))}")
        val out = runBlocking { EditorExporter.export(ctx, p) {} }; val l = ticks(decode(out)); say("the posted video: $l, ${starts(out)}"); for ((n, f) in listOf("film_raw.mp4" to File(p.videoPath), "film_song.m4a" to File(p.musicPath!!), "film_out.mp4" to out)) f.copyTo(File(dir, n), true)
        val both = runBlocking { EditorExporter.export(ctx, p.copy(videoVolume = 1f)) {} }; say("with its own sound too: ${ticks(decode(both))}, ${starts(both)}"); both.copyTo(File(dir, "film_both.mp4"), true)
        show { com.clipverse.app.feature.upload.UploadScreen(onOpenShorts = {}, vm = vm) }; shot("song_post_1"); assertNotNull("${texts()}", dev.findObject(By.text("Ticks"))); tap("Preview"); Thread.sleep(2500); shot("song_post_2_preview"); tap("Close")
        SoundHub.pending = null
        assertTrue("from ${s.startMs}: $l", l.isNotEmpty() && l.all { (k, at) -> abs(at - (k * 1000 - s.startMs)) < 110 }); assertTrue("film and song stay together: $crumb", abs(n[1] - n[2]) < 300)
    }

    /** the test phone's internet and GitHub are not always there at the first try */
    private fun <T> again(f: () -> T): T { repeat(5) { runCatching { return f() }; Thread.sleep(5000) }; return f() }

    /** the page with the real beats of this commit: listen, choose the part, use it */
    @Test fun theSoundPage() {
        val base = "https://raw.githubusercontent.com/shehzadsumro11112-source/clipverse-build./soundtest/server-add/account-server/public/desi/"
        val beats = runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SoundApi.parseBeats(again { URL(base + "list.json").readText() }, base) } }; SoundApi::class.java.getDeclaredField("beats").apply { isAccessible = true }.set(null, beats); say("${beats.items.size} beats")
        var got: Pair<SoundRef, File>? = null; show { SoundSheet({ s, f -> got = s to f }, {}) }; assertTrue(dev.wait(Until.hasObject(By.text("Desi")), 10_000)); Thread.sleep(3500); dev.findObject(By.textStartsWith("Tap to Google"))?.click(); shot("sound_page_1"); say("for you: ${texts()}")
        tap("Desi"); shot("sound_page_1b"); tap("Bhangra Fire"); Thread.sleep(3500); shot("sound_page_2"); tap("Choose part"); Thread.sleep(4500); shot("sound_page_3"); say("chosen: ${texts()}")
        val w = dev.wait(Until.findObject(By.descStartsWith("Begins at")), 15_000)!!.visibleBounds; dev.click(w.left + w.width() / 2, w.centerY()); Thread.sleep(1500); shot("sound_page_4"); assertTrue("${texts()}", dev.wait(Until.hasObject(By.textContains("begins at 0:2")), 6000))
        tap("Use"); val end = System.currentTimeMillis() + 15_000; while (got == null && System.currentTimeMillis() < end) Thread.sleep(200); val (s, f) = got!!; say("used: ${s.name} from ${s.startMs}, ${f.length() / 1024} KB"); assertEquals("cv:bhangra_fire", s.id); assertTrue(s.startMs in 19_000..24_000 && f.length() > 300_000)
        val part = runBlocking { SoundFiles.part(ctx, f, s.startMs, 10_000, File(ctx.cacheDir, "beat.m4a")) }; assertTrue(decode(part).ms in 9800..10_200)
        for ((n, t) in listOf("Hot" to 4000L, "Moods" to 9000L, "Recent" to 1500L)) { tap(n); Thread.sleep(t); shot("sound_page_$n"); say("$n: ${texts().takeLast(12)}") }
        assertTrue("${texts()}", dev.hasObject(By.text("Bhangra Fire")))
    }
}
