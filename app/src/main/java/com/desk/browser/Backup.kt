package com.desk.browser

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Bookmark files (the standard format that Chrome, Firefox and Edge all read and write) and encrypted backups. */
object Backup {
    // ---------- bookmarks as a standard HTML file ----------
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun unesc(s: String): String = android.text.Html.fromHtml(s, android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()

    fun bookmarksHtml(list: List<Store.Entry>): ByteArray {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        fun add(e: Store.Entry, space: String) {
            sb.append(space).append("<DT><A HREF=\"").append(esc(e.url)).append("\" ADD_DATE=\"").append(e.time / 1000)
                .append("\">").append(esc(e.title.ifBlank { e.url })).append("</A>\n")
        }
        val groups = list.groupBy { Store.folderOf(it.url) }
        for ((name, l) in groups) if (name.isNotEmpty()) {
            sb.append("    <DT><H3>").append(esc(name)).append("</H3>\n    <DL><p>\n")
            for (e in l) add(e, "        ")
            sb.append("    </DL><p>\n")
        }
        for (e in groups[""] ?: emptyList()) add(e, "    ")
        sb.append("</DL><p>\n")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private val partRe = Regex(
        "<h3[^>]*>(.*?)</h3>|(<dl\\b)|(</dl>)|<a\\s[^>]*?href\\s*=\\s*([\"'])(.*?)\\4([^>]*)>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val dateRe = Regex("add_date\\s*=\\s*[\"']?(\\d+)", RegexOption.IGNORE_CASE)

    /** names that browsers give to the top of their bookmarks: not a folder the person made */
    private val roots = setOf("bookmarks", "bookmarks bar", "bookmarks toolbar", "bookmarks menu", "other bookmarks", "mobile bookmarks", "favorites", "favorites bar")

    /** reads the bookmarks of an exported HTML file (only web addresses are taken), each with the name of its folder */
    fun parseBookmarksHtml(text: String): List<Pair<Store.Entry, String>> {
        val out = ArrayList<Pair<Store.Entry, String>>()
        val open = ArrayList<String>()
        var next = ""
        for (m in partRe.findAll(text)) {
            val g = m.groupValues
            when {
                g[2].isNotEmpty() -> {
                    open.add(next)
                    next = ""
                }
                g[3].isNotEmpty() -> open.removeLastOrNull()
                g[5].isEmpty() -> next = unesc(g[1].replace(Regex("<[^>]+>"), "")).let { if (it.lowercase() in roots) "" else it }
                else -> {
                    val url = unesc(g[5])
                    if (!(url.startsWith("http://") || url.startsWith("https://"))) continue
                    val title = unesc(g[7].replace(Regex("<[^>]+>"), ""))
                    val secs = dateRe.find(m.value.substringBefore('>'))?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    out.add(Store.Entry(title.ifBlank { url }, url, secs * 1000) to (open.lastOrNull { it.isNotEmpty() } ?: ""))
                }
            }
        }
        return out
    }

    // ---------- encrypted backup (bookmarks, history, passwords) ----------
    private val MAGIC = "RBK1".toByteArray(Charsets.US_ASCII)

    private fun derive(pass: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(pass, salt, 150000, 256))
        return SecretKeySpec(k.encoded, "AES")
    }

    fun make(pass: CharArray, withPasswords: Boolean): ByteArray {
        val o = JSONObject()
        o.put("v", 1)
        o.put("time", System.currentTimeMillis())
        o.put("bookmarks", entries(Store.bookmarks()))
        o.put("history", entries(Store.history()))
        if (withPasswords) o.put("passwords", Vault.toJson())
        o.put("engine", Store.searchEngine)
        o.put("folders", JSONObject().apply { for (e in Store.bookmarks()) Store.folderOf(e.url).takeIf { it.isNotEmpty() }?.let { put(e.url, it) } })
        o.put("shortcuts", Store.shortcutsJson)
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(pass, salt), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + c.doFinal(o.toString().toByteArray(Charsets.UTF_8))
    }

    class Restored(val bookmarks: Int, val history: Int, val passwords: Int)

    /** @throws Exception when the file is not a Rayan backup or the passphrase is wrong */
    fun restore(data: ByteArray, pass: CharArray): Restored {
        if (data.size < 4 + 16 + 12 + 16 || !data.copyOfRange(0, 4).contentEquals(MAGIC)) throw IllegalArgumentException("Not a Rayan backup file")
        val salt = data.copyOfRange(4, 20)
        val iv = data.copyOfRange(20, 32)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, derive(pass, salt), GCMParameterSpec(128, iv))
        val plain = try {
            c.doFinal(data, 32, data.size - 32)
        } catch (e: Exception) {
            throw IllegalArgumentException("Wrong passphrase")
        }
        val o = JSONObject(String(plain, Charsets.UTF_8))
        val b = Store.importBookmarks(read(o.optJSONArray("bookmarks")))
        o.optJSONObject("folders")?.let { f -> for (u in f.keys()) if (Store.folderOf(u).isEmpty()) Store.setFolder(u, f.optString(u)) }
        // the shortcuts of the home page, unless this phone has its own already
        if (Store.shortcutsJson.isEmpty()) Store.shortcutsJson = o.optString("shortcuts")
        val h = Store.importHistory(read(o.optJSONArray("history")))
        val p = o.optJSONArray("passwords")?.let { Vault.addFromJson(it) } ?: 0
        Store.flush()
        return Restored(b, h, p)
    }

    private fun entries(l: List<Store.Entry>): JSONArray {
        val a = JSONArray()
        for (e in l) a.put(JSONObject().put("t", e.title).put("u", e.url).put("m", e.time))
        return a
    }

    private fun read(a: JSONArray?): List<Store.Entry> {
        val out = ArrayList<Store.Entry>()
        if (a == null) return out
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            out.add(Store.Entry(o.optString("t"), o.optString("u"), o.optLong("m")))
        }
        return out
    }
}
