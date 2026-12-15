package com.clipverse.app.studio

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.clipverse.app.core.pro.ProAccess

/*
 * Newer pro editor tools: adjustment clip, social media export presets, clip colours and names,
 * clip properties, scene detection and loudness (LUFS) with normalising.
 */

// ---------- adjustment clip ----------

/**
 * Puts an adjustment clip above the selected clip (or at the playhead). Its colour correction, filters, LUT,
 * looks, effects, mask and keyframed opacity change everything on the tracks under it.
 */
internal fun StudioActivity.addAdjustmentClip() {
    stopAll()
    project.remember()
    val asset = project.assets.firstOrNull { it.isAdjustment() }
        ?: project.addAsset("Adjustment Clip", PHOTO, StudioPrefs.still(this), ADJUSTMENT)
    val under = project.clip(timeline.selectedId)?.takeIf { isVideoTrack(it.track) && !isTitleTrack(it.track) }
    val start = under?.start ?: timeline.playhead
    val length = under?.duration ?: StudioPrefs.still(this)
    val end = start + length
    val lowest = under?.track ?: V1
    fun free(track: Int) = project.present[track] && !project.locked[track] &&
        project.clips.none { it.track == track && it.start < end - 0.001f && start < it.end - 0.001f }
    var track = (lowest - 1 downTo 1).firstOrNull { free(it) }
    if (track == null) {
        // no free video track above: add one (up to V8)
        val added = project.addTracks(true, false).firstOrNull()
        if (added != null && added < lowest && free(added)) track = added
    }
    if (track == null) {
        message("Adjustment Clip", "There is no free video track above this clip. Make room on a track above it, " +
            "or add a video track with ＋ Track.")
        return
    }
    val clip = project.add(asset, track, start)
    clip.duration = length
    timeline.showTrack(track)
    timeline.selectedId = clip.id
    changed()
    message("Adjustment Clip on " + TRACK_NAMES[track],
        "Everything under this clip now goes through it. Give it Colour Correction, Filters, a LUT, Clip Effects, " +
            "a Mask (only that area changes) or a MIX line (fade the change in and out). Stretch it to cover more clips.")
}

// ---------- social media export presets ----------

class SocialPreset(val name: String, val width: Int, val height: Int, val note: String)

internal val SOCIAL_PRESETS = listOf(
    SocialPreset("YouTube  •  1080p", 1920, 1080, "16:9"),
    SocialPreset("YouTube  •  4K", 3840, 2160, "16:9"),
    SocialPreset("YouTube Shorts  •  1080x1920", 1080, 1920, "9:16"),
    SocialPreset("TikTok  •  1080x1920", 1080, 1920, "9:16"),
    SocialPreset("Instagram Reels  •  1080x1920", 1080, 1920, "9:16"),
    SocialPreset("Instagram Feed  •  1080x1350", 1080, 1350, "4:5"),
    SocialPreset("Instagram / Facebook Square  •  1080x1080", 1080, 1080, "1:1"),
    SocialPreset("Facebook  •  1080p", 1920, 1080, "16:9"),
    SocialPreset("WhatsApp Status  •  720x1280", 720, 1280, "9:16")
)

internal fun StudioActivity.socialPresets(from: Float, to: Float) {
    val pro = ProAccess.isPro
    val names = SOCIAL_PRESETS.map { p ->
        val free = Math.max(p.width, p.height) <= 1280
        val ok = encodersList(p.width, p.height)
        (if (!pro && !free) "🔒 " else "") + p.name + (if (!ok) "  •  not supported by this phone" else "")
    }.toTypedArray()
    list("Social media presets", names) { i ->
        val p = SOCIAL_PRESETS[i]
        if (!pro && Math.max(p.width, p.height) > 1280) {
            needPro()
            return@list
        }
        val wanted = p.width.toFloat() / p.height
        val size = intArrayOf(p.width, p.height)
        if (Math.abs(wanted - project.aspect) > 0.02f) {
            android.app.AlertDialog.Builder(this)
                .setTitle(p.note + " video, but the project is " + aspectName(project.aspect))
                .setMessage("The picture will be fitted inside with black bars. For a full-screen " + p.note +
                    " video, change Settings › Project Settings › Frame to " + p.note + " (or use AI › Auto Reframe) first.")
                .setPositiveButton("Export anyway") { _, _ -> chooseTarget(size, from, to) }
                .setNegativeButton("Cancel", null)
                .show()
        } else chooseTarget(size, from, to)
    }
}

private fun aspectName(a: Float): String {
    val i = ASPECTS.indexOfFirst { Math.abs(it - a) < 0.01f }
    return if (i >= 0) ASPECT_NAMES[i].substringBefore(' ') else String.format(java.util.Locale.US, "%.2f:1", a)
}

