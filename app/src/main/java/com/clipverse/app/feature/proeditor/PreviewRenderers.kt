package com.clipverse.app.feature.proeditor

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * The renderers of the preview's main player.
 *
 * A phone that falls more than half a second behind normally jumps to the next key picture. While the effect pipeline runs, Media3 1.8.1 then waits for pictures which the
 * decoder has just thrown away (maybeDropBuffersToKeyframe empties the decoder first and the pipeline after it): the preview stands still for half a second on a phone, each
 * time, and for 20 seconds on an emulator (Android 10, 29 December 2026). So with effects only single late pictures are left out, and the preview goes on.
 *
 * [oneByOne]: the decoder hands over a picture only when the one before it has been taken (see [OldRules]).
 */
@OptIn(UnstableApi::class)
internal class PreviewRenderers(context: Context, private val oneByOne: Boolean, private val effectsOn: () -> Boolean) : DefaultRenderersFactory(context) {

    init { setEnableDecoderFallback(true) }          // the phone's own decoder is busy: the next one is taken

    override fun buildVideoRenderers(
        context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean,
        eventHandler: Handler, eventListener: VideoRendererEventListener, allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>
    ) {
        val builder = MediaCodecVideoRenderer.Builder(if (oneByOne) OldRules(context) else context)
            .setCodecAdapterFactory(codecAdapterFactory)
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
        out += object : MediaCodecVideoRenderer(builder) {
            override fun shouldDropBuffersToKeyframe(earlyUs: Long, elapsedRealtimeUs: Long, isLastBuffer: Boolean): Boolean =
                !effectsOn() && super.shouldDropBuffersToKeyframe(earlyUs, elapsedRealtimeUs, isLastBuffer)
        }
    }
}

/**
 * Between the decoder and the effects up to five pictures may wait. A phone that throws a waiting picture away when the next one comes leaves the pipeline waiting for it: the
 * preview stands still. Media3 knows this for Android 9 and older (and for three phones by name) and lets only one picture wait there. It asks the app for its target version to
 * find out, so an app of that time is what it sees here. Nothing else in the player asks for it.
 */
private class OldRules(base: Context) : ContextWrapper(base) {
    private val info = ApplicationInfo(base.applicationInfo).apply { targetSdkVersion = 28 }
    override fun getApplicationContext(): Context = this
    override fun getApplicationInfo(): ApplicationInfo = info
}
