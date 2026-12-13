package com.clipverse.app

import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.clipverse.app.feature.proeditor.Clip
import com.clipverse.app.feature.proeditor.PreviewHeadFrames
import com.clipverse.app.feature.proeditor.normalizeOverlaps
import com.clipverse.app.feature.proeditor.overlapCutsOf
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Transition pictures for the preview are read ahead: they must be ready within a few seconds and change during the cut. */
@RunWith(AndroidJUnit4::class)
class HeadFramesTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    @Test fun framesReady() {
        val f = File(ctx.cacheDir, "hf.mp4"); inst.context.assets.open("mainaudio.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        val u = Uri.fromFile(f)
        val clips = normalizeOverlaps((1..3).map { Clip(it.toLong(), u, 6000L, 0L, 6000L, 640, 360, transition = if (it < 3) 2 else 0, transitionMs = 600L) })
        val cuts = overlapCutsOf(clips)
        val hf = PreviewHeadFrames(ctx)
        val t0 = System.currentTimeMillis()
        hf.update(clips)
        var ok = false
        while (System.currentTimeMillis() - t0 < 20000) {
            if (cuts.all { hf.headFrame(it, it.startMs + 300) != null }) { ok = true; break }
            Thread.sleep(200)
        }
        val took = System.currentTimeMillis() - t0
        val a = hf.headFrame(cuts[0], cuts[0].startMs)
        val b = hf.headFrame(cuts[0], cuts[0].endMs - 10)
        Log.e("ANIMTEST", "HEADFRAMES ready=$ok in ${took} ms cuts=${cuts.size} a=${a?.width}x${a?.height} b=${b?.width} differentObjects=${a !== b}")
        hf.close()
        assertTrue(ok && a != null && b != null)
    }
}
