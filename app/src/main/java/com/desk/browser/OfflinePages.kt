package com.desk.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Pages saved for reading without internet (their text, kept inside the app). */
object OfflinePages {
    class Page(val id: Long, val title: String, val url: String, val time: Long, val paras: List<String>)

    private fun dir(c: Context) = File(c.filesDir, "offline").apply { mkdirs() }

    fun save(c: Context, title: String, url: String, paras: List<String>): Long {
        val id = System.currentTimeMillis()
        // the same page saved again replaces the old copy
        list(c).filter { it.url == url }.forEach { delete(c, it.id) }
        val o = JSONObject().put("title", title).put("url", url).put("time", id).put("paras", JSONArray(paras))
        File(dir(c), "$id.json").writeText(o.toString())
        return id
    }

    /** newest first; the text is not read here (only titles) */
    fun list(c: Context): List<Page> {
        val out = ArrayList<Page>()
        dir(c).listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
            try {
                val o = JSONObject(f.readText())
                out.add(Page(f.name.removeSuffix(".json").toLong(), o.optString("title"), o.optString("url"), o.optLong("time"), emptyList()))
            } catch (_: Exception) {
            }
        }
        return out.sortedByDescending { it.time }
    }

    fun load(c: Context, id: Long): Page? = try {
        val o = JSONObject(File(dir(c), "$id.json").readText())
        val arr = o.optJSONArray("paras") ?: JSONArray()
        Page(id, o.optString("title"), o.optString("url"), o.optLong("time"), (0 until arr.length()).map { arr.optString(it) })
    } catch (e: Exception) {
        null
    }

    fun delete(c: Context, id: Long) {
        File(dir(c), "$id.json").delete()
    }

    fun clear(c: Context) {
        dir(c).listFiles()?.forEach { it.delete() }
    }
}
