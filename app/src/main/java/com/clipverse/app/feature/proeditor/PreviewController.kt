@file:OptIn(UnstableApi::class)

package com.clipverse.app.feature.proeditor

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import kotlin.math.abs

/**
 * Plays the whole project in the preview.
 *  - every Clip becomes one MediaItem (trimmed with ClippingConfiguration) in an ExoPlayer playlist
 *  - speed / volume are applied per clip when playback moves to it
 *  - music runs in a second ExoPlayer that is kept in sync
 *
 * positionMs is TIMELINE time (what the playhead shows), not source-file time.
 */
class PreviewController(context: Context) {

    private val buildCtx = context
    internal companion object {
        /**
         * Only one picture at a time goes from the decoder to the effects (see PreviewRenderers), on every phone. Media3 lets five wait on Android 10 and newer and knows three phones
         * which lose them all the same (low-priced ones, and there are surely more); on an Android 10 emulator they got lost as soon as the effects were slower than the decoder
         * (29 December 2026: Play stood still for seconds, a filter did not show while the video was paused). With one it is as quick. (false: only for tests)
         */
        @Volatile var onePictureWaits = true
    }

    // small start / re-buffer thresholds: local files should start the moment the button is pressed
    private fun buildMainPlayer(): ExoPlayer = ExoPlayer.Builder(buildCtx, PreviewRenderers(buildCtx, onePictureWaits) { effectsOn })
        .setLoadControl(
            androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(1500, 6000, 100, 250)
                .build()
        ).build().apply {
            setSeekParameters(SeekParameters.EXACT)
            setVideoFrameMetadataListener { _, _, _, _ -> pictures++ }
        }
    /** the pictures that the effect pipeline has shown so far (counted on the player's own thread, see [lookForPictures]) */
    @Volatile private var pictures = 0
    /**
     * The main preview player. It is REPLACED by a new one whenever the video effect chain changes (see [setEffects]):
     * the preview's PlayerView follows it. Called after a swap (tests attach their surface here).
     */
    var player: ExoPlayer by mutableStateOf(buildMainPlayer()); private set
    var onPlayerChanged: ((ExoPlayer) -> Unit)? = null
    @Volatile private var effectsOn = false         // also read by the player's own thread, see PreviewRenderers
    /** true after the effect chain failed again and again: the preview then plays without it (shown to the user) */
    var effectsFailed by mutableStateOf(false); private set
    /** true while the preview plays without the effect pipeline although the project has effects (this phone cannot run it). The export is not changed. */
    var plain by mutableStateOf(false); private set
    /** the preview's view is made anew when this changes: a new view has a new screen surface, which the old pipeline does not hold */
    var viewVersion by mutableIntStateOf(0); private set
    /** the pipeline could not even start: it is not tried again while this editor is open */
    private var pipelineBroken = false
    private var errorRetries = 0
    private var retryToken = 0
    private var lastErrorAt = 0L
    private val audioPlayer: ExoPlayer = ExoPlayer.Builder(context).build()
    private val voicePlayer: ExoPlayer = ExoPlayer.Builder(context).build()
    private var hasVoice = false
    /** players for music tracks 2..4 (created on demand) */
    private class ExtraSlot(val player: ExoPlayer, var key: String = "", var item: AudioItem? = null)
    private val extraSlots = LinkedHashMap<Long, ExtraSlot>()
    private val appContext = context.applicationContext
    /** one small player per picture-in-picture video layer (at most TimelineLayout.MaxOverlays) */
    private class OverlaySlot(val player: ExoPlayer, var key: String = "", var startMs: Long = 0L, var speed: Float = 1f, var fxKey: String = "")
    private val overlaySlots = LinkedHashMap<Long, OverlaySlot>()
    var overlayVersion by mutableIntStateOf(0); private set
    /** true after the phone could not run the main video and a video layer together: the layer is then not shown in the preview (the export still has it) */
    var overlayPreviewOff by mutableStateOf(false); private set
    /** layers whose own player failed: they are shown as still pictures that follow the playhead */
    private val stillLayers = androidx.compose.runtime.mutableStateMapOf<Long, Boolean>()
    fun showsStills(id: Long): Boolean = overlayPreviewOff || stillLayers[id] == true

    // ---- blend modes in the preview: blended layers are mixed in by the GPU (see PreviewBlend.kt)
    var blendPreviewOn by mutableStateOf(true); private set
    var blendVersion by mutableIntStateOf(0); private set
    private val blendSrc = LinkedHashMap<Long, BlendSource>()
    private var lastOverlays: List<OverlayClip> = emptyList()
    private var lastImages: List<ImageLayer> = emptyList()

    /** Only layers with a real blend mode go to the GPU blend effect. A keyed layer with mode Normal is drawn from its CPU-keyed picture (see keyedBitmapFor). */
    fun blendSources(): List<BlendSource> = if (blendPreviewOn) blendSrc.values.filter { it.mode != 0 } else emptyList()

    // ---- Version 22.1: green screen in the preview = CPU key (ChromaCpu), shown by Compose; independent of the GPU effect chain
    /** changes whenever a keyed picture changed: the keyed layer view reads it, so it redraws */
    var keyedTick by mutableIntStateOf(0); private set
    private val stills = LinkedHashMap<Long, KeyedStill>()
    private val keyedMain = android.os.Handler(android.os.Looper.getMainLooper())
    private val keyedPosted = java.util.concurrent.atomic.AtomicBoolean(false)
    /** why the GPU blend preview was switched off (shown on the preview while the Chroma key panel is open) */
    var blendError: String = ""; private set

    private fun keyedFrameArrived() {
        if (keyedPosted.compareAndSet(false, true)) keyedMain.post { keyedPosted.set(false); keyedTick++ }
    }

    /** The keyed picture of a layer now: the newest playing frame while playing, else the paused still. Reads keyedTick, so callers redraw. */
    fun keyedBitmapFor(id: Long): android.graphics.Bitmap? {
        val tick = keyedTick
        if (tick < 0) return null
        if (isPlaying) {
            val live = blendSrc[id] as? PreviewVideoBlend
            if (live != null && android.os.SystemClock.uptimeMillis() - live.lastFrameAt < 500L) live.liveFrame()?.let { return it }
        }
        return stills[id]?.bitmap
    }

    /** Paused: decode the layer's frame at [timelineMs] once and key it. Called again on every slider move (re-keys the cached frame only). */
    fun requestKeyedStill(o: OverlayClip, timelineMs: Long) {
        val rel = ((timelineMs - o.timelineStartMs) * o.speed).toLong().coerceIn(0L, (o.endMs - o.startMs - 1L).coerceAtLeast(0L))
        stills.getOrPut(o.id) { KeyedStill(appContext) }.request(o, o.startMs + rel) { keyedTick++ }
    }

