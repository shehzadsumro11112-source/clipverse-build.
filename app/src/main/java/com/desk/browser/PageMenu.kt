package com.desk.browser

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView

/**
 * The browser's menu, like Chrome's: a row of icons at the top (forward, bookmark, download page, page info, reload),
 * the things used every day below it, and the rest behind "More tools".
 */
class PageMenu(private val a: Activity, private val p: MainActivity.Palette, private val pick: (Int) -> Unit) {
    class Item(val id: Int, val icon: Int, val title: String, val checked: Boolean? = null, val enabled: Boolean = true)

    private val density = a.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private var window: PopupWindow? = null
    private val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

    val open: Boolean get() = window?.isShowing == true
    fun close() {
        window?.dismiss()
    }

    private fun ripple(oval: Boolean): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf((p.icon and 0x00FFFFFF) or 0x33000000), null,
        GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            setColor(-1)
        }
    )

    private fun line() = View(a).apply {
        setBackgroundColor((p.icon and 0x00FFFFFF) or 0x33000000)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(1))).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        }
    }

    private fun choose(i: Item) {
        close()
        pick(i.id)
    }

    private fun row(icon: Int, title: String, end: Int?, on: Boolean = true, click: () -> Unit): View = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), 0, dp(16), 0)
        minimumHeight = dp(48)
        background = ripple(false)
        alpha = if (on) 1f else 0.4f
        isEnabled = on
        contentDescription = title
        addView(ImageView(a).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(p.icon)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        addView(TextView(a).apply {
            text = title
            textSize = 15.5f
            setTextColor(p.text)
            maxLines = 2
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(18)
            topMargin = dp(6)
            bottomMargin = dp(6)
        })
        if (end != null) addView(ImageView(a).apply {
            setImageResource(end)
            imageTintList = ColorStateList.valueOf(if (end == R.drawable.ic_check_on) p.accent else p.icon)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        if (on) setOnClickListener { click() }
    }

    private fun fill(top: List<Item>, groups: List<List<Item>>, more: List<List<Item>>) {
        box.removeAllViews()
        box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(4), dp(6), 0)
            for (i in top) addView(ImageView(a).apply {
                setImageResource(i.icon)
                imageTintList = ColorStateList.valueOf(if (i.checked == true) p.accent else p.icon)
                alpha = if (i.enabled) 1f else 0.35f
                contentDescription = i.title
                if (android.os.Build.VERSION.SDK_INT >= 26) tooltipText = i.title
                background = ripple(true)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(12), dp(12), dp(12), dp(12))
                if (i.enabled) setOnClickListener { choose(i) }
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
        })
        box.addView(line())
        for ((n, g) in groups.withIndex()) {
            if (g.isEmpty()) continue
            if (n > 0) box.addView(line())
            for (i in g) box.addView(row(i.icon, i.title, i.checked?.let { if (it) R.drawable.ic_check_on else R.drawable.ic_check_off }, i.enabled) { choose(i) })
            // "More tools" sits before the last group (Settings, Exit)
            if (n == groups.size - 2) box.addView(row(R.drawable.ic_tools, "More tools", R.drawable.ic_chevron) { fillMore(top, groups, more) })
        }
    }

    private fun fillMore(top: List<Item>, groups: List<List<Item>>, more: List<List<Item>>) {
        box.removeAllViews()
        box.addView(row(R.drawable.ic_arrow_back, "More tools", null) { fill(top, groups, more); scroll?.scrollTo(0, 0) })
        for (g in more) {
            if (g.isEmpty()) continue
            box.addView(line())
            for (i in g) box.addView(row(i.icon, i.title, i.checked?.let { if (it) R.drawable.ic_check_on else R.drawable.ic_check_off }, i.enabled) { choose(i) })
        }
        scroll?.scrollTo(0, 0)
    }

    private var scroll: ScrollView? = null

    fun show(anchor: View, top: List<Item>, groups: List<List<Item>>, more: List<List<Item>>) {
        fill(top, groups, more)
        val sv = ScrollView(a).apply {
            isVerticalScrollBarEnabled = true
            background = GradientDrawable().apply {
                cornerRadius = 18 * density
                setColor(p.menu)
            }
            clipToOutline = true
            setPadding(0, dp(6), 0, dp(8))
            clipToPadding = false
            addView(box)
        }
        scroll = sv
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val y = loc[1]
        val room = anchor.rootView.height - y - dp(24)
        val width = dp(286).coerceAtMost(anchor.rootView.width - dp(16))
        sv.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val w = PopupWindow(sv, width, if (sv.measuredHeight > room) room else ViewGroup.LayoutParams.WRAP_CONTENT, true)
        w.elevation = 12 * density
        w.setBackgroundDrawable(GradientDrawable().apply { cornerRadius = 18 * density; setColor(p.menu) })
        w.isOutsideTouchable = true
        w.animationStyle = android.R.style.Animation_Dialog
        w.showAtLocation(anchor, Gravity.TOP or Gravity.END, dp(8), y)
        window = w
    }
}
