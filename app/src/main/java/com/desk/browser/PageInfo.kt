package com.desk.browser

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.ProgressDelegate.SecurityInformation

/** The sheet behind the lock in the address bar: is the connection safe, what the site may do, and its stored data. */
class PageInfo(private val a: Activity, private val p: MainActivity.Palette, private val runtime: GeckoRuntime) {
    private val density = a.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private fun row(icon: Int, title: String, sub: String?, tint: Int = p.icon, click: (() -> Unit)? = null): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(12), dp(20), dp(12))
        addView(ImageView(a).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(tint)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        addView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(a).apply { text = title; textSize = 15.5f; setTextColor(p.text) })
            if (sub != null) addView(TextView(a).apply { text = sub; textSize = 13f; setTextColor(p.hint); tag = "sub" })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(18) })
        if (click != null) {
            isClickable = true
            val v = android.util.TypedValue()
            a.theme.resolveAttribute(android.R.attr.selectableItemBackground, v, true)
            setBackgroundResource(v.resourceId)
            setOnClickListener { click() }
        }
    }

    private fun name(perm: Int): Pair<String, Int>? = when (perm) {
        PermissionDelegate.PERMISSION_GEOLOCATION -> "Location" to R.drawable.ic_location
        PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "Notifications" to R.drawable.ic_notifications
        PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> "Videos with sound start by themselves" to R.drawable.ic_volume
        PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "Keep data on this phone" to R.drawable.ic_storage
        PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "Protected video" to R.drawable.ic_movie
        else -> null
    }

    private fun word(v: Int) = when (v) {
        ContentPermission.VALUE_ALLOW -> "Allowed"
        ContentPermission.VALUE_DENY -> "Blocked"
        else -> "Ask"
    }

    fun show(
        url: String, title: String, icon: Bitmap?, secure: Boolean, sec: SecurityInformation?, desktop: Boolean, incognito: Boolean,
        acts: Actions
    ) {
        val d = BottomSheetDialog(a)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(18), 0, dp(18))
            background = GradientDrawable().apply { setColor(p.menu); cornerRadii = floatArrayOf(20 * density, 20 * density, 20 * density, 20 * density, 0f, 0f, 0f, 0f) }
        }
        val host = android.net.Uri.parse(url).host?.removePrefix("www.") ?: url
        box.addView(LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(20), dp(10))
            addView(ImageView(a).apply {
                if (icon != null) setImageBitmap(icon) else {
                    setImageResource(R.drawable.ic_public)
                    imageTintList = ColorStateList.valueOf(p.icon)
                }
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(a).apply { text = host; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(p.text) })
                addView(TextView(a).apply { text = title.ifBlank { url }; textSize = 13f; maxLines = 2; setTextColor(p.hint) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
        })
        // ---- connection
        val web = url.startsWith("http")
        when {
            !web -> box.addView(row(R.drawable.ic_info, "This page is part of the browser", null))
            sec?.isException == true -> box.addView(row(R.drawable.ic_warning, "Connection is not secure", "You chose to open this site although its certificate is not valid.", RED))
            secure -> box.addView(row(R.drawable.ic_lock, "Connection is secure", "Your passwords and card numbers are private when they are sent to this site.  Certificate", p.icon) { certificate(host, sec) })
            else -> box.addView(row(R.drawable.ic_warning, "Connection is not secure", "Do not type passwords or card numbers here: others could read them on the way.", RED))
        }
        // ---- what the site may do
        val permBox = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        box.addView(permBox)
        if (web) runtime.storageController.getPermissions(url, incognito).accept({ list ->
            for (perm in list ?: emptyList<ContentPermission>()) {
                val n = name(perm.permission) ?: continue
                var value = perm.value
                var r: LinearLayout? = null
                r = row(n.second, n.first, word(value)) {
                    value = if (value == ContentPermission.VALUE_ALLOW) ContentPermission.VALUE_DENY else ContentPermission.VALUE_ALLOW
                    if (incognito) runtime.storageController.setPrivateBrowsingPermanentPermission(perm, value)
                    else runtime.storageController.setPermission(perm, value)
                    r?.findViewWithTag<TextView>("sub")?.text = word(value) + "  ·  works after a reload"
                }
                permBox.addView(r)
            }
        }, { })
        // the camera, the microphone and pop-ups are the browser's own answers
        if (web && !incognito) {
            val site = android.net.Uri.parse(url).authority?.lowercase() ?: ""
            for ((what, icon) in listOf("camera" to R.drawable.ic_camera, "microphone" to R.drawable.ic_mic)) {
                if (Store.device(site, what) == 0) continue
                var r: LinearLayout? = null
                r = row(icon, what.replaceFirstChar { it.uppercase() }, if (Store.device(site, what) == 1) "Allowed" else "Blocked") {
                    val v = if (Store.device(site, what) == 1) 2 else 1
                    Store.setDevice(site, what, v)
                    r?.findViewWithTag<TextView>("sub")?.text = if (v == 1) "Allowed" else "Blocked"
                }
                box.addView(r)
            }
            if (host in Store.popupSites) {
                var r: LinearLayout? = null
                r = row(R.drawable.ic_open_new, "Pop-ups", "Allowed") {
                    val on = host !in Store.popupSites
                    Store.popupSites = if (on) Store.popupSites + host else Store.popupSites - host
                    r?.findViewWithTag<TextView>("sub")?.text = if (on) "Allowed" else "Blocked"
                }
                box.addView(r)
            }
        }
        // ---- actions
        box.addView(line())
        box.addView(row(R.drawable.ic_copy, "Copy address", null) { d.dismiss(); acts.copy() })
        box.addView(row(R.drawable.ic_share, "Share", null) { d.dismiss(); acts.share() })
        if (web) {
            box.addView(row(R.drawable.ic_desktop, if (desktop) "Mobile site" else "Desktop site", if (desktop) "Now the desktop site is open" else null) { d.dismiss(); acts.desktop() })
            box.addView(row(R.drawable.ic_delete, "Cookies and site data", "Delete what this site saved on the phone (you will be signed out)") { d.dismiss(); acts.clear() })
        }
        val sv = ScrollView(a).apply { addView(box) }
        d.setContentView(sv)
        (sv.parent as? View)?.setBackgroundColor(0)
        d.behavior.skipCollapsed = true
        d.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        d.show()
    }

    interface Actions {
        fun copy()
        fun share()
        fun desktop()
        fun clear()
    }

    private fun line() = View(a).apply {
        setBackgroundColor((p.icon and 0x00FFFFFF) or 0x33000000)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(1))).apply { topMargin = dp(6); bottomMargin = dp(6) }
    }

    private fun certificate(host: String, sec: SecurityInformation?) {
        val c = sec?.certificate
        val f = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG)
        fun part(dn: String, key: String) = Regex("(?:^|,)\\s*$key=(\"[^\"]*\"|[^,]*)").find(dn)?.groupValues?.get(1)?.trim('"')
        val text = if (c == null) "No certificate details for this page." else {
            val issuer = c.issuerX500Principal.name
            val subject = c.subjectX500Principal.name
            "Issued to:\n${part(subject, "CN") ?: host}\n" + (part(subject, "O")?.let { "$it\n" } ?: "") +
                "\nIssued by:\n${listOfNotNull(part(issuer, "O"), part(issuer, "CN")).joinToString("  ·  ")}\n" +
                "\nValid:\n${f.format(c.notBefore)}  –  ${f.format(c.notAfter)}"
        }
        AlertDialog.Builder(a).setTitle("Certificate").setMessage(text).setPositiveButton("OK", null).show()
    }

    private companion object {
        const val RED = 0xFFD93025.toInt()
    }
}
