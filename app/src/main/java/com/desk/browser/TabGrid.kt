package com.desk.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView

/**
 * The screen with all open tabs, like Chrome's: a picture, the site's icon and the title of every tab, two lists
 * (normal and Incognito), close with X or by swiping a card away.
 */
@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
class TabGrid(
    private val a: Activity, private val host: ViewGroup, private val p: MainActivity.Palette,
    private val dark: MainActivity.Palette, private val acts: Actions
) {
    interface Actions {
        fun tabs(): List<Tab>
        fun current(): Tab?
        fun title(t: Tab): String
        fun open(t: Tab)
        fun close(t: Tab)
        fun menu(t: Tab, anchor: View)
        fun newTab(incognito: Boolean)
        fun gridMenu(anchor: View, incognito: Boolean)
        /** the other list (normal or Incognito) is shown now */
        fun looks()
        fun closed()
    }

    private val density = a.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private var private_ = acts.current()?.incognito == true
    val incognito: Boolean get() = private_
    private val colors: MainActivity.Palette get() = if (private_) dark else p
    private var shown: List<Tab> = emptyList()

    private val root = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        isFocusable = true
    }
    private val bar = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(6), 0)
    }
    private val normalBtn = TextView(a)
    private val privateBtn = ImageView(a)
    private val empty = TextView(a)
    private val list = RecyclerView(a)

    private class TopCrop(c: Context) : androidx.appcompat.widget.AppCompatImageView(c) {
        init { scaleType = ScaleType.MATRIX }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            fit()
        }
        override fun setImageBitmap(bm: Bitmap?) {
            super.setImageBitmap(bm)
            fit()
        }
        private fun fit() {
            val d = drawable ?: return
            if (width == 0 || d.intrinsicWidth <= 0) return
            val s = maxOf(width / d.intrinsicWidth.toFloat(), height / d.intrinsicHeight.toFloat())
            imageMatrix = Matrix().apply { setScale(s, s); postTranslate((width - d.intrinsicWidth * s) / 2f, 0f) }
        }
    }

    private inner class Card : RecyclerView.ViewHolder(LinearLayout(a)) {
        val box = itemView as LinearLayout
        val icon = ImageView(a)
        val title = TextView(a)
        val close = ImageView(a)
        val pic = TopCrop(a)
        val big = ImageView(a)
        var tab: Tab? = null

        init {
            box.orientation = LinearLayout.VERTICAL
            box.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
            box.setPadding(dp(3), dp(3), dp(3), dp(3))
            val head = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, 0, 0)
            }
            head.addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)))
            title.textSize = 13f
            title.setSingleLine()
            title.ellipsize = TextUtils.TruncateAt.END
            head.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            close.setImageResource(R.drawable.ic_close)
            close.setPadding(dp(9), dp(9), dp(9), dp(9))
            head.addView(close, LinearLayout.LayoutParams(dp(38), dp(38)))
            box.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
            val frame = FrameLayout(a)
            frame.clipToOutline = true
            frame.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, 10 * density)
            }
            frame.addView(pic, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            frame.addView(big, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            box.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardHeight()))
            box.setOnClickListener { tab?.let { acts.open(it) } }
            box.setOnLongClickListener { tab?.let { acts.menu(it, box) }; true }
            close.setOnClickListener { tab?.let { remove(it) } }
        }

        fun bind(t: Tab) {
            tab = t
            val c = colors
            val on = t === acts.current()
            title.text = acts.title(t)
            title.setTextColor(if (on) onAccent(c) else c.text)
            close.imageTintList = ColorStateList.valueOf(if (on) onAccent(c) else c.icon)
            close.contentDescription = "Close tab ${acts.title(t)}"
            close.visibility = if (t.pinned) View.INVISIBLE else View.VISIBLE
            box.contentDescription = acts.title(t)
            box.background = GradientDrawable().apply {
                cornerRadius = 14 * density
                setColor(if (on) c.accent else c.omnibox)
                if (t.group.isNotBlank() && !on) setStroke(dp(2), MainActivity.GROUP_COLORS[t.groupColor.coerceIn(0, MainActivity.GROUP_COLORS.size - 1)])
            }
            pic.setBackgroundColor(c.home)
            val b = t.icon ?: Icons.get(a, t.url) { x -> if (tab === t) showIcon(t, x) }
            showIcon(t, b)
            pic.setImageBitmap(t.thumb)
            big.isVisible = t.thumb == null
            big.setImageResource(if (t.isHome) R.drawable.ic_home else R.drawable.ic_public)
            big.imageTintList = ColorStateList.valueOf(c.hint)
            if (t.thumb == null && !t.isHome && !t.incognito) TabStore.picture(a, t.key) { x ->
                if (t.thumb == null) t.thumb = x
                if (tab === t) { pic.setImageBitmap(t.thumb); big.isVisible = false }
            }
        }

        private fun showIcon(t: Tab, b: Bitmap?) {
            val on = t === acts.current()
            if (b != null && !t.isHome) {
                icon.setImageBitmap(b)
                icon.imageTintList = null
            } else {
                icon.setImageResource(if (t.incognito) R.drawable.ic_incognito else if (t.isHome) R.drawable.ic_home else R.drawable.ic_public)
                icon.imageTintList = ColorStateList.valueOf(if (on) onAccent(colors) else colors.icon)
            }
        }
    }

    private fun onAccent(c: MainActivity.Palette): Int = if (c === p && c.frame == 0xFFDEE1E6.toInt()) -1 else 0xFF202124.toInt()

    private val adapter = object : RecyclerView.Adapter<Card>() {
        override fun getItemCount() = shown.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Card()
        override fun onBindViewHolder(h: Card, i: Int) = h.bind(shown[i])
    }

    private fun columns(): Int = (a.resources.configuration.screenWidthDp / 190).coerceIn(2, 5)
    private fun cardHeight(): Int {
        val w = a.resources.displayMetrics.widthPixels / columns()
        val land = a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        return if (land) (w * 0.62f).toInt() else (w * 1.12f).toInt()
    }

    val open: Boolean get() = root.parent != null

    private fun barButton(icon: Int, text: String, click: (View) -> Unit) = ImageView(a).apply {
        setImageResource(icon)
        contentDescription = text
        setPadding(dp(12), dp(12), dp(12), dp(12))
        setOnClickListener { click(it) }
    }

    fun show() {
        val plus = barButton(R.drawable.ic_add, "New tab") { close(); acts.newTab(private_) }
        val dots = barButton(R.drawable.ic_more_vert, "Tab options") { acts.gridMenu(it, private_) }
        bar.addView(plus, LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        normalBtn.gravity = Gravity.CENTER
        normalBtn.textSize = 13f
        normalBtn.typeface = android.graphics.Typeface.DEFAULT_BOLD
        normalBtn.contentDescription = "Tabs"
        normalBtn.setOnClickListener { switchTo(false) }
        val wrap = FrameLayout(a)
        wrap.setOnClickListener { switchTo(false) }
        wrap.addView(normalBtn, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        bar.addView(wrap, LinearLayout.LayoutParams(dp(56), dp(48)))
        privateBtn.setImageResource(R.drawable.ic_incognito)
        privateBtn.contentDescription = "Incognito tabs"
        privateBtn.setPadding(dp(16), dp(12), dp(16), dp(12))
        privateBtn.setOnClickListener { switchTo(true) }
        bar.addView(privateBtn, LinearLayout.LayoutParams(dp(56), dp(48)))
        bar.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(dots, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        empty.gravity = Gravity.CENTER
        empty.textSize = 16f
        empty.setPadding(dp(32), dp(60), dp(32), 0)
        root.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        list.layoutManager = GridLayoutManager(a, columns())
        list.adapter = adapter
        list.setPadding(dp(6), dp(2), dp(6), dp(24))
        list.clipToPadding = false
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false
            override fun getSwipeDirs(r: RecyclerView, v: RecyclerView.ViewHolder) =
                if ((v as? Card)?.tab?.pinned == true) 0 else super.getSwipeDirs(r, v)
            override fun onSwiped(v: RecyclerView.ViewHolder, d: Int) {
                (v as? Card)?.tab?.let { remove(it) }
            }
        }).attachToRecyclerView(list)
        host.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(120).start()
        refresh()
        val i = shown.indexOf(acts.current())
        if (i > 2) list.scrollToPosition(i)
    }

    fun pad(l: Int, t: Int, r: Int, b: Int) = root.setPadding(l, t, r, b)

    private fun switchTo(incognito: Boolean) {
        if (private_ == incognito) return
        private_ = incognito
        shown = acts.tabs().filter { it.incognito == private_ }
        adapter.notifyDataSetChanged()
        paint()
        acts.looks()
    }

    private fun remove(t: Tab) {
        val i = shown.indexOf(t)
        if (i < 0) return
        shown = shown - t
        adapter.notifyItemRemoved(i)
        acts.close(t)
        refresh()
    }

    /** the list again after a change; when the same tabs are shown only their looks are updated */
    fun refresh() {
        if (!open) return
        val now = acts.tabs().filter { it.incognito == private_ }
        if (now == shown) adapter.notifyItemRangeChanged(0, shown.size, "looks") else {
            shown = now
            adapter.notifyDataSetChanged()
        }
        paint()
    }

    private fun paint() {
        val c = colors
        root.setBackgroundColor(c.home)
        val all = acts.tabs()
        val normal = all.count { !it.incognito }
        normalBtn.text = if (normal > 99) ":D" else normal.toString()
        normalBtn.setTextColor(if (private_) c.hint else c.accent)
        normalBtn.background = GradientDrawable().apply {
            cornerRadius = 6 * density
            setStroke(dp(2), if (private_) c.hint else c.accent)
        }
        privateBtn.imageTintList = ColorStateList.valueOf(if (private_) c.accent else c.hint)
        for (i in 0 until bar.childCount) (bar.getChildAt(i) as? ImageView)?.takeIf { it !== privateBtn }?.imageTintList = ColorStateList.valueOf(c.icon)
        empty.isVisible = shown.isEmpty()
        empty.setTextColor(c.hint)
        empty.text = if (private_) "No Incognito tabs.\nPress + to open one: its pages are not kept in History." else "No tabs"
    }

    fun close() {
        if (!open) return
        host.removeView(root)
        acts.closed()
    }
}
