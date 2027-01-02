package com.clipverse.app.feature.editor

import android.content.Context
import android.net.Uri
import com.clipverse.app.core.util.UploadException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Copies of the chosen video / music / voice live in the app's own folder, so a draft survives closing the app. */
object EditorFiles {
    fun dir(ctx: Context): File = File(ctx.filesDir, "editor").apply { mkdirs() }

    private fun draftFile(ctx: Context) = File(dir(ctx), "draft.json")

    suspend fun copyIn(ctx: Context, uri: Uri, name: String): File = withContext(Dispatchers.IO) {
        val out = File(dir(ctx), name)
        val input = ctx.contentResolver.openInputStream(uri) ?: throw UploadException("Could not open the file.")
        input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        out
    }

    // ---- films: a video of some gigabytes is not copied. The app keeps a small note ("film_123.ref") that says where the film lies in the gallery.
    private const val REF = "ref"
    const val FILM_BYTES = 400_000_000L

    fun sizeOf(ctx: Context, uri: Uri): Long = runCatching { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: 0L

    /** The note for a big video of the gallery that the app may still read tomorrow; null = copy it like every other video. */
    fun refer(ctx: Context, uri: Uri): File? {
        if (uri.scheme != "content" || sizeOf(ctx, uri) < FILM_BYTES) return null
        val kept = runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        val need = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_VIDEO else android.Manifest.permission.READ_EXTERNAL_STORAGE
        val gallery = uri.authority == "media" && "picker" !in uri.path.orEmpty() && androidx.core.content.ContextCompat.checkSelfPermission(ctx, need) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!kept && !gallery) return null
        return File(dir(ctx), "film_${System.currentTimeMillis()}.$REF").apply { writeText(uri.toString()) }
    }

    /** Where the video of this file really is. */
    fun uriOf(f: File): Uri = if (f.extension != REF) Uri.fromFile(f) else runCatching { Uri.parse(f.readText().trim()) }.getOrDefault(Uri.fromFile(f))

    fun newFile(ctx: Context, prefix: String, ext: String): File =
        File(dir(ctx), "${prefix}_${System.currentTimeMillis()}.$ext")

    fun saveDraft(ctx: Context, p: EditProject) {
        try {
            val tmp = File(dir(ctx), "draft.tmp")
            tmp.writeText(p.toJson())
            tmp.renameTo(draftFile(ctx))
        } catch (e: Exception) {
            // a missed autosave is not important
        }
    }

    /** The saved draft, only if its video file is still there. */
    fun loadDraft(ctx: Context): EditProject? {
        return try {
            val f = draftFile(ctx)
            if (!f.exists()) return null
            val p = EditProject.fromJson(f.readText()) ?: return null
            if (!File(p.videoPath).exists()) return null
            // forget music / voice files that went missing
            p.copy(
                musicPath = p.musicPath?.takeIf { File(it).exists() },
                voicePath = p.voicePath?.takeIf { File(it).exists() }
            )
        } catch (e: Exception) {
            null
        }
    }

    fun hasDraft(ctx: Context): Boolean = loadDraft(ctx) != null

    /** Removes the editor's copies, except the files that a saved project (Edit home > Projects) still uses. */
    fun clear(ctx: Context) {
        try {
            val keep = com.clipverse.app.feature.proeditor.ProjectStore.usedPaths(ctx)
            val d = File(ctx.filesDir, "editor")
            d.listFiles()?.forEach { f -> if (f.absolutePath !in keep) f.deleteRecursively() }
        } catch (e: Exception) {
        }
    }

    /** Removes music / voice files that the project no longer uses. */
    fun prune(ctx: Context, p: EditProject) {
        try {
            val keep = setOfNotNull(p.videoPath, p.musicPath, p.voicePath).map { File(it).name } + "draft.json"
            val used = com.clipverse.app.feature.proeditor.ProjectStore.usedPaths(ctx)
            dir(ctx).listFiles()?.forEach { if (it.name !in keep && it.absolutePath !in used) it.delete() }
        } catch (e: Exception) {
        }
    }
}