// ---------- clip colour and name ----------

private val LABEL_NAMES = arrayOf("No colour", "Red", "Orange", "Yellow", "Green", "Teal", "Blue", "Purple", "Pink", "Grey")
private val LABEL_COLORS = intArrayOf(0, 0xFFD32F2F.toInt(), 0xFFEF6C00.toInt(), 0xFFC9A400.toInt(), 0xFF2E7D32.toInt(),
    0xFF00897B.toInt(), 0xFF1565C0.toInt(), 0xFF6A1B9A.toInt(), 0xFFC2185B.toInt(), 0xFF616161.toInt())

internal fun StudioActivity.clipColorDialog() {
    val clip = selectedClip() ?: return
    list("Clip colour", LABEL_NAMES) { i ->
        project.remember()
        clip.label = LABEL_COLORS[i]
        changed()
    }
}

internal fun StudioActivity.renameClip() {
    val clip = selectedClip() ?: return
    val original = if (clip.assetId == -1) clip.title else project.asset(clip.assetId)?.name ?: ""
    fun rename(clips: List<Clip>) {
        askName("Clip name (empty = file name)", clip.name.ifEmpty { original }) { text ->
            project.remember()
            for (c in clips) c.name = if (text.trim() == original) "" else text.trim()
            changed()
        }
    }
    // linked picture and sound (and a group) can be renamed together
    val related = project.family(clip).filter { it.id != clip.id }
    if (related.isEmpty()) rename(listOf(clip))
    else list("Rename", arrayOf("This clip only", "This clip and its related clips (" + related.size + ": linked / group)")) {
        rename(if (it == 0) listOf(clip) else listOf(clip) + related)
    }
}

/** Finds white balance and levels from a few pictures of the clip (its own colour settings are not used). */
internal fun StudioActivity.autoColourFor(clip: Clip, done: (AutoColour) -> Unit) {
    val step = Math.max(0.2f, clip.duration / 8f)
    analyse("Auto colour…", { progress, cancelled ->
        val all = ArrayList<Int>()
        walk(clip, project.aspect, 160, 0f, step, progress, cancelled, colour = true) { _, px, w, h ->
            for (i in 0 until w * h) all.add(px[i])
        }
        val px = all.toIntArray()
        autoColour(px, px.size)
    }) { a ->
        done(a)
        toast(String.format(java.util.Locale.US, "Auto colour: R %.2f  G %.2f  B %.2f  contrast %.2f  brightness %+.2f",
            a.red, a.green, a.blue, a.contrast, a.brightness))
    }
}

// ---------- clip properties ----------

internal fun StudioActivity.clipProperties() {
    val clip = selectedClip() ?: return
    val asset = project.asset(clip.assetId)
    val lines = ArrayList<String>()
    lines.add("Clip")
    lines.add("  Track: " + TRACK_NAMES[clip.track] + (if (clip.name.isNotEmpty()) "   Name: " + clip.name else ""))
    lines.add("  Timeline: " + timecode(clip.start) + " – " + timecode(clip.end) + "  (" + timecode(clip.duration) + ")")
    lines.add("  Source in point: " + timecode(clip.offset) + "   Speed: " + String.format(java.util.Locale.US, "%.2fx", clip.speed))
    val effects = ArrayList<String>()
    if (clip.filter != "None") effects.add("filter " + clip.filter)
    if (clip.grade.isNotEmpty()) effects.add(if (clip.grade.startsWith("lut:")) "LUT" else "look " + clip.grade)
    if (clip.hasGrade()) effects.add("3-way colour / curve")
    if (clip.brightness != 0f || clip.contrast != 1f || clip.saturation != 1f || clip.hue != 0f) effects.add("colour correction")
    if (clip.key != "None") effects.add(clip.key + " key")
    if (clip.fx != "None") effects.add("effect " + clip.fx)
    if (clip.fxLib.isNotEmpty()) effects.add("clip effect")
    if (clip.safeColor) effects.add("safe colour")
    if (clip.maskShape != "None") effects.add("mask")
    if (clip.keys.isNotEmpty()) effects.add("keyframes")
    if (clip.shake.isNotEmpty()) effects.add("stabilised")
    if (clip.transition != "None") effects.add("transition " + clip.transition)
    lines.add("  Effects: " + if (effects.isEmpty()) "none" else effects.joinToString(", "))
    lines.add("")
    if (asset == null) {
        lines.add("Title clip")
    } else if (asset.isAdjustment()) {
        lines.add("Adjustment clip: changes the tracks under it")
    } else if (asset.isNested()) {
        val q = project.sequence(asset.sequence)
        lines.add("Nested sequence: " + (q?.name ?: asset.name))
        lines.add("  Length: " + timecode(project.lengthOf(asset.sequence)) + "   Clips inside: " + project.clipsOf(asset.sequence).size)
    } else if (asset.uri == null) {
        lines.add("Made by the app (" + asset.name + ")")
    } else if (asset.uri?.startsWith("pcm:") == true) {
        lines.add("Sound taken from a video: " + asset.name)
    } else {
        lines.add("Source file: " + asset.name)
        lines.addAll(mediaInfo(asset.uri ?: ""))
    }
    message("Clip Properties", lines.joinToString("\n"))
}

