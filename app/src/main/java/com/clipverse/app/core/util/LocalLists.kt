package com.clipverse.app.core.util

import android.content.Context

/** Watch history and Watch later, kept on the phone per account (the website keeps them in the browser the same way). */
object LocalLists {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("cv_lists", Context.MODE_PRIVATE)

    private fun read(c: Context, key: String): List<String> =
        (prefs(c).getString(key, "") ?: "").split(",").filter { it.isNotBlank() }

    private fun write(c: Context, key: String, list: List<String>) {
        prefs(c).edit().putString(key, list.joinToString(",")).apply()
    }

    fun history(c: Context, uid: String): List<String> = read(c, "hist_$uid")
    fun later(c: Context, uid: String): List<String> = read(c, "wl_$uid")

    fun addHistory(c: Context, uid: String?, id: String) {
        if (uid.isNullOrBlank() || id.isBlank()) return
        write(c, "hist_$uid", (listOf(id) + history(c, uid).filter { it != id }).take(100))
    }

    fun isLater(c: Context, uid: String?, id: String): Boolean = !uid.isNullOrBlank() && id in later(c, uid)

    /** Adds or removes [id]; returns true when it is now in Watch later. */
    fun toggleLater(c: Context, uid: String, id: String): Boolean {
        val l = later(c, uid)
        val on = id !in l
        write(c, "wl_$uid", if (on) (listOf(id) + l).take(200) else l.filter { it != id })
        return on
    }
}