    /** One short line for the preview: which path draws the keyed layer and how it is doing (so a phone-only test can be reported). */
    fun chromaStatus(id: Long): String {
        if (keyedTick < 0) return ""                     // reads the state, so the text refreshes with every keyed picture
        val live = blendSrc[id] as? PreviewVideoBlend
        val st = stills[id]
        val liveTxt = if (live == null) "live: no source" else "live frames: ${live.frameCount}"
        val stillTxt = when {
            st == null -> "still: -"
            st.error != null -> "still ERROR ${st.error}"
            st.bitmap != null -> "still ${st.w}x${st.h} key ${st.keyMs}ms"
            else -> "still: loading"
        }
        val gpu = if (blendPreviewOn) "gpu blend on" else "gpu blend off (${blendError.ifEmpty { "-" }})"
        return "CPU key | $liveTxt | $stillTxt | $gpu"
    }

    /** Keeps one source per blended / keyed layer (created / updated / dropped). Cheap: safe to call on every change. */
    fun syncBlend(overlays: List<OverlayClip>, images: List<ImageLayer>) {
        lastOverlays = overlays; lastImages = images
        var changed = false
        val want = LinkedHashSet<Long>()
        // a keyed layer always gets a source (it supplies the playing frames), whatever the GPU blend state is
        for (o in overlays) if ((blendPreviewOn && o.blend != 0) || o.chroma) {
            want += o.id
            val cur = blendSrc[o.id]
            if (cur is PreviewVideoBlend) {
                val wasGpu = cur.mode != 0
                cur.clip = o
                if (wasGpu != (o.blend != 0)) changed = true         // went to / from a real blend mode: the effect list changes
            } else {
                val slot = overlaySlots[o.id] ?: continue                 // the player is not there yet: setOverlays() calls this again
                val src = PreviewVideoBlend(o, { positionMs }, slot.player, appContext)
                src.onFrame = { keyedFrameArrived() }
                blendSrc[o.id] = src
                if (o.blend != 0) changed = true
            }
        }
        if (blendPreviewOn) for (l in images) if (l.blend != 0) {
            want += l.id
            val cur = blendSrc[l.id]
            if (cur is PreviewImageBlend) cur.layer = l else { blendSrc[l.id] = PreviewImageBlend(l) { positionMs }; changed = true }
        }
        for (id in blendSrc.keys.filter { it !in want }) {
            val gone = blendSrc.remove(id)
            (gone as? PreviewVideoBlend)?.release()
            if (gone != null && gone.mode != 0) changed = true
        }
        if (changed) blendVersion++
        // a paused frame is drawn again so the move / change is seen at once (only a real GPU blend needs it)
        if (blendSources().isNotEmpty() && !player.isPlaying && player.playbackState == Player.STATE_READY) {
            if (maySeek()) player.seekTo(player.currentMediaItemIndex, player.currentPosition) else if (seekNext < 0L) redrawNext = true
        }
    }

    /** The phone could not run the blend pipeline: blended layers are shown normally again in the preview (the export still blends). Keyed layers are not affected: they do not use the GPU. */
    private fun disableBlendPreview(reason: String) {
        if (!blendPreviewOn) return
        blendPreviewOn = false
        blendError = reason
        for (id in blendSrc.filter { it.value.mode != 0 }.keys.toList()) (blendSrc.remove(id) as? PreviewVideoBlend)?.release()
        blendVersion++
        applyOverlays(lastOverlays)
    }

