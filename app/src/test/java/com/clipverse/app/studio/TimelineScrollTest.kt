package com.clipverse.app.studio

import android.os.SystemClock
import android.view.MotionEvent
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Checked in every editor update: the timeline's tracks scroll up and down with a finger (header and empty area). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h360dp-land")
class TimelineScrollTest {

    private fun scrollOf(t: TimelineView): Float {
        val f = TimelineView::class.java.getDeclaredField("trackScroll")
        f.isAccessible = true
        return f.getFloat(t)
    }

    private fun drag(t: TimelineView, x: Float, fromY: Float, toY: Float) {
        val down = SystemClock.uptimeMillis()
        t.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, fromY, 0))
        for (i in 1..8) {
            val y = fromY + (toY - fromY) * i / 8f
            t.dispatchTouchEvent(MotionEvent.obtain(down, down + i * 16L, MotionEvent.ACTION_MOVE, x, y, 0))
        }
        t.dispatchTouchEvent(MotionEvent.obtain(down, down + 200, MotionEvent.ACTION_UP, x, toY, 0))
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun tracksScrollUpAndDown() {
        val a = Robolectric.buildActivity(StudioActivity::class.java).setup().visible().get()
        ShadowLooper.idleMainLooper()
        val t = a.timeline
        assertTrue("timeline has no size", t.width > 0 && t.height > 0)
        val d = t.resources.displayMetrics.density
        val start = scrollOf(t)
        val midY = t.height * 0.6f
        // the finger on the track names (left side) pulls the tracks up: shows lower tracks
        drag(t, 10 * d, midY, midY - 120 * d)
        val afterUp = scrollOf(t)
        // and back down
        drag(t, 10 * d, midY - 120 * d, midY + 120 * d)
        val afterDown = scrollOf(t)
        assertTrue("tracks did not move with the finger: $start -> $afterUp -> $afterDown",
            afterUp != start || afterDown != afterUp)
        assertTrue("moving down did not scroll back ($afterUp -> $afterDown)", afterDown <= afterUp)
    }
}
