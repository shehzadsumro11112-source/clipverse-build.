package com.clipverse.app.feature.proeditor

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.ColorInfo
import androidx.media3.common.DebugViewProvider
import androidx.media3.common.SurfaceInfo
import androidx.media3.common.VideoFrameProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.DefaultVideoFrameProcessor
import androidx.media3.effect.SingleInputVideoGraph
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.PlaybackVideoGraphWrapper
import androidx.media3.exoplayer.video.VideoFrameReleaseControl
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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

            // Media3 counts the times of the pictures from the place where the player began, so a place before it has times below zero. Android's software decoders do not write such a
            // time on the picture (it keeps an old one or gets the phone's clock), and the preview waited seconds or for ever for the moment to show it (Android 8 emulator, every time
            // the playhead went back over the place where the player had been made, 30 December 2026). So they are counted from a day earlier.
            override fun getBufferTimestampAdjustmentUs(): Long = super.getBufferTimestampAdjustmentUs() + ONE_DAY_US

            // like Media3 makes it itself, only with our frame processor
            override fun createPlaybackVideoGraphWrapper(context: Context, videoFrameReleaseControl: VideoFrameReleaseControl): PlaybackVideoGraphWrapper =
                PlaybackVideoGraphWrapper.Builder(context, videoFrameReleaseControl)
                    .setEnablePlaylistMode(true)
                    .setClock(clock)
                    .setVideoGraphFactory(SingleInputVideoGraph.Factory(NoLostNotes))
                    .build()
        }
    }
}

private const val ONE_DAY_US = 86_400_000_000L

/**
 * Between the decoder and the effects Media3 lets up to five pictures wait. A phone that throws a waiting picture away when the next one comes leaves the pipeline waiting for it: the
 * preview stands still. Media3 knows this for Android 9 and older (and for three phones by name) and lets only one picture wait there. It asks the app for its target version to
 * find out, so an app of that time is what it sees here. Nothing else in the player asks for it.
 */
private class OldRules(base: Context) : ContextWrapper(base) {
    private val info = ApplicationInfo(base.applicationInfo).apply { targetSdkVersion = 28 }
    override fun getApplicationContext(): Context = this
    override fun getApplicationInfo(): ApplicationInfo = info
}

/**
 * The effect pipeline of Media3 1.8.1 without one fault. When the player goes to another clip, the pipeline deletes the shader that reads the decoder's pictures, makes a new one and
 * leaves a note for itself: "from now on the new one" (ExternalTextureManager.setSamplingGlShaderProgram). When the next seek came at once, the pipeline was emptied before the note
 * was read. The note was thrown away with everything else, the deleted shader stayed in use, and from then on every picture was lost: "glError: invalid value", or the preview
 * stood still while the sound ran (13 of 14 quick scrubs over a cut on an Android 8 emulator, 30 December 2026).
 * Here the drawing thread first finishes what it has begun, and is then held until the emptying starts. So nothing is in between, and no note gets lost.
 * (And the picture has the right size when the preview gets another one, see setOutputSurfaceInfo.)
 */
@OptIn(UnstableApi::class)
internal object NoLostNotes : VideoFrameProcessor.Factory {
    /** for tests: false = the pipeline as Media3 has it; and the newest pipeline */
    @Volatile var on = true
    @Volatile var last: java.lang.ref.WeakReference<VideoFrameProcessor>? = null

    override fun create(
        context: Context, debugViewProvider: DebugViewProvider, outputColorInfo: ColorInfo, renderFramesAutomatically: Boolean,
        listenerExecutor: Executor, listener: VideoFrameProcessor.Listener
    ): VideoFrameProcessor {
        val thread = DrawThread()
        val inner = try {
            DefaultVideoFrameProcessor.Factory.Builder().setExecutorService(thread).build()
                .create(context, debugViewProvider, outputColorInfo, renderFramesAutomatically, listenerExecutor, listener)
        } catch (e: Throwable) { thread.shutdown(); throw e }
        last = java.lang.ref.WeakReference(inner)
        return object : VideoFrameProcessor by inner {
            override fun flush() {
                if (on) thread.hold()
                try { inner.flush() } finally { thread.letGo() }
            }
            // The same screen in another size (the big preview, a panel that opens): the way to it is made anew, like Android's own GLSurfaceView does it. Otherwise the next picture is
            // drawn with the new size into a buffer of the old one and only a part of it is seen: once on Android 14, for good on Android 8 and 10 (emulators, 30 December 2026).
            private var screen: SurfaceInfo? = null
            override fun setOutputSurfaceInfo(outputSurfaceInfo: SurfaceInfo?) {
                val was = screen; screen = outputSurfaceInfo
                if (was != null && outputSurfaceInfo != null && was.surface == outputSurfaceInfo.surface && was != outputSurfaceInfo) inner.setOutputSurfaceInfo(null)
                inner.setOutputSurfaceInfo(outputSurfaceInfo)
            }
            override fun release() { inner.release(); thread.end() }
        }
    }
}

/**
 * The one thread that draws, with a door in front of its next task.
 *
 * It has a looper, unlike the thread that Media3 makes: Android tells a SurfaceTexture's owner about a new picture on the looper of the thread that made it, and without one on the app's
 * MAIN thread. Then every single picture of the preview had to wait until the page was drawn (the timeline moves all the time while it plays), and while the main thread itself waited
 * for the player (an old player that has to let go of the screen), both waited for each other: "Detaching surface timed out", a second or more of nothing.
 */
private class DrawThread : AbstractExecutorService() {
    private val thread = HandlerThread("Effect:DefaultVideoFrameProcessor:GlThread", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val waiting = AtomicInteger()              // tasks that have not begun yet
    @Volatile private var ended = false
    @Volatile private var door: CountDownLatch? = null
    private var holder: Thread? = null

    private fun put(command: Runnable) {
        waiting.incrementAndGet()
        if (ended || !handler.post { waiting.decrementAndGet(); command.run() }) { waiting.decrementAndGet(); throw RejectedExecutionException("the pipeline is closed") }
    }

    /** Returns as soon as nothing is left to do; the thread then stands at the door until the caller gives it the next task. A thread that is busy for too long is not held. */
    fun hold() {
        val end = SystemClock.elapsedRealtime() + 400L
        while (!ended) {
            val reached = CountDownLatch(1); val open = CountDownLatch(1)
            put { reached.countDown(); open.await() }
            val there = try { reached.await(maxOf(0L, end - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); false }
            if (there && waiting.get() == 0) { holder = Thread.currentThread(); door = open; return }
            open.countDown()                        // more came meanwhile: that first
            if (!there) return
        }
    }

    /** The first task of the emptying: from here on everything else is thrown away. */
    override fun execute(command: Runnable) { put(command); if (door != null && Thread.currentThread() === holder) letGo() }

    fun letGo() { door?.countDown(); door = null; holder = null }

    /** The screen has to be free before the next player takes it. */
    fun end() { shutdown(); try { awaitTermination(500L, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt() } }

    override fun shutdown() { ended = true; thread.quitSafely() }
    override fun shutdownNow(): MutableList<Runnable> { ended = true; thread.quit(); return ArrayList() }
    override fun isShutdown() = ended
    override fun isTerminated() = !thread.isAlive
    override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean { thread.join(maxOf(1L, unit.toMillis(timeout))); return !thread.isAlive }
}
