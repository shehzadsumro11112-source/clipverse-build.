package com.desk.browser

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Saved website passwords. Everything is encrypted with a key that lives in the phone's Android Keystore
 * (the key never leaves the secure hardware/system store and is not part of any backup of the app data).
 * If the Keystore is not usable on a phone, nothing is saved (no plain-text fallback).
 */
object Vault {
    data class Login(val id: Long, val host: String, val user: String, val pass: String, val time: Long)

    private const val ALIAS = "rayan_vault_key"
    private lateinit var p: SharedPreferences
    private var logins: MutableList<Login>? = null
    @Volatile var available: Boolean = true
        private set

    fun init(c: Context) {
        if (!::p.isInitialized) p = c.applicationContext.getSharedPreferences("rayan_vault", Context.MODE_PRIVATE)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey()
    }

    private fun encrypt(text: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
    }

    private fun decrypt(blob: String): String {
        val all = Base64.decode(blob, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        return String(c.doFinal(all, 12, all.size - 12), Charsets.UTF_8)
    }

    @Synchronized
    private fun load(): MutableList<Login> {
        logins?.let { return it }
        val out = mutableListOf<Login>()
        try {
            val blob = p.getString("data", null)
            if (blob != null) {
                val arr = JSONArray(decrypt(blob))
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(Login(o.optLong("i"), o.optString("h"), o.optString("u"), o.optString("p"), o.optLong("t")))
                }
            }
        } catch (e: Exception) {
            // the key is gone or unusable: the old data cannot be read any more
            available = p.getString("data", null) == null
        }
        logins = out
        return out
    }

    @Synchronized
    private fun store() {
        val l = logins ?: return
        try {
            val arr = JSONArray()
            for (x in l) arr.put(JSONObject().put("i", x.id).put("h", x.host).put("u", x.user).put("p", x.pass).put("t", x.time))
            p.edit().putString("data", encrypt(arr.toString())).apply()
            available = true
        } catch (e: Exception) {
            available = false
        }
    }

    @Synchronized
    fun all(): List<Login> = load().sortedWith(compareBy({ it.host }, { it.user }))

    /** the logins for a site: saved for that host, or for a parent domain of it (m.site.com uses site.com) */
    @Synchronized
    fun forHost(host: String): List<Login> {
        val h = clean(host)
        if (h.isEmpty()) return emptyList()
        return load().filter { it.host == h || h.endsWith("." + it.host) }.sortedByDescending { it.time }
    }

    enum class Result { NEW, UPDATED, SAME }

    /** what saving would do: add a new login, change a password, or nothing (already saved) */
    @Synchronized
    fun check(host: String, user: String, pass: String): Result {
        val h = clean(host)
        val old = load().firstOrNull { it.host == h && it.user == user } ?: return Result.NEW
        return if (old.pass == pass) Result.SAME else Result.UPDATED
    }

    @Synchronized
    fun save(host: String, user: String, pass: String): Boolean {
        val h = clean(host)
        if (h.isEmpty() || pass.isEmpty()) return false
        val l = load()
        val i = l.indexOfFirst { it.host == h && it.user == user }
        val now = System.currentTimeMillis()
        if (i >= 0) l[i] = l[i].copy(pass = pass, time = now) else l.add(Login(now, h, user, pass, now))
        store()
        return available
    }

    @Synchronized
    fun remove(id: Long) {
        val l = load()
        if (l.removeAll { it.id == id }) store()
    }

    @Synchronized
    fun clearAll() {
        logins = mutableListOf()
        p.edit().remove("data").apply()
    }

    /** sites the user chose "Never save" for */
    @Synchronized
    fun never(): Set<String> = try {
        val a = JSONArray(p.getString("never", "[]") ?: "[]")
        (0 until a.length()).map { a.getString(it) }.toSet()
    } catch (e: Exception) { emptySet() }

    @Synchronized
    fun neverFor(host: String) {
        val s = never().toMutableSet()
        s.add(clean(host))
        p.edit().putString("never", JSONArray(s.toList()).toString()).apply()
    }

    @Synchronized
    fun clearNever() {
        p.edit().remove("never").apply()
    }

    /** for the backup file: the logins as a JSON array */
    @Synchronized
    fun toJson(): JSONArray {
        val arr = JSONArray()
        for (x in load()) arr.put(JSONObject().put("h", x.host).put("u", x.user).put("p", x.pass).put("t", x.time))
        return arr
    }

    /** from a backup file: adds the logins that are not saved yet, returns how many were new */
    @Synchronized
    fun addFromJson(arr: JSONArray): Int {
        val l = load()
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val h = clean(o.optString("h"))
            val u = o.optString("u")
            val pw = o.optString("p")
            if (h.isEmpty() || pw.isEmpty() || l.any { it.host == h && it.user == u }) continue
            val t = o.optLong("t", System.currentTimeMillis())
            l.add(Login(t + n, h, u, pw, t))
            n++
        }
        if (n > 0) store()
        return n
    }

    fun clean(host: String): String = host.trim().lowercase().removePrefix("www.")
}
