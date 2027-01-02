package com.clipverse.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Films on a phone: bars, credits, many texts, an effect from outside that covers the picture, music that gives way, the writer for big files, three hours. */
@RunWith(AndroidJUnit4::class)
class FilmPhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun say(t: String) { Log.e("FILMTEST", t) }
    private fun asset(name: String): Uri { val f = File(ctx.cacheDir, name); inst.context.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }; return Uri.fromFile(f) }

    private fun frame(f: File, ms: Long, name: String? = null): Bitmap {
        val r = MediaMetadataRetriever(); r.setDataSource(f.path); val b = (r.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) ?: r.getFrameAtTime((ms - 120) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST))!!; r.release()
        if (name != null) File(ctx.filesDir, "film_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return b
    }
    private fun light(c: Int) = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
    /** mean brightness of a part of the picture (0..1 coordinates) */
    private fun Bitmap.mean(x0: Float, y0: Float, x1: Float, y1: Float): Int { var s = 0L; var n = 0; var y = (y0 * height).toInt(); while (y < (y1 * height).toInt()) { var x = (x0 * width).toInt(); while (x < (x1 * width).toInt()) { s += light(getPixel(x, y)); n++; x += 4 }; y += 4 }; return (s / n.coerceAtLeast(1)).toInt() }
    private fun Bitmap.brightest(x0: Float, y0: Float, x1: Float, y1: Float): Int { var m = 0; for (y in (y0 * height).toInt() until (y1 * height).toInt() step 2) for (x in (x0 * width).toInt() until (x1 * width).toInt() step 2) m = maxOf(m, light(getPixel(x, y))); return m }

    private fun wav(name: String, ms: Int, at: (Int) -> Double): Uri {
        val rate = 44_100; val n = ms * rate / 1000; val b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) b.putShort((at(i) * 32767).toInt().toShort())
        return Uri.fromFile(File(ctx.cacheDir, name).apply { writeBytes(b.array()) })
    }

    /** loudness of the sound of a film around some moments */
    private fun loud(f: File, at: List<Long>): List<Double> {
        val ex = MediaExtractor(); ex.setDataSource(f.path); val t = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }; ex.selectTrack(t)
        val fmt = ex.getTrackFormat(t); val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); c.configure(fmt, null, null, 0); c.start()
        val sum = DoubleArray(at.size); val n = IntArray(at.size); val info = MediaCodec.BufferInfo(); var end = false
        while (true) {
            if (!end) { val i = c.dequeueInputBuffer(5000); if (i >= 0) { val r = ex.readSampleData(c.getInputBuffer(i)!!, 0); if (r < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); end = true } else { c.queueInputBuffer(i, 0, r, ex.sampleTime, 0); ex.advance() } } }
            val o = c.dequeueOutputBuffer(info, 5000); if (o < 0) continue
            val s = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer(); val ms = info.presentationTimeUs / 1000
            at.forEachIndexed { k, want -> if (ms in want - 120..want + 120) for (i in 0 until s.remaining()) { val v = s.get(i) / 32768.0; sum[k] += v * v; n[k]++ } }
            c.releaseOutputBuffer(o, false); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        c.release(); ex.release(); return sum.indices.map { sqrt(sum[it] / n[it].coerceAtLeast(1)) }
    }

    private fun export(s: EditorState, name: String, q: ExportQuality = ExportQuality.P720, set: (ExportManager) -> Unit = {}): File {
        val out = File(ctx.cacheDir, "$name.mp4"); out.delete(); val em = ExportManager(ctx).also(set); val t = System.currentTimeMillis()
        var last = -5; val line = StringBuilder()
        try { runBlocking { em.exportToFile(s, q, false, out) { p -> if (p >= last + 5) { last = p; line.append("$p%@${(System.currentTimeMillis() - t) / 1000}s/${out.length() / 1_000_000}MB ") } } } }
        catch (e: Throwable) { say("$name STOPPED after ${(System.currentTimeMillis() - t) / 1000} s, ${out.length()} bytes: $line"); throw e }
        if (s.totalMs > 60_000) say("$name: $line")
        say("$name: ${em.report?.mode} ${em.report?.attempts?.map { "${it.label}=${it.ok} ${it.detail}" }} ${out.length()} bytes in ${(System.currentTimeMillis() - t) / 1000} s note=${em.note}")
        assertEquals("$name ${em.report?.attempts}", "FULL", em.report?.mode); return out
    }

    private fun main(ms: Long = 6000) = Clip(1, asset("test.mp4"), 6000, 0, ms, 320, 240)

    /** An effect video that was downloaded: a white ball on black, wide, over an upright film. */
    @Test fun a_effect_from_outside_covers_the_film() = runBlocking<Unit> {
        MyFx.dir(ctx).listFiles()?.forEach { it.delete() }
        val p = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888); Canvas(p).apply { drawColor(Color.BLACK); drawCircle(640f, 360f, 120f, Paint().apply { color = Color.WHITE }) }
        val png = File(ctx.cacheDir, "fx.png"); png.outputStream().use { p.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val made = ImageToVideo.make(ctx, Uri.fromFile(png)); assertNotNull(made)
        val from = File(ctx.cacheDir, "Ball of light.mp4"); File(made!!.path!!).copyTo(from, true)
        val d = MyFx.import(ctx, listOf(Uri.fromFile(from), Uri.fromFile(File(ctx.cacheDir, "greenscreen.mp4").also { asset("greenscreen.mp4") })))
        val l = MyFx.list(ctx); say("import: ${d.added} added, refused ${d.refused}: ${l.map { "${it.kind} ${it.name}" }}")
        assertEquals(2, d.added); val ball = l.first { it.name == "Ball of light" }; assertEquals(MyFx.Kind.SCREEN, ball.kind); assertEquals(MyFx.Kind.GREEN, l.first { it.name == "greenscreen" }.kind)
        for ((crop, aspect) in listOf("9:16" to 9f / 16f, "16:9" to 16f / 9f)) {
            val k = MyFx.cover(1280, 720, aspect)
            val s = EditorState(clips = listOf(main(3000).copy(volume = 0f)), crop = crop, adjBrightness = -0.5f,
                overlays = listOf(OverlayClip(2, Uri.fromFile(ball.file), 20_000, 0, 2000, 1280, 720, timelineStartMs = 500, scale = k, blend = 1)))
            val f = export(s, "fx_${crop.replace(':', '_')}"); val b = frame(f, 1500, "fx_${crop.replace(':', '_')}"); val before = frame(f, 200)
            val mid = b.mean(.48f, .48f, .52f, .52f); val r = 120f / 720f * (k * (if (aspect < 1) aspect * 9f / 16f else 1f))          // radius in frame heights
            val edge = b.mean(.48f, .5f + r * 0.8f, .52f, .5f + r * 0.9f); val out = b.mean(.48f, .5f + r * 1.15f, .52f, .5f + r * 1.25f); val was = before.mean(.48f, .5f + r * 1.15f, .52f, .5f + r * 1.25f)
            say("fx $crop: middle $mid, inside the edge $edge, outside $out (without the effect $was), radius $r of the height")
            assertTrue("the ball is not white ($mid)", mid > 225); assertTrue("the ball is too small: $edge", edge > 215); assertTrue("the black of the effect is seen", out < 200 && kotlin.math.abs(out - was) < 60)
        }
    }

    @Test fun b_bars_texts_and_credits() {
        var id = 100L
        val texts = (0 until 40).map { TextItem(id++, "T$it", TextKind.TEXT, it * 150L, it * 150L + 300L, sizeFrac = .08f, y = .5f) } +
            TextItem(id++, "FROM THE SIDE", TextKind.TEXT, 0, 2000, sizeFrac = .08f, y = .97f, animIn = 3) + TextItem(id++, "X", TextKind.TEXT, 0, 3000, sizeFrac = .1f, y = .02f, track = listOf(TrackPt(0, 0f, -.5f), TrackPt(3000, 0f, .2f)))
        val s0 = Movie.toBlack(EditorState(clips = listOf(main()), crop = "16:9", bars = 2.39f, texts = texts), true)
        val roll = Movie.credits("THE END\n\n" + (1..30).joinToString("\n") { if (it % 6 == 0) "" else "Person number $it" }, 1000L, 16f / 9f) { id++ }
        say("credits: ${roll.items.size} blocks, ${roll.lengthMs} ms")
        val f = export(s0.copy(texts = texts + roll.items), "bars")
        val b = frame(f, 2500, "bars"); val p = Movie.barPart(2.39f, 16f / 9f)
        val top = b.mean(0f, 0f, 1f, p * 0.9f); val low = b.mean(0f, 1f - p * 0.9f, .3f, 1f); val in1 = b.mean(0f, p * 1.15f, .2f, .4f); val end = frame(f, 5950, "bars_end").mean(0f, .2f, 1f, .8f)
        say("bars: top $top, bottom $low, picture $in1, last picture $end, part $p"); assertTrue("bars $top $low", top < 12 && low < 12); assertTrue("picture $in1", in1 > 30)
        // upright, over black only: the names come from below, pass the middle and leave at the top
        val black = EditorState(clips = listOf(main()), crop = "9:16", adjBrightness = -1f, adjContrast = 0f)
        val r = Movie.credits("THE END\n\nA film by\nSomebody", 0L, 9f / 16f) { id++ }; val t = r.items[0]
        // the same track, played in the six seconds of this film
        val fast = t.copy(startMs = 0, endMs = 6000, track = listOf(TrackPt(0, 0f, t.trackPts[0].dy), TrackPt(6000, 0f, t.trackPts[1].dy)))
        val c = export(black.copy(texts = listOf(fast)), "credits"); val seen = listOf(100L, 1500L, 3000L, 4500L, 5900L).map { ms -> val x = frame(c, ms, "credits_$ms"); listOf(0f to .33f, .33f to .67f, .67f to 1f).map { (u, v) -> x.brightest(0f, u, 1f, v) } }
        say("credits, brightest point at the top / middle / bottom: $seen")
        assertTrue("$seen", seen[0][1] < 120 && seen[1][2] > 200 && seen[2][1] > 200 && seen[3][0] > 200 && seen[4][1] < 120 && seen[4][2] < 120)
    }

    /** A layer and a text that slide in from outside: until 5.13 the export ended with an error there, or the layer was left out. */
    @Test fun c_things_that_come_from_outside() {
        val o = OverlayClip(2, asset("greenscreen.mp4"), 6000, 0, 3000, 480, 270, timelineStartMs = 500, x = .2f, scale = .5f, animIn = 2, animOut = 5)
        val f = export(EditorState(clips = listOf(main(4000)), overlays = listOf(o)), "slide"); assertTrue(f.length() > 1000)
        export(EditorState(clips = listOf(main(4000)), overlays = listOf(o)), "slide_soft") { it.forceCompat = true }
    }

    @Test fun d_music_gives_way_to_the_voice() {
        val music = wav("music.wav", 8000) { i -> 0.4 * sin(2 * PI * 440 * i / 44100) }
        val voice = wav("voice.wav", 2000) { i -> if (i in 11025..77175) 0.01 * sin(2 * PI * 200 * i / 44100) else 0.0 }          // "speaks" from 2.25 s to 3.75 s, hardly heard, so only the music is measured
        val s = EditorState(clips = listOf(main().copy(volume = 0f)), audio = AudioItem(5, music, "m", 8000), voice = AudioItem(6, voice, "v", 2000, startMs = 2000), duck = 0.65f)
        val d = runBlocking { Duck.of(ctx, s) }; say("somebody speaks: ${d?.times}")
        val at = listOf(1000L, 3000L, 5400L); val v = loud(export(s, "duck"), at); val w = loud(export(s.copy(duck = 0f), "noduck"), at)
        say("music with ducking $v, without $w")
        assertEquals(1.0, v[0] / w[0], 0.08); assertEquals(0.35, v[1] / w[1], 0.06); assertEquals(1.0, v[2] / w[2], 0.08)
        val half = loud(export(s.copy(duck = 0f, audio = null, voice = AudioItem(6, music, "v", 6000, volume = 0.5f)), "voicevol"), at); say("voice at half volume $half"); assertEquals(0.5, half[0] / w[0], 0.06)
    }

    /** The writer for files of more than 4 GB, with a small film. */
    @Test fun e_big_file_writer() {
        val f = export(EditorState(clips = listOf(Clip(1, asset("mainaudio.mp4"), 6000, 0, 6000, 320, 240))), "big") { it.bigFrom = 0L }
        val r = MediaMetadataRetriever(); r.setDataSource(f.path); val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); r.release(); say("big writer: $ms ms"); assertEquals(6000.0, ms.toDouble(), 250.0)
        frame(f, 5000); val l = loud(f, listOf(1000L, 3000L, 5000L)); say("big writer: loudness $l"); assertTrue("$l", l.any { it > 0.001 })
    }

    /** when the last picture and the last piece of sound begin, and the sample rate */
    private fun tracks(f: File): Pair<List<Long>, Int> {
        val ex = MediaExtractor(); ex.setDataSource(f.path); var rate = 0
        val l = (0 until ex.trackCount).map { t ->
            val m = ex.getTrackFormat(t); if (m.getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")) rate = m.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            ex.selectTrack(t); ex.seekTo(Long.MAX_VALUE / 4, MediaExtractor.SEEK_TO_PREVIOUS_SYNC); var last = -1L; while (ex.sampleTime >= 0) { last = maxOf(last, ex.sampleTime / 1000); if (!ex.advance()) break }; ex.unselectTrack(t); last
        }
        ex.release(); return l to rate
    }

    private fun film(name: String, cuts: List<Pair<Long, Long>>, big: Boolean, fps: Int = 0, soft: Boolean = false) {
        val src = File(ctx.filesDir, "film3h.mp4"); assumeTrue("no film", src.canRead() && src.length() > 0); val u = Uri.fromFile(src)
        val cl = cuts.mapIndexed { i, (a, b) -> Clip(i + 1L, u, 10_800_000L, a, b, 320, 180) }; val total = cl.sumOf { it.timelineMs }
        val s = EditorState(clips = cl, crop = "16:9", texts = listOf(TextItem(9, "THE END", TextKind.TEXT, total - 60_000, total - 10_000, sizeFrac = .2f, y = .5f, styleIndex = 2)))
        val f = export(s, name) { it.fps = fps; it.softFirst = soft; it.bigFrom = if (big) 0L else Long.MAX_VALUE }
        val r = MediaMetadataRetriever(); r.setDataSource(f.path); val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); r.release()
        val a = frame(f, total - 30_000, name).mean(.4f, .45f, .6f, .55f); val b = frame(f, total - 90_000).mean(.4f, .45f, .6f, .55f); val (ends, rate) = tracks(f); say("$name: $ms of $total ms, last minute $a, before it $b, picture and sound end at $ends ms, sound $rate Hz"); f.delete()
        ends.forEach { assertEquals("picture and sound run apart: $ends of $total", total.toDouble(), it.toDouble(), 1150.0) }
        assertEquals(total.toDouble(), ms.toDouble(), 1500.0); assertTrue("the text in the last minute $a $b", a > b + 30)
    }

    /** The picture stands still before the cut while the sound goes on: the export must not wait for ever, and picture and sound stay together. */
    @Test fun e_still_before_a_cut() {
        val src = File(ctx.filesDir, "film3h.mp4"); assumeTrue("no film", src.canRead() && src.length() > 0); val u = Uri.fromFile(src)
        fun c(id: Long, a: Long, vol: Float = 1f, speed: Float = 1f) = Clip(id, u, 10_800_000L, a, a + 8000, 320, 180, volume = vol, speed = speed)
        // the tone of the film: two seconds loud, two seconds soft
        val f = export(EditorState(clips = listOf(c(1, 0), c(2, 5_000_000L), c(3, 60_000L, vol = 0f), c(4, 90_002_000L / 10 - 200L, speed = 2f)), crop = "16:9"), "still")
        val l = loud(f, listOf(1000L, 3000L, 9000L, 11_000L, 20_000L)); val r = MediaMetadataRetriever(); r.setDataSource(f.path); val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); r.release()
        say("still: $ms ms, loudness $l"); assertEquals(28_000.0, ms.toDouble(), 1100.0); assertTrue("$l", l[0] > l[1] * 5 && l[2] > l[3] * 5 && l[4] < 0.001)
        export(EditorState(clips = listOf(c(1, 0), c(2, 5_000_000L)), crop = "16:9", overlays = listOf(OverlayClip(5, asset("greenscreen.mp4"), 6000, 0, 3000, 480, 270, timelineStartMs = 6000, scale = .4f))), "still_layer")
    }

    /** Films: made by the workflow (three hours, one picture a second). Short ones first, they show what stops a long one. */
    @Test fun f_half_an_hour() = film("half_hour", listOf(0L to 900_000L, 5_000_000L to 5_900_000L), big = false)
    @Test fun g_half_an_hour_big_writer() = film("half_hour_big", listOf(0L to 900_000L, 5_000_000L to 5_900_000L), big = true)
    @Test fun h_three_hours() = film("three_hours", listOf(0L to 3_600_000L, 3_600_000L to 7_200_000L, 7_200_000L to 10_798_000L), big = true)
    /** The same with Android's own decoders (the video decoder of the Android 14 emulator keeps every picture in the memory of the computer, no phone does). */
    @Test fun k_three_hours_soft() = film("three_hours_soft", listOf(0L to 3_600_000L, 3_600_000L to 7_200_000L, 7_200_000L to 10_798_000L), big = true, soft = true)
    @Test fun i_sound_picture() {
        val src = File(ctx.filesDir, "film3h.mp4"); assumeTrue("no film", src.canRead() && src.length() > 0)
        val t0 = System.currentTimeMillis(); val l = runBlocking { SoundPicture.read(ctx, Uri.fromFile(src)) }; say("sound picture of three hours: ${l?.size} values in ${(System.currentTimeMillis() - t0) / 1000} s"); assertTrue((l?.size ?: 0) > 3 * 3600 * 39)
    }
}
