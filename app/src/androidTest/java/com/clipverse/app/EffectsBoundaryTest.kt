package com.clipverse.app

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Plain ExoPlayer + one Media3 effect: does playback cross from one clip to the next? */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class EffectsBoundaryTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    private fun uri(): Uri {
        val f = File(ctx.cacheDir, "eb_test.mp4")
        inst.context.assets.open("test.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Uri.fromFile(f)
    }
    private fun dur(u: Uri) = MediaMetadataRetriever().run { setDataSource(ctx, u); val d = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(); release(); d }
    private fun clipped(u: Uri, s: Long, e: Long) = MediaItem.Builder().setUri(u)
        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s).setEndPositionMs(e).build()).build()

    private fun check(label: String, build: () -> ExoPlayer = { ExoPlayer.Builder(ctx).build() }, after: (ExoPlayer, Long) -> Unit = { _, _ -> }, setup: (ExoPlayer, Uri, Long) -> Long) {
        val host = inst.startActivitySync(Intent().setClassName(ctx.packageName, TestHostActivity::class.java.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as TestHostActivity
        val u = uri(); val d = dur(u)
        var p: ExoPlayer? = null
        var startAt = 0L
        inst.runOnMainSync {
            val pl = build()
            pl.setVideoEffects(listOf(ScaleAndRotateTransformation.Builder().setRotationDegrees(0f).build()))
            pl.setVideoTextureView(host.tv)
            startAt = setup(pl, u, d)
            pl.prepare(); after(pl, startAt); pl.playWhenReady = true
            p = pl
        }
        try {
            Thread.sleep(3500)
            var info = ""
            var ok = false
            inst.runOnMainSync { val pl = p!!; info = "state=${pl.playbackState} idx=${pl.currentMediaItemIndex} pos=${pl.currentPosition} startAt=$startAt playing=${pl.isPlaying}"
                ok = pl.isPlaying && (pl.currentMediaItemIndex > 0 || pl.currentPosition > startAt + 1500) }
            assertTrue("$label: did not cross the clip boundary. $info", ok)
        } finally { inst.runOnMainSync { p?.release(); host.finish() } }
    }

    /** f: playlist of FULL clips (no clipping), start 0.7 s before the end of clip 1 */
    @Test fun f_playlist_full_clips() = check("f playlist full") { pl, u, d ->
        pl.setMediaItems(List(3) { MediaItem.fromUri(u) }, 0, d - 700); d - 700 }

    /** f2: playlist of CLIPPED clips (like the editor after a transition) */
    @Test fun f2_playlist_clipped() = check("f2 playlist clipped") { pl, u, d ->
        pl.setMediaItems(listOf(clipped(u, 0, d), clipped(u, 300, d), clipped(u, 300, d)), 0, d - 700); d - 700 }

    /** g: the same clipped clips as ONE continuous source (ConcatenatingMediaSource2): no clip change for the renderer */
    @Test fun g_concatenated_clipped() = check("g concatenated") { pl, u, d ->
        val f = DefaultMediaSourceFactory(ctx)
        val src = ConcatenatingMediaSource2.Builder().useDefaultMediaSourceFactory(ctx)
            .add(f.createMediaSource(clipped(u, 0, d)), d)
            .add(f.createMediaSource(clipped(u, 300, d)), d - 300)
            .add(f.createMediaSource(clipped(u, 300, d)), d - 300)
            .build()
        pl.setMediaSource(src, d - 700); d - 700 }

    private fun clippedList(u: Uri, d: Long) = listOf(clipped(u, 0, d), clipped(u, 300, d), clipped(u, 300, d))
    private fun editorLoad() = ExoPlayer.Builder(ctx).setLoadControl(
        androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(1500, 6000, 100, 250).build()).build()

    /** h: the editor's small buffer settings */
    @Test fun h_editor_load_control() = check("h load control", build = { editorLoad() }) { pl, u, d -> pl.setMediaItems(clippedList(u, d), 0, d - 700); d - 700 }

    /** i: exact seeking */
    @Test fun i_exact_seek() = check("i exact seek", build = { ExoPlayer.Builder(ctx).build().apply { setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT) } }) { pl, u, d ->
        pl.setMediaItems(clippedList(u, d), 0, d - 700); d - 700 }

    /** j: speed / pitch set like applyClipParams */
    @Test fun j_playback_params() = check("j params", after = { pl, _ -> pl.playbackParameters = androidx.media3.common.PlaybackParameters(1f, 1f); pl.volume = 1f }) { pl, u, d ->
        pl.setMediaItems(clippedList(u, d), 0, d - 700); d - 700 }

    /** k: prepared at 0, then seek near the end of clip 1 (like seekToGlobal after setClips) */
    @Test fun k_seek_after_prepare() = check("k seek after prepare", after = { pl, at -> pl.seekTo(0, at) }) { pl, u, d ->
        pl.setMediaItems(clippedList(u, d)); d - 700 }

    /** l: everything the editor does together */
    @Test fun l_all_editor_settings() = check("l all", build = { editorLoad().apply { setSeekParameters(androidx.media3.exoplayer.SeekParameters.EXACT) } },
        after = { pl, at -> pl.seekTo(0, at); pl.playbackParameters = androidx.media3.common.PlaybackParameters(1f, 1f); pl.volume = 1f }) { pl, u, d ->
        pl.setMediaItems(clippedList(u, d)); d - 700 }
}
