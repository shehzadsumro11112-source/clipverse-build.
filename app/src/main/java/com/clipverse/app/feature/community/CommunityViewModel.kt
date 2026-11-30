package com.clipverse.app.feature.community

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipverse.app.core.di.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class CommunityViewModel(app: Application) : AndroidViewModel(app) {
    var posts by mutableStateOf<List<CPost>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var posting by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    /** the photo chosen for the new post (small preview + the data url that is saved) */
    var photoPreview by mutableStateOf<Bitmap?>(null)
        private set
    private var photoData: String? = null

    private val auth = ServiceLocator.auth

    init {
        load()
    }

    fun consumeMessage() {
        message = null
    }

    fun load() {
        viewModelScope.launch {
            loading = true
            error = null
            try {
                posts = CommunityRepository.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not load Verse Book. Check your internet and try again."
            }
            loading = false
        }
    }

    private suspend fun myName(): String {
        val u = auth.user.value ?: return "User"
        return ServiceLocator.videos.loadProfileName(u.uid).ifBlank { u.name }.ifBlank { "User" }
    }

    // ---------------- photo ----------------

    /** Same rule as the website: shrink to max 900 px JPEG so the post stays small. */
    fun pickPhoto(uri: Uri) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { shrink(uri) }
            if (r == null) {
                message = "Could not read this photo. Please try another one."
            } else {
                photoData = r.first
                photoPreview = r.second
            }
        }
    }

    fun removePhoto() {
        photoData = null
        photoPreview = null
    }

    private fun shrink(uri: Uri): Pair<String, Bitmap>? {
        return try {
            val cr = getApplication<Application>().contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1800) sample *= 2
            var bmp = cr.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null
            // turn the picture upright (phones save the rotation separately)
            val rot = try {
                cr.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } ?: 1
            } catch (e: Exception) {
                1
            }
            val degrees = when (rot) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val max = 900f
            val scale = minOf(1f, max / maxOf(bmp.width, bmp.height))
            if (scale < 1f || degrees != 0f) {
                val m = Matrix().apply {
                    postScale(scale, scale)
                    if (degrees != 0f) postRotate(degrees)
                }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 72, out)
            val data = "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            data to bmp
        } catch (e: Exception) {
            null
        }
    }

    // ---------------- post ----------------

    fun post(text: String) {
        val u = auth.user.value ?: return
        val t = text.trim().take(1000)
        val img = photoData
        if ((t.isEmpty() && img == null) || posting) return
        posting = true
        viewModelScope.launch {
            try {
                CommunityRepository.create(u.uid, myName(), t, img)
                removePhoto()
                message = "Posted"
                posts = CommunityRepository.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Could not post. Please try again."
            }
            posting = false
        }
    }

    // ---------------- like / comment / delete ----------------

    fun isLiked(p: CPost): Boolean {
        val u = auth.user.value ?: return false
        return u.uid in p.likedBy
    }

    fun toggleLike(p: CPost) {
        val u = auth.user.value ?: return
        val want = u.uid !in p.likedBy
        update(p.id) { it.copy(likedBy = if (want) it.likedBy + u.uid else it.likedBy - u.uid) }
        viewModelScope.launch {
            try {
                CommunityRepository.setLike(p.id, u.uid, want)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update(p.id) { it.copy(likedBy = if (want) it.likedBy - u.uid else it.likedBy + u.uid) }
                message = "Could not update your like. Try again."
            }
        }
    }

    fun comment(p: CPost, text: String) {
        val u = auth.user.value ?: return
        val t = text.trim().take(200)
        if (t.isEmpty()) return
        viewModelScope.launch {
            val c = CPComment(u.uid, myName(), t, System.currentTimeMillis())
            update(p.id) { it.copy(comments = it.comments + c) }
            try {
                CommunityRepository.addComment(p.id, c)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update(p.id) { it.copy(comments = it.comments - c) }
                message = "Could not send your comment. Try again."
            }
        }
    }

    fun delete(p: CPost) {
        val before = posts
        posts = posts.filter { it.id != p.id }
        viewModelScope.launch {
            try {
                CommunityRepository.delete(p.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                posts = before
                message = "Could not delete this post."
            }
        }
    }

    private fun update(id: String, f: (CPost) -> CPost) {
        posts = posts.map { if (it.id == id) f(it) else it }
    }
}