/** What the file really contains, read from the file itself. */
private fun StudioActivity.mediaInfo(uri: String): List<String> {
    val out = ArrayList<String>()
    val parsed = if (uri.startsWith("/")) Uri.fromFile(java.io.File(uri)) else Uri.parse(uri)
    var size = 0L
    if (parsed.scheme == "file") size = java.io.File(parsed.path ?: "").length()
    else try {
        contentResolver.query(parsed, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) size = c.getLong(0)
        }
    } catch (_: Exception) {
    }
    if (size > 0) out.add("  Size: " + bytes(size))
    var rotation = 0
    var bitrate = 0
    val meta = MediaMetadataRetriever()
    try {
        meta.setDataSource(applicationContext, parsed)
        rotation = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        bitrate = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
        meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
            out.add("  Length: " + timecode(it / 1000f))
        }
    } catch (_: Exception) {
    } finally {
        meta.release()
    }
    if (bitrate > 0) out.add("  Data rate: " + String.format(java.util.Locale.US, "%.1f Mbit/s", bitrate / 1e6))
    val ex = MediaExtractor()
    try {
        ex.setDataSource(applicationContext, parsed, null)
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/")) {
                val w = f.getInteger(MediaFormat.KEY_WIDTH)
                val h = f.getInteger(MediaFormat.KEY_HEIGHT)
                val fps = if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    try {
                        f.getInteger(MediaFormat.KEY_FRAME_RATE).toString()
                    } catch (e: Exception) {
                        String.format(java.util.Locale.US, "%.2f", f.getFloat(MediaFormat.KEY_FRAME_RATE))
                    }
                } else "?"
                out.add("  Video: " + codecName(mime) + "  " + w + "x" + h + "  " + fps + " fps" +
                    (if (rotation != 0) "  turned $rotation°" else ""))
            } else if (mime.startsWith("audio/")) {
                val rate = if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) f.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
                val ch = if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0
                out.add("  Audio: " + codecName(mime) + "  " + (rate / 1000f).toString().removeSuffix(".0") + " kHz  " +
                    (if (ch == 1) "mono" else if (ch == 2) "stereo" else "$ch channels"))
            }
        }
    } catch (e: Exception) {
        out.add("  (the file could not be read: " + (e.message ?: "error") + ")")
    } finally {
        ex.release()
    }
    return out
}

private fun codecName(mime: String) = when (mime) {
    "video/avc" -> "H.264"
    "video/hevc" -> "H.265"
    "video/x-vnd.on2.vp9" -> "VP9"
    "video/x-vnd.on2.vp8" -> "VP8"
    "video/av01" -> "AV1"
    "video/mp4v-es" -> "MPEG-4"
    "audio/mp4a-latm" -> "AAC"
    "audio/mpeg" -> "MP3"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/raw" -> "PCM"
    "audio/flac" -> "FLAC"
    "image/jpeg" -> "JPEG"
    else -> mime
}

private fun bytes(n: Long): String = when {
    n >= 1L shl 30 -> String.format(java.util.Locale.US, "%.2f GB", n / 1073741824.0)
    n >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0)
    else -> String.format(java.util.Locale.US, "%.0f KB", n / 1024.0)
}

// ---------- scene detection ----------

/** Finds where the shot changes inside a video clip, then splits the clip there or puts markers there. */
internal fun StudioActivity.sceneDetection() {
    val clip = project.clip(timeline.selectedId)
    val asset = clip?.let { project.asset(it.assetId) }
    if (clip == null || asset == null || asset.type != VIDEO) {
        toast("Select a video clip on the timeline first")
        return
    }
    list("Scene changes in this clip", arrayOf("Split the clip at each scene change", "Put a marker at each scene change",
        "Split (finds more changes)", "Split (only clear changes)")) { which ->
        val sensitivity = when (which) {
            2 -> 0.85f
            3 -> 0.2f
            else -> 0.5f
        }
        val step = if (clip.duration > 600f) 0.5f else if (clip.duration > 120f) 0.33f else 0.2f
        analyse("Finding scene changes…", { progress, cancelled ->
            val changes = ArrayList<Float>()
            var before: IntArray? = null
            walk(clip, project.aspect, 96, 0f, step, progress, cancelled) { _, grey, w, h ->
                val last = before
                changes.add(if (last == null) 0f else pictureChange(last, grey, w * h))
                before = grey
            }
            if (cancelled()) emptyList() else sceneCuts(changes.toFloatArray(), step, sensitivity)
        }) { cuts ->
            if (cuts.isEmpty()) {
                message("Scene changes", "No scene change found in this clip.")
                return@analyse
            }
            project.remember()
            if (which == 1) {
                for (t in cuts) {
                    val at = clip.start + t
                    if (project.markers.none { Math.abs(it - at) < 0.1f }) project.markers.add(at)
                }
                project.markers.sort()
                changed()
                toast(cuts.size.toString() + " marker(s) added")
            } else {
                // from the last change to the first, so the clip being cut keeps its place
                var made = 0
                for (t in cuts.sortedDescending()) {
                    if (project.split(clip, clip.start + t) != null) made++
                }
                changed()
                toast("Clip split into " + (made + 1) + " scenes")
            }
        }
    }
}

