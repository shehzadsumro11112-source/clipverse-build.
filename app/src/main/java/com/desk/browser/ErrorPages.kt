package com.desk.browser

import android.net.Uri
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebRequestError.ERROR_BAD_HSTS_CERT
import org.mozilla.geckoview.WebRequestError.ERROR_CATEGORY_CONTENT
import org.mozilla.geckoview.WebRequestError.ERROR_CATEGORY_PROXY
import org.mozilla.geckoview.WebRequestError.ERROR_CATEGORY_SAFEBROWSING
import org.mozilla.geckoview.WebRequestError.ERROR_CATEGORY_SECURITY
import org.mozilla.geckoview.WebRequestError.ERROR_CONNECTION_REFUSED
import org.mozilla.geckoview.WebRequestError.ERROR_FILE_ACCESS_DENIED
import org.mozilla.geckoview.WebRequestError.ERROR_FILE_NOT_FOUND
import org.mozilla.geckoview.WebRequestError.ERROR_HTTPS_ONLY
import org.mozilla.geckoview.WebRequestError.ERROR_MALFORMED_URI
import org.mozilla.geckoview.WebRequestError.ERROR_NET_INTERRUPT
import org.mozilla.geckoview.WebRequestError.ERROR_NET_RESET
import org.mozilla.geckoview.WebRequestError.ERROR_NET_TIMEOUT
import org.mozilla.geckoview.WebRequestError.ERROR_OFFLINE
import org.mozilla.geckoview.WebRequestError.ERROR_REDIRECT_LOOP
import org.mozilla.geckoview.WebRequestError.ERROR_SECURITY_BAD_CERT
import org.mozilla.geckoview.WebRequestError.ERROR_UNKNOWN_HOST
import org.mozilla.geckoview.WebRequestError.ERROR_UNKNOWN_PROTOCOL

/** The page shown when a site does not open: what happened, in plain words, what to try, and Reload. */
object ErrorPages {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    private class Text(val title: String, val body: String, val tips: List<String> = emptyList(), val code: String = "")

    fun offline(e: WebRequestError) = e.code == ERROR_OFFLINE

