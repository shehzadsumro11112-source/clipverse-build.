package com.desk.browser

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * "Pull down to refresh". It WATCHES the touches of the page view (the app always answers "not handled", so every
 * touch still goes to the page exactly as before) and shows a round arrow. The page reloads when the finger lifts
 * after it was pulled down far enough. The engine itself says for every touch if the page is at its top and does
 * not use the touch ([PageView.canPull]); that answer can come a moment after the finger starts.
 */
class PullWatcher(private val container: FrameLayout) {
    /** may this touch refresh the page (see above) */
    var canPull: () -> Boolean = { false }
    var onRefresh: () -> Unit = {}

    private val density = container.resources.displayMetrics.density
    private val threshold = 120 * density
    private var startY = 0f
    private var startX = 0f
    private var tracking = false
    /** the engine said yes and the finger's place then was noted */
    private var pulling = false
    private var armed = false

    private val badge = ImageView(container.context).apply {
        setImageResource(R.drawable.ic_refresh)
        val pad = (9 * density).toInt()
        setPadding(pad, pad, pad, pad)
        elevation = 6 * density
        alpha = 0f
        visibility = View.GONE
    }

    fun colors(back: Int, arrow: Int) {
        badge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(back)
        }
        badge.imageTintList = ColorStateList.valueOf(arrow)
    }

    fun attach() {
        if (badge.parent == null) {
            val s = (42 * density).toInt()
            container.addView(badge, FrameLayout.LayoutParams(s, s, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
    }

    fun detach() {
        reset()
        if (badge.parent != null) container.removeView(badge)
    }

    private fun reset() {
        tracking = false
        pulling = false
        armed = false
        if (badge.visibility == View.VISIBLE) {
            badge.animate().cancel()
            badge.visibility = View.GONE
        }
        badge.alpha = 0f
    }

    /** called for every touch of the page while the setting is ON (the app never takes the touch away) */
    fun onTouch(v: View, ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                reset()
                tracking = true
                startY = ev.y
                startX = ev.x
            }
            MotionEvent.ACTION_POINTER_DOWN -> reset()   // two fingers = zooming, never a refresh
            MotionEvent.ACTION_MOVE -> if (tracking) {
                val dy = ev.y - startY
                val dx = Math.abs(ev.x - startX)
                if (dy < -8 * density || (!pulling && dx > dy && dx > 24 * density)) {
                    reset()
                } else if (!canPull()) {
                    if (pulling) reset()
                } else if (!pulling) {
                    // the answer has come: from here on the way is counted
                    pulling = true
                    if (dy > 24 * density) startY = ev.y - 12 * density
                } else if (dy > 14 * density) {
                    badge.bringToFront()
                    badge.visibility = View.VISIBLE
                    val part = Math.min(dy / threshold, 1f)
                    badge.alpha = 0.3f + 0.7f * part
                    badge.rotation = dy * 1.2f
                    badge.translationY = Math.min(dy * 0.55f, threshold * 0.75f) - 20 * density
                    if (!armed && dy >= threshold) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    armed = dy >= threshold
                }
            }
            MotionEvent.ACTION_UP -> {
                val fire = tracking && pulling && armed
                tracking = false
                if (fire) {
                    onRefresh()
                    badge.animate().rotationBy(540f).alpha(0f).setDuration(700).withEndAction { reset() }.start()
                } else reset()
            }
            MotionEvent.ACTION_CANCEL -> reset()
        }
    }
}
