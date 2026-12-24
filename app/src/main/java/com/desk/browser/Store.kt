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

    /** status bar and navigation bar hidden. Off by default (3.0.5): like Chrome, the tabs start below the
     *  camera and status bar and the page ends above the phone's buttons. Settings can still turn it on. */
    var fullScreen: Boolean
        get() = p.getBoolean("full_screen_v2", false)
        set(v) { p.edit().putBoolean("full_screen_v2", v).apply() }

    /** websites in dark colours (when the browser theme is dark) */
    var pageDark: Boolean
        get() = p.getBoolean("page_dark", false)
        set(v) { p.edit().putBoolean("page_dark", v).apply() }

    /** fast mode: ads, trackers, crypto miners and fingerprinters are not downloaded at all */
    var fastMode: Boolean
        get() = p.getBoolean("fast_mode", true)
        set(v) { p.edit().putBoolean("fast_mode", v).apply() }

    /** pinch zoom works on every site, also the ones that try to switch it off (like Firefox's "Always allow zoom") */
    var alwaysZoom: Boolean
        get() = p.getBoolean("always_zoom", true)
        set(v) { p.edit().putBoolean("always_zoom", v).apply() }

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

    // ---------- Search ----------
    /** "google", "bing" or "duckduckgo" */
    var searchEngine: String
        get() = p.getString("search_engine", SearchEngines.GOOGLE) ?: SearchEngines.GOOGLE
        set(v) { p.edit().putString("search_engine", v).apply() }

    /** sites that may open pop-up windows by themselves */
    var popupSites: Set<String>
        get() = p.getStringSet("popup_sites", emptySet())?.toSet() ?: emptySet()
        set(v) { p.edit().putStringSet("popup_sites", v).apply() }

    /** what the person answered when a site wanted the "camera" or the "microphone": 0 = ask, 1 = allowed, 2 = blocked */
    fun device(site: String, what: String): Int = p.getInt("$what:$site", 0)

    fun setDevice(site: String, what: String, value: Int) {
        if (value == 0) p.edit().remove("$what:$site").apply() else p.edit().putInt("$what:$site", value).apply()
    }

    /** all sites are asked again; [host] = only this one */
    fun forgetDevices(host: String? = null) {
        val e = p.edit()
        for (k in p.all.keys) {
            if (!k.startsWith("camera:") && !k.startsWith("microphone:")) continue
            if (host == null || k.substringAfter(':').substringBefore(':').removePrefix("www.") == host) e.remove(k)
        }
        e.apply()
    }

    /** the camera question was asked once for uploads: it does not come again before every picture */
    var cameraAsked: Boolean
        get() = p.getBoolean("camera_asked", false)
        set(v) { p.edit().putBoolean("camera_asked", v).apply() }

    /** the first download asked if the browser may show notifications: it does not ask before every file */
    var noteAsked: Boolean
        get() = p.getBoolean("note_asked", false)
        set(v) { p.edit().putBoolean("note_asked", v).apply() }

    /** the shortcuts on the home page as JSON ("" = the standard ones) */
    var shortcutsJson: String
        get() = p.getString("home_shortcuts", "") ?: ""
        set(v) { p.edit().putString("home_shortcuts", v).apply() }

    /** what the user searched before (newest first), shown on the Rayan Search page */
    fun recentSearches(): List<String> = try {
        val a = org.json.JSONArray(p.getString("recent_searches", "[]"))
        (0 until a.length()).map { a.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }

    fun addRecentSearch(q: String) {
        val t = q.trim()
        if (t.isEmpty()) return
        val list = (listOf(t) + recentSearches().filter { !it.equals(t, ignoreCase = true) }).take(30)
        p.edit().putString("recent_searches", org.json.JSONArray(list).toString()).apply()
    }

    fun removeRecentSearch(q: String) {
        p.edit().putString("recent_searches", org.json.JSONArray(recentSearches().filter { it != q }).toString()).apply()
    }

    fun clearRecentSearches() {
        p.edit().remove("recent_searches").apply()
    }

    // ---------- Data saver ----------
    /** pictures are not downloaded and videos do not start by themselves */
    var dataSaver: Boolean
        get() = p.getBoolean("data_saver", false)
        set(v) { p.edit().putBoolean("data_saver", v).apply() }

    /** data saver works only on mobile data (Wi-Fi stays normal) */
    var saverMobileOnly: Boolean
        get() = p.getBoolean("saver_mobile_only", true)
        set(v) { p.edit().putBoolean("saver_mobile_only", v).apply() }

    /** sites that still show pictures with data saver on */
    var pinnedUrls: Set<String>
        get() = p.getStringSet("pinned_urls", emptySet())?.toSet() ?: emptySet()
        set(v) { p.edit().putStringSet("pinned_urls", v).apply() }

    fun folderOf(url: String): String = p.getString("folder:$url", "") ?: ""

    fun setFolder(url: String, name: String) {
        if (name.isBlank()) p.edit().remove("folder:$url").apply()
        else p.edit().putString("folder:$url", name).apply()
    }

    /** sites the user turned "Desktop site" on for (opened as desktop every time) */
    var desktopSites: Set<String>
        get() = p.getStringSet("desktop_sites", emptySet())?.toSet() ?: emptySet()
        set(v) { p.edit().putStringSet("desktop_sites", v).apply() }

    var imageSites: Set<String>
        get() = p.getStringSet("image_sites", emptySet())?.toSet() ?: emptySet()
        set(v) { p.edit().putStringSet("image_sites", v).apply() }

    // ---------- Video and sound ----------
    /** sound and video go on when the screen is off or another app is open (never YouTube) */
    var backgroundPlay: Boolean
        get() = p.getBoolean("background_play", true)
        set(v) { p.edit().putBoolean("background_play", v).apply() }

    /** a playing video becomes a small floating window when you leave the browser */
    var autoPip: Boolean
        get() = p.getBoolean("auto_pip", true)
        set(v) { p.edit().putBoolean("auto_pip", v).apply() }

    var speechRate: Float
        get() = p.getFloat("speech_rate", 1f)
        set(v) { p.edit().putFloat("speech_rate", v).apply() }

    // ---------- Home page card ----------
    var homeCard: Boolean
        get() = p.getBoolean("home_card", true)
        set(v) { p.edit().putBoolean("home_card", v).apply() }

    /** index in PrayerTimes.methods */
    var prayerMethod: Int
        get() = p.getInt("prayer_method", 0)
        set(v) { p.edit().putInt("prayer_method", v).apply() }

    /** Islamic date moved by whole days (+1 = one day ahead), if a month started differently */
    var hijriShift: Int
        get() = p.getInt("hijri_shift", 0)
        set(v) { p.edit().putInt("hijri_shift", v).apply() }

    var asrHanafi: Boolean
        get() = p.getBoolean("asr_hanafi", true)
        set(v) { p.edit().putBoolean("asr_hanafi", v).apply() }

    /** where the phone was when the card last asked (NaN = not known yet) */
    var homeLat: Double
        get() = p.getString("home_lat", null)?.toDoubleOrNull() ?: Double.NaN
        set(v) { p.edit().putString("home_lat", v.toString()).apply() }

    var homeLng: Double
        get() = p.getString("home_lng", null)?.toDoubleOrNull() ?: Double.NaN
        set(v) { p.edit().putString("home_lng", v.toString()).apply() }

    var homePlace: String
        get() = p.getString("home_place", "") ?: ""
        set(v) { p.edit().putString("home_place", v).apply() }

    var weatherJson: String
        get() = p.getString("weather_json", "") ?: ""
        set(v) { p.edit().putString("weather_json", v).apply() }

    var weatherTime: Long
        get() = p.getLong("weather_time", 0L)
        set(v) { p.edit().putLong("weather_time", v).apply() }

    // ---------- Data used today ----------
    /** Bytes this app received today (the phone counts them for the app; the count restarts when the phone restarts). */
    fun dataToday(totalNow: Long): Long {
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        val e = p.edit()
        var base = p.getLong("traffic_base", -1L)
        var acc = p.getLong("traffic_acc", 0L)
        val last = p.getLong("traffic_last", -1L)
        if (p.getString("traffic_day", "") != day) {
            e.putString("traffic_day", day).putInt("blocked_today", 0)
            base = totalNow; acc = 0L
        } else if (base < 0) {
            base = totalNow; acc = 0L
        } else if (totalNow < last) {
            // the phone restarted (its count starts again from 0): keep what was counted before
            acc += last - base
            base = 0L
        }
        e.putLong("traffic_base", base).putLong("traffic_acc", acc).putLong("traffic_last", totalNow).apply()
        return acc + (totalNow - base)
    }

    val blockedToday: Int
        get() {
            val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
            return if (p.getString("traffic_day", "") == day) p.getInt("blocked_today", 0) else 0
        }

    fun addBlocked(n: Int) {
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        if (p.getString("traffic_day", "") != day) {
            // first count of a new day: the data count starts again too
            p.edit().putString("traffic_day", day).putInt("blocked_today", n).putLong("traffic_base", -1L).apply()
        } else {
            p.edit().putInt("blocked_today", p.getInt("blocked_today", 0) + n).apply()
        }
    }

    // ---------- Lists ----------
    data class Entry(val title: String, val url: String, val time: Long, val id: Long = 0L)

    // The lists are kept in memory and written to the phone a moment later (one write for many changes),
    // so visiting pages does not rewrite the whole list every time.
    private val cache = HashMap<String, MutableList<Entry>>()
    private val dirty = HashSet<String>()
    private val saver = android.os.Handler(android.os.Looper.getMainLooper())
    private val saveNow = Runnable { flush() }

    @Synchronized
    private fun read(key: String): MutableList<Entry> {
        var c = cache[key]
        if (c == null) {
            c = mutableListOf()
            val arr = try { JSONArray(p.getString(key, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                c.add(Entry(o.optString("t"), o.optString("u"), o.optLong("m"), o.optLong("i")))
            }
            cache[key] = c
        }
        return ArrayList(c)
    }

    @Synchronized
    private fun write(key: String, list: List<Entry>) {
        cache[key] = ArrayList(list)
        dirty.add(key)
        saver.removeCallbacks(saveNow)
        saver.postDelayed(saveNow, 800)
    }

    /** Writes any waiting list changes to the phone now (also called when the app goes to the background). */
    @Synchronized
    fun flush() {
        saver.removeCallbacks(saveNow)
        if (dirty.isEmpty()) return
        val e = p.edit()
        for (key in dirty) {
            val list = cache[key] ?: continue
            val arr = JSONArray()
            for (x in list) arr.put(JSONObject().put("t", x.title).put("u", x.url).put("m", x.time).put("i", x.id))
            e.putString(key, arr.toString())
        }
        dirty.clear()
        e.apply()
    }

    @Synchronized
    private fun drop(key: String) {
        cache[key] = mutableListOf()
        dirty.remove(key)
        p.edit().remove(key).apply()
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

    fun clearHistory() { drop("history") }

    /** history entries of the last [ms] milliseconds */
    fun clearHistorySince(ms: Long) {
        val from = System.currentTimeMillis() - ms
        val l = history()
        if (l.removeAll { it.time >= from }) write("history", l)
    }

    /** pages from history and bookmarks that fit the typed words (address bar), best first */
    fun matches(text: String, max: Int): List<Entry> {
        val words = text.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        class Hit(val e: Entry, var n: Int, val marked: Boolean)
        val found = LinkedHashMap<String, Hit>()
        fun fits(e: Entry): Boolean {
            val u = e.url.lowercase()
            val t = e.title.lowercase()
            return words.all { u.contains(it) || t.contains(it) }
        }
        for (e in bookmarks()) if (fits(e)) found[e.url.trimEnd('/')] = Hit(e, 3, true)
        for (e in history()) if (fits(e)) {
            val k = e.url.trimEnd('/')
            val h = found[k]
            if (h == null) found[k] = Hit(e, 1, false) else h.n++
        }
        val first = words[0]
        fun score(h: Hit): Int {
            val host = h.e.url.substringAfter("://").removePrefix("www.").removePrefix("m.").lowercase()
            return h.n.coerceAtMost(20) + (if (h.marked) 6 else 0) + (if (host.startsWith(first)) 40 else 0) +
                (if (host.trimEnd('/').none { it == '/' || it == '?' }) 8 else 0) - (h.e.url.length / 60)
        }
        return found.values.sortedByDescending { score(it) }.take(max).map { it.e }
    }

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

    /** another name or address for a bookmark; its folder and place in the list stay */
    fun editBookmark(old: String, title: String, url: String) {
        val l = bookmarks()
        val i = l.indexOfFirst { it.url == old }
        if (i < 0) return
        val folder = folderOf(old)
        l[i] = l[i].copy(title = title, url = url)
        for (k in l.indices.reversed()) if (k != i && l[k].url == url) l.removeAt(k)
        if (old != url) {
            setFolder(old, "")
            setFolder(url, folder)
        }
        write("bookmarks", l)
    }

    fun removeBookmark(url: String) {
        val l = bookmarks()
        l.removeAll { it.url == url }
        write("bookmarks", l)
    }

    fun clearBookmarks() { drop("bookmarks") }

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

    fun clearDownloads() { drop("downloads") }

    // Open tabs (restored on next start; incognito tabs are never saved)
    fun saveTabs(urls: List<String>, index: Int) {
        p.edit().putString("tabs", JSONArray(urls).toString()).putInt("tab_index", index).apply()
    }

    fun savedTabs(): List<String> {
        val arr = try { JSONArray(p.getString("tabs", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.optString(it) }
    }

    fun savedTabIndex(): Int = p.getInt("tab_index", 0)

    // ---------- Passwords, pull to refresh, secure connection (3.1) ----------
    /** offer to save passwords typed on websites (kept encrypted, see Vault) */
    var savePasswords: Boolean
        get() = p.getBoolean("save_passwords", true)
        set(v) { p.edit().putBoolean("save_passwords", v).apply() }

    /** pull the page down at its top to reload it (the engine says if a touch may do that, so maps, games and boxes
     *  that scroll inside a page are safe; on by default since 3.3, like Chrome) */
    var pullRefresh: Boolean
        get() = p.getBoolean("pull_refresh", true)
        set(v) { p.edit().putBoolean("pull_refresh", v).apply() }

    /** only https:// pages are opened */
    var httpsOnly: Boolean
        get() = p.getBoolean("https_only", false)
        set(v) { p.edit().putBoolean("https_only", v).apply() }

    /** secure DNS (DNS over HTTPS): 0 = off, 1 = Cloudflare, 2 = Google, 3 = Quad9 */
    var dohMode: Int
        get() = p.getInt("doh_mode", 0)
        set(v) { p.edit().putInt("doh_mode", v).apply() }

    /** full screen video: slide for volume / brightness / jump, double tap to skip 10 seconds */
    var videoGestures: Boolean
        get() = p.getBoolean("video_gestures", true)
        set(v) { p.edit().putBoolean("video_gestures", v).apply() }

    /** a wide video that goes full screen turns the phone to landscape by itself */
    var videoAutoLandscape: Boolean
        get() = p.getBoolean("video_auto_landscape", true)
        set(v) { p.edit().putBoolean("video_auto_landscape", v).apply() }

    // ---------- Tab groups: one "color<TAB>name" per saved tab ("" = not in a group) ----------
    fun saveGroups(groups: List<String>) {
        p.edit().putString("tab_groups", JSONArray(groups).toString()).apply()
    }

    fun savedGroups(): List<String> {
        val arr = try { JSONArray(p.getString("tab_groups", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.optString(it) }
    }

    // ---------- Import (bookmark files and backups) ----------
    /** adds the bookmarks that are not saved yet; returns how many were new */
    @Synchronized
    fun importBookmarks(items: List<Entry>): Int {
        val l = bookmarks()
        val have = l.map { it.url }.toHashSet()
        var n = 0
        for (e in items) {
            if (e.url.isBlank() || !have.add(e.url)) continue
            l.add(Entry(e.title.ifBlank { e.url }, e.url, if (e.time > 0) e.time else System.currentTimeMillis()))
            n++
        }
        if (n > 0) write("bookmarks", l)
        return n
    }

    /** adds the history entries that are not saved yet (oldest stay at the end); returns how many were new */
    @Synchronized
    fun importHistory(items: List<Entry>): Int {
        val l = history()
        val have = l.map { it.url + "|" + it.time }.toHashSet()
        var n = 0
        for (e in items) {
            if (e.url.isBlank() || !have.add(e.url + "|" + e.time)) continue
            l.add(e)
            n++
        }
        if (n > 0) {
            l.sortByDescending { it.time }
            while (l.size > 2000) l.removeAt(l.size - 1)
            write("history", l)
        }
        return n
    }
}