    /** A light player for a video layer: software-decoder fallback and at most 720p, so it does not starve the main video. */
    private fun newOverlayPlayer(id: Long): ExoPlayer =
        ExoPlayer.Builder(appContext, androidx.media3.exoplayer.DefaultRenderersFactory(appContext).setEnableDecoderFallback(true)).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(720, 1280).build()
            var tries = 0
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    com.clipverse.app.core.util.CrashReport.crumb("LAYER PLAYER ERROR ${error.errorCodeName}: " +
                        generateSequence(error as Throwable) { it.cause }.take(3).joinToString(" <- ") { (it.javaClass.simpleName + ": " + (it.message ?: "")).take(100) })
                    // the phone may have been busy with the main video for a moment: once more, then the layer is shown as still pictures
                    if (++tries <= 2) redrawHandler.postDelayed({
                        if (overlaySlots[id]?.player === this@apply && playerError != null) { prepare(); syncAudio(force = true) }
                    }, 700L * tries) else stillLayers[id] = true
                }
            })
        }

    fun overlayPlayerFor(id: Long): ExoPlayer? = overlaySlots[id]?.player
    private var scrubbing = false
    private var audioId = -1L
    private var audioKeyNow = ""
    private var voiceId = -1L
    private var audioStartMs = 0L
    private var audioItem: AudioItem? = null     // kept so the fade gain can follow the playhead
    private var voiceItem: AudioItem? = null
    private var voiceStartMs = 0L

    private var clips: List<Clip> = emptyList()
    private var totalMs = 0L
    private var hasAudio = false

    var positionMs by mutableLongStateOf(0L); private set
    var isPlaying by mutableStateOf(false); private set
    /** false until the player has drawn a real frame; the UI shows a poster image meanwhile */
    var hasFrame by mutableStateOf(false); private set

    private val mainListener: Player.Listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                this@PreviewController.isPlaying = isPlaying
                movedTo = -1L; knownPictures = -1   // what stood still before does not count against a player that has just started
                if (isPlaying) playingSince = android.os.SystemClock.uptimeMillis()
                syncAudio()
            }

            override fun onRenderedFirstFrame() {
                if (newPlayerAt > 0L) { com.clipverse.app.core.util.CrashReport.crumb("first picture after ${android.os.SystemClock.uptimeMillis() - newPlayerAt} ms"); newPlayerAt = 0L }
                hasFrame = true; if (android.os.SystemClock.uptimeMillis() - lastErrorAt > 5000L) errorRetries = 0; if (seekBusy) seeksShown++; seekShown()
            }

            // a decoder hiccup (for example too many video decoders open at once) used to leave the play button dead: try again
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                lastErrorAt = android.os.SystemClock.uptimeMillis()
                com.clipverse.app.core.util.CrashReport.crumb("MAIN PLAYER ERROR ${error.errorCodeName}: " + generateSequence(error as Throwable) { it.cause }.take(4).joinToString(" <- ") { (it.javaClass.simpleName + ": " + (it.message ?: "")).take(120) })
                // the deepest cause with where it happened (to find which effect fails)
                generateSequence(error as Throwable) { it.cause }.last().let { root ->
                    com.clipverse.app.core.util.CrashReport.crumb("  root: ${root.javaClass.simpleName}: ${root.message?.take(200)} @ " +
                        root.stackTrace.take(6).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" })
                }
                // an effect-pipeline hiccup (e.g. the screen surface was still busy): only build the player again, keep every layer
                val glError = generateSequence(error as Throwable) { it.cause }.any { it is androidx.media3.common.VideoFrameProcessingException }
                if (glError && effectsOn && clips.isNotEmpty()) {
                    val wasPlaying = player.playWhenReady || (swapPending && pendingPlay)
                    val at = positionMs
                    val chain = generateSequence(error as Throwable) { it.cause }
                    // a part of the pipeline is missing in this app or on this phone: trying again cannot help
                    val never = chain.any { it is ReflectiveOperationException || it is LinkageError }
                    if (!never && errorRetries < 4) {
                        errorRetries++
                        // "EGL surface / already connected": the old pipeline still holds the screen of this view. A slow phone can hold it for seconds (Android 10 emulator:
                        // waiting did not help), so the new player gets a new view with a screen of its own.
                        val egl = chain.any { (it.message ?: "").contains("EGL surface", true) }
                        if (egl) { hasFrame = false; viewVersion++ }
                        retryLater(at, wasPlaying, if (egl) 200L else 150L)
                        return
                    }
                    val started = error.errorCode != androidx.media3.common.PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED
                    if (started && !effectsFailed) {
                        // the same effect chain keeps failing while it runs: the pipeline WITHOUT the effects (the export is not changed)
                        effectsFailed = true
                        com.clipverse.app.core.util.CrashReport.crumb("effects preview OFF after ${errorRetries} errors")
                        currentEffects = listOf(keepPipelineEffect)
                        retryLater(at, wasPlaying, 300L)
                        return
                    }
                    goPlain(at, wasPlaying, forGood = !started)
                    return
                }
                // the phone was too slow to let go of an old screen (the layout was turned): nothing is wrong with the videos, so nothing is left out
                if (error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT) {
                    if (clips.isNotEmpty() && errorRetries < 4) { errorRetries++; retryLater(positionMs, player.playWhenReady, 300L * errorRetries) }
                    return
                }
                if (blendSources().isNotEmpty()) disableBlendPreview(error.errorCodeName)     // first suspect: the blend shader / surface
                if (clips.isEmpty() || errorRetries >= 3) return
                errorRetries++
                val wasPlaying = player.playWhenReady
                // first suspect: the transition helper decoder -> close it (the cut then simply cuts in the preview)
                if (activeHeads.isNotEmpty() && !headsOff) {
                    headsOff = true
                    activeHeads = emptyList()
                    applyOverlays(userOverlays)
                } else if (overlaySlots.isNotEmpty() && !overlayPreviewOff) {
                    // two video decoders at once can be too much for some phones: give the main video the decoder back
                    overlayPreviewOff = true
                    overlaySlots.values.forEach { it.player.stop(); it.player.clearMediaItems(); it.key = "" }
                }
                // a moment later: the decoder that was just given back needs some time until another player can have it
                retryLater(positionMs, wasPlaying, 300L * errorRetries)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = applyClipParams()

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_BUFFERING) seekShown()
                if (playbackState == Player.STATE_ENDED && !scrubbing) {
                    player.pause(); audioPlayer.pause(); voicePlayer.pause(); extraSlots.values.forEach { it.player.pause() }; overlaySlots.values.forEach { it.player.pause() }; positionMs = totalMs
                }
            }
    }

    init { player.addListener(mainListener) }

    /** Rebuilds the playlist after any edit (split, trim, delete...). Keeps the playhead where it was. */
    /** true after [suspendForExport] emptied the player: the next setClips must load the playlist again even when the clips are the same. */
    private var playlistEmptied = false

    fun setClips(newClips: List<Clip>) {
        com.clipverse.app.core.util.CrashReport.crumb("clips: ${newClips.size} transitions=${newClips.count { it.transition != 0 }}")
        val resume = positionMs
        val sameMedia = newClips.size == clips.size && newClips.indices.all {
            val a = newClips[it]; val b = clips[it]
            a.uri == b.uri && a.startMs == b.startMs && a.endMs == b.endMs
        }
        clips = newClips
        totalMs = newClips.sumOf { it.timelineMs }
        if (sameMedia && newClips.isNotEmpty() && !playlistEmptied) {       // only speed / volume changed: no need to rebuild the playlist
            applyClipParams()
            return
        }
        if (newClips.isEmpty()) {
            player.clearMediaItems(); positionMs = 0; return
        }
        val items = itemsOf(newClips)
        playlistEmptied = false
        if (effectsOn) {
            // a new playlist on a player that has video effects gets stuck too (emulator test): new player
            freshMainPlayer(items, resume.coerceAtMost((totalMs - 1).coerceAtLeast(0)), false)
            return
        } else {
            hasFrame = false
            noSeeks()
            player.setMediaItems(items)
            player.playWhenReady = false
            player.prepare()
        }
        seekToGlobal(resume.coerceAtMost((totalMs - 1).coerceAtLeast(0)))
    }

    /** "Lower the music while somebody speaks" (null = off) */
    internal var duck: Duck? = null
        set(v) { field = v; applyFadeVolumes() }

    fun setAudio(a: AudioItem?) {
        hasAudio = a != null
        audioItem = a
        if (a == null) { audioId = -1; audioKeyNow = ""; audioPlayer.clearMediaItems(); return }
        audioStartMs = a.startMs
        applyFadeVolumes()
        val key = "${a.id}:${a.inMs}:${a.durationMs}"
        if (key != audioKeyNow) {           // new sound or new cut: load it. Same sound moved on the timeline: only re-align.
            audioKeyNow = key
            audioId = a.id
            audioPlayer.setMediaItem(
                MediaItem.Builder().setUri(a.uri).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(a.inMs).setEndPositionMs(a.inMs + a.durationMs).build()
                ).build()
            )
            audioPlayer.prepare()
        }
        syncAudio(force = true)
    }

    fun setExtraAudios(list: List<AudioItem>) {
        val ids = list.map { it.id }.toSet()
        extraSlots.entries.removeAll { (id, slot) -> (id !in ids).also { if (it) slot.player.release() } }
        for (a in list) {
            val slot = extraSlots.getOrPut(a.id) { ExtraSlot(ExoPlayer.Builder(appContext).build()) }
            slot.item = a
            val key = "${a.id}:${a.inMs}:${a.durationMs}"
            if (key != slot.key) {
                slot.key = key
                slot.player.setMediaItem(
                    MediaItem.Builder().setUri(a.uri).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(a.inMs).setEndPositionMs(a.inMs + a.durationMs).build()
                    ).build()
                )
                slot.player.prepare()
            }
        }
        applyFadeVolumes()
        syncAudio(force = true)
    }

    fun setVoice(a: AudioItem?) {
        hasVoice = a != null
        voiceItem = a
        if (a == null) { voiceId = -1; voicePlayer.clearMediaItems(); return }
        voiceStartMs = a.startMs
        voicePlayer.playbackParameters = PlaybackParameters(1f, voiceFxPitchOf(a.voiceFx))
        applyFadeVolumes()
        if (a.id != voiceId) {
            voiceId = a.id
            voicePlayer.setMediaItem(MediaItem.fromUri(a.uri))
            voicePlayer.prepare()
        }
        syncAudio(force = true)
    }

    private var userOverlays: List<OverlayClip> = emptyList()

    fun setOverlays(list: List<OverlayClip>) {
        com.clipverse.app.core.util.CrashReport.crumb("video layers: ${list.size} keyed=${list.count { it.chroma }}")
        userOverlays = list
        applyOverlays(list + activeHeads)
        if (headAll.isNotEmpty()) refreshHeads(force = true)
    }

    // ---- Version 20: real overlap. The head of the clip after a cut plays in a helper player (like a video layer, but hidden); its picture
    // goes to the transition shader. Only the cuts nearest to the playhead keep a player, so many cuts do not open many decoders.
    private var headAll: List<OverlayClip> = emptyList()
    /** true after a decoder error with a transition helper open: transitions then simply cut in the preview (export is not affected). */
    private var headsOff = false
    private var activeHeads: List<OverlayClip> = emptyList()
    private var headBucket = Long.MIN_VALUE
    private val headSrc = LinkedHashMap<Long, PreviewVideoBlend>()
    var headVersion by mutableIntStateOf(0); private set

    /** Picture 2 of every overlap for the effect (null when the phone cannot run the helper pipeline: the cut then simply cuts). */
    fun overlapFrames(): OverlapFrames? = headFrames

    /** Transition pictures read ahead in the background (no live helper player any more, see PreviewHeadFrames). */
    val headFrames = PreviewHeadFrames(context).also { it.playheadMs = { positionMs } }

    /** Call after the clips changed. */
    fun setHeads(all: List<Clip>) {
        headFrames.update(all)
        // the old live helper players stay off: their pictures come from headFrames now
        if (headAll.isNotEmpty() || activeHeads.isNotEmpty()) { headAll = emptyList(); refreshHeads(force = true) }
        return
    }

    @Suppress("unused")
    private fun setHeadsLive(all: List<Clip>) {
        headAll = overlapCutsOf(all).map { c ->
            OverlayClip(
                id = -c.nextId, uri = c.uri, sourceDurationMs = 0L, startMs = c.nextRawMs,
                endMs = c.nextRawMs + (c.lenMs * c.speed).toLong(), width = c.width, height = c.height,
                timelineStartMs = c.startMs, volume = all.firstOrNull { it.id == c.nextId }?.volume ?: 1f, speed = c.speed
            )
        }
        headBucket = Long.MIN_VALUE
        errorRetries = 0
        refreshHeads(force = true)
    }

    private fun refreshHeads(force: Boolean = false) {
        val bucket = positionMs / 400L
        if (!force && bucket == headBucket) return
        headBucket = bucket
        val pos = positionMs
        // ONE helper decoder at most (the cut nearest to the playhead): with two transitions the old "take(2)" opened 3 video
        // decoders at once (main + 2 heads), which many phones cannot do -> the main video never started again (dead Play button)
        // and never while a video layer (overlay / green screen) plays at that time: main + layer + helper = 3 decoders, which
        // stalled the main video on the emulator and is too much for many phones (the cut then shows without the 2nd picture)
        val busy = userOverlays.map { it.timelineStartMs - 500L to it.timelineEndMs + 500L }
        val want = if (headsOff) emptyList() else headAll
            .filter { it.timelineEndMs >= pos - 1200L && it.timelineStartMs <= pos + 4000L }
            .filter { h -> busy.none { (a, b) -> h.timelineStartMs < b && h.timelineEndMs > a } }
            .sortedBy { if (pos < it.timelineStartMs) it.timelineStartMs - pos else if (pos > it.timelineEndMs) pos - it.timelineEndMs else 0L }
            .take(1)
        if (!force && want.map { it.id } == activeHeads.map { it.id }) return
        activeHeads = want
        com.clipverse.app.core.util.CrashReport.crumb("transition helper: ${want.map { it.id }}")
        applyOverlays(userOverlays + activeHeads)
    }

    private fun syncHeadSources() {
        var changed = false
        val want = activeHeads.map { it.id }.toSet()
        for (id in headSrc.keys.filter { it !in want }) { headSrc.remove(id)?.release(); changed = true }
        if (blendPreviewOn && !overlayPreviewOff) {
            for (o in activeHeads) {
                val cur = headSrc[o.id]
                if (cur != null) { cur.clip = o; continue }
                val slot = overlaySlots[o.id] ?: continue
                headSrc[o.id] = PreviewVideoBlend(o, { positionMs }, slot.player, appContext); changed = true
            }
        }
        if (changed) headVersion++
    }

    private fun applyOverlays(list: List<OverlayClip>) {
        val ids = list.map { it.id }.toSet()
        overlaySlots.keys.filter { it !in ids }.forEach { id -> (blendSrc.remove(id) as? PreviewVideoBlend)?.release(); headSrc.remove(id)?.release(); stills.remove(id)?.release(); overlaySlots.remove(id)?.player?.release() }
        var added = false
        for (o in list) {
            if (overlayPreviewOff) continue
            val slot = overlaySlots.getOrPut(o.id) { added = true; OverlaySlot(newOverlayPlayer(o.id)) }
            slot.startMs = o.timelineStartMs
            slot.speed = o.speed
            slot.player.volume = o.volume.coerceIn(0f, 1f)
            slot.player.setPlaybackSpeed(o.speed)
            // Version 22.1: no GPU effect on the layer's own player any more. A keyed layer is keyed on the CPU (ChromaCpu) and a
            // blended layer is mixed in by the main video's GPU pass, so the player just plays.
            if (slot.fxKey != "") {
                slot.fxKey = ""
                try { slot.player.setVideoEffects(emptyList()) } catch (_: Throwable) {}
            }
            val key = "${o.uri}:${o.startMs}:${o.endMs}"
            if (key != slot.key) {            // new video or new trim: reload. A plain move / resize only re-aligns.
                slot.key = key
                stillLayers.remove(o.id)
                slot.player.setMediaItem(
                    MediaItem.Builder().setUri(o.uri).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(o.startMs).setEndPositionMs(o.endMs).build()
                    ).build()
                )
                slot.player.prepare()
            }
        }
        if (added) overlayVersion++
        if (list.any { it.blend != 0 || it.chroma }) syncBlend(list, lastImages)
        syncHeadSources()
        syncAudio(force = true)
    }

    /** While a finger moves the time: no audio chasing, and see [seekToGlobal] for which pictures are shown. */
    fun beginScrub() { scrubbing = true }

    /** While a finger moves the time, a layer under the playhead follows roughly (a player that is still busy with the last place is left alone). */
    private fun scrubLayers(pos: Long) {
        for (s in overlaySlots.values) {
            val p = s.player
            val t = ((pos - s.startMs) * s.speed).toLong()
            if (t < 0L || p.playbackState != Player.STATE_READY || (p.duration != C.TIME_UNSET && t >= p.duration) || abs(p.currentPosition - t) < 150L) continue
            p.setSeekParameters(SeekParameters.CLOSEST_SYNC)
            p.seekTo(t)
        }
    }

    /** Finger lifted: one exact seek to the final position, then the sounds catch up. */
    fun endScrub() {
        scrubbing = false
        overlaySlots.values.forEach { it.player.setSeekParameters(SeekParameters.EXACT) }
        seekToGlobal(positionMs)
    }

    // ---- one seek after the other
    // A finger asks for 60 to 120 places a second, far more than a phone can draw: every new seek threw away the picture before it was shown. So the next seek waits until the
    // picture of the one before is there, and only the newest wanted place counts.
    private var seekBusy = false
    private var seekNext = -1L                                 // timeline ms, -1 = nothing waits
    private var redrawNext = false
    private var seekRough = false                              // the last one showed the nearest key picture only
    private var lastSought = 0L
    private val seekLate = Runnable { seeksLate++; seekShown() }          // the picture did not come: go on without it
    /** for tests: every wanted place at once, like until 5.10; and how many seeks were shown / not shown in time */
    internal var seekAll = false
    internal var seeksShown = 0
    internal var seeksLate = 0

    /** false: another seek is on its way, this one has to wait */
    private fun maySeek(): Boolean {
        if (seekAll || !(scrubbing || effectsOn) || player.playbackState == Player.STATE_IDLE) return true
        if (seekBusy) return false
        seekBusy = true
        redrawHandler.postDelayed(seekLate, 1500L)
        return true
    }

    /** The picture of the last seek is on the screen (or the player says that it is ready: it was there already). */
    private fun seekShown() {
        if (!seekBusy) return
        seekBusy = false
        redrawHandler.removeCallbacks(seekLate)
        val n = seekNext
        val again = redrawNext
        seekNext = -1L; redrawNext = false
        when {
            n >= 0L -> seekToGlobal(n)
            scrubbing && seekRough -> seekToGlobal(positionMs)      // the finger rests: now the exact picture
            again -> redrawPaused()
        }
    }

    /** A new player begins: nothing of the old one is waited for. */
    private fun noSeeks() { seekBusy = false; seekNext = -1L; redrawNext = false; redrawHandler.removeCallbacks(seekLate) }

    /** Version 32.1: the preview's live colour look (see LiveGrade). */
    val liveGrade = LiveGrade()
    private val redrawHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var redrawQueued = false

    /** Version 33: every clip has its own filter. The shader picks the one of the clip under the frame (timeline clock = the playhead). */
    fun setGradeRanges(ranges: List<GradeRange>) {
        liveGrade.clock = { _ -> positionMs }
        liveGrade.ranges = ranges
        redrawPaused()
    }

    /** A paused picture is drawn again so a filter / strength change shows at once (a playing video shows it on the next frame). */
    fun redrawPaused() {
        if (redrawQueued) return
        redrawQueued = true
        redrawHandler.postDelayed({
            redrawQueued = false
            if (!player.isPlaying && player.playbackState == Player.STATE_READY && clips.isNotEmpty()) {
                // Seeking to the SAME position is ignored by the player (tested on an emulator: the picture stays old);
                // moving by 1 ms draws the frame again through the filter shader.
                val pos = player.currentPosition
                val dur = player.duration
                val target = if (dur != C.TIME_UNSET && pos + 1 >= dur) maxOf(0L, pos - 1) else pos + 1
                if (maySeek()) player.seekTo(player.currentMediaItemIndex, target) else if (seekNext < 0L) redrawNext = true
            }
        }, 25L)
    }

    /**
     * The preview has another size now (the big preview, a panel that opens, the bar above the timeline). The effect pipeline then draws the picture that comes next, also while the
     * video is paused (and an old Android stretches it). When the size stands, the picture at the playhead is drawn again.
     */
    fun viewResized() {
        if (!effectsOn) return
        resizedLeft = 3
        redrawHandler.removeCallbacks(resized)
        redrawHandler.postDelayed(resized, 40L)
    }
    private var resizedLeft = 0
    private val resized = object : Runnable {
        override fun run() {
            if (!effectsOn || player.isPlaying || swapPending || clips.isEmpty()) return
            redrawPaused()
            if (--resizedLeft > 0) redrawHandler.postDelayed(this, 250L)           // (the player may still be busy with that first picture)
        }
    }

    /** The preview's PlayerView (set by the editor), so a new main player gets the screen surface BEFORE it is prepared. */
    var playerView: androidx.media3.ui.PlayerView? = null
    private var currentEffects: List<Effect> = emptyList()
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private val keepPipelineEffect: Effect = androidx.media3.effect.MatrixTransformation { android.graphics.Matrix() }

    /**
     * Replaces the main player by a new one, in the only order that worked on the emulator with video effects
     * (TransitionPlayTest / EffectsBoundaryTest): old player lets go of the surface and is released -> new player gets the effect
     * chain -> the surface -> the playlist at the same spot -> prepare -> the old play state. The playhead never jumps.
     */
    // a new main player waits a moment before it takes the screen surface (see freshMainPlayer)
    private var swapPending = false
    private var newPlayerAt = 0L
    private var pendingTarget = 0L
    private var pendingPlay = false
    private var swapToken = 0
    /** how long a new main player waits before it takes the screen from the old one */
    private val surfaceDelay = 80L

    /**
     * New main player at timeline position [targetMs]. The old one lets go of the surface and is released first; the new one gets
     * the surface 80 ms later (emulator log: taking it at once gave "Error creating a new EGL surface 0x3003" because the old
     * effect pipeline was still letting go of it). Play / seek in between are remembered and applied when it is ready.
     */
    private fun freshMainPlayer(items: List<MediaItem>, targetMs: Long, playWhenReady: Boolean) {
        com.clipverse.app.core.util.CrashReport.crumb("new main player: items=${items.size} effects=${currentEffects.size} at=$targetMs play=$playWhenReady overlays=${userOverlays.size} heads=${activeHeads.size}")
        noSeeks()
        newPlayerAt = android.os.SystemClock.uptimeMillis()
        val old = player
        val params = old.playbackParameters
        val vol = old.volume
        old.removeListener(mainListener)
        playerView?.player = null
        old.clearVideoSurface()
        old.release()
        val np = buildMainPlayer()
        if (currentEffects.isNotEmpty()) np.setVideoEffects(currentEffects)
        np.addListener(mainListener)
        player = np
        swapPending = true
        pendingTarget = targetMs
        pendingPlay = playWhenReady
        val token = ++swapToken
        redrawHandler.postDelayed({
            if (token != swapToken || player !== np) return@postDelayed
            swapPending = false
            playerView?.player = np
            onPlayerChanged?.invoke(np)
            np.playbackParameters = params
            np.volume = vol
            if (items.isNotEmpty()) {
                np.setMediaItems(items)
                np.prepare()
                seekToGlobal(pendingTarget)
            }
            np.playWhenReady = pendingPlay
            pendingPlay = false
        }, surfaceDelay)
    }

    /**
     * The video must always play. When the effect pipeline cannot run, the preview goes on without it: a new view (the old screen surface may still be held
     * by the pipeline) and a new player that draws straight on it. Shape 9:16 is then made by the view, transitions by [TransitionOverlayView].
     */
    private fun goPlain(at: Long, play: Boolean, forGood: Boolean) {
        com.clipverse.app.core.util.CrashReport.crumb("preview WITHOUT the effect pipeline" + if (forGood) " (it cannot start here)" else "")
        effectsFailed = true; plain = true
        if (forGood) pipelineBroken = true
        effectsOn = false; currentEffects = emptyList(); errorRetries = 0
        if (blendSources().isNotEmpty()) disableBlendPreview("no pipeline")        // blended layers are shown as normal layers
        hasFrame = false
        viewVersion++
        val token = ++swapToken                                                     // a swap that still waits is not wanted any more
        swapPending = true; pendingTarget = at.coerceIn(0L, (totalMs - 1).coerceAtLeast(0L)); pendingPlay = play
        redrawHandler.postDelayed({
            if (token == swapToken && clips.isNotEmpty()) freshMainPlayer(itemsOf(clips), pendingTarget, pendingPlay)
        }, 250L)
    }

    private fun itemsOf(list: List<Clip>): List<MediaItem> = list.map { c ->
        MediaItem.Builder().setUri(c.uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.startMs).setEndPositionMs(c.endMs).build()
        ).build()
    }

    fun setEffects(effectsIn: List<Effect>) {
        if (pipelineBroken) { plain = effectsIn.isNotEmpty(); return }
        // the effect pipeline (OpenGL) makes preview heavier and can delay the first frame: use it only when an effect is on
        if (effectsIn.isEmpty() && !effectsOn) return
        // Once the preview runs through the effect pipeline it STAYS on it (a do-nothing effect when no effect is left).
        // Emulator log: going back to "decoder draws straight on the screen" while the old pipeline still holds the screen surface
        // gives "nativeWindowConnect -22 / Decoder init failed" -> striped picture and a native crash on the phone.
        val effects = effectsIn.ifEmpty { listOf(keepPipelineEffect) }
        com.clipverse.app.core.util.CrashReport.crumb("effects: " + effects.joinToString { it.javaClass.simpleName.ifEmpty { "anon" } })
        effectsOn = true
        plain = false
        if (effects != currentEffects) { effectsFailed = false; errorRetries = 0 }
        currentEffects = effects
        val old = player
        if (clips.isEmpty() || old.mediaItemCount == 0) { old.setVideoEffects(effects); return }      // nothing prepared yet
        // Tested on an emulator: changing the chain of a prepared player leaves it stuck in BUFFERING (dead Play button after the
        // 2nd transition / effect). So the chain always goes to a NEW player before it is prepared.
        freshMainPlayer((0 until old.mediaItemCount).map { old.getMediaItemAt(it) }, globalPosition(), old.playWhenReady)
    }

    /** After an error: the main video again in a moment, at the same place, and playing if it was playing. Not when the person has pressed Play meanwhile (that loads it at once). */
    private fun retryLater(at: Long, play: Boolean, delayMs: Long) {
        val token = ++retryToken
        redrawHandler.postDelayed({
            if (token != retryToken || clips.isEmpty()) return@postDelayed
            val r = errorRetries
            rebuildMainPlayer(at)
            errorRetries = r
            if (swapPending) pendingPlay = play else player.playWhenReady = play
        }, delayMs)
    }

    /** The main player's playlist again from [clips] (used when the player lost it or got stuck), playhead kept. */
    private fun rebuildMainPlayer(at: Long) {
        if (clips.isEmpty()) return
        val items = itemsOf(clips)
        val target = at.coerceIn(0L, (totalMs - 1).coerceAtLeast(0L))
        if (effectsOn) { freshMainPlayer(items, target, player.playWhenReady || pendingPlay); return }   // effects: always a new player
        noSeeks()
        player.setMediaItems(items); player.prepare()
        seekToGlobal(target)
    }

    private var playWatch = 0
    private var watching = false
    private var playingSince = 0L
    private var frozenCount = 0

    fun togglePlay() {
        com.clipverse.app.core.util.CrashReport.crumb(if (player.isPlaying) "pause" else "play at $positionMs")
        if (watching && !player.isPlaying && (player.playWhenReady || (swapPending && pendingPlay))) return     // it is already starting: a second tap does not begin again
        if (swapPending) { pendingPlay = !pendingPlay; if (pendingPlay) watchPlay(0); return }
        if (player.isPlaying) { player.pause(); return }
        errorRetries = 0
        // The play button must never be dead: if the player lost its playlist or is in an error, load it again first.
        if (clips.isNotEmpty() && (player.mediaItemCount != clips.size || player.playbackState == Player.STATE_IDLE || player.playerError != null)) {
            retryToken++                                    // a retry that still waits is not wanted any more
            rebuildMainPlayer(positionMs)
        }
        // Play begins where the playhead is, also when the player is still on its way there
        if (positionMs >= totalMs - 50) { noSeeks(); seekToGlobal(0) } else if (seekNext >= 0L) { val n = seekNext; noSeeks(); seekToGlobal(n) }
        if (swapPending) pendingPlay = true else { player.playWhenReady = true; player.play() }      // a new player starts as soon as it has the screen
        watchPlay(0)
    }

    /**
     * Watchdog of the Play button: it must never be dead. When nothing plays after a few seconds (or the player SAYS it plays but the playhead does not move;
     * emulator: READY + playing, frames stuck in the pipeline), a little more is given up each time:
     * the same again -> without the live video layers (they are shown as still pictures) -> without the effect pipeline. The export always has everything.
     */
    private fun watchPlay(round: Int) {
        val my = if (round == 0) ++playWatch else playWatch
        val startPos = globalPosition()
        watching = true
        redrawHandler.postDelayed({
            if (my != playWatch) return@postDelayed
            watching = false
            if (!(player.playWhenReady || (swapPending && pendingPlay)) || clips.isEmpty()) return@postDelayed
            val now = globalPosition()
            // (a player that has just begun has not come far yet: from here on [stoodStill] and [lookForPictures] take care of it)
            val frozen = player.isPlaying && kotlin.math.abs(now - startPos) < 150L && now < totalMs - 300L && android.os.SystemClock.uptimeMillis() - playingSince > 1200L
            if (player.isPlaying && !frozen) return@postDelayed
            val stuck = frozen || swapPending || player.playerError != null || player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_BUFFERING
            if (!stuck || round > 3) return@postDelayed
            com.clipverse.app.core.util.CrashReport.crumb("play watchdog $round at $now: " + debugInfo())
            if (frozen) {
                // frozen twice: the transition helper picture is the likely load -> preview the cuts without it (export is not changed)
                if (++frozenCount >= 2 && activeHeads.isNotEmpty() && !headsOff) {
                    headsOff = true; activeHeads = emptyList(); applyOverlays(userOverlays)
                    com.clipverse.app.core.util.CrashReport.crumb("play watchdog: transition helper off")
                }
            }
            if (round >= 2 && effectsOn) { goPlain(positionMs, true, forGood = ++stuckTimes >= 2); watchPlay(round + 1); return@postDelayed }
            if (round >= 1 && overlaySlots.isNotEmpty() && !overlayPreviewOff) {
                overlayPreviewOff = true
                overlaySlots.values.forEach { it.player.stop(); it.player.clearMediaItems(); it.key = "" }
            }
            errorRetries = 0
            if (effectsOn) { hasFrame = false; viewVersion++ }        // a pipeline that is stuck still holds the screen of this view: the new one gets its own
            rebuildMainPlayer(positionMs)
            if (swapPending) pendingPlay = true else { player.playWhenReady = true; player.play() }
            watchPlay(round + 1)
        }, 3000L + 2000L * round + if (newPlayerAt > 0L && round == 0) 2500L else 0L)        // (a slow phone needs its time to build the pipeline: beginning again would only make it longer)
    }

    private var movedAt = 0L
    private var movedTo = -1L
    private var stops = 0
    private var stoppedAt = 0L
    /** how often the preview had to go on without the effects because they stood still: the first time the next filter or effect may try it again */
    private var stuckTimes = 0

    /** While it plays, the playhead has to move. A pipeline that got stuck in the middle of the video (Android 10 emulator) is made anew on a new view, the second time it is left out. */
    private fun stoodStill(now: Long): Boolean {
        val t = android.os.SystemClock.uptimeMillis()
        // (not [isPlaying]: a new player that is still being built has not told that yet) (more than 6 s: nobody has looked meanwhile)
        if (!player.isPlaying || now != movedTo || now >= totalMs - 300L || t - movedAt > 6000L) {
            if (stops > 0 && t - stoppedAt > 15_000L) stops = 0
            movedTo = now; movedAt = t
            return false
        }
        if (t - movedAt < 2500L) return false
        movedAt = t
        startAnew(now)
        return true
    }

    /** The preview is stuck: the pipeline is made anew on a new view, the second time in a row it is left out. */
    private fun startAnew(now: Long) {
        stoppedAt = android.os.SystemClock.uptimeMillis(); stops++; stuckPictures++
        com.clipverse.app.core.util.CrashReport.crumb("the picture stands still at $now ($stops): " + debugInfo())
        if (effectsOn && stops >= 2) goPlain(now, true, forGood = ++stuckTimes >= 2)
        else { if (effectsOn) { hasFrame = false; viewVersion++ }; errorRetries = 0; rebuildMainPlayer(now); if (swapPending) pendingPlay = true else { player.playWhenReady = true; player.play() } }
        watchPlay(0)
    }
    /** for tests: how often that was needed */
    internal var stuckPictures = 0

    private var knownPictures = -1
    private var knownAt = 0L                    // the playhead and the time when the last new picture was seen
    private var knownT = 0L
    private var lookedT = 0L
    private var asking = false

    /**
     * The clock runs, but the effect pipeline shows nothing new for one and a half seconds. That can be right: a recording of a screen on which nothing moves has no pictures there.
     * So the file is asked whether it has one. If it does, the pipeline has lost it, and it is made anew (Android 8 emulator, once in five walks, 30 December 2026).
     */
    private fun lookForPictures(now: Long) {
        val t = android.os.SystemClock.uptimeMillis(); val n = pictures
        if (!effectsOn || !player.isPlaying || n != knownPictures || now < knownAt || t - lookedT > 1000L) { knownPictures = n; knownAt = now; knownT = t; lookedT = t; return }
        lookedT = t                                                             // (more than a second: nobody has looked meanwhile)
        if (asking || t - knownT < 1500L || now - knownAt < 1300L || now >= totalMs - 300L) return
        asking = true
        val p = player; val list = clips; val from = knownAt + 250L; val to = now - 250L
        kotlin.concurrent.thread(name = "pictures") {
            val due = runCatching { pictureDue(list, from, to) }.getOrDefault(false)
            redrawHandler.post {
                asking = false
                if (p !== player || !player.isPlaying || pictures != n) return@post
                if (due) startAnew(globalPosition()) else { knownAt = globalPosition(); knownT = android.os.SystemClock.uptimeMillis() }
            }
        }
    }

    /** Is there a picture in the main videos between these two moments of the timeline? */
    private fun pictureDue(list: List<Clip>, from: Long, to: Long): Boolean {
        var acc = 0L
        for (c in list) {
            val end = acc + c.timelineMs
            if (from < acc && to >= acc) return true                  // a new clip has begun, and every clip has a first picture
            if (from in acc until end) {
                val a = c.startMs + ((from - acc) * c.speed).toLong(); val b = c.startMs + ((minOf(to, end) - acc) * c.speed).toLong()
                if (hasPicture(c.uri, a * 1000L, b * 1000L)) return true
            }
            acc = end
        }
        return false
    }

    private fun hasPicture(uri: android.net.Uri, fromUs: Long, toUs: Long): Boolean {
        val ex = android.media.MediaExtractor()
        try {
            ex.setDataSource(appContext, uri, null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("video/") } ?: return false
            ex.selectTrack(track); ex.seekTo(fromUs, android.media.MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            for (i in 0 until 4000) {
                val s = ex.sampleTime
                if (s in fromUs..toUs) return true
                if (s < 0L || s > toUs + 1_000_000L || !ex.advance()) return false
            }
            return false
        } finally { ex.release() }
    }

    /** One line about the players, for tests and error reports. */
    fun debugInfo(): String = buildString {
        append("main[state=${player.playbackState} pwr=${player.playWhenReady} supp=${player.playbackSuppressionReason} idx=${player.currentMediaItemIndex}/${player.mediaItemCount} pos=${player.currentPosition} buf=${player.bufferedPosition} err=${player.playerError?.errorCodeName}]")
        append(" effectsOn=$effectsOn heads=${activeHeads.map { it.id }} headsOff=$headsOff ovOff=$overlayPreviewOff")
        overlaySlots.forEach { (id, sl) -> append(" slot$id[state=${sl.player.playbackState} pwr=${sl.player.playWhenReady} pos=${sl.player.currentPosition} err=${sl.player.playerError?.errorCodeName}]") }
    }

    /** Transform: live zoom / move of one clip (see [LiveClipXf]). */
    val liveClipXf = LiveClipXf()

    fun pause() { playWatch++; watching = false; pendingPlay = false; player.pause() }

    /** The video layers' own preview players back on (green screen / overlays visible again), e.g. when the Chroma key panel opens. */
    fun restoreOverlayPreview() {
        if (!overlayPreviewOff) return
        overlayPreviewOff = false
        applyOverlays(userOverlays + activeHeads)
    }

    /** Move the playhead to a timeline position. */
    fun seekToGlobal(ms: Long) {
        if (clips.isEmpty()) return
        val target = ms.coerceIn(0, totalMs)
        if (swapPending) { pendingTarget = target; positionMs = target; return }     // a new player is about to start there
        if (!maySeek()) { seekNext = target; positionMs = target; return }
        seekNext = -1L
        if (!seekAll) {             // a finger that goes far sees the nearest key pictures (quick), one that goes slowly or rests the exact ones
            seekRough = scrubbing && abs(target - lastSought) > 400L
            player.setSeekParameters(if (seekRough) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
        }
        lastSought = target
        var acc = 0L
        for ((i, c) in clips.withIndex()) {
            if (target < acc + c.timelineMs || i == clips.lastIndex) {
                val within = ((target - acc) * c.speed).toLong()
                    .coerceIn(0, (c.endMs - c.startMs - 1).coerceAtLeast(0))
                player.seekTo(i, within)
                applyClipParams(i)
                positionMs = target
                if (headAll.isNotEmpty()) refreshHeads()
                applyFadeVolumes()
                if (scrubbing) scrubLayers(target) else syncAudio(force = true, at = target)
                return
            }
            acc += c.timelineMs
        }
    }

    /** Call ~30x per second from the UI. */
    fun refreshPosition() {
        if (swapPending || seekNext >= 0L || player.playbackState == Player.STATE_ENDED) return
        val p = globalPosition()
        positionMs = p
        if (stoodStill(p)) return
        lookForPictures(p)
        applyFadeVolumes(onlyFaded = true)
        if (headAll.isNotEmpty()) refreshHeads()
        if (isPlaying) syncAudio(force = false)
    }

    /** Frees the preview players' memory while exporting: 4 players + their buffers can fill the app heap and crash the export. */
    fun suspendForExport() {
        playlistEmptied = true
        ThumbnailStore.release()
        for (p in listOf(player, audioPlayer, voicePlayer) + overlaySlots.values.map { it.player } + extraSlots.values.map { it.player }) {
            p.playWhenReady = false
            p.stop()
            p.clearMediaItems()
        }
        stills.values.forEach { it.release() }; stills.clear()
        audioKeyNow = ""
        extraSlots.values.forEach { it.key = "" }
        overlaySlots.values.forEach { it.key = "" }     // so setOverlays() reloads them when the preview comes back
    }

    fun release() {
        playWatch++; watching = false; swapPending = false
        redrawHandler.removeCallbacksAndMessages(null)       // nothing that still waits (a retry, a new player) may start after the editor is closed
        ThumbnailStore.release()
        player.release(); audioPlayer.release(); voicePlayer.release()
        extraSlots.values.forEach { it.player.release() }; extraSlots.clear()
        headSrc.values.forEach { it.release() }; headSrc.clear()
        headFrames.close()
        stills.values.forEach { it.release() }; stills.clear()
        overlaySlots.values.forEach { it.player.release() }; overlaySlots.clear()
    }

    // ---------------------------------------------------------------- internals

    private fun globalPosition(): Long {
        if (clips.isEmpty()) return 0
        if (swapPending) return pendingTarget
        if (seekNext >= 0L) return seekNext                            // the player is not there yet
        val idx = player.currentMediaItemIndex.coerceIn(0, clips.lastIndex)
        val before = clips.take(idx).sumOf { it.timelineMs }
        return before + (player.currentPosition.coerceAtLeast(0) / clips[idx].speed).toLong()
    }

    /**
     * Music / voice volume = the item's volume x its fade gain at the playhead. Only the player volume is touched
     * (seek / align logic is unchanged). [onlyFaded] skips items without a fade, so the 30x per second call stays cheap.
     */
    private fun applyFadeVolumes(onlyFaded: Boolean = false) {
        val pos = positionMs
        val low = duck?.gainAt(pos) ?: 1f                    // the music gives way while somebody speaks; a made voice does not
        val ducks = duck != null
        audioItem?.let { a ->
            if (!onlyFaded || a.fadeInMs > 0L || a.fadeOutMs > 0L || ducks)
                audioPlayer.volume = (a.volume * a.fadeGainAt(pos, totalMs) * if (a.waveform) 1f else low).coerceIn(0f, 1f)
        }
        extraSlots.values.forEach { slot ->
            val a = slot.item ?: return@forEach
            if (!onlyFaded || a.fadeInMs > 0L || a.fadeOutMs > 0L || ducks)
                slot.player.volume = (a.volume * a.fadeGainAt(pos, totalMs) * if (a.waveform) 1f else low).coerceIn(0f, 1f)
        }
        voiceItem?.let { a ->
            if (!onlyFaded || a.fadeInMs > 0L || a.fadeOutMs > 0L)
                voicePlayer.volume = (a.volume * a.fadeGainAt(pos, totalMs)).coerceIn(0f, 1f)
        }
    }

    private fun applyClipParams(index: Int = player.currentMediaItemIndex) {
        val c = clips.getOrNull(index) ?: return
        player.playbackParameters = PlaybackParameters(c.speed, voiceFxPitchOf(c.voiceFx))
        player.volume = c.volume.coerceIn(0f, 1f)
    }

    /** Keeps music / voice-over in step with the video, honouring where each bar starts on the timeline. */
    private fun syncAudio(force: Boolean = true, at: Long? = null) {
        val playing = player.isPlaying
        val pos = at ?: if (clips.isEmpty()) positionMs else globalPosition()
        if (hasAudio) align(audioPlayer, audioStartMs, pos, playing, force)
        if (hasVoice) align(voicePlayer, voiceStartMs, pos, playing, force)
        extraSlots.values.forEach { s -> s.item?.let { align(s.player, it.startMs, pos, playing, force) } }
        overlaySlots.values.forEach { align(it.player, it.startMs, pos, playing, force, it.speed) }
    }

    private fun align(p: ExoPlayer, startMs: Long, pos: Long, playing: Boolean, force: Boolean, speed: Float = 1f) {
        val rel = pos - startMs
        val target = (rel * speed).toLong()          // position inside the (sped up / slowed down) source file
        if (rel < 0) {                       // the bar has not started yet: stay silent at its beginning
            p.pause()
            if (force || p.currentPosition != 0L) p.seekTo(0)
            return
        }
        val dur = p.duration
        if (dur != C.TIME_UNSET && target >= dur) { p.pause(); return }   // the sound already ended
        // while a helper player is still loading its position is 0: do not keep seeking it every frame
        if (force || (p.playbackState == Player.STATE_READY && abs(p.currentPosition - target) > 400)) p.seekTo(target)
        if (playing) p.play() else p.pause()
    }
}
