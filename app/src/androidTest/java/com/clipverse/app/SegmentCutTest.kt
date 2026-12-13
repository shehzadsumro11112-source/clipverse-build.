package com.clipverse.app

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.SegmentCut
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** SegmentCut: the part of a clip that is sent to the AI server is cut without re-encoding and has the right length. */
@RunWith(AndroidJUnit4::class)
class SegmentCutTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private fun say(s: String) { println(s); Log.e("ANIMTEST", s) }
    private fun asset(name: String): Uri {
        val f = File(ctx.cacheDir, name)
        inst.context.assets.open(name).use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }

    @Test fun cutsPart() {
        for (name in listOf("mainaudio.mp4", "gsnoaudio.mp4")) {
            val src = asset(name)
            val r0 = MediaMetadataRetriever().apply { setDataSource(ctx, src) }
            val full = r0.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); r0.release()
            val start = full / 3; val end = full * 2 / 3
            val out = File(ctx.cacheDir, "cut_$name")
            val at = SegmentCut.cut(ctx, src, start, end, out)
            val r = MediaMetadataRetriever().apply { setDataSource(out.absolutePath) }
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
            val audio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            val frame = r.getFrameAtTime((at ?: 0L) * 1000L + 100_000L)
            r.release()
            say("SEGMENTCUT $name full=$full part=$start..$end at=$at outDur=$d size=${out.length()} audio=$audio frame=${frame != null}")
            assertTrue(at != null && d >= (end - start) && d <= (end - start) + (at ?: 0L) + 800L && frame != null)
        }
    }
}
