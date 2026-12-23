package com.desk.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.util.concurrent.Executors

/** The little pictures of websites (in the tabs, history, bookmarks and shortcuts), kept on the phone. */
object Icons {
    private val mem = LruCache<String, Bitmap>(300)
    private val none = HashSet<String>()
    private val disk = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    fun host(url: String): String = try {
        if (url.startsWith("http")) (Uri.parse(url).host ?: "").lowercase().removePrefix("www.") else ""
    } catch (e: Exception) {
        ""
    }

    private fun dir(c: Context) = File(c.filesDir, "icons").apply { mkdirs() }
    private fun file(c: Context, host: String) = File(dir(c), host.replace(Regex("[^a-z0-9.-]"), "_").take(120) + ".png")

    /** the icon if it is at hand; if not it is read from the phone and [then] is called with it (never when there is none) */
    fun get(c: Context, url: String, then: ((Bitmap) -> Unit)? = null): Bitmap? {
        val h = host(url)
        if (h.isEmpty()) return null
        mem.get(h)?.let { return it }
        synchronized(none) { if (h in none) return null }
        val app = c.applicationContext
        disk.execute {
            val f = file(app, h)
            val b = if (f.exists()) try { BitmapFactory.decodeFile(f.path) } catch (e: Exception) { null } else null
            if (b == null) synchronized(none) { none.add(h) } else {
                mem.put(h, b)
                if (then != null) ui.post { then(b) }
            }
        }
        return null
    }

    /** an icon the page helper found ([png] is a small picture); private tabs keep nothing on the phone */
    fun put(c: Context, url: String, png: ByteArray, keep: Boolean): Bitmap? {
        val h = host(url)
        val b = try { BitmapFactory.decodeByteArray(png, 0, png.size) } catch (e: Exception) { null } ?: return null
        if (h.isEmpty() || !keep) return b
        mem.put(h, b)
        synchronized(none) { none.remove(h) }
        val app = c.applicationContext
        disk.execute {
            try {
                file(app, h).writeBytes(png)
                // at most 1500 sites: the oldest go first
                val all = dir(app).listFiles() ?: return@execute
                if (all.size > 1500) all.sortedBy { it.lastModified() }.take(300).forEach { it.delete() }
            } catch (_: Exception) {
            }
        }
        return b
    }

    fun clear(c: Context) {
        mem.evictAll()
        val app = c.applicationContext
        disk.execute { dir(app).deleteRecursively() }
    }
}
