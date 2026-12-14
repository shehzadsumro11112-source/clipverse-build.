package com.clipverse.app.studio

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import com.clipverse.app.feature.proeditor.TextStyleSpec
import com.clipverse.app.feature.proeditor.captionStyles
import com.clipverse.app.feature.proeditor.textStyles

/** The same text and caption styles as the other ClipVerse editor. */
fun textLooks(): List<TextStyleSpec> = textStyles + captionStyles

private const val SPOKEN = 0xFFFFE23D.toInt()

/** Titles with a style and captions with word highlight. Plain titles are still drawn by the Renderer as before. */
fun drawStyledText(canvas: Canvas, frame: RectF, clip: Clip, time: Float) {
    val spec = textLooks().firstOrNull { it.name == clip.look }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var face = typefaceFor(clip.font)
    if (spec != null && spec.italic) face = Typeface.create(face, Typeface.BOLD_ITALIC)
    paint.typeface = face
    // a popping word is drawn in the bold cut of the font
    val boldFace = Fonts.special(clip.font, true) ?: Typeface.create(face, Typeface.BOLD)
    paint.textAlign = Paint.Align.LEFT
    var size = frame.height() * clip.size
    paint.textSize = size

    val upper = spec?.upper == true
    val maxWidth = frame.width() * 0.92f
    // words into lines, keeping each word's number for the highlight
    var number = 0
    val lines = ArrayList<List<Pair<Int, String>>>()
    for (paragraph in clip.title.split("\n")) {
        var line = ArrayList<Pair<Int, String>>()
        var width = 0f
        for (raw in wordsIn(paragraph)) {
            val word = if (upper) raw.uppercase() else raw
            val w = paint.measureText(word)
            val gap = if (line.isEmpty()) 0f else paint.measureText(" ")
            if (line.isNotEmpty() && width + gap + w > maxWidth) {
                lines.add(line)
                line = ArrayList()
                width = 0f
            }
            width += (if (line.isEmpty()) 0f else gap) + w
            line.add(number++ to word)
        }
        lines.add(line)
    }
    if (number == 0) return

    val local = time - clip.start
    val current = spokenWord(clip.wordTimes, local, number)
    fun scaleOf(index: Int) = if (clip.pop) popScale(clip.wordTimes, local, index, current) else 1f
    /** Width of a word at its own size (the popping word is bigger and bold). */
    fun wordWidth(index: Int, word: String): Float {
        val s = scaleOf(index)
        if (s == 1f) return paint.measureText(word)
        val keep = paint.textSize
        val keepFace = paint.typeface
        paint.textSize = keep * s
        paint.typeface = boldFace
        val w = paint.measureText(word)
        paint.textSize = keep
        paint.typeface = keepFace
        return w
    }
    fun lineWidth(line: List<Pair<Int, String>>): Float {
        var w = paint.measureText(" ") * Math.max(0, line.size - 1)
        for ((index, word) in line) w += wordWidth(index, word)
        return w
    }
    // the size is fixed by the widest line without popping, so the text does not jump
    var widest = 0f
    for (line in lines) widest = Math.max(widest, paint.measureText(line.joinToString(" ") { it.second }))
    if (widest > maxWidth) {
        size *= maxWidth / widest
        paint.textSize = size
        widest = maxWidth
    }
    for (line in lines) widest = Math.max(widest, lineWidth(line))

    val lineH = size * lineFactor(clip.font)
    var x = frame.left + frame.width() * clip.posX
    var y = frame.top + frame.height() * clip.posY
    val progress = Math.max(0f, Math.min(1f, (time - clip.start) / clip.duration))
    if (clip.motion == "Roll Up") {
        val travel = frame.height() + lineH * lines.size
        y = frame.bottom + lineH * lines.size / 2 - travel * progress
    }
    if (clip.motion == "Crawl Left") x = frame.right + widest / 2 - (frame.width() + widest) * progress

    val firstBaseline = y - lineH * (lines.size - 1) / 2 + size * riseFactor(clip.font)
    val top = firstBaseline - size * boxTopFactor(clip.font)
    val bottom = firstBaseline + lineH * (lines.size - 1) + size * boxBottomFactor(clip.font)

    val background = spec?.bg?.toArgb() ?: if (clip.boxed) 0x99000000.toInt() else 0
    if (background != 0) {
        val pad = size * 0.4f
        paint.color = background
        canvas.drawRoundRect(RectF(x - widest / 2 - pad, top, x + widest / 2 + pad, bottom), pad / 2, pad / 2, paint)
    }

    val color = spec?.color?.toArgb() ?: clip.color
    var stroke = spec?.stroke?.toArgb() ?: 0
    var strokeEm = spec?.strokeEm ?: 0f
    if (spec == null && clip.outline) {
        stroke = if (clip.color == -16777216) -1 else -16777216
        strokeEm = 0.1f
    }
    val glow = spec?.glow?.toArgb() ?: 0
    val shadow = spec == null || spec.shadow
    val gradient = spec?.gradient?.map { it.toArgb() }?.toIntArray()
    var highlight = spec?.hi?.toArgb() ?: SPOKEN
    if (highlight == color) highlight = if (color == SPOKEN) -1 else SPOKEN
    val active = if (clip.pop) 0 else spec?.activeBox?.toArgb() ?: 0

    var baseline = firstBaseline
    val space = paint.measureText(" ")
    for (line in lines) {
        var at = x - lineWidth(line) / 2
        for (position in visualOrder(line.map { it.second })) {
            val (index, word) = line[position]
            val grow = scaleOf(index)
            val w = wordWidth(index, word)
            val spoken = index == current
            if (grow != 1f) {
                paint.textSize = size * grow
                paint.typeface = boldFace
            }
            if (spoken && active != 0) {
                paint.style = Paint.Style.FILL
                paint.color = active
                canvas.drawRoundRect(RectF(at - size * 0.15f, baseline - size * 0.95f, at + w + size * 0.15f, baseline + size * 0.3f),
                    size * 0.18f, size * 0.18f, paint)
            }
            if (stroke != 0 && strokeEm > 0f) {
                paint.style = Paint.Style.STROKE
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeWidth = paint.textSize * strokeEm
                paint.color = stroke
                canvas.drawText(word, at, baseline, paint)
            }
            paint.style = Paint.Style.FILL
            if (glow != 0) paint.setShadowLayer(size * 0.28f, 0f, 0f, glow)
            else if (shadow) paint.setShadowLayer(size * 0.1f, 0f, size * 0.05f, -16777216)
            // a popping word keeps the text colour; it stands out by its size
            paint.color = if (spoken && active == 0 && !clip.pop) highlight else color
            if (gradient != null && (!spoken || clip.pop)) {
                paint.color = -1
                paint.shader = LinearGradient(0f, baseline - size * 0.8f, 0f, baseline + size * 0.15f, gradient, null, Shader.TileMode.CLAMP)
            }
            canvas.drawText(word, at, baseline, paint)
            paint.shader = null
            paint.clearShadowLayer()
            paint.textSize = size
            paint.typeface = face
            at += w + space
        }
        baseline += lineH
    }
}
