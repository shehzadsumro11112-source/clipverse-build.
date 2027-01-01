package com.clipverse.app.core.util

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import android.telephony.TelephonyManager
import com.clipverse.app.core.di.ServiceLocator
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Admin > Visitors: records that this phone opened the app today (one small document per phone per day in `visits`).
 * Works for people WITHOUT an account too (uid is empty = guest). Only a random phone id, the country, the phone model,
 * the app version, the day and the name of the link that led to Google Play (for example "facebook") are saved. Nothing else.
 */
object VisitTracker {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    @Volatile private var country: String? = null

    /** [uid] is the logged-in person, or null/blank for a guest. Safe to call again after login. */
    suspend fun record(uid: String?) {
        try {
            val ctx = ServiceLocator.appContext
            if (TestPhone.here(ctx)) return          // a check of a new version, not a person
            val device = deviceId(ctx)
            val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
            val cc = country ?: lookupCountry(ctx).also { country = it }
            val data = hashMapOf<String, Any>(
                "device" to device,
                "uid" to uid.orEmpty(),
                "guest" to uid.isNullOrBlank(),
                "country" to cc,
                "model" to Build.MODEL.orEmpty().take(40),
                "app" to versionName(ctx).take(12),
                "day" to day,
                "last" to Timestamp.now()
            )
            val visit = FirebaseFirestore.getInstance().collection("visits").document(device + "_" + day)
            visit.set(data, SetOptions.merge()).await()
            // which link brought the person here. A step of its own: a database with older rules refuses it, and the visit above still counts.
            val from = com.clipverse.app.core.push.InstallNote.from(ctx)
            if (from.isNotBlank()) visit.set(mapOf("from" to from), SetOptions.merge()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // a missed visit is not important (for example the database rules are not published yet)
        }
    }

    private fun versionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    /**
     * The same id for this phone even after the app is removed and installed again (so one phone is one visitor).
     * Made from Android's per-app id and scrambled (SHA-256), so it cannot be traced back to the phone.
     * Phones without that id get a random one kept in the app's storage.
     */
    internal fun deviceId(ctx: Context): String {
        val p = ctx.getSharedPreferences("cv_visit", Context.MODE_PRIVATE)
        p.getString("id2", null)?.takeIf { it.isNotBlank() }?.let { return it }
        val androidId = try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID)
        } catch (e: Exception) {
            null
        }
        val id = if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
            MessageDigest.getInstance("SHA-256").digest("clipverse:$androidId".toByteArray())
                .joinToString("") { "%02x".format(it) }.take(32)
        } else {
            p.getString("id", null)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().replace("-", "")
        }
        p.edit().putString("id2", id).apply()
        return id
    }

    /** Country of the internet connection (our server tells us), else the SIM / network country, else the phone language region. */
    private suspend fun lookupCountry(ctx: Context): String = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url("https://clipverse.click/api/geo").build()).execute().use { r ->
                val c = JSONObject(r.body?.string().orEmpty()).optString("country").uppercase(Locale.US)
                if (c.length == 2) return@withContext c
            }
        } catch (e: Exception) {
        }
        try {
            val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val c = (tm.networkCountryIso.ifBlank { tm.simCountryIso }).uppercase(Locale.US)
            if (c.length == 2) return@withContext c
        } catch (e: Exception) {
        }
        Locale.getDefault().country.uppercase(Locale.US).take(2)
    }
}
