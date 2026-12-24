package com.desk.browser

import android.app.role.RoleManager
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.materialswitch.MaterialSwitch
import org.mozilla.geckoview.StorageController

/** All settings on one page, in groups, like Chrome's Settings. Every change works at once. */
class SettingsActivity : AppCompatActivity() {
    companion object {
        /** address to open in the browser when this page closes (privacy policy) */
        const val EXTRA_URL = "url"
        const val PRIVACY = "https://rayan-privacy.vercel.app"
    }

    private val extras = Extras(this) { s -> toast(s) }
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView
    private val textColor by lazy { attr(android.R.attr.textColorPrimary) }
    private val dimColor by lazy { attr(android.R.attr.textColorSecondary) }
    private val accent by lazy { attr(androidx.appcompat.R.attr.colorPrimary) }

    private val roleLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { build() }

    private fun attr(id: Int): Int {
        val v = TypedValue()
        theme.resolveAttribute(id, v, true)
        return if (v.resourceId != 0) androidx.core.content.ContextCompat.getColor(this, v.resourceId) else v.data
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        Vault.init(this)
        AppCompatDelegate.setDefaultNightMode(MainActivity.nightModeFor(Store.theme))
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(attr(com.google.android.material.R.attr.colorSurface))
        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(4), 0, dp(12), 0)
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = ColorStateList.valueOf(textColor)
            contentDescription = "Back"
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(TextView(this).apply {
            text = "Settings"
            textSize = 21f
            setTextColor(textColor)
            setPadding(dp(10), 0, 0, 0)
        })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(0, 0, 0, dp(32))
        scroll = ScrollView(this)
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val light = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        build()
    }

    // ---------- building blocks ----------
    private fun header(t: String) = list.addView(TextView(this).apply {
        text = t
        textSize = 14f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(accent)
        setPadding(dp(20), dp(24), dp(20), dp(6))
    })

    private fun base(icon: Int, title: String, sub: String?): Pair<LinearLayout, TextView> {
        val subView = TextView(this).apply {
            text = sub ?: ""
            textSize = 13.5f
            setTextColor(dimColor)
            visibility = if (sub.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(58)
            setPadding(dp(20), dp(9), dp(16), dp(9))
            val v = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, v, true)
            setBackgroundResource(v.resourceId)
            addView(ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(dimColor)
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply { text = title; textSize = 16f; setTextColor(textColor) })
                addView(subView)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(20) })
        }
        return r to subView
    }

    private fun switch(icon: Int, title: String, sub: String?, get: () -> Boolean, set: (Boolean) -> Unit) {
        val (r, _) = base(icon, title, sub)
        val s = MaterialSwitch(this)
        s.isChecked = get()
        s.isClickable = false
        s.isFocusable = false
        s.background = null
        r.addView(s, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginStart = dp(10) })
        r.setOnClickListener {
            s.isChecked = !s.isChecked
            set(s.isChecked)
        }
        list.addView(r)
    }

    private fun choice(icon: Int, title: String, names: List<String>, get: () -> Int, set: (Int) -> Unit) {
        val (r, sub) = base(icon, title, names.getOrNull(get()))
        r.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(names.toTypedArray(), get()) { d, i ->
                    set(i)
                    sub.text = names[i]
                    d.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        list.addView(r)
    }

    private fun action(icon: Int, title: String, sub: String?, click: () -> Unit): TextView {
        val (r, s) = base(icon, title, sub)
        r.setOnClickListener { click() }
        list.addView(r)
        return s
    }

    private fun engine() = Engine.applySettings(this)

    // ---------- the page ----------
    private fun build() {
        list.removeAllViews()

        header("Basics")
        choice(R.drawable.ic_search, "Search engine", SearchEngines.ids.map { SearchEngines.name(it) },
            { SearchEngines.ids.indexOf(Store.searchEngine).coerceAtLeast(0) }) { Store.searchEngine = SearchEngines.ids[it] }
        val isDefault = isDefaultBrowser()
        action(R.drawable.ic_browser, "Default browser", if (isDefault) "Rayan Browser opens all links on this phone" else "Tap to open all links with Rayan Browser") { askDefault(isDefault) }
        action(R.drawable.ic_key, "Passwords", "Saved passwords, locked with your fingerprint or PIN") { extras.showPasswords() }

        header("Appearance")
        choice(R.drawable.ic_palette, "Theme", listOf("Same as the phone", "Light", "Dark"), { Store.theme }) {
            Store.theme = it
            AppCompatDelegate.setDefaultNightMode(MainActivity.nightModeFor(it))
        }
        switch(R.drawable.ic_dark, "Dark look for websites", "Light websites are turned dark too", { Store.pageDark }) { Store.pageDark = it; engine() }
        val size = action(R.drawable.ic_text_size, "Text size", "${Store.textZoom}%") { }
        (size.parent.parent as View).setOnClickListener { textSize(size) }
        switch(R.drawable.ic_pip, "Full screen", "Hide the status bar and the phone's buttons", { Store.fullScreen }) { Store.fullScreen = it }
        switch(R.drawable.ic_home, "Prayer times and weather", "The card on the home page", { Store.homeCard }) { Store.homeCard = it }

        header("Pages")
        switch(R.drawable.ic_search, "Always allow zoom", "Pinch to zoom works on every site", { Store.alwaysZoom }) { Store.alwaysZoom = it; engine() }
        switch(R.drawable.ic_refresh, "Pull down to refresh", null, { Store.pullRefresh }) { Store.pullRefresh = it }
        switch(R.drawable.ic_desktop, "Always open the desktop site", "For every website", { Store.forceDesktop }) { Store.forceDesktop = it }
        switch(R.drawable.ic_landscape, "Turn to landscape on desktop sites", null, { Store.autoLandscape }) { Store.autoLandscape = it }
        switch(R.drawable.ic_code, "JavaScript", "Most websites need it", { Store.javaScript }) { Store.javaScript = it; engine() }

        header("Speed and data")
        switch(R.drawable.ic_speed, "Fast mode", "Blocks ads and trackers before they load", { Store.fastMode }) { Store.fastMode = it; engine() }
        switch(R.drawable.ic_saver, "Data Saver", "No pictures, and videos do not start by themselves", { Store.dataSaver }) { Store.dataSaver = it }
        switch(R.drawable.ic_saver, "Data Saver only on mobile data", "Wi-Fi stays normal", { Store.saverMobileOnly }) { Store.saverMobileOnly = it }

        header("Video and sound")
        switch(R.drawable.ic_download, "Download button on videos", null, { Store.videoButton }) { Store.videoButton = it }
        switch(R.drawable.ic_volume, "Keep playing with the screen off", "Not on YouTube", { Store.backgroundPlay }) { Store.backgroundPlay = it }
        switch(R.drawable.ic_pip, "Floating video", "When you leave the browser while a video plays", { Store.autoPip }) { Store.autoPip = it }
        switch(R.drawable.ic_movie, "Video gestures", "In full screen: slide for volume, brightness and jump, double tap to skip 10 seconds", { Store.videoGestures }) { Store.videoGestures = it }
        switch(R.drawable.ic_landscape, "Full screen video turns to landscape", null, { Store.videoAutoLandscape }) { Store.videoAutoLandscape = it }

        header("Privacy and security")
        action(R.drawable.ic_delete, "Clear browsing data", "History, cookies, stored files …") { clearData() }
        switch(R.drawable.ic_key, "Offer to save passwords", "After you sign in to a website", { Store.savePasswords }) { Store.savePasswords = it }
        switch(R.drawable.ic_lock, "Always use secure connections", "Sites that only work with http:// do not open while this is on", { Store.httpsOnly }) { Store.httpsOnly = it; engine() }
        choice(R.drawable.ic_shield, "Secure DNS", listOf("Off (the network's own)", "Cloudflare", "Google", "Quad9"), { Store.dohMode.coerceIn(0, 3) }) { Store.dohMode = it; engine() }

        header("Bookmarks and backup")
        action(R.drawable.ic_bookmarks, "Export bookmarks", "A file that Chrome, Firefox and Edge can open") { extras.exportBookmarks() }
        action(R.drawable.ic_bookmarks, "Import bookmarks", "From a bookmarks file of any browser") { extras.importBookmarks() }
        action(R.drawable.ic_backup, "Back up everything", "One encrypted file with bookmarks, history and passwords") { extras.backup() }
        action(R.drawable.ic_restore, "Restore a backup", "On this or another phone, with the same passphrase") { extras.restore() }

        header("About")
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        action(R.drawable.ic_info, "Rayan Browser $version", "Firefox engine ${Engine.major}") { }
        action(R.drawable.ic_shield, "Privacy policy", null) {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, PRIVACY))
            finish()
        }
    }

    private fun textSize(sub: TextView) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(12), dp(24), dp(4))
        val sample = TextView(this)
        sample.text = "This is how text on websites will look."
        sample.setTextColor(textColor)
        val bar = SeekBar(this)
        bar.max = 15
        bar.progress = ((Store.textZoom - 50) / 10).coerceIn(0, 15)
        fun show(z: Int) {
            sample.textSize = 16f * z / 100
        }
        show(Store.textZoom)
        box.addView(sample, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)))
        box.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        val d = AlertDialog.Builder(this)
            .setTitle("Text size: ${Store.textZoom}%")
            .setView(box)
            .setPositiveButton("OK") { _, _ ->
                Store.textZoom = 50 + bar.progress * 10
                sub.text = "${Store.textZoom}%"
                engine()
            }
            .setNegativeButton("Cancel", null)
            .show()
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) {
                val z = 50 + v * 10
                d.setTitle("Text size: $z%")
                show(z)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    // ---------- default browser ----------
    private fun isDefaultBrowser(): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_BROWSER)
        else packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    } catch (e: Exception) {
        false
    }

    private fun askDefault(isDefault: Boolean) {
        try {
            if (!isDefault && Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                    return
                }
            }
            roleLauncher.launch(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (e: Exception) {
            toast("Open the phone's Settings › Apps › Default apps")
        }
    }

    // ---------- clear data ----------
    private fun clearData() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        fun check(text: String, on: Boolean) = CheckBox(this).apply {
            this.text = text
            isChecked = on
            textSize = 15f
            setPadding(dp(6), dp(8), 0, dp(8))
            box.addView(this)
        }
        val history = check("Browsing history", true)
        val searches = check("Recent searches", true)
        val cookies = check("Cookies and site data (signs you out of websites)", true)
        val cache = check("Cached images and files", true)
        val perms = check("Site settings (permissions, desktop sites)", false)
        AlertDialog.Builder(this)
            .setTitle("Clear browsing data")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Clear") { _, _ ->
                val sc = Engine.get(this).storageController
                if (history.isChecked) Store.clearHistory()
                if (searches.isChecked) Store.clearRecentSearches()
                var flags = 0L
                if (cookies.isChecked) flags = flags or StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.SITE_DATA or StorageController.ClearFlags.AUTH_SESSIONS
                if (cache.isChecked) {
                    flags = flags or StorageController.ClearFlags.ALL_CACHES
                    Icons.clear(this)
                }
                if (perms.isChecked) {
                    flags = flags or StorageController.ClearFlags.SITE_SETTINGS or StorageController.ClearFlags.PERMISSIONS
                    Store.desktopSites = emptySet()
                    Store.imageSites = emptySet()
                    Store.popupSites = emptySet()
                    Store.forgetDevices()
                }
                if (flags == 0L) toast("Cleared") else sc.clearData(flags).accept({ toast("Cleared") }, { toast("Some data could not be cleared") })
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
