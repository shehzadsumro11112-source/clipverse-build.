package com.desk.browser

import android.net.Uri
import java.net.URLEncoder

object UrlUtil {
    private val known = listOf("mailto:", "tel:", "sms:", "whatsapp:", "geo:", "javascript:", "view-source:")
    private val domain = Regex("^([a-zA-Z0-9\\-]+\\.)+[a-zA-Z]{2,}(:\\d+)?([/?#].*)?$")
    private val ip = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?([/?#].*)?$")
    private val local = Regex("^localhost(:\\d+)?([/?#].*)?$")

    /**
     * "youtube"        -> search with the chosen engine (Google, Bing or DuckDuckGo)
     * "youtube.com"    -> https://youtube.com
     * "http://x.com"   -> unchanged
     */
    fun toUrl(input: String, engine: String = SearchEngines.GOOGLE): String {
        val t = input.trim()
        if (t.isEmpty()) return ""
        val lower = t.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("about:") || lower.startsWith("data:") ||
            lower.startsWith("intent:") || lower.startsWith("market:")
        ) return t
        if (known.any { lower.startsWith(it) }) return t
        if (!t.contains(' ')) {
            if (domain.matches(t) || ip.matches(t) || local.matches(t)) return "https://$t"
        }
        return SearchEngines.searchUrl(engine, t)
    }
}

/** The search engines the user can choose in Settings. */
object SearchEngines {
    const val GOOGLE = "google"
    const val BING = "bing"
    const val DUCKDUCKGO = "duckduckgo"
    val ids = listOf(GOOGLE, BING, DUCKDUCKGO)

    fun name(id: String) = when (id) { BING -> "Bing"; DUCKDUCKGO -> "DuckDuckGo"; else -> "Google" }

    private fun enc(q: String) = URLEncoder.encode(q, "UTF-8")

    fun searchUrl(id: String, q: String): String = when (id) {
        BING -> "https://www.bing.com/search?q=" + enc(q)
        DUCKDUCKGO -> "https://duckduckgo.com/?q=" + enc(q)
        else -> "https://www.google.com/search?q=" + enc(q)
    }

    /** suggestions while typing (the same addresses other browsers use; answer: ["text", ["s1", "s2", …]]) */
    fun suggestUrl(id: String, q: String): String = when (id) {
        BING -> "https://api.bing.com/osjson.aspx?query=" + enc(q)
        DUCKDUCKGO -> "https://duckduckgo.com/ac/?type=list&q=" + enc(q)
        else -> "https://suggestqueries.google.com/complete/search?client=firefox&q=" + enc(q)
    }

    fun parseSuggest(json: String): List<String> = try {
        val arr = org.json.JSONArray(json).getJSONArray(1)
        (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }.take(8)
    } catch (e: Exception) {
        emptyList()
    }
}

/** Sites that only work on a computer: Desktop Mode turns on by itself there. */
object DesktopSites {
    private val hosts = listOf("developer.mi.com", "dev.mi.com", "web.whatsapp.com")

    private fun hostOf(url: String): String? = try {
        Uri.parse(url).host?.lowercase()
    } catch (e: Exception) {
        null
    }

    fun needs(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return (hosts + Store.desktopSites).any { host == it || host.endsWith(".$it") }
    }

    private fun site(url: String): String? = hostOf(url)?.removePrefix("www.")?.takeIf { it.contains('.') }

    /** "Desktop site" switched in the menu: kept for this site (and its sub-addresses). */
    fun remember(url: String, on: Boolean) {
        val s = site(url) ?: return
        Store.desktopSites = if (on) Store.desktopSites + s else Store.desktopSites - s
    }

    /**
     * developer.mi.com/mobile is only the "please use your computer" page (it says that on a real PC too).
     * The real site is /home.
     */
    fun realPage(url: String): String? {
        val uri = try { Uri.parse(url) } catch (e: Exception) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (!(host == "developer.mi.com" || host.endsWith(".developer.mi.com"))) return null
        val path = (uri.path ?: "").trimEnd('/')
        return if (path == "/mobile") "https://$host/home" else null
    }
}
