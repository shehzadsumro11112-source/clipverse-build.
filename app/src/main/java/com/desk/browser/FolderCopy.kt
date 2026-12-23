package com.desk.browser

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * A folder chosen with the phone's folder picker, copied (with its sub-folders) into the app's cache so a
 * website's "upload folder" box gets real files with their paths, as on a computer.
 */
object FolderCopy {
    private const val MAX_BYTES = 1024L * 1024 * 1024   // 1 GB
    private const val MAX_FILES = 10_000

    private var limFiles = MAX_FILES
    private var limBytes = MAX_BYTES

    fun copy(context: Context, tree: Uri, maxFiles: Int = MAX_FILES, maxBytes: Long = MAX_BYTES): File? {
        limFiles = maxFiles
        limBytes = maxBytes
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val name = nameOf(context, tree, rootId)?.let { safe(it) } ?: "folder"
        val base = File(context.cacheDir, "upload_folder")
        base.deleteRecursively()
        val dest = File(base, name)
        dest.mkdirs()
        val count = longArrayOf(0, 0)
        walk(context, tree, rootId, dest, count)
        return dest
    }

    /**
     * One picked file copied into the app's cache under its own name (a new folder each time, so two
     * files with the same name never mix). Returns the copy.
     */
    fun copyFile(context: Context, uri: Uri): File {
        var name: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0)
            }
        } catch (e: Exception) { }
        if (name.isNullOrBlank()) name = uri.lastPathSegment?.substringAfterLast('/')
        val base = File(context.cacheDir, "upload_files")
        // old copies from earlier uploads are removed after a day
        base.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L) it.deleteRecursively() }
        val dir = File(base, System.nanoTime().toString())
        dir.mkdirs()
        val out = File(dir, safe(name ?: "file"))
        val input = context.contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
        input.use { i -> out.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
        if (out.length() == 0L) throw IllegalStateException("empty")
        return out
    }

    private fun nameOf(context: Context, tree: Uri, docId: String): String? {
        val u = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        context.contentResolver.query(u, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return it.getString(0)
        }
        return null
    }

    /** keeps a file name usable on disk */
    fun safe(n: String): String = n.replace(Regex("[/\\\\\\u0000]"), "_").trim().ifEmpty { "file" }.take(120)

    private fun walk(context: Context, tree: Uri, parentId: String, into: File, count: LongArray) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val list = ArrayList<Triple<String, String, String>>()
        context.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) list.add(Triple(c.getString(0), c.getString(1) ?: "file", c.getString(2) ?: ""))
        }
        for ((id, name, mime) in list) {
            val target = File(into, safe(name))
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                target.mkdirs()
                walk(context, tree, id, target, count)
            } else {
                if (count[1] >= limFiles) throw IllegalStateException("too many files")
                val u = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                context.contentResolver.openInputStream(u)?.use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            count[0] += n
                            if (count[0] > limBytes) throw IllegalStateException("folder too big")
                            out.write(buf, 0, n)
                        }
                    }
                }
                count[1]++
            }
        }
    }
}
