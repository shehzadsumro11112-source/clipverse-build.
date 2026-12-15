package com.clipverse.app.studio

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

// ---------- the bar that opens at a tapped clip ----------

internal fun StudioActivity.hideClipBar() {
    clipBar?.dismiss()
    clipBar = null
}

/** Opens a small bar of buttons right above (or below) the clip: its settings, Select, Group, Link, Split, Delete, MIX. */
internal fun StudioActivity.showClipBar(clipId: Int) {
    hideClipBar()
    val clip = project.clip(clipId) ?: return
    val row = LinearLayout(this)
    row.orientation = LinearLayout.HORIZONTAL
    row.setPadding(dp(3), dp(3), dp(3), dp(3))
    val back = GradientDrawable()
    back.setColor(0xF2232428.toInt())
    back.cornerRadius = dp(8).toFloat()
    back.setStroke(dp(1), 0xFFFFD56A.toInt())
    row.background = back
    fun button(label: String, action: () -> Unit) {
        val b = TextView(this)
        b.text = label
        b.textSize = 13f
        b.setTextColor(0xFFF2F2F4.toInt())
        b.setPadding(dp(11), dp(7), dp(11), dp(7))
        b.setBackgroundResource(com.clipverse.app.R.drawable.studio_menu_bg)
        b.setOnClickListener {
            hideClipBar()
            action()
        }
        row.addView(b)
    }
    if (timeline.picking) {
        val n = timeline.picked.size
        val label = TextView(this)
        label.text = "Selected: $n"
        label.textSize = 12f
        label.setTextColor(0xFF4FD8FF.toInt())
        label.setPadding(dp(9), dp(7), dp(6), dp(7))
        row.addView(label)
        button("✓ Group ($n)") { groupPicked() }
        button("Cancel") {
            timeline.picking = false
            toast("Select off")
        }
    } else {
        timeline.selectedId = clip.id
        button("⚙ Settings") { clipSettings() }
        button("Select") { startPicking(clip) }
        if (clip.group != 0) button("Ungroup") { ungroupSelected() } else button("Group") { startPicking(clip) }
        if (clip.link != 0) button("Unlink") { unlinkSelected() }
        else if (clip.assetId != -1 && !isTitleTrack(clip.track)) button("Link") { linkSelected() }
        button("Split") { split() }
        button("Delete") { delete() }
        button(if (timeline.mixMode) "MIX off" else "MIX") { toggleMix() }
    }
    val scroll = HorizontalScrollView(this)
    scroll.isHorizontalScrollBarEnabled = false
    scroll.addView(row)
    val box = timeline.clipBox(clip.id) ?: return
    val where = IntArray(2)
    timeline.getLocationInWindow(where)
    val screenW = window.decorView.width
    row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
    val w = Math.min(row.measuredWidth, screenW - dp(8))
    val h = row.measuredHeight
    var x = (where[0] + box.centerX() - w / 2f).toInt()
    x = Math.max(dp(4), Math.min(screenW - w - dp(4), x))
    var y = (where[1] + box.top).toInt() - h - dp(3)
    if (y < dp(4)) y = (where[1] + box.bottom).toInt() + dp(3)
    val popup = PopupWindow(scroll, w, h, false)
    popup.isOutsideTouchable = false
    popup.elevation = dp(6).toFloat()
    popup.showAtLocation(timeline, Gravity.NO_GRAVITY, x, y)
    clipBar = popup
    timeline.invalidate()
}

internal fun StudioActivity.startPicking(clip: Clip) {
    timeline.picking = true
    timeline.picked.add(clip.id)
    timeline.invalidate()
    toast("Select: tap the other clips for the group (tap again to take one out), then ✓ Group")
    showClipBar(clip.id)
}

internal fun StudioActivity.groupPicked() {
    val ids = timeline.picked.toList()
    if (ids.size < 2) {
        toast("Tap at least 2 clips for a group")
        if (ids.isNotEmpty()) showClipBar(ids.last())
        return
    }
    val before = project.state()
    project.makeGroup(ids)
    project.remember(before)
    timeline.picking = false
    timeline.selectedId = ids.first()
    changed()
    toast("Group of ${ids.size} clips: they move, split and delete together")
}

internal fun StudioActivity.ungroupSelected() {
    val clip = selectedClip() ?: return
    val before = project.state()
    if (!project.ungroup(clip)) {
        toast("This clip is not in a group")
        return
    }
    project.remember(before)
    changed()
    toast("Ungrouped: each clip moves on its own")
}

/** The settings of the selected clip: picture settings for a video or photo, sound settings for a sound. */
internal fun StudioActivity.clipSettings() {
    val clip = selectedClip() ?: return
    // numbers are the items of the Clip menu
    val items: List<Pair<String, Int>> = when {
        clip.assetId == -1 -> listOf("Edit Title" to 14, "Layouter" to 8, "Keyframes" to 16, "Mask" to 17,
            "Move / Size (Big Screen)" to 23, "Clip Colour" to 32, "Rename Clip" to 33, "Remove Effects" to 15)
        !isVideoTrack(clip.track) -> listOf("Volume / Fade" to 11, "Audio Filters" to 12, "Speed" to 13,
            "Slip / Slide / Roll" to 20, "Loudness (LUFS)" to 37, "Clip Colour" to 32, "Rename Clip" to 33,
            "Clip Properties" to 34, "Remove Effects" to 15)
        project.asset(clip.assetId)?.isNested() == true -> listOf("Open Nested Sequence" to 38, "Layouter" to 8,
            "Colour Correction" to 9, "Keyframes" to 16, "Mask" to 17, "Speed" to 13, "Volume / Fade" to 11,
            "Move / Size (Big Screen)" to 23, "Clip Colour" to 32, "Rename Clip" to 33, "Clip Properties" to 34, "Remove Effects" to 15)
        project.asset(clip.assetId)?.isAdjustment() == true -> listOf("Colour Correction" to 9, "Keyframes" to 16,
            "Mask" to 17, "Clip Colour" to 32, "Rename Clip" to 33, "Remove Effects" to 15)
        else -> listOf("Layouter" to 8, "Colour Correction" to 9, "Chroma Key" to 10, "Speed" to 13,
            "Keyframes" to 16, "Mask" to 17, "Motion Tracker" to 18, "Stabilizer" to 19, "Freeze Frame" to 7,
            "Slip / Slide / Roll" to 20, "Volume / Fade" to 11, "Separate Audio" to 6, "Create Still Image" to 28,
            "Move / Size (Big Screen)" to 23, "Scene Detection" to 35, "Adjustment Clip above" to 36,
            "Clip Colour" to 32, "Rename Clip" to 33, "Clip Properties" to 34, "Nest Selected Clips" to 39,
            "Remove Effects" to 15)
    }
    val title = (if (isVideoTrack(clip.track)) "Picture" else "Sound") + " settings · " + TRACK_NAMES[clip.track]
    list(title, items.map { it.first }.toTypedArray()) { clipAction(items[it].second) }
}
