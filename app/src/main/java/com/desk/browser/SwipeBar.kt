package com.desk.browser

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout

/**
 * The toolbar. A swipe to the side over it goes to the next or previous tab and a swipe down opens the tab screen,
 * like Chrome; taps go to the buttons as usual.
 */
class SwipeBar(c: Context, a: AttributeSet?) : LinearLayout(c, a) {
    /** +1 = the next tab, -1 = the one before */
    var onSide: (Int) -> Unit = {}
    var onDown: () -> Unit = {}

    private val slop = ViewConfiguration.get(c).scaledTouchSlop * 2
    private val far = 56 * resources.displayMetrics.density
    private var x0 = 0f
    private var y0 = 0f

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = ev.x
                y0 = ev.y
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = Math.abs(ev.x - x0)
                val dy = ev.y - y0
                // clearly a swipe: the button under the finger gets a cancel and the swipe is watched here
                if ((dx > slop && dx > 2 * Math.abs(dy)) || (dy > slop && dy > 2 * dx)) return true
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) return true
        if (ev.actionMasked == MotionEvent.ACTION_UP) {
            val dx = ev.x - x0
            val dy = ev.y - y0
            if (Math.abs(dx) > far && Math.abs(dx) > 2 * Math.abs(dy)) onSide(if (dx < 0) 1 else -1)
            else if (dy > far && dy > 2 * Math.abs(dx)) onDown()
        }
        return true
    }
}
