package com.clipverse.app.core.util

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Puts a finished video into the phone's gallery: Movies > ClipVerse. */
object Gallery {
    /** Android 9 and older ask for this once; newer phones need nothing. */
    val needsPermission: String? get() = if (Build.VERSION.SDK_INT < 29) Manifest.permission.WRITE_EXTERNAL_STORAGE else null
    fun allowed(c: Context): Boolean = needsPermission?.let { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED } ?: true

    suspend fun saveVideo(ctx: Context, file: File, name: String): Uri = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29) {
            @Suppress("DEPRECATION") val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "ClipVerse")
            if (!dir.exists() && !dir.mkdirs()) throw IOException("no folder"); val to = File(dir, name); file.copyTo(to, overwrite = true)
            MediaScannerConnection.scanFile(ctx, arrayOf(to.path), arrayOf("video/mp4"), null)
            return@withContext runCatching { FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file) }.getOrDefault(Uri.fromFile(to))
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/ClipVerse"); put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("no place")
        try {
            (ctx.contentResolver.openOutputStream(uri) ?: throw IOException("no place")).use { o -> file.inputStream().use { it.copyTo(o) } }
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0); ctx.contentResolver.update(uri, values, null, null); uri
        } catch (e: Exception) { runCatching { ctx.contentResolver.delete(uri, null, null) }; throw e }
    }
}
