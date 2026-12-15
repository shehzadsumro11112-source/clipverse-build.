package com.desk.browser

import android.net.Uri
import java.net.URLEncoder

object UrlUtil {
    private val known = listOf("mailto:", "tel:", "sms:", "whatsapp:", "geo:", "javascript:")
    private val domain = Regex("^([a-zA-Z0-9\\-]+\\.)+[a-zA-Z]{2,}(:\\d+)?([/?#].*)?$")
    private val ip = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?([/?#].*)?$")
    private val local = Regex("^localhost(:\\d+)?([/?#].*)?$")

    /**
     * "youtube"        -> Google search
     * "youtube.com"    -> https://youtube.com
     * "http://x.com"   -> unchanged
     */
    fun toUrl(input: String): String {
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
        return "https://www.google.com/search?q=" + URLEncoder.encode(t, "UTF-8")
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
        return hosts.any { host == it || host.endsWith(".$it") }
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
