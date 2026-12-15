package com.desk.browser

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Saves settings, history, bookmarks, downloads list and open tabs on the phone. */
object Store {
    private lateinit var p: SharedPreferences

    fun init(c: Context) {
        if (!::p.isInitialized) {
            p = c.applicationContext.getSharedPreferences("desk_browser", Context.MODE_PRIVATE)
        }
    }

    // ---------- Settings ----------
    var javaScript: Boolean
        get() = p.getBoolean("js", true)
        set(v) { p.edit().putBoolean("js", v).apply() }

    var forceDesktop: Boolean
        get() = p.getBoolean("force_desktop", false)
        set(v) { p.edit().putBoolean("force_desktop", v).apply() }

    var autoLandscape: Boolean
        get() = p.getBoolean("auto_landscape", true)
        set(v) { p.edit().putBoolean("auto_landscape", v).apply() }

    /** status bar and navigation bar hidden */
    var fullScreen: Boolean
        get() = p.getBoolean("full_screen", true)
        set(v) { p.edit().putBoolean("full_screen", v).apply() }

    /** websites in dark colours (when the browser theme is dark) */
    var pageDark: Boolean
        get() = p.getBoolean("page_dark", false)
        set(v) { p.edit().putBoolean("page_dark", v).apply() }

    /** the download button on web videos */
    var videoButton: Boolean
        get() = p.getBoolean("video_button", true)
        set(v) { p.edit().putBoolean("video_button", v).apply() }

    /** the Google account chosen on the phone ("" = none) */
    var accountEmail: String
        get() = p.getString("account_email", "") ?: ""
        set(v) { p.edit().putString("account_email", v).apply() }

    var textZoom: Int
        get() = p.getInt("text_zoom", 100)
        set(v) { p.edit().putInt("text_zoom", v).apply() }

    /** 0 = system, 1 = light, 2 = dark */
    var theme: Int
        get() = p.getInt("theme", 0)
        set(v) { p.edit().putInt("theme", v).apply() }

    // ---------- Lists ----------
    data class Entry(val title: String, val url: String, val time: Long, val id: Long = 0L)

    private fun read(key: String): MutableList<Entry> {
        val out = mutableListOf<Entry>()
        val arr = try { JSONArray(p.getString(key, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(Entry(o.optString("t"), o.optString("u"), o.optLong("m"), o.optLong("i")))
        }
        return out
    }

    private fun write(key: String, list: List<Entry>) {
        val arr = JSONArray()
        for (e in list) {
            arr.put(JSONObject().put("t", e.title).put("u", e.url).put("m", e.time).put("i", e.id))
        }
        p.edit().putString(key, arr.toString()).apply()
    }

    // History
    fun history(): MutableList<Entry> = read("history")

    fun addHistory(title: String, url: String) {
        val l = history()
        val now = System.currentTimeMillis()
        if (l.isNotEmpty() && l[0].url == url) {
            l[0] = Entry(title.ifBlank { l[0].title }, url, now)
        } else {
            l.add(0, Entry(title, url, now))
        }
        while (l.size > 2000) l.removeAt(l.size - 1)
        write("history", l)
    }

    fun updateHistoryTitle(url: String, title: String) {
        val l = history()
        val i = l.indexOfFirst { it.url == url }
        if (i in 0..3 && l[i].title != title) {
            l[i] = l[i].copy(title = title)
            write("history", l)
        }
    }

    fun removeHistory(url: String, time: Long) {
        val l = history()
        l.removeAll { it.url == url && it.time == time }
        write("history", l)
    }

    fun clearHistory() { p.edit().remove("history").apply() }

    // Bookmarks
    fun bookmarks(): MutableList<Entry> = read("bookmarks")

    fun isBookmarked(url: String): Boolean = url.isNotBlank() && bookmarks().any { it.url == url }

    /** @return true if added, false if removed */
    fun toggleBookmark(title: String, url: String): Boolean {
        val l = bookmarks()
        val had = l.removeAll { it.url == url }
        if (!had) l.add(0, Entry(title, url, System.currentTimeMillis()))
        write("bookmarks", l)
        return !had
    }

    fun removeBookmark(url: String) {
        val l = bookmarks()
        l.removeAll { it.url == url }
        write("bookmarks", l)
    }

    fun clearBookmarks() { p.edit().remove("bookmarks").apply() }

    // Downloads (id > 0 = DownloadManager id, id < 0 = file saved by the app itself; url then holds its content:// uri)
    fun downloads(): MutableList<Entry> = read("downloads")

    fun addDownload(id: Long, name: String, url: String) {
        val l = downloads()
        l.add(0, Entry(name, url, System.currentTimeMillis(), id))
        while (l.size > 300) l.removeAt(l.size - 1)
        write("downloads", l)
    }

    fun removeDownload(id: Long) {
        val l = downloads()
        l.removeAll { it.id == id }
        write("downloads", l)
    }

    fun clearDownloads() { p.edit().remove("downloads").apply() }

    // Open tabs (restored on next start; incognito tabs are never saved)
    fun saveTabs(urls: List<String>, index: Int) {
        p.edit().putString("tabs", JSONArray(urls).toString()).putInt("tab_index", index).apply()
    }

    fun savedTabs(): List<String> {
        val arr = try { JSONArray(p.getString("tabs", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.optString(it) }
    }

    fun savedTabIndex(): Int = p.getInt("tab_index", 0)
}
