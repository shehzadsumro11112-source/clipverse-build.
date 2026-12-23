package com.clipverse.app.feature.proeditor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmartToolsTest {
    @Test fun trackPathIsFollowedBetweenPoints() {
        val p = listOf(TrackPt(0, 0f, 0f), TrackPt(100, 0.1f, -0.2f), TrackPt(200, 0.2f, -0.2f))
        assertEquals(0f to 0f, trackOffset(p, -5))
        val mid = trackOffset(p, 50)
        assertEquals(0.05f, mid.first, 1e-4f); assertEquals(-0.1f, mid.second, 1e-4f)
        assertEquals(0.2f to -0.2f, trackOffset(p, 999))
        assertEquals(0f to 0f, trackOffset(emptyList(), 50))
    }

    @Test fun trackedTextMovesInTheAnimationMaths() {
        val t = TextItem(1, "hi", TextKind.STICKER, 1000, 3000, sizeFrac = 0.1f, y = 0.5f, track = listOf(TrackPt(0, 0f, 0f), TrackPt(1000, 0.3f, 0.1f)))
        assertTrue(t.isMoving)
        val a = textAnimAt(t, 2000)
        assertEquals(0.3f, a.dx, 1e-4f); assertEquals(0.1f, a.dy, 1e-4f)
        val old = TextItem(2, "x", TextKind.TEXT, 0, 1000, sizeFrac = 0.1f, y = 0.5f)
        assertTrue(!old.isMoving)
    }

    @Test fun templatesAreRealEdits() {
        val all = editorTemplates
        assertTrue(all.size >= 20)
        assertTrue(all.all { it.cutMs > 0 && it.transition != 0 && it.mood != null })
        val viral = all.first { it.name == "Viral Pop" }
        assertTrue(viral.cutMs < 1000)
        val cine = all.first { it.name == "Cinematic" }
        assertTrue(cine.cutMs > 1500)
    }

    @Test fun canvasMapForAWideClipInPortrait() {
        val c = Clip(1, android.net.Uri.EMPTY, 10_000, 0, 10_000, 1920, 1080)
        val m = CanvasMap(c, 9f / 16f)
        val (x, y) = m.toFrame(0.5f, 0.5f)
        assertEquals(0.5f, x, 1e-4f); assertEquals(0.5f, y, 1e-4f)
        // the portrait window shows ~31.6 % of the width: the canvas edge is 0.342 / 0.658 of the frame
        assertEquals(0.342f, m.toFrame(0f, 0.5f).first, 0.002f)
    }

    /** A textured square moves 6 px right and 4 px down on a noisy background: the tracker must find it. */
    @Test fun trackerFindsTheMovedThing() {
        val w = 192; val h = 108
        val rnd = java.util.Random(7)
        val bg = IntArray(w * h) { 60 + rnd.nextInt(40) }
        fun frame(ox: Int, oy: Int): GrayFrame {
            val px = bg.copyOf()
            for (j in 0 until 20) for (i in 0 until 20) {
                val v = if ((i / 4 + j / 4) % 2 == 0) 230 else 20       // checker pattern
                px[(oy + j) * w + (ox + i)] = v
            }
            return GrayFrame(w, h, px)
        }
        val a = frame(80, 40); val b = frame(86, 44)
        val tpl = MotionTracker.cut(a, 90, 50, 20, 20)
        val found = MotionTracker.search(b, tpl, 20, 20, 90, 50, 16)!!
        assertEquals(96, found.first); assertEquals(54, found.second)
        // brighter frame (light changed): still found
        val brighter = GrayFrame(w, h, b.px.map { minOf(255, it + 25) }.toIntArray())
        val f2 = MotionTracker.search(brighter, tpl, 20, 20, 90, 50, 16)!!
        assertEquals(96, f2.first); assertEquals(54, f2.second)
    }
}
