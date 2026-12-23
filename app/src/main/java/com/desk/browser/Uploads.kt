package com.desk.browser

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Files and folders that a website asked for. They are copied into the app first: the engine cannot read many
 * places of the phone itself (Downloads, Google Drive, other apps), and the website would get empty files.
 * The copies keep their names and folders, and are removed after a day.
 */
object Uploads {
    /** what a copy tells the screen while it runs */
    class Progress {
        val files = AtomicInteger()
        val bytes = AtomicLong()
        @Volatile var total = 0
        /** bytes of everything together, 0 = not known */
        @Volatile var size = 0L
        val cancelled = AtomicBoolean()
    }

    class Cancelled : IOException("Cancelled")
    class NoSpace(val need: Long) : IOException("no space")

    private fun base(c: Context) = File(c.cacheDir, "uploads")

    /** a new empty place for one upload; old ones are removed (a running upload of another tab stays) */
    private fun place(c: Context): File {
        val b = base(c)
        b.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L) it.deleteRecursively() }
        return File(b, System.nanoTime().toString()).apply { mkdirs() }
    }

    /** places used by older versions of the browser */
    fun cleanOld(c: Context) {
        File(c.cacheDir, "upload_folder").deleteRecursively()
        File(c.cacheDir, "upload_files").deleteRecursively()
        base(c).listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L) it.deleteRecursively() }
    }

    /** the name as it is; only what a folder cannot hold is changed (Android allows 255 bytes for a name) */
    private fun safe(n: String): String {
        var s = n.replace('/', '_').replace('\u0000', '_')
        if (s.isEmpty() || s == "." || s == "..") s = "file"
        if (s.toByteArray().size <= 255) return s
        val dot = s.lastIndexOf('.')
        val ext = if (dot > 0 && s.length - dot <= 12) s.substring(dot) else ""
        var b = if (ext.isEmpty()) s else s.substring(0, dot)
        while (b.toByteArray().size + ext.toByteArray().size > 250) b = b.dropLast(1)
        return b + ext
    }

    /** size of a picked file, -1 = not known */
    fun sizeOf(c: Context, uri: Uri): Long = try {
        c.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1L
        } ?: -1L
    } catch (e: Exception) {
        -1L
    }

    /** One picked file, copied under its own name. */
    fun file(c: Context, uri: Uri, p: Progress): File {
        var name: String? = null
        try {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0)
            }
        } catch (_: Exception) {
        }
        if (name.isNullOrBlank()) name = uri.lastPathSegment?.substringAfterLast('/')
        // a file without an ending (some gallery and chat apps): the website needs one to know what it is
        var n = safe(name ?: "file")
        if (!n.contains('.')) {
            val type = try { c.contentResolver.getType(uri) } catch (e: Exception) { null }
            android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type ?: "")?.let { n += ".$it" }
        }
        val need = sizeOf(c, uri)
        if (p.total <= 1) p.size = need.coerceAtLeast(0L)
        room(c, need)
        val out = File(place(c), n)
        val input = c.contentResolver.openInputStream(uri) ?: throw IOException("The file could not be opened")
        input.use { i -> pipe(i, out, p) }
        if (out.length() == 0L && need > 0) throw IOException("The file came empty")
        p.files.incrementAndGet()
        return out
    }

    private fun room(c: Context, need: Long) {
        if (need <= 0) return
        val free = try { StatFs(c.cacheDir.path).availableBytes } catch (e: Exception) { Long.MAX_VALUE }
        if (free < need + 20L * 1024 * 1024) throw NoSpace(need)
    }

    private fun pipe(i: java.io.InputStream, out: File, p: Progress) {
        out.outputStream().use { o ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                if (p.cancelled.get()) throw Cancelled()
                val n = i.read(buf)
                if (n < 0) break
                o.write(buf, 0, n)
                p.bytes.addAndGet(n.toLong())
            }
        }
    }

    private class Doc(val id: String, val to: File, val size: Long)

    /**
     * A folder chosen with the phone's folder screen, with everything inside it. Returns the copy, which has the
     * folder's own name (websites use it as the first part of every path).
     */
    fun folder(c: Context, tree: Uri, p: Progress): File {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val name = folderName(c, tree, rootId) ?: "folder"
        val dest = File(place(c), safe(name)).apply { mkdirs() }
        val docs = ArrayList<Doc>()
        list(c, tree, rootId, dest, docs, p, 0)
        p.total = docs.size
        p.size = docs.sumOf { it.size.coerceAtLeast(0L) }
        room(c, p.size)
        // several at once: the phone needs a few thousandths of a second to open each file
        val pool = Executors.newFixedThreadPool(4)
        try {
            val jobs = docs.map { d ->
                pool.submit(Callable {
                    if (p.cancelled.get()) throw Cancelled()
                    val u = DocumentsContract.buildDocumentUriUsingTree(tree, d.id)
                    (c.contentResolver.openInputStream(u) ?: throw IOException("${d.to.name} could not be opened")).use { pipe(it, d.to, p) }
                    p.files.incrementAndGet()
                })
            }
            for (j in jobs) try {
                j.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        } catch (e: Throwable) {
            p.cancelled.set(true)
            Thread { dest.parentFile?.deleteRecursively() }.start()
            throw e
        } finally {
            pool.shutdownNow()
        }
        return dest
    }

    private fun folderName(c: Context, tree: Uri, docId: String): String? {
        try {
            val u = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
            c.contentResolver.query(u, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) return it.getString(0)?.takeIf { n -> n.isNotBlank() }
            }
        } catch (_: Exception) {
        }
        return docId.substringAfterLast('/').substringAfterLast(':').takeIf { it.isNotBlank() }
    }

    private fun list(c: Context, tree: Uri, parent: String, into: File, out: ArrayList<Doc>, p: Progress, depth: Int) {
        if (p.cancelled.get()) throw Cancelled()
        if (depth > 40 || out.size > 50_000) throw IOException("The folder has too many files")
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE
        )
        val dirs = ArrayList<Pair<String, File>>()
        val q = c.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent), cols, null, null, null)
            ?: throw IOException("The folder could not be opened")
        q.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val to = File(into, safe(it.getString(1) ?: "file"))
                if (it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) dirs.add(id to to)
                else out.add(Doc(id, to, if (it.isNull(3)) 0L else it.getLong(3)))
            }
        }
        for ((id, to) in dirs) {
            to.mkdirs()
            list(c, tree, id, to, out, p, depth + 1)
        }
    }
}
