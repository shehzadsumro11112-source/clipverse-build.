package com.desk.browser

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * "Pull down to refresh". It is only used while the setting is ON. It WATCHES the touches of the page
 * view (the app always answers "not handled", so every touch still goes to the page exactly as before) and
 * shows a round arrow. When a finger starts while the page is at its very top and is pulled down far
 * enough, [onRefresh] is called when the finger lifts. While the setting is OFF nothing is installed.
 * (The page's touch listener itself is set by MainActivity, which also serves the video controls.)
 */
class PullWatcher(private val container: FrameLayout) {
    /** is the page scrolled to the very top right now */
    var atTop: () -> Boolean = { false }
    var onRefresh: () -> Unit = {}

    private val density = container.resources.displayMetrics.density
    private val threshold = 110 * density
    private var startY = 0f
    private var startX = 0f
    private var tracking = false
    private var armed = false

    private val badge = TextView(container.context).apply {
        text = "\u21BB"
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#1a73e8"))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        elevation = 6 * density
        alpha = 0f
        visibility = View.GONE
    }

    fun attach() {
        if (badge.parent == null) {
            val s = (40 * density).toInt()
            container.addView(badge, FrameLayout.LayoutParams(s, s, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
    }

    fun detach() {
        reset()
        if (badge.parent != null) container.removeView(badge)
    }

    private fun reset() {
        tracking = false
        armed = false
        badge.visibility = View.GONE
        badge.alpha = 0f
    }

    /** called for every touch of the page while the setting is ON (the app never takes the touch away) */
    fun onTouch(v: View, ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                if (atTop()) {
                    tracking = true
                    startY = ev.y
                    startX = ev.x
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> reset()   // two fingers = zooming, never a refresh
            MotionEvent.ACTION_MOVE -> if (tracking) {
                val dy = ev.y - startY
                val dx = Math.abs(ev.x - startX)
                if (dy < -8 * density || !atTop() || (dx > dy && dx > 24 * density)) {
                    reset()
                } else if (dy > 12 * density) {
                    badge.visibility = View.VISIBLE
                    badge.alpha = Math.min(dy / threshold, 1f)
                    badge.rotation = dy
                    badge.translationY = Math.min(dy * 0.5f, threshold * 0.7f)
                    armed = dy >= threshold
                }
            }
            MotionEvent.ACTION_UP -> {
                val fire = tracking && armed && atTop()
                reset()
                if (fire) onRefresh()
            }
            MotionEvent.ACTION_CANCEL -> reset()
        }
    }
}
