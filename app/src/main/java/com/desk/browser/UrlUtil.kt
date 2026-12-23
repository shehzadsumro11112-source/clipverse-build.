package com.desk.browser

import android.net.Uri
import java.net.URLEncoder

object UrlUtil {
    private val known = listOf("mailto:", "tel:", "sms:", "whatsapp:", "geo:", "javascript:", "view-source:", "about:", "data:", "intent:", "market:", "blob:")
    private val domain = Regex("^([\\p{L}\\p{N}_\\-]+\\.)+[\\p{L}][\\p{L}\\p{N}\\-]*\\.?(:\\d{1,5})?([/?#].*)?$")
    private val ip = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?([/?#].*)?$")
    private val ip6 = Regex("^\\[[0-9a-fA-F:.]+](:\\d{1,5})?([/?#].*)?$")
    private val local = Regex("^localhost(:\\d{1,5})?([/?#].*)?$", RegexOption.IGNORE_CASE)
    /** "router:8080" */
    private val port = Regex("^[a-zA-Z0-9\\-]+:\\d{2,5}([/?#].*)?$")

    /** an address in the phone's own network (router, printer, test server): these have no https:// */
    fun isLocal(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || h.endsWith(".internal")) return true
        if (!h.contains('.')) return true
        val p = h.split('.').map { it.toIntOrNull() ?: return false }
        return p.size == 4
    }

    /** true when [input] is an address and not words to search for */
    fun isAddress(input: String): Boolean {
        val t = input.trim()
        val lower = t.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || known.any { lower.startsWith(it) }) return true
        // words with spaces are a search; a space after the first "/" belongs to the address
        if (t.isEmpty() || t.split('/', '?', '#')[0].any { it.isWhitespace() }) return false
        if (ip.matches(t)) return t.substringBefore(':').substringBefore('/').split('.').all { (it.toIntOrNull() ?: 999) <= 255 }
        if (ip6.matches(t) || local.matches(t) || port.matches(t)) return true
        if (!domain.matches(t)) return false
        return Tlds.known(t.split('/', '?', '#', ':')[0])
    }

    /**
     * "youtube"          -> search with the chosen engine (Google, Bing or DuckDuckGo)
     * "youtube.com"      -> https://youtube.com (and http:// if the site has no https, see MainActivity.onLoadError)
     * "192.168.1.1"      -> http://192.168.1.1
     * "http://x.com"     -> unchanged
     */
    fun toUrl(input: String, engine: String = SearchEngines.GOOGLE): String {
        val t = input.trim()
        if (t.isEmpty()) return ""
        val lower = t.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return t.replace(" ", "%20").replace("\n", "")
        if (known.any { lower.startsWith(it) }) return t
        if (!isAddress(t)) return SearchEngines.searchUrl(engine, t)
        val local = isLocal(t.split('/', '?', '#')[0].let { if (it.startsWith("[")) it else it.substringBefore(':') })
        return (if (local) "http://" else "https://") + t.replace(" ", "%20")
    }

    /** the person typed no https:// themselves: if the secure address does not answer, http:// is tried */
    fun guessedHttps(input: String, url: String): Boolean = url.startsWith("https://") && !input.trim().lowercase().startsWith("https://") && isAddress(input)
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
