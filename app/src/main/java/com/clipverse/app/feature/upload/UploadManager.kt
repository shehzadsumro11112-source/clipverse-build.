package com.clipverse.app.feature.upload

import android.content.Context
import android.net.Uri
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.util.MuxApi
import com.clipverse.app.core.util.VideoUrls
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
 * Steps: make the video ready (trim / lighter) -> upload to Bunny -> save in Firestore (same `videos` collection
 * as the website) -> wait until Bunny has converted it -> tell the Shorts feed to refresh.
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
                    onProgress = { p ->
                        pct = p
                        _state.value = UploadState.Working("Uploading", p)
                    },
                    onMessage = { m -> _state.value = UploadState.Working("Uploading", pct, m) }
                )

                // Mux gives the video its play id a moment after the upload ends
                _state.value = UploadState.Working("Saving", 100)
                var st: MuxApi.Status? = null
                var tries = 0
                while (st == null && tries < 60) {
                    st = MuxApi.status(ticket.uploadId)
                    if (st == null) { delay(2000); tries++ }
                }
                val playId = st?.playbackId ?: throw UploadException("The video was uploaded but Mux is slow to answer. Please check My World in a minute.")

                // 3) save the post (the app and website show it only when it is ready)
                val seconds = (p.outDurationMs / 1000).toInt()
                val name = ServiceLocator.videos.loadProfileName(me.uid).ifBlank { me.name }.ifBlank { "User" }
                val url = VideoUrls.muxUrl(playId)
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

                // 4) wait until Mux has prepared it (about a minute for a Short)
                var ready = false
                var waited = 0
                while (!ready && waited < 90) {
                    _state.value = UploadState.Working("Processing on the server", 100)
                    ready = MuxApi.status(ticket.uploadId)?.ready == true
                    if (!ready) {
                        delay(4000)
                        waited++
                    }
                }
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
