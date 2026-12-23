package com.desk.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * The open tabs, kept on the phone: address, title, group, desktop site, and the engine's own state of the page (its
 * back and forward list and how far it was scrolled), so a tab comes back as it was, like in Chrome. Incognito tabs
 * are never written.
 */
object TabStore {
    class Saved(
        val key: String, val url: String, val title: String, val group: String, val color: Int,
        val pinned: Boolean, val desktop: Boolean, val state: String?
    )

    private val disk = Executors.newSingleThreadExecutor()
    private fun file(c: Context) = File(c.filesDir, "tabs.json")
    private fun pics(c: Context) = File(c.cacheDir, "tab_pictures").apply { mkdirs() }

    fun save(c: Context, tabs: List<Saved>, index: Int) {
        val app = c.applicationContext
        disk.execute {
            try {
                val a = JSONArray()
                var room = 4_000_000
                for (t in tabs) {
                    val o = JSONObject().put("k", t.key).put("u", t.url).put("t", t.title)
                    if (t.group.isNotEmpty()) o.put("g", t.group).put("c", t.color)
                    if (t.pinned) o.put("p", true)
                    if (t.desktop) o.put("d", true)
                    if (t.state != null && t.state.length < 400_000 && t.state.length < room) {
                        o.put("s", t.state)
                        room -= t.state.length
                    }
                    a.put(o)
                }
                val tmp = File(app.filesDir, "tabs.json.new")
                tmp.writeText(JSONObject().put("tabs", a).put("index", index).toString())
                tmp.renameTo(file(app))
                // pictures of tabs that are closed now
                val keep = tabs.map { it.key + ".jpg" }.toSet()
                pics(app).listFiles()?.forEach { if (it.name !in keep) it.delete() }
            } catch (e: Exception) {
                android.util.Log.e("RayanBrowser", "tabs", e)
            }
        }
    }

    /** null = never saved by this version (the caller then uses the old list) */
    fun load(c: Context): Pair<List<Saved>, Int>? = try {
        val f = file(c)
        if (!f.exists()) null else {
            val o = JSONObject(f.readText())
            val a = o.getJSONArray("tabs")
            (0 until a.length()).map {
                val t = a.getJSONObject(it)
                Saved(
                    t.getString("k"), t.optString("u"), t.optString("t"), t.optString("g"), t.optInt("c"),
                    t.optBoolean("p"), t.optBoolean("d"), t.optString("s").takeIf { s -> s.isNotEmpty() }
                )
            } to o.optInt("index")
        }
    } catch (e: Exception) {
        android.util.Log.e("RayanBrowser", "tabs", e)
        null
    }

    // ---------- small pictures of the pages for the tab screen ----------
    fun savePicture(c: Context, key: String, b: Bitmap) {
        val app = c.applicationContext
        disk.execute {
            try {
                File(pics(app), "$key.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            } catch (_: Exception) {
            }
        }
    }

    fun picture(c: Context, key: String, then: (Bitmap) -> Unit) {
        val app = c.applicationContext
        val ui = android.os.Handler(android.os.Looper.getMainLooper())
        disk.execute {
            val f = File(pics(app), "$key.jpg")
            val o = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
            val b = if (f.exists()) try { BitmapFactory.decodeFile(f.path, o) } catch (e: Exception) { null } else null
            if (b != null) ui.post { then(b) }
        }
    }
}
