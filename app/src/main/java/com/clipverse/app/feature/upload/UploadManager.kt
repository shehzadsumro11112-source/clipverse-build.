package com.clipverse.app.feature.upload

import android.content.Context
import android.net.Uri
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.util.R2Api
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
import kotlinx.coroutines.withContext
import java.io.File

/** Everything the upload needs: the edited project (video parts, effects, title, caption, cover). */
data class UploadRequest(
    val project: EditProject,
    val audience: com.clipverse.app.data.model.Audience = com.clipverse.app.data.model.Audience.EVERYONE,
    val comments: com.clipverse.app.data.model.CommentRule = com.clipverse.app.data.model.CommentRule.EVERYONE,
    val noDuet: Boolean = false,
    val noSave: Boolean = false
)

sealed interface UploadState {
    data object Idle : UploadState
    data class Working(val stage: String, val percent: Int, val note: String = "") : UploadState
    data class Done(val videoId: String, val ready: Boolean) : UploadState
    data class Failed(val message: String) : UploadState
}

/**
 * Runs the whole upload in its own scope, so it keeps going while the person moves between the app's tabs.
 * Steps: make the video ready (trim / lighter) -> upload to Cloudflare R2 -> save in Firestore (same `videos` collection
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

                // the place where it was filmed never goes up with a video ([file] is our own copy, not the one in the gallery)
                runCatching { withContext(Dispatchers.IO) { PlaceMark.wipe(checkNotNull(file)) } }

                // 2) upload straight to Cloudflare R2 (no conversion step: the video is ready when the upload ends)
                val token = auth.getIdToken() ?: throw UploadException("Please log in again.")
                val caption = p.caption.trim().ifBlank { "My new ClipVerse video 🔥" }
                val title = p.title.trim().take(90)
                _state.value = UploadState.Working("Uploading", 0)
                val ticket = R2Api.createTicket(token, checkNotNull(file).length())
                var pct = 0
                R2Api.upload(
                    file = checkNotNull(file),
                    t = ticket,
                    onProgress = { v ->
                        pct = v
                        _state.value = UploadState.Working("Uploading", v)
                    },
                    onMessage = { m -> _state.value = UploadState.Working("Uploading", pct, m) }
                )

                // 4) save the post (same `videos` collection as the website)
                _state.value = UploadState.Working("Saving", 100)
                val seconds = (p.outDurationMs / 1000).toInt()
                val name = ServiceLocator.videos.loadProfileName(me.uid).ifBlank { me.name }.ifBlank { "User" }
                val url = ticket.publicUrl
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
                    pro = com.clipverse.app.core.pro.ProAccess.isPaidPro,
                    audience = req.audience,
                    comments = req.comments,
                    noDuet = req.noDuet,
                    noSave = req.noSave
                ).getOrElse { e ->
                    // the database does not know the private folders yet (its rules are older than this app): never post it publicly instead
                    val shut = (e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
                    throw UploadException(
                        if (shut && req.audience != com.clipverse.app.data.model.Audience.EVERYONE) "Videos for \"" + req.audience.label + "\" are not switched on yet. Your video was not posted."
                        else "The video was uploaded but could not be saved. Please try again."
                    )
                }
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