// ---------- loudness ----------

internal fun StudioActivity.loudnessMeter() {
    if (project.clips.isEmpty()) {
        toast("The timeline is empty")
        return
    }
    val clip = project.clip(timeline.selectedId)?.takeIf { project.asset(it.assetId)?.hasAudio == true && !it.muted }
    val options = if (clip != null) arrayOf("Whole timeline (master)", "Selected clip only") else arrayOf("Whole timeline (master)")
    list("Loudness Meter (LUFS)", options) { which ->
        val only = if (which == 1) clip else null
        val full = project.scene(false)
        val scene = if (only == null) full else Scene(full.clips.filter { it.id == only.id }, full.assets, full.volume,
            full.muted, full.pan, full.master, full.hidden, full.aspect, false, full.nested)
        val from = only?.start ?: Math.max(0f, if (project.inPoint >= 0f) project.inPoint else 0f)
        val to = only?.end ?: Math.min(project.length(), if (project.outPoint >= 0f) project.outPoint else project.length())
        analyse("Measuring loudness…", { progress, cancelled ->
            AudioCache.prepareScene(applicationContext, scene)
            measureLoudness(scene, AudioCache.lookup(scene), from, to, progress, cancelled)
        }) { meter -> showLoudness(meter, only) }
    }
}

private fun db(v: Double) = if (v.isInfinite()) "silent" else String.format(java.util.Locale.US, "%.1f", v)

private fun StudioActivity.showLoudness(meter: LoudnessMeter, clip: Clip?) {
    val measured = meter.integrated()
    val peak = meter.peakDb()
    val what = if (clip == null) "Timeline" else "Clip"
    val text = what + " loudness: " + db(measured) + " LUFS\nLoudest peak: " + db(peak) + " dBFS\n\n" +
        "Targets: YouTube / TikTok / Instagram / Spotify −14 LUFS, Apple / podcasts −16 LUFS, TV broadcast (EBU R128) −23 LUFS."
    if (measured.isInfinite()) {
        message("Loudness", "$text\n\nThere is no sound to measure.")
        return
    }
    val targets = doubleArrayOf(-14.0, -16.0, -23.0)
    val names = arrayOf("Make it −14 LUFS (online video, music apps)", "Make it −16 LUFS (podcasts, Apple)",
        "Make it −23 LUFS (TV broadcast)", "Close")
    android.app.AlertDialog.Builder(this)
        .setTitle("Loudness (LUFS)")
        .setMessage(text)
        .setItems(names) { _, i ->
            if (i >= targets.size) return@setItems
            val (factor, result) = normalizeGain(measured, peak, targets[i])
            project.remember()
            val limit = 2f
            var applied = factor
            if (clip == null) {
                val next = Math.min(limit, project.master * factor)
                applied = next / Math.max(0.0001f, project.master)
                project.master = next
            } else {
                val next = Math.min(limit, clip.volume * factor)
                applied = next / Math.max(0.0001f, clip.volume)
                clip.volume = next
            }
            changed()
            val reached = measured + 20 * Math.log10(applied.toDouble())
            val capped = Math.abs(reached - result) > 0.05
            val held = Math.abs(result - targets[i]) > 0.05
            message("Loudness", (if (clip == null) "Master" else "Clip") + " volume changed by " +
                String.format(java.util.Locale.US, "%+.1f dB", 20 * Math.log10(applied.toDouble())) +
                ".\nThe " + what.lowercase() + " is now about " + db(reached) + " LUFS." +
                (if (held && !capped) "\nIt was kept a little quieter than " + db(targets[i]) +
                    " so the loudest peak stays under −1 dBFS and does not crack." else "") +
                (if (capped) "\nThe volume reached its highest setting (200%)." else ""))
        }
        .show()
}
