package com.clipverse.app.feature.editor

import android.graphics.ColorMatrix
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

/** A kept part of the source video (times in ms of the ORIGINAL video). */
data class Segment(val startMs: Long, val endMs: Long) {
    val length: Long get() = endMs - startMs
}

/** x / y = centre of the item as a fraction (0..1) of the frame; size = text height as a fraction of the frame height. */
data class TextItem(val id: Long, val text: String, val color: Int, val size: Float, val x: Float, val y: Float)

data class StickerItem(val id: Long, val emoji: String, val size: Float, val x: Float, val y: Float)

/** Everything the person did in the Editor. The video files are copies inside the app, so a draft survives a restart. */
data class EditProject(
    val videoPath: String,
    val durationMs: Long,
    val srcWidth: Int,   // already includes the phone's rotation
    val srcHeight: Int,
    val segments: List<Segment>,
    val filterId: String = "none",
    val speed: Float = 1f,
    val rotation: Int = 0,        // clockwise: 0 / 90 / 180 / 270
    val crop: String = "orig",    // orig, 1:1, 9:16, 16:9, 4:5
    val texts: List<TextItem> = emptyList(),
    val stickers: List<StickerItem> = emptyList(),
    val musicPath: String? = null,
    val musicName: String = "",
    val videoVolume: Float = 1f,
    val musicVolume: Float = 1f,
    val voicePath: String? = null,
    val voiceVolume: Float = 1f,
    val coverMs: Long = 0L,
    val nextId: Long = 1L,
    val type: String = "",
    val title: String = "",
    val caption: String = "",
    val soundId: String = "",
    val soundUrl: String = "",
    val soundBy: String = ""
) {
    val keptMs: Long get() = segments.sumOf { it.length }
    val outDurationMs: Long get() = (keptMs / speed).toLong()

    /** true = nothing was edited except (maybe) the trim, so the simple upload path is enough. */
    val isPlain: Boolean
        get() = segments.size == 1 && filterId == "none" && speed == 1f && rotation == 0 && crop == "orig" &&
            texts.isEmpty() && stickers.isEmpty() && musicPath == null && voicePath == null && videoVolume == 1f

    fun cropAspect(): Float? = when (crop) {
        "1:1" -> 1f
        "9:16" -> 9f / 16f
        "16:9" -> 16f / 9f
        "4:5" -> 4f / 5f
        else -> null
    }

    /** Frame size after rotation (before crop). */
    fun rotatedSize(): Pair<Int, Int> = if (rotation % 180 == 0) srcWidth to srcHeight else srcHeight to srcWidth

    /** Region kept by the crop, in pixels of the rotated frame. */
    fun cropSize(): Pair<Float, Float> {
        val (rw, rh) = rotatedSize()
        var cw = rw.toFloat()
        var ch = rh.toFloat()
        cropAspect()?.let { a -> if (cw / ch > a) cw = ch * a else ch = cw / a }
        return cw to ch
    }

    /** Final video size: long side limited like the website (portrait max 1280 tall, wide max 720 tall), even numbers. */
    fun outSize(): Pair<Int, Int> {
        val (cw, ch) = cropSize()
        val targetH = if (ch >= cw) min(ch, 1280f) else min(ch, 720f)
        val h = (targetH.toInt() and 1.inv()).coerceAtLeast(2)
        val w = ((h * cw / ch).toInt() and 1.inv()).coerceAtLeast(2)
        return w to h
    }

    val outPortrait: Boolean get() = outSize().let { it.second >= it.first }

    /** Position in the final video (ms) for a position of the source video. */
    fun outPosition(sourceMs: Long): Long {
        var acc = 0L
        for (s in segments) {
            if (sourceMs >= s.endMs) acc += s.length
            else if (sourceMs >= s.startMs) return ((acc + sourceMs - s.startMs) / speed).toLong()
            else break
        }
        return (acc / speed).toLong()
    }

    fun toJson(): String {
        val o = JSONObject()
        o.put("videoPath", videoPath).put("durationMs", durationMs).put("srcWidth", srcWidth).put("srcHeight", srcHeight)
        o.put("segments", JSONArray().apply { segments.forEach { put(JSONArray().put(it.startMs).put(it.endMs)) } })
        o.put("filterId", filterId).put("speed", speed.toDouble()).put("rotation", rotation).put("crop", crop)
        o.put("texts", JSONArray().apply {
            texts.forEach {
                put(JSONObject().put("id", it.id).put("text", it.text).put("color", it.color)
                    .put("size", it.size.toDouble()).put("x", it.x.toDouble()).put("y", it.y.toDouble()))
            }
        })
        o.put("stickers", JSONArray().apply {
            stickers.forEach {
                put(JSONObject().put("id", it.id).put("emoji", it.emoji)
                    .put("size", it.size.toDouble()).put("x", it.x.toDouble()).put("y", it.y.toDouble()))
            }
        })
        o.put("musicPath", musicPath ?: "").put("musicName", musicName)
        o.put("videoVolume", videoVolume.toDouble()).put("musicVolume", musicVolume.toDouble())
        o.put("voicePath", voicePath ?: "").put("voiceVolume", voiceVolume.toDouble())
        o.put("coverMs", coverMs).put("nextId", nextId)
        o.put("type", type).put("title", title).put("caption", caption)
        o.put("soundId", soundId).put("soundUrl", soundUrl).put("soundBy", soundBy)
        return o.toString()
    }

    companion object {
        fun fromJson(s: String): EditProject? = try {
            val o = JSONObject(s)
            val segs = o.getJSONArray("segments").let { a ->
                (0 until a.length()).map { Segment(a.getJSONArray(it).getLong(0), a.getJSONArray(it).getLong(1)) }
            }
            val texts = o.optJSONArray("texts")?.let { a ->
                (0 until a.length()).map {
                    val t = a.getJSONObject(it)
                    TextItem(t.getLong("id"), t.getString("text"), t.getInt("color"), t.getDouble("size").toFloat(),
                        t.getDouble("x").toFloat(), t.getDouble("y").toFloat())
                }
            } ?: emptyList()
            val stickers = o.optJSONArray("stickers")?.let { a ->
                (0 until a.length()).map {
                    val t = a.getJSONObject(it)
                    StickerItem(t.getLong("id"), t.getString("emoji"), t.getDouble("size").toFloat(),
                        t.getDouble("x").toFloat(), t.getDouble("y").toFloat())
                }
            } ?: emptyList()
            EditProject(
                videoPath = o.getString("videoPath"),
                durationMs = o.getLong("durationMs"),
                srcWidth = o.getInt("srcWidth"),
                srcHeight = o.getInt("srcHeight"),
                segments = segs,
                filterId = o.optString("filterId", "none"),
                speed = o.optDouble("speed", 1.0).toFloat(),
                rotation = o.optInt("rotation", 0),
                crop = o.optString("crop", "orig"),
                texts = texts,
                stickers = stickers,
                musicPath = o.optString("musicPath").ifBlank { null },
                musicName = o.optString("musicName"),
                videoVolume = o.optDouble("videoVolume", 1.0).toFloat(),
                musicVolume = o.optDouble("musicVolume", 1.0).toFloat(),
                voicePath = o.optString("voicePath").ifBlank { null },
                voiceVolume = o.optDouble("voiceVolume", 1.0).toFloat(),
                coverMs = o.optLong("coverMs", 0L),
                nextId = o.optLong("nextId", 1L),
                type = o.optString("type"),
                title = o.optString("title"),
                caption = o.optString("caption"),
                soundId = o.optString("soundId"),
                soundUrl = o.optString("soundUrl"),
                soundBy = o.optString("soundBy")
            )
        } catch (e: Exception) {
            null
        }
    }
}