    fun make(uri: String?, e: WebRequestError, httpsOnly: Boolean, dark: Boolean, online: Boolean): String {
        val url = uri ?: ""
        val host = esc(try { Uri.parse(url).host?.removePrefix("www.") ?: url } catch (x: Exception) { url })
        val net = listOf("Check if Wi-Fi or mobile data is on", "Try again in a moment", "Check the address for a typing mistake")
        val t = when {
            !online || e.code == ERROR_OFFLINE -> Text(
                "You are offline", "There is no internet on this phone right now. The page opens by itself when the internet is back.",
                listOf("Turn on Wi-Fi or mobile data", "Check if Airplane mode is on"), "NO_INTERNET"
            )
            httpsOnly && e.code == ERROR_HTTPS_ONLY -> Text(
                "This site is not secure", "<b>$host</b> has no secure connection (https://). Others on the network could read or change what you see and type there.",
                listOf("\"Always use secure connections\" is on in Settings"), "HTTPS_ONLY"
            )
            e.code == ERROR_SECURITY_BAD_CERT || e.code == ERROR_BAD_HSTS_CERT -> Text(
                "Your connection is not private",
                "Someone could be trying to steal your information from <b>$host</b> (for example passwords, messages or card numbers), or the site's certificate is out of date.",
                listOf("Check if the date and time of this phone are right", "Try another network"), "CERTIFICATE_NOT_VALID"
            )
            e.category == ERROR_CATEGORY_SECURITY -> Text("The site can't provide a secure connection", "<b>$host</b> sent an answer that is not safe.", listOf("Try again later"), "SSL_ERROR")
            e.category == ERROR_CATEGORY_SAFEBROWSING -> Text(
                "Dangerous site", "<b>$host</b> is reported as dangerous. It may try to steal passwords or install harmful apps.", listOf("Go back to be safe"), "SAFE_BROWSING"
            )
            e.code == ERROR_UNKNOWN_HOST -> Text("This site can't be reached", "The address of <b>$host</b> could not be found.", net, "ADDRESS_NOT_FOUND")
            e.code == ERROR_NET_TIMEOUT -> Text("This site can't be reached", "<b>$host</b> took too long to answer.", net, "TIMED_OUT")
            e.code == ERROR_CONNECTION_REFUSED -> Text("This site can't be reached", "<b>$host</b> refused to connect.", net, "CONNECTION_REFUSED")
            e.code == ERROR_NET_RESET || e.code == ERROR_NET_INTERRUPT -> Text("This site can't be reached", "The connection to <b>$host</b> was cut.", net, "CONNECTION_RESET")
            e.code == ERROR_REDIRECT_LOOP -> Text("This page isn't working", "<b>$host</b> sent the page round in circles.", listOf("Delete the cookies of this site: lock in the address bar, Cookies and site data"), "TOO_MANY_REDIRECTS")
            e.code == ERROR_MALFORMED_URI || e.code == ERROR_UNKNOWN_PROTOCOL -> Text("This address is not right", "Check it for a typing mistake.", emptyList(), "INVALID_ADDRESS")
            e.code == ERROR_FILE_NOT_FOUND || e.code == ERROR_FILE_ACCESS_DENIED -> Text("The file can't be opened", "It was not found, or the browser may not read it.", emptyList(), "FILE")
            e.category == ERROR_CATEGORY_PROXY -> Text("The proxy does not work", "Check the proxy in the Wi-Fi settings of the phone.", emptyList(), "PROXY")
            e.category == ERROR_CATEGORY_CONTENT -> Text("This page could not be shown", "<b>$host</b> sent something the browser can't show.", listOf("Try again"), "CONTENT")
            else -> Text("This site can't be reached", "<b>$host</b> did not open.", net, "ERROR_${e.code}")
        }
        val bg = if (dark) "#202124" else "#ffffff"
        val fg = if (dark) "#e8eaed" else "#202124"
        val dim = if (dark) "#9aa0a6" else "#5f6368"
        val accent = if (dark) "#8ab4f8" else "#1a73e8"
        val onAccent = if (dark) "#202124" else "#ffffff"
        val icon = if (e.category == ERROR_CATEGORY_SECURITY || e.category == ERROR_CATEGORY_SAFEBROWSING)
            "<path d='M12 5.99 19.53 19H4.47L12 5.99M12 2 1 21h22L12 2zm1 14h-2v2h2v-2zm0-6h-2v4h2v-4z'/>"
        else "<path d='M11 15h2v2h-2v-2zm0-8h2v6h-2V7zm.99-5C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z'/>"
        val more = if (e.code == ERROR_SECURITY_BAD_CERT)
            "<p id=a><a href='#' onclick=\"document.getElementById('m').style.display='block';document.getElementById('a').style.display='none';return false\">Advanced</a></p>" +
                "<div id=m style='display:none'><p class=d>The browser could not check that this server is really <b>$host</b>. This can be a mistake of the site, or someone reading along. " +
                "Continue only if you know this site, for example your own router.</p><p><a href='#' onclick=\"go();return false\">Continue to $host (unsafe)</a></p></div>" +
                "<script>function go(){document.addCertException(true).then(function(){location.reload()},function(x){document.getElementById('m').textContent='This site does not allow it.'})}</script>"
        else if (httpsOnly && e.code == ERROR_HTTPS_ONLY)
            "<p><a href='#' onclick=\"document.reloadWithHttpsOnlyException();return false\">Continue to $host (not secure)</a></p>"
        else ""
        val html = "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>${t.title}</title><style>" +
            "body{font:16px/1.5 system-ui,sans-serif;margin:0;padding:12vh 28px 28px;background:$bg;color:$fg;max-width:600px}" +
            "svg{width:52px;height:52px;fill:$dim}h1{font-size:23px;font-weight:500;margin:20px 0 10px}ul{padding-left:20px;color:$dim}.d{color:$dim}.c{color:$dim;font-size:13px}" +
            "a{color:$accent}.b{display:inline-block;margin-top:14px;padding:11px 26px;border-radius:22px;background:$accent;color:$onAccent;text-decoration:none;font-weight:500;border:0;font-size:15px}</style></head><body>" +
            "<svg viewBox='0 0 24 24'>$icon</svg><h1>${t.title}</h1><p>${t.body}</p>" +
            (if (t.tips.isEmpty()) "" else "<p class=d>Try this:</p><ul>" + t.tips.joinToString("") { "<li>$it</li>" } + "</ul>") +
            "<p class=c>${t.code}</p><button class=b onclick='location.reload()'>Reload</button>$more</body></html>"
        return "data:text/html;charset=utf-8," + Uri.encode(html)
    }
}
