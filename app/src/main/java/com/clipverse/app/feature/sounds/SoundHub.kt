package com.clipverse.app.feature.sounds

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.util.UploadException
import com.clipverse.app.data.model.DuetRef
import com.clipverse.app.data.model.SoundRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Shared state for "Use this sound", "Save sound" and "Duet":
 * the sound / duet video chosen on a Short, waiting for the person to record or pick their own video.
 */
object SoundHub {
    var pending by mutableStateOf<SoundRef?>(null)
    var duet by mutableStateOf<DuetRef?>(null)

    /** Set by the Pro editor when the exported video's music is all Safe music (read once by the post screen). */
    var exportSound: SoundRef? = null

    /** Sounds I saved (also stored in my account, so they follow me to every phone). */
    var saved by mutableStateOf<List<SoundRef>>(emptyList())
        private set
    private var loadedFor: String? = null

    suspend fun ensureLoaded(uid: String) {
        if (loadedFor == uid) return
        loadedFor = uid
        saved = ServiceLocator.videos.loadSavedSounds(uid)
    }

    fun isSaved(s: SoundRef): Boolean = saved.any { it.url == s.url }

    /** Returns true if the sound is now saved. */
    suspend fun toggleSaved(uid: String, s: SoundRef): Boolean {
        ensureLoaded(uid)
        val before = saved
        val want = !isSaved(s)
        saved = if (want) before + s else before.filter { it.url != s.url }
        val ok = ServiceLocator.videos.setSavedSound(uid, s, want).isSuccess
        if (!ok) {
            saved = before
            throw UploadException("Could not update your saved sounds. Try again.")
        }
        return want
    }

    /** Downloads a video / audio file from the internet into [dest]. */
    suspend fun download(url: String, dest: File) = withContext(Dispatchers.IO) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = true
            c.setRequestProperty("Referer", "https://clipverse.click/")
            if (c.responseCode !in 200..299) throw UploadException("The sound could not be downloaded.")
            c.inputStream.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
        } catch (e: UploadException) {
            dest.delete()
            throw e
        } catch (e: java.util.concurrent.CancellationException) {
            dest.delete()
            throw e
        } catch (e: Exception) {
            dest.delete()
            throw UploadException("The sound could not be downloaded. Check your internet and try again.")
        }
    }
}
