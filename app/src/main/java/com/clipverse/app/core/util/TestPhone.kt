package com.clipverse.app.core.util

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.Locale

/**
 * A computer that only pretends to be a phone: the emulators that open the app to check a new version, and Google's own test phones.
 * They are no people: their visits and views are not counted, and Admin leaves out the ones that were saved before.
 */
object TestPhone {
    @Volatile private var known: Boolean? = null

    fun here(ctx: Context): Boolean = known ?: (looksLikeOne(Build.MODEL.orEmpty(), Build.PRODUCT.orEmpty(), Build.HARDWARE.orEmpty(), Build.FINGERPRINT.orEmpty()) || googleTests(ctx)).also { known = it }

    /** Google Play opens every new version on a few phones of its own (Firebase Test Lab); they say so in this setting */
    private fun googleTests(ctx: Context): Boolean = try { Settings.System.getString(ctx.contentResolver, "firebase.test.lab") == "true" } catch (e: Exception) { false }

    fun looksLikeOne(model: String, product: String = "", hardware: String = "", fingerprint: String = ""): Boolean {
        val m = model.lowercase(Locale.US); val p = product.lowercase(Locale.US)
        return "sdk_gphone" in m || "android sdk built for" in m || "emulator" in m || "google_sdk" in m || "sdk_phone" in m ||
            "sdk_gphone" in p || "sdk_phone" in p || "google_sdk" in p || hardware.lowercase(Locale.US).let { it == "goldfish" || it == "ranchu" } || fingerprint.lowercase(Locale.US).startsWith("generic/")
    }
}
