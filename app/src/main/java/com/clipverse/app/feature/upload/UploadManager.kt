package com.clipverse.app.feature.upload

import android.content.Context
import android.net.Uri
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.util.MuxApi
import com.clipverse.app.core.util.UploadException
import com.clipverse.app.feature.editor.EditProject
import com.clipverse.app.feature.editor.EditorExporter
import com.clipverse.app.feature.editor.EditorFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Everything the upload needs: the edited project (video parts, effects, title, caption, cover). */
data class UploadRequest(val project: EditProject)

sealed interface UploadState {
    data object Idle : UploadState
    data class Working(val stage: String, val percent: Int, val note: String = "") : UploadState
    data class Done(val videoId: String, val ready: Boolean) : UploadState
    data class Failed(val message: String) : UploadState
}

/**
 * Runs the whole upload in its own scope, so it keeps going while the person moves between the app's tabs.
 * Steps: make the video ready (trim / lighter) -> upload to Mux -> wait until Mux has converted it -> save in Firestore (same `videos` collection
 * as the website) -> tell the Shorts feed to refresh.
 */
object UploadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    private val _state = MutableStateFlow<UploadState>(UploadState.Idle)
    val state: StateFlow<UploadState> = _state

    /** Goes up by one when a new video is ready to be seen: the Shorts feed reloads. */
    private val _published = MutableStateFlow(0)
    val published: StateFlow<Int> = _published

    /** Tells Shorts / Home to reload (for example after a video was deleted). */
    fun bump() {
        _published.value = _published.value + 1
    }

    val busy: Boolean get() = _state.value is UploadState.Working

    fun reset() {
        if (!busy) _state.value = UploadState.Idle
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = UploadState.Idle
    }

    fun start(context: Context, req: UploadRequest) {
        if (busy) return
        val app = context.applicationContext
        _state.value = UploadState.Working("Preparing video", 0)
        job = scope.launch {
            var file: File? = null
            try {
                val auth = ServiceLocator.auth
                val me = auth.user.value ?: throw UploadException("Please log in first.")

                // 1) prepare: nothing edited -> the simple path (trim / lighter); edited -> the Editor's exporter
                val p = req.project
                file = if (p.isPlain) {
                    val src = File(p.videoPath)
                    val uri = Uri.fromFile(src)
                    val seg = p.segments.first()
                    val info = VideoInfo(p.durationMs, p.srcWidth, p.srcHeight, src.length())
                    if (VideoPrep.needsTranscode(info, seg.startMs, seg.endMs)) {
                        VideoPrep.transcode(app, uri, info, seg.startMs, seg.endMs) {
                            _state.value = UploadState.Working("Preparing video", it)
                        }
                    } else {
                        VideoPrep.copyToCache(app, uri)
                    }
                } else {
                    EditorExporter.export(app, p) { _state.value = UploadState.Working("Preparing video", it) }
                }

                // 2) upload to Mux
                val token = auth.getIdToken() ?: throw UploadException("Please log in again.")
                val caption = p.caption.trim().ifBlank { "My new ClipVerse video 🔥" }
                val title = p.title.trim().take(90)
                val muxTitle = title.ifBlank { caption.take(90) }
                _state.value = UploadState.Working("Uploading", 0)
                val ticket = MuxApi.createTicket(token, muxTitle)
                var pct = 0
                MuxApi.upload(
                    file = checkNotNull(file),
                    t = ticket,
                    onProgress = { v ->
                        pct = v
                        _state.value = UploadState.Working("Uploading", v)
                    },
                    onMessage = { m -> _state.value = UploadState.Working("Uploading", pct, m) }
                )

                // 3) wait until Mux has converted it (about a minute for a Short); we need its playback id for the link
                var playbackId = ""
                var waited = 0
                while (playbackId.isBlank() && waited < 75) {
                    _state.value = UploadState.Working("Processing on the server", 100)
                    val st = MuxApi.status(ticket.uploadId)
                    if (st.done && st.playbackId.isNotBlank()) {
                        playbackId = st.playbackId
                    } else {
                        delay(4000)
                        waited++
                    }
                }
                if (playbackId.isBlank()) throw UploadException("The video is taking too long to process. Please try again in a few minutes.")

                // 4) save the post (same `videos` collection as the website)
                _state.value = UploadState.Working("Saving", 100)
                val seconds = (p.outDurationMs / 1000).toInt()
                val name = ServiceLocator.videos.loadProfileName(me.uid).ifBlank { me.name }.ifBlank { "User" }
                val url = "https://stream.mux.com/$playbackId/highest.mp4"
                val thumbSec = (p.outPosition(p.coverMs) / 1000).toInt().coerceAtLeast(0)
                val id = ServiceLocator.videos.createVideo(
                    url = url,
                    caption = caption,
                    title = title,
                    user = name,
                    uid = me.uid,
                    type = p.type,
                    durationSec = seconds,
                    thumbAtSec = thumbSec,
                    soundUrl = p.soundUrl,
                    soundBy = p.soundBy,
                    soundId = p.soundId,
                    pro = com.clipverse.app.core.pro.ProAccess.isPaidPro
                ).getOrElse { throw UploadException("The video was uploaded but could not be saved. Please try again.") }
                val ready = true
                EditorFiles.clear(app) // the draft is not needed any more
                _published.value = _published.value + 1
                _state.value = UploadState.Done(id, ready)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UploadException) {
                _state.value = UploadState.Failed(e.message ?: "Upload failed.")
            } catch (e: Exception) {
                _state.value = UploadState.Failed("Upload failed. Please check your internet and try again.")
            } finally {
                try { file?.delete() } catch (e: Exception) { }
            }
        }
    }
}
