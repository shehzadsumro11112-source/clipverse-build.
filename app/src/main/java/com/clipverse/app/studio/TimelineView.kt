package com.clipverse.app.studio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.DragEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration

class TimelineView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    interface Listener {
        fun onSeek(time: Float)
        fun onSelect(clipId: Int)
        fun onChanged()
        fun onDropAsset(assetId: Int, track: Int, time: Float)
        fun onDropTransition(name: String, track: Int, time: Float)
        /** what: 0 = lock, 1 = show / mute */
        fun onTrackButton(track: Int, what: Int)
        /** A clip was tapped (not dragged): its own bar of settings opens there. */
        fun onTapClip(clipId: Int) {}
        /** A finger touched the timeline: the clip bar closes. */
        fun onTouchStart() {}
    }

    var project = Project()
    /** small picture of a clip's media, shown on video clips */
    var thumbFor: ((Asset) -> android.graphics.Bitmap?)? = null
    var listener: Listener? = null
    var playhead = 0f
    var selectedId = -1
    var snapping = true
    var ripple = false
    /** MIX: the opacity line on video clips and the volume line on sound clips, edited with a finger. */
    var mixMode = false
        set(value) {
            field = value
            invalidate()
        }
    /** Select: each tapped clip is added (or taken away again); nothing moves. Used to make a group. */
    var picking = false
        set(value) {
            field = value
            if (!value) picked.clear()
            invalidate()
        }
    val picked = LinkedHashSet<Int>()

    private val density = resources.displayMetrics.density
    private var pxPerSec = 26f * density
    private var scrollSec = 0f
    private val headerW = 72f * density
    private val rulerH = 15f * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val shape = Path()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val NONE = 0
    private val SCRUB = 1
    private val PAN = 2
    private val CLIP = 3
    private val TRIM_START = 4
    private val TRIM_END = 5
    private val HEADER = 6
    private val LINE = 7
    private val PICK = 8
    private var pickId = -1
    private var groupOld: Map<Int, Float> = emptyMap()
    private var linePoint = -1       // index of the point being dragged
    private val holdToDelete = Runnable { deletePoint() }
    private var mode = 0
    private var downX = 0f
    private var downY = 0f
    private var downScroll = 0f
    private var grabSec = 0f
    private var moved = false
    private var before: State? = null
    private var oldStart = 0f
    private var oldEnd = 0f
    private var dropTrack = -1
    private var dropTime = 0f
    private var dropLength = 3f

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom(detector.scaleFactor)
            return true
        }
    })

    // only the tracks the project has are shown (V5–V8 and A5–A8 come with "Add Track")
    private var rows = IntArray(0)
    private val rowOf = IntArray(TRACKS)
    private fun updateRows() {
        val shown = project.shownTracks()
        if (shown.contentEquals(rows)) return
        rows = shown
        java.util.Arrays.fill(rowOf, -1)
        for ((row, track) in rows.withIndex()) rowOf[track] = row
    }
    private fun rowCount() = Math.max(1, rows.size)

    // tracks stay big enough for a finger; the ones that do not fit are reached by swiping
    private fun trackH() = Math.max((height - rulerH) / Math.min(rowCount(), 9).toFloat(), 21 * density)
    private var trackScroll = -1f
    private var downTrackScroll = 0f
    private var revealedId = -1
    private fun maxTrackScroll() = Math.max(0f, rowCount() * trackH() - (height - rulerH))
    private fun limitTrackScroll(value: Float) = Math.max(0f, Math.min(maxTrackScroll(), value))
    /** Top of a track's row; a track that is not shown is placed far below the view. */
    private fun topOf(track: Int) =
        if (rowOf[track] < 0) height + 1000 * density else rulerH + rowOf[track] * trackH() - trackScroll

    /** Brings a track into view (after "Add Track" or when its clip is picked). */
    fun showTrack(track: Int) {
        updateRows()
        if (track in 0 until TRACKS && rowOf[track] >= 0) reveal(track)
        invalidate()
    }

    private fun reveal(track: Int) {
        if (rowOf[track] < 0) return
        val top = rowOf[track] * trackH()
        if (top < trackScroll) trackScroll = limitTrackScroll(top)
        else if (top + trackH() > trackScroll + height - rulerH)
            trackScroll = limitTrackScroll(top + trackH() - (height - rulerH))
    }

    /** While something is dragged to the top or bottom edge the tracks move along. */
    private fun scrollAtEdge(y: Float) {
        // only the ruler and the very bottom count, so dragging along V3 or A2 does not move anything
        if (y < rulerH) trackScroll = limitTrackScroll(trackScroll - 5 * density)
        else if (y > height - 7 * density) trackScroll = limitTrackScroll(trackScroll + 5 * density)
    }
    private fun xOf(sec: Float) = headerW + (sec - scrollSec) * pxPerSec
    private fun secOf(x: Float) = Math.max(0f, scrollSec + (x - headerW) / pxPerSec)
    private fun trackOf(y: Float): Int {
        updateRows()
        if (rows.isEmpty()) return V1
        return rows[Math.max(0, Math.min(rows.size - 1, ((y - rulerH + trackScroll) / trackH()).toInt()))]
    }

    /** Zoom compared with the starting zoom, in percent. */
    /** Keeps the place, zoom and selection when the screen is turned. */
    fun copyFrom(old: TimelineView) {
        playhead = old.playhead
        selectedId = old.selectedId
        snapping = old.snapping
        ripple = old.ripple
        pxPerSec = old.pxPerSec
        scrollSec = old.scrollSec
        mixMode = old.mixMode
        picking = old.picking
        picked.addAll(old.picked)
    }

    /** Where the clip is drawn, in this view's pixels; null when it is not on screen. */
    fun clipBox(id: Int): RectF? {
        val c = project.clip(id) ?: return null
        if (rowOf[c.track] < 0) return null
        val top = topOf(c.track)
        if (top + trackH() < rulerH || top > height) return null
        return RectF(Math.max(headerW, xOf(c.start)), Math.max(rulerH, top), Math.min(width.toFloat(), xOf(c.end)), Math.min(height.toFloat(), top + trackH()))
    }

    fun scalePercent() = Math.round(pxPerSec / (26f * density) * 100)

    fun zoom(factor: Float) {
        pxPerSec = Math.max(2f * density, Math.min(140f * density, pxPerSec * factor))
        keepPlayheadVisible()
        invalidate()
    }

    fun fit() {
        val len = Math.max(10f, project.length())
        pxPerSec = Math.max(1f, (width - headerW - 16 * density) / len)
        scrollSec = 0f
        invalidate()
    }

    fun keepPlayheadVisible() {
        if (width == 0) return
        val visible = (width - headerW) / pxPerSec
        if (playhead < scrollSec || playhead > scrollSec + visible * 0.92f) {
            scrollSec = Math.max(0f, playhead - visible * 0.3f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        updateRows()
        val th = trackH()
        // first time: start at V4 (T1 is one swipe up)
        if (trackScroll < 0f) trackScroll = Math.max(0, rowOf[V1 - 3]) * th
        trackScroll = limitTrackScroll(trackScroll)
        if (selectedId != revealedId) {
            revealedId = selectedId
            val chosen = project.clip(selectedId)
            if (chosen != null) reveal(chosen.track)
        }
        canvas.drawColor(0xFF222326.toInt())
        paint.style = Paint.Style.FILL

        canvas.save()
        canvas.clipRect(0f, rulerH, width.toFloat(), height.toFloat())
        for (i in rows) {
            paint.color = if (isTitleTrack(i)) 0xFF2B2634.toInt() else if (isVideoTrack(i)) 0xFF26282D.toInt() else 0xFF232A27.toInt()
            canvas.drawRect(headerW, topOf(i) + 1, width.toFloat(), topOf(i) + th, paint)
        }
        canvas.restore()

        canvas.save()
        canvas.clipRect(headerW, 0f, width.toFloat(), height.toFloat())
        drawRange(canvas)
        drawRuler(canvas)
        canvas.save()
        canvas.clipRect(headerW, rulerH, width.toFloat(), height.toFloat())
        for (c in project.clips) drawClip(canvas, c, th)
        for (c in project.clips) if (c.transition != "None" && isVideoTrack(c.track)) drawTransitionMark(canvas, c, th)
        for (i in rows) {
            if (project.hidden[i] || project.locked[i]) {
                paint.color = if (project.hidden[i]) 0x99000000.toInt() else 0x33FF4B4B
                canvas.drawRect(headerW, topOf(i) + 1, width.toFloat(), topOf(i) + th, paint)
            }
        }
        if (dropTrack >= 0) {
            paint.color = 0x66E5B94E
            canvas.drawRect(xOf(dropTime), topOf(dropTrack), xOf(dropTime + dropLength), topOf(dropTrack) + th, paint)
        }
        canvas.restore()
        for (m in project.markers) drawMarker(canvas, m)
        val px = xOf(playhead)
        paint.color = 0xFFFF4B4B.toInt()
        canvas.drawRect(px - density * 0.8f, 0f, px + density * 0.8f, height.toFloat(), paint)
        canvas.drawCircle(px, 5 * density, 5 * density, paint)
        canvas.restore()

        canvas.save()
        canvas.clipRect(0f, rulerH, headerW, height.toFloat())
        for (i in rows) drawHeader(canvas, i, topOf(i), th)
        canvas.restore()

        // scroll bar at the right edge
        if (maxTrackScroll() > 0f) {
            val view = height - rulerH
            val bar = view * view / (rowCount() * th)
            val from = rulerH + (view - bar) * (trackScroll / maxTrackScroll())
            paint.style = Paint.Style.FILL
            paint.color = 0x88E5B94E.toInt()
            canvas.drawRect(width - 3 * density, from, width.toFloat(), from + bar, paint)
        }
    }

    /** Track name, lock button and eye / speaker button. */
    private fun drawHeader(canvas: Canvas, i: Int, top: Float, th: Float) {
        paint.style = Paint.Style.FILL
        paint.color = 0xFF34363C.toInt()
        canvas.drawRect(0f, top + 1, headerW - 1, top + th, paint)
        val cy = top + th / 2
        paint.textSize = 9 * density
        paint.textAlign = Paint.Align.CENTER
        paint.color = 0xFFE4E4E6.toInt()
        canvas.drawText(TRACK_NAMES[i], 13 * density, cy + 3 * density, paint)

        // padlock
        val r = Math.min(6 * density, th * 0.3f)
        val lx = 36 * density
        paint.color = if (project.locked[i]) 0xFFFF6B6B.toInt() else 0xFF8B8C92.toInt()
        canvas.drawRect(lx - r, cy - r * 0.2f, lx + r, cy + r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        val open = if (project.locked[i]) 0f else r * 0.6f
        box.set(lx - r * 0.6f + open, cy - r, lx + r * 0.6f + open, cy + r * 0.2f)
        canvas.drawArc(box, 180f, 180f, false, paint)

        val x = 58 * density
        val off = if (isVideoTrack(i)) project.hidden[i] else project.trackMuted[i - A1]
        paint.color = if (off) 0xFFFF6B6B.toInt() else 0xFFE4E4E6.toInt()
        if (isVideoTrack(i)) {
            box.set(x - r * 1.4f, cy - r * 0.8f, x + r * 1.4f, cy + r * 0.8f)
            canvas.drawOval(box, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x, cy, r * 0.4f, paint)
        } else {
            paint.style = Paint.Style.FILL
            shape.reset()
            shape.moveTo(x - r, cy - r * 0.4f)
            shape.lineTo(x - r * 0.4f, cy - r * 0.4f)
            shape.lineTo(x + r * 0.3f, cy - r)
            shape.lineTo(x + r * 0.3f, cy + r)
            shape.lineTo(x - r * 0.4f, cy + r * 0.4f)
            shape.lineTo(x - r, cy + r * 0.4f)
            shape.close()
            canvas.drawPath(shape, paint)
            paint.style = Paint.Style.STROKE
            if (!off) {
                box.set(x - r * 0.2f, cy - r * 0.7f, x + r * 1.2f, cy + r * 0.7f)
                canvas.drawArc(box, -50f, 100f, false, paint)
            }
        }
        if (off) {
            paint.style = Paint.Style.STROKE
            canvas.drawLine(x - r * 1.3f, cy + r, x + r * 1.3f, cy - r, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawRange(canvas: Canvas) {
        val a = project.inPoint
        val b = project.outPoint
        paint.color = 0x553F7FD0
        if (a >= 0f || b >= 0f) {
            val from = if (a >= 0f) a else 0f
            val to = if (b >= 0f) b else project.length()
            canvas.drawRect(xOf(from), 0f, xOf(to), rulerH, paint)
        }
    }

    private fun drawMarker(canvas: Canvas, time: Float) {
        val x = xOf(time)
        shape.reset()
        shape.moveTo(x - 4 * density, 0f)
        shape.lineTo(x + 4 * density, 0f)
        shape.lineTo(x + 4 * density, 6 * density)
        shape.lineTo(x, 10 * density)
        shape.lineTo(x - 4 * density, 6 * density)
        shape.close()
        paint.color = 0xFF4DE1FF.toInt()
        canvas.drawPath(shape, paint)
        paint.color = 0x664DE1FF
        canvas.drawRect(x, rulerH, x + density, height.toFloat(), paint)
    }

    private fun drawRuler(canvas: Canvas) {
        var step = 1
        for (s in intArrayOf(1, 2, 5, 10, 30, 60, 120, 300, 600)) {
            step = s
            if (s * pxPerSec >= 56 * density) break
        }
        paint.textSize = 8 * density
        paint.textAlign = Paint.Align.LEFT
        var t = (scrollSec.toInt() / step) * step
        while (xOf(t.toFloat()) < width) {
            val x = xOf(t.toFloat())
            paint.color = 0xFF77787E.toInt()
            canvas.drawRect(x, rulerH * 0.45f, x + density, rulerH, paint)
            paint.color = 0xFFB8B9BE.toInt()
            canvas.drawText(String.format(java.util.Locale.US, "%02d:%02d", t / 60, t % 60), x + 3 * density, rulerH * 0.7f, paint)
            t += step
        }
    }

    private fun drawClip(canvas: Canvas, c: Clip, th: Float) {
        if (rowOf[c.track] < 0) return
        val left = xOf(c.start) + 1
        val top = topOf(c.track) + 2
        val right = xOf(c.end) - 1
        val bottom = topOf(c.track) + th - 1
        if (right < headerW || left > width) return
        box.set(left, top, right, bottom)
        paint.style = Paint.Style.FILL
        val asset = project.asset(c.assetId)
        val adjustment = asset?.isAdjustment() == true
        paint.color = when {
            c.label != 0 -> c.label
            adjustment -> 0xFF8E44AD.toInt()
            asset?.isNested() == true -> 0xFF1F7A8C.toInt()
            c.assetId == -1 -> 0xFF7A5FB5.toInt()
            isVideoTrack(c.track) -> 0xFF2F6FC4.toInt()
            else -> 0xFF2E9458.toInt()
        }
        canvas.drawRoundRect(box, 3 * density, 3 * density, paint)

        canvas.save()
        canvas.clipRect(box)
        if (adjustment) {
            // stripes: this clip changes the tracks under it, it has no picture of its own
            val width = paint.strokeWidth
            paint.color = 0x33FFFFFF
            paint.strokeWidth = 2 * density
            var sx = left - (bottom - top)
            while (sx < right) {
                canvas.drawLine(sx, bottom, sx + (bottom - top), top, paint)
                sx += 10 * density
            }
            paint.strokeWidth = width
        }
        if (!isVideoTrack(c.track) && asset != null) {
            // real waveform of the decoded sound
            val peaks = AudioCache.peaks(asset)
            if (peaks != null) {
                paint.color = 0xFF8CF0B8.toInt()
                var x = Math.max(left, headerW)
                val end = Math.min(right, width.toFloat())
                val cy = (top + bottom) / 2
                while (x < end) {
                    val local = Math.max(0f, secOf(x) - c.start)
                    val index = ((c.offset + local * c.speed) * 50).toInt()
                    if (index >= 0 && index < peaks.size) {
                        val half = (bottom - top) * 0.48f * Math.min(1f, peaks[index] * 2f * gainAt(c, local))
                        canvas.drawRect(x, cy - half, x + density, cy + half + 0.5f, paint)
                    }
                    x += 2 * density
                }
            }
        }
        var textStart = Math.max(left, headerW) + 8 * density
        if (isVideoTrack(c.track) && asset != null) {
            val thumb = thumbFor?.invoke(asset)
            val wide = (bottom - top) * 16f / 9f
            if (thumb != null && right - left > wide * 1.5f) {
                val from = Math.max(left, headerW) + 5 * density
                box.set(from, top + 1, from + wide, bottom - 1)
                canvas.drawBitmap(thumb, null, box, paint)
                box.set(left, top, right, bottom)
                textStart = from + wide + 4 * density
            }
        }
        var name = if (c.name.isNotEmpty()) c.name else if (c.assetId == -1) "T: " + c.title else asset?.name ?: ""
        if (c.speed != 1f) name = String.format(java.util.Locale.US, "%.2gx ", c.speed) + name
        if (c.frozen) name = "[freeze] " + name
        if (c.muted) name = "[mute] " + name
        if (c.key != "None") name += "  [key]"
        if (c.keys.isNotEmpty() || c.volumeKeys.isNotEmpty()) name += "  [◆]"
        if (c.maskShape != "None") name += "  [mask]"
        if (c.crossfade > 0f) name = "✕ " + name
        if (c.link != 0) name = "∞ " + name
        if (c.group != 0) name = "[G${c.group}] " + name
        if (c.id in picked) name = "✓ " + name
        if (c.hasEffects() || c.hasAudioEffects()) name += "  [fx]"
        paint.textSize = 9 * density
        paint.textAlign = Paint.Align.LEFT
        paint.color = 0xFFFFFFFF.toInt()
        paint.setShadowLayer(2 * density, 0f, 0f, 0xFF000000.toInt())
        canvas.drawText(name, textStart, (top + bottom) / 2 + 3 * density, paint)
        paint.clearShadowLayer()
        if (mixMode) drawLine(canvas, c, top, bottom)
        canvas.restore()

        val mate = project.clip(selectedId)
        if (c.id != selectedId && (c.id in picked || (mate != null && mate.group != 0 && c.group == mate.group))) {
            box.set(left, top, right, bottom)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (if (c.id in picked) 2.5f else 1.5f) * density
            paint.color = if (c.id in picked) 0xFF4FD8FF.toInt() else 0xFFFFD56A.toInt()
            canvas.drawRoundRect(box, 3 * density, 3 * density, paint)
            paint.style = Paint.Style.FILL
        }
        if (c.id == selectedId) {
            box.set(left, top, right, bottom)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.color = 0xFFFFD56A.toInt()
            canvas.drawRoundRect(box, 3 * density, 3 * density, paint)
            paint.style = Paint.Style.FILL
            // trim handles
            canvas.drawRect(left, top, left + 5 * density, bottom, paint)
            canvas.drawRect(right - 5 * density, top, right, bottom, paint)
        }
    }

    // ---------- MIX line ----------

    private fun isSound(c: Clip) = !isVideoTrack(c.track)
    /** Line value at the top of the clip: 1 for opacity, 2 (200%) for volume. */
    private fun topValue(c: Clip) = if (isSound(c)) 2f else 1f
    private fun linePoints(c: Clip) = if (isSound(c)) c.volumeKeys else c.mixKeys
    private fun setLinePoints(c: Clip, points: List<Point>) {
        if (isSound(c)) c.volumeKeys = points else c.mixKeys = points
    }
    private fun lineValue(c: Clip, local: Float): Float {
        val points = linePoints(c)
        return if (points.isEmpty()) 1f else pointAt(points, local).x
    }
    private fun yOfValue(c: Clip, value: Float, top: Float, bottom: Float) =
        bottom - (bottom - top) * Math.max(0f, Math.min(1f, value / topValue(c)))

    private fun drawLine(canvas: Canvas, c: Clip, top: Float, bottom: Float) {
        val inner = 2 * density
        val t = top + inner
        val b = bottom - inner
        if (isSound(c)) {
            // 100% guide
            paint.color = 0x44FFFFFF
            val mid = yOfValue(c, 1f, t, b)
            canvas.drawRect(xOf(c.start), mid, xOf(c.end), mid + density * 0.6f, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * density
        paint.color = if (isSound(c)) 0xFFFFD56A.toInt() else 0xFF4DC3FF.toInt()
        val points = linePoints(c)
        shape.reset()
        if (points.isEmpty()) {
            val y = yOfValue(c, 1f, t, b)
            shape.moveTo(xOf(c.start), y)
            shape.lineTo(xOf(c.end), y)
        } else {
            shape.moveTo(xOf(c.start), yOfValue(c, points[0].x, t, b))
            for (pt in points) shape.lineTo(xOf(c.start + pt.t), yOfValue(c, pt.x, t, b))
            shape.lineTo(xOf(c.end), yOfValue(c, points.last().x, t, b))
        }
        canvas.drawPath(shape, paint)
        paint.style = Paint.Style.FILL
        val r = 3.2f * density
        val ends = if (points.isEmpty()) listOf(Point(0f, 1f), Point(c.duration, 1f)) else points
        for (pt in ends) canvas.drawCircle(xOf(c.start + pt.t), yOfValue(c, pt.x, t, b), r, paint)
    }

    /** A finger on a clip in MIX mode: takes hold of a point, or makes one on the line. */
    private fun grabLine(c: Clip, x: Float, y: Float): Boolean {
        val top = topOf(c.track) + 2 + 2 * density
        val bottom = topOf(c.track) + trackH() - 1 - 2 * density
        var points = linePoints(c)
        if (points.isEmpty()) points = listOf(Point(0f, 1f), Point(c.duration, 1f))
        val reach = 18 * density
        var best = -1
        var bestD = reach
        for ((i, pt) in points.withIndex()) {
            val d = Math.hypot((xOf(c.start + pt.t) - x).toDouble(), (yOfValue(c, pt.x, top, bottom) - y).toDouble()).toFloat()
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        if (best < 0) {
            // a new point on the line where the finger is
            val local = Math.max(0f, Math.min(c.duration, secOf(x) - c.start))
            val value = lineValue(c, local)
            if (Math.abs(yOfValue(c, value, top, bottom) - y) > reach) return false
            points = withPoint(points, Point(local, value))
            best = points.indexOfFirst { Math.abs(it.t - local) < 0.0001f }
        }
        before = project.state()
        setLinePoints(c, points)
        linePoint = best
        return true
    }

    private fun dragLine(c: Clip, x: Float, y: Float) {
        val points = linePoints(c).toMutableList()
        if (linePoint !in points.indices) return
        val top = topOf(c.track) + 2 + 2 * density
        val bottom = topOf(c.track) + trackH() - 1 - 2 * density
        var value = topValue(c) * (bottom - y) / Math.max(1f, bottom - top)
        value = Math.max(0f, Math.min(topValue(c), value))
        if (isSound(c) && Math.abs(value - 1f) < 0.06f) value = 1f
        val low = if (linePoint == 0) 0f else points[linePoint - 1].t + 0.02f
        val high = if (linePoint == points.size - 1) c.duration else points[linePoint + 1].t - 0.02f
        val t = Math.max(low, Math.min(high, secOf(x) - c.start))
        points[linePoint] = Point(t, value)
        setLinePoints(c, points)
        invalidate()
    }

    /** Holding a point still deletes it. */
    private fun deletePoint() {
        if (mode != LINE || moved) return
        val c = project.clip(selectedId) ?: return
        val points = linePoints(c).toMutableList()
        if (linePoint !in points.indices) return
        points.removeAt(linePoint)
        // two points left at full value: the same as no line
        setLinePoints(c, if (points.all { it.x == 1f }) emptyList() else points)
        val old = before
        if (old != null) project.remember(old)
        before = null
        mode = NONE
        listener?.onChanged()
        invalidate()
    }

    private fun drawTransitionMark(canvas: Canvas, c: Clip, th: Float) {
        if (rowOf[c.track] < 0) return
        val x = xOf(c.start)
        val y = topOf(c.track) + th / 2
        val r = Math.min(7 * density, th * 0.45f)
        shape.reset()
        shape.moveTo(x, y - r)
        shape.lineTo(x + r, y)
        shape.lineTo(x, y + r)
        shape.lineTo(x - r, y)
        shape.close()
        paint.color = 0xFFE5B94E.toInt()
        canvas.drawPath(shape, paint)
        paint.color = 0xFF1B1B1D.toInt()
        paint.textSize = 7 * density
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(c.transition.substring(0, 1), x, y + 2.5f * density, paint)
    }

    private fun clipAt(x: Float, y: Float): Clip? {
        if (y < rulerH || x < headerW) return null
        val track = trackOf(y)
        val sec = secOf(x)
        return project.clips.firstOrNull { it.track == track && sec >= it.start && sec < it.end }
    }

    private fun edgeSize(c: Clip) = Math.min(16 * density, c.duration * pxPerSec / 3)

    private fun seekTo(x: Float) {
        var t = Math.min(secOf(x), project.length())
        if (snapping) {
            val points = ArrayList<Float>(project.markers)
            for (c in project.clips) {
                points.add(c.start)
                points.add(c.end)
            }
            t = snapTo(t, points, 6 * density / pxPerSec)
        }
        playhead = t
        listener?.onSeek(playhead)
        invalidate()
    }

    private fun snap(value: Float, id: Int): Float =
        if (snapping) snapTo(value, project.snapPoints(id, playhead), 8 * density / pxPerSec) else value

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        if (event.pointerCount > 1) {
            cancelEdit()
            mode = NONE
            return true
        }
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                listener?.onTouchStart()
                downX = x
                downY = y
                downScroll = scrollSec
                downTrackScroll = trackScroll
                moved = false
                before = null
                if (x < headerW) {
                    mode = HEADER
                    return true
                }
                var hit = clipAt(x, y)
                // the selected clip's handles can be grabbed a little outside the clip too
                val selected = project.clip(selectedId)
                if (selected != null && y >= rulerH && trackOf(y) == selected.track &&
                    (Math.abs(x - xOf(selected.start)) < 9 * density || Math.abs(x - xOf(selected.end)) < 9 * density)) {
                    hit = selected
                }
                if (y < rulerH || Math.abs(x - xOf(playhead)) < 7 * density && hit == null) {
                    mode = SCRUB
                    seekTo(x)
                } else if (hit != null && picking) {
                    mode = PICK
                    pickId = hit.id
                } else if (hit != null && mixMode && !project.locked[hit.track] && grabLine(hit, x, y)) {
                    mode = LINE
                    selectedId = hit.id
                    revealedId = hit.id
                    listener?.onSelect(hit.id)
                    postDelayed(holdToDelete, 600)
                } else if (hit != null) {
                    mode = when {
                        project.locked[hit.track] -> NONE
                        x - xOf(hit.start) < edgeSize(hit) -> TRIM_START
                        xOf(hit.end) - x < edgeSize(hit) -> TRIM_END
                        else -> CLIP
                    }
                    selectedId = hit.id
                    revealedId = hit.id   // it is under the finger, so do not jump
                    before = project.state()
                    grabSec = secOf(x) - hit.start
                    oldStart = hit.start
                    oldEnd = hit.end
                    val partnerIds = project.partners(hit).map { it.id }.toSet()
                    groupOld = project.groupMembers(hit).filter { it.id !in partnerIds }.associate { it.id to it.start }
                    listener?.onSelect(hit.id)
                } else {
                    mode = PAN
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.abs(x - downX) > slop || Math.abs(y - downY) > slop) moved = true
                if (mode == SCRUB) {
                    seekTo(x)
                } else if (mode == LINE) {
                    if (moved) removeCallbacks(holdToDelete)
                    val c = project.clip(selectedId)
                    if (c != null && moved) {
                        dragLine(c, x, y)
                        listener?.onSeek(Math.max(c.start, Math.min(c.end - 0.04f, secOf(x))))
                    }
                } else if (mode == PAN && moved) {
                    scrollSec = Math.max(0f, downScroll - (x - downX) / pxPerSec)
                    trackScroll = limitTrackScroll(downTrackScroll - (y - downY))
                    invalidate()
                } else if (mode == HEADER && moved) {
                    trackScroll = limitTrackScroll(downTrackScroll - (y - downY))
                    invalidate()
                } else if (moved && (mode == CLIP || mode == TRIM_START || mode == TRIM_END)) {
                    val c = project.clip(selectedId) ?: return true
                    val delta = (x - downX) / pxPerSec
                    if (mode == TRIM_START) {
                        // trimStart works on the current clip, so it gets the wanted position directly
                        project.trimStart(c, snap(oldStart + delta, c.id))
                        listener?.onSeek(c.start)
                    } else if (mode == TRIM_END) {
                        project.trimEnd(c, snap(oldEnd + delta, c.id), ripple)
                        listener?.onSeek(Math.max(c.start, c.end - 0.04f))
                    } else {
                        var start = Math.max(0f, secOf(x) - grabSec)
                        val snappedStart = snap(start, c.id)
                        if (snappedStart != start) start = snappedStart
                        else start = Math.max(0f, snap(start + c.duration, c.id) - c.duration)
                        c.start = start
                        scrollAtEdge(y)
                        val track = trackOf(y)
                        if (isVideoTrack(track) == isVideoTrack(c.track) && !project.locked[track]) c.track = track
                        project.moveGroup(c, oldStart, groupOld)
                    }
                    project.followLinks(c.id)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(holdToDelete)
                val old = before
                if (mode == LINE) {
                    val c = project.clip(selectedId)
                    if (c != null && old != null) {
                        // a line back at full value everywhere is removed
                        if (linePoints(c).all { it.x == 1f }) setLinePoints(c, emptyList())
                        if (!old.sameAs(project.state())) project.remember(old)
                        listener?.onChanged()
                    }
                } else if (mode == HEADER) {
                    if (y >= rulerH && x < headerW && Math.abs(y - downY) < slop * 2) {
                        val what = if (x > 24 * density && x < 47 * density) 0 else if (x >= 47 * density) 1 else -1
                        if (what >= 0) listener?.onTrackButton(trackOf(y), what)
                    }
                } else if ((mode == CLIP || mode == TRIM_START || mode == TRIM_END) && moved && old != null) {
                    val c = project.clip(selectedId)
                    if (c != null) {
                        if (mode == CLIP) {
                            c.start = project.freeStart(c.track, c.start, c.duration, c.id)
                            project.moveGroup(c, oldStart, groupOld)
                        } else if (ripple) closeAfterTrim(c)
                        project.followLinks(c.id)
                        if (mode == CLIP && groupOld.isNotEmpty() && !project.groupFits(c)) {
                            // a clip of the group would sit on another clip: the whole group goes back
                            project.restore(old)
                            android.widget.Toast.makeText(context, "The group does not fit there", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            project.remember(old)
                        }
                        listener?.onChanged()
                    }
                } else if (mode == PICK && !moved) {
                    if (!picked.remove(pickId)) picked.add(pickId)
                    listener?.onTapClip(pickId)
                } else if ((mode == CLIP || mode == TRIM_START || mode == TRIM_END || mode == NONE) && !moved && project.clip(selectedId) != null &&
                    clipAt(x, y)?.id == selectedId) {
                    listener?.onTapClip(selectedId)
                } else if (mode == PAN && !moved) {
                    selectedId = -1
                    listener?.onSelect(-1)
                    seekTo(x)
                }
                before = null
                groupOld = emptyMap()
                mode = NONE
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(holdToDelete)
                cancelEdit()
                mode = NONE
            }
        }
        return true
    }

    /** Ripple mode: after trimming, the following clips move so no gap or overlap is left. */
    private fun closeAfterTrim(c: Clip) {
        val change = c.duration - (oldEnd - oldStart)
        c.start = oldStart
        project.shift(c.track, oldEnd - 0.001f, change, c.id)
        for (p in project.partners(c)) project.shift(p.track, oldEnd - 0.001f, change, p.id)
    }

    private fun cancelEdit() {
        val old = before ?: return
        before = null
        project.restore(old)
        invalidate()
    }

    override fun onDragEvent(event: DragEvent): Boolean {
        val dragged = event.localState ?: return false
        val id = dragged as? Int
        val transition = dragged as? String
        when (event.action) {
            DragEvent.ACTION_DRAG_LOCATION -> {
                scrollAtEdge(event.y)
                val t = trackOf(event.y)
                if (id != null) {
                    val asset = project.asset(id)
                    dropTrack = if (asset?.type == AUDIO) Math.max(A1, t) else Math.min(V1, t)
                    dropTime = secOf(event.x)
                    dropLength = asset?.duration ?: 3f
                } else {
                    dropTrack = Math.min(V1, t)
                    dropLength = 0.6f
                    dropTime = Math.max(0f, secOf(event.x) - 0.3f)
                }
                invalidate()
            }
            DragEvent.ACTION_DROP -> {
                if (id != null) listener?.onDropAsset(id, trackOf(event.y), snap(secOf(event.x), -1))
                else if (transition != null) listener?.onDropTransition(transition, trackOf(event.y), secOf(event.x))
            }
        }
        if (event.action == DragEvent.ACTION_DROP || event.action == DragEvent.ACTION_DRAG_EXITED ||
            event.action == DragEvent.ACTION_DRAG_ENDED) {
            dropTrack = -1
            invalidate()
        }
        return true
    }
}
