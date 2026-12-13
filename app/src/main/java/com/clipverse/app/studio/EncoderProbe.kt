@file:Suppress("DEPRECATION")

package com.clipverse.app.studio

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

/* Asks Android what the phone's video encoders can do. */

private fun videoEncoders(): List<Pair<MediaCodecInfo, String>> {
    val result = ArrayList<Pair<MediaCodecInfo, String>>()
    for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
        if (!info.isEncoder) continue
        for (type in info.supportedTypes) {
            if (type.equals(AVC, true)) result.add(info to AVC)
            if (type.equals(HEVC, true)) result.add(info to HEVC)
        }
    }
    return result
}

private fun isHardware(name: String) =
    !name.startsWith("OMX.google", true) && !name.startsWith("c2.android", true) && !name.contains(".sw.", true)

private fun support(video: MediaCodecInfo.VideoCapabilities, w: Int, h: Int): Int = try {
    if (!video.isSizeSupported(w, h)) 0 else if (video.areSizeAndRateSupported(w, h, 30.0)) 2 else 1
} catch (e: IllegalArgumentException) {
    0
}

fun probeEncoders(width: Int, height: Int): List<EncoderInfo> {
    val result = ArrayList<EncoderInfo>()
    for ((info, mime) in videoEncoders()) {
        try {
            val video = info.getCapabilitiesForType(mime).videoCapabilities ?: continue
            result.add(EncoderInfo(info.name, mime, isHardware(info.name),
                support(video, width, height), support(video, height, width), video.bitrateRange.upper))
        } catch (e: Exception) {
            // a broken entry in the phone's list
        }
    }
    return result
}

/** True when some encoder says it can make this size (a tall one may also be stored sideways). */
fun encodersList(width: Int, height: Int): Boolean =
    probeEncoders(width, height).any { it.upright > 0 || (height > width && it.turned > 0) }

/** A readable list for the Export Info screen and for error messages. */
fun encoderReport(): String {
    val text = StringBuilder()
    text.append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append('\n')
    for ((info, mime) in videoEncoders()) {
        try {
            val video = info.getCapabilitiesForType(mime).videoCapabilities ?: continue
            val uhd = support(video, 3840, 2160)
            text.append(if (mime == AVC) "H.264" else "H.265")
                .append(if (isHardware(info.name)) " (chip)" else " (software)")
                .append(": max ").append(video.supportedWidths.upper).append('x').append(video.supportedHeights.upper)
                .append(", 4K ").append(if (uhd == 2) "yes" else if (uhd == 1) "listed, below 30 fps" else "no")
                .append('\n')
        } catch (e: Exception) {
            // skip
        }
    }
    return text.toString()
}