class FilterDef(val id: String, val name: String)

/** 10 filters. The preview uses a ColorMatrix; the final video uses Media3 effects with the same look (see EditorExporter). */
object Filters {
    val all = listOf(
        FilterDef("none", "Original"),
        FilterDef("bright", "Bright"),
        FilterDef("dark", "Dark"),
        FilterDef("bw", "Black & White"),
        FilterDef("vintage", "Vintage"),
        FilterDef("warm", "Warm"),
        FilterDef("cool", "Cool"),
        FilterDef("vivid", "Vivid"),
        FilterDef("fade", "Fade"),
        FilterDef("drama", "Drama")
    )

    private fun scale(r: Float, g: Float, b: Float) = ColorMatrix(
        floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
    )

    private fun offset(o: Float) = ColorMatrix(
        floatArrayOf(1f, 0f, 0f, 0f, o, 0f, 1f, 0f, 0f, o, 0f, 0f, 1f, 0f, o, 0f, 0f, 0f, 1f, 0f)
    )

    private fun contrast(c: Float) = ColorMatrix(
        floatArrayOf(c, 0f, 0f, 0f, 128f * (1 - c), 0f, c, 0f, 0f, 128f * (1 - c), 0f, 0f, c, 0f, 128f * (1 - c), 0f, 0f, 0f, 1f, 0f)
    )

    private fun sat(s: Float) = ColorMatrix().apply { setSaturation(s) }

    private fun chain(vararg m: ColorMatrix): ColorMatrix {
        val r = ColorMatrix()
        m.forEach { r.postConcat(it) }
        return r
    }

    fun previewMatrix(id: String): ColorMatrix? = when (id) {
        "bright" -> offset(38f)
        "dark" -> offset(-38f)
        "bw" -> sat(0f)
        "vintage" -> chain(sat(0.7f), scale(1.1f, 1f, 0.8f))
        "warm" -> scale(1.12f, 1f, 0.9f)
        "cool" -> scale(0.9f, 1f, 1.15f)
        "vivid" -> sat(1.5f)
        "fade" -> chain(contrast(0.85f), offset(10f))
        "drama" -> chain(contrast(1.25f), sat(0.9f))
        else -> null
    }
}

const val SHORT_MAX_MS = 120_000L
const val LONG_MAX_MS = 300_000L
const val MIN_PART_MS = 500L

/** true while the full-screen Editor is open: the app hides its bottom bar. */
object EditorUi {
    var fullScreen by androidx.compose.runtime.mutableStateOf(false)
}
