package com.desk.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.MediaStore
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.Base64
import android.view.ContextMenu
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.webkit.PermissionRequest
import android.webkit.GeolocationPermissions
import android.webkit.WebResourceResponse
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.snackbar.Snackbar
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

class MainActivity : AppCompatActivity() {

    companion object {
        private const val INCOGNITO_PROFILE = "incognito"

        fun nightModeFor(theme: Int): Int = when (theme) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO
            2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
    }

    // ---------- Colors (Chrome light / dark / incognito purple) ----------
    class Palette(
        val frame: Int, val toolbar: Int, val omnibox: Int, val text: Int,
        val icon: Int, val tabSel: Int, val home: Int, val hint: Int, val accent: Int
    )

    private val light = Palette(
        0xFFDEE1E6.toInt(), 0xFFFFFFFF.toInt(), 0xFFF1F3F4.toInt(), 0xFF202124.toInt(),
        0xFF5F6368.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF80868B.toInt(), 0xFF1A73E8.toInt()
    )
    private val dark = Palette(
        0xFF202124.toInt(), 0xFF35363A.toInt(), 0xFF202124.toInt(), 0xFFE8EAED.toInt(),
        0xFFC4C7C5.toInt(), 0xFF35363A.toInt(), 0xFF35363A.toInt(), 0xFF9AA0A6.toInt(), 0xFF8AB4F8.toInt()
    )
    private val incog = Palette(
        0xFF1B0F2E.toInt(), 0xFF2E1A4F.toInt(), 0xFF22123D.toInt(), 0xFFEDE7F6.toInt(),
        0xFFD1C4E9.toInt(), 0xFF2E1A4F.toInt(), 0xFF1B0F2E.toInt(), 0xFFB39DDB.toInt(), 0xFFB388FF.toInt()
    )

    data class Shortcut(val name: String, val url: String, val color: Int, val desktop: Boolean = false)

    private val shortcuts = listOf(
        Shortcut("YouTube", "https://www.youtube.com", 0xFFFF0000.toInt()),
        Shortcut("Facebook", "https://www.facebook.com", 0xFF1877F2.toInt()),
        Shortcut("WhatsApp Web", "https://web.whatsapp.com", 0xFF25D366.toInt(), desktop = true),
        Shortcut("Gmail", "https://mail.google.com", 0xFFEA4335.toInt()),
        Shortcut("Google", "https://www.google.com", 0xFF4285F4.toInt()),
        Shortcut("Instagram", "https://www.instagram.com", 0xFFC13584.toInt()),
        Shortcut("Mi Developer", "https://global.developer.mi.com", 0xFFFF6900.toInt(), desktop = true),
        Shortcut("GitHub", "https://github.com", 0xFF24292F.toInt())
    )

    // ---------- State ----------
    private val tabs = mutableListOf<Tab>()
    private var current: Tab? = null
    private var nextId = 1L
    private var profilesSupported = false

    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    @Volatile private var blobToken: String = ""
    private var pendingStorageAction: (() -> Unit)? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    // ---------- Views ----------
    private lateinit var root: LinearLayout
    private lateinit var tabStrip: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var tabsContainer: LinearLayout
    private lateinit var btnNewTab: ImageButton
    private lateinit var toolbar: LinearLayout
    private lateinit var btnBack: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnReload: ImageButton
    private lateinit var btnHome: ImageButton
    private lateinit var omnibox: LinearLayout
    private lateinit var ivSecure: ImageView
    private lateinit var etAddress: EditText
    private lateinit var btnStar: ImageButton
    private lateinit var tvTabCount: TextView
    private lateinit var btnMenu: ImageButton
    private lateinit var progressBar: ProgressBar
    private lateinit var content: FrameLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var homeView: ScrollView
    private lateinit var ivIncognito: ImageView
    private lateinit var tvHomeTitle: TextView
    private lateinit var tvHomeSub: TextView
    private lateinit var homeSearchBox: LinearLayout
    private lateinit var ivHomeSearch: ImageView
    private lateinit var etHomeSearch: EditText
    private lateinit var shortcutsGrid: LinearLayout
    private lateinit var accountBar: LinearLayout
    private lateinit var tvGmail: TextView
    private lateinit var tvImages: TextView
    private lateinit var tvAvatar: TextView

    // ---------- Activity results ----------
    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val cb = fileCallback ?: return@registerForActivityResult
            fileCallback = null
            var uris: Array<Uri>? = null
            if (res.resultCode == RESULT_OK) {
                val data = res.data
                val clip = data?.clipData
                uris = if (clip != null && clip.itemCount > 0) {
                    Array(clip.itemCount) { clip.getItemAt(it).uri }
                } else {
                    data?.data?.let { arrayOf(it) }
                }
            }
            cb.onReceiveValue(uris)
        }

    /** The phone's own Google account picker (the same accounts Chrome and Gmail use). */
    private val accountLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val email = r.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
            if (email.isNullOrBlank()) return@registerForActivityResult
            Store.accountEmail = email
            applyPalette()
            toast("Signed in as $email")
        }

    private val libraryLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            val url = data?.getStringExtra(LibraryActivity.EXTRA_URL)
            if (res.resultCode == RESULT_OK && !url.isNullOrBlank()) {
                if (data?.getBooleanExtra(LibraryActivity.EXTRA_NEW_TAB, false) == true) {
                    openNewTab(url, current?.incognito == true)
                } else {
                    loadInCurrent(url)
                }
            }
            updateUi()
        }

    private val storagePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingStorageAction
            pendingStorageAction = null
            if (granted) action?.invoke() else toast("Storage permission needed to save files")
        }

    // =====================================================================
    // Lifecycle
    // =====================================================================
    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        AppCompatDelegate.setDefaultNightMode(nightModeFor(Store.theme))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        // the page may go under the camera notch too, so no black band is left at any edge
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (android.os.Build.VERSION.SDK_INT >= 30)
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val stripStart = tabStrip.paddingStart
        val barStart = toolbar.paddingStart
        val barEnd = toolbar.paddingEnd
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            if (Store.fullScreen) {
                // whole screen: only the buttons keep clear of the camera; the page fills every edge
                v.setPadding(0, 0, 0, ime.bottom)
                tabStrip.setPaddingRelative(stripStart + cut.left, 0, cut.right, 0)
                toolbar.setPaddingRelative(barStart + cut.left, 0, barEnd + cut.right, 0)
            } else {
                val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, Math.max(b.bottom, ime.bottom))
                tabStrip.setPaddingRelative(stripStart, 0, 0, 0)
                toolbar.setPaddingRelative(barStart, 0, barEnd, 0)
            }
            WindowInsetsCompat.CONSUMED
        }
        applyFullScreen()

        CookieManager.getInstance().setAcceptCookie(true)
        setupToolbar()
        setupHome()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })

        // Restore last session's tabs (lazy: each loads when opened)
        val saved = Store.savedTabs()
        if (saved.isNotEmpty()) {
            for (u in saved) {
                val t = openNewTab(null, incognito = false, select = false)
                if (u.isNotBlank()) {
                    t.isHome = false
                    t.pendingUrl = u
                    t.url = u
                    t.title = u
                }
            }
            selectTab(tabs[Store.savedTabIndex().coerceIn(0, tabs.size - 1)])
        } else {
            openNewTab(null, incognito = false)
        }
        if (savedInstanceState == null) handleIntent(intent)
        applyOrientationLayout()
        applyPalette()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) {
            val u = i.dataString
            if (!u.isNullOrBlank() && (u.startsWith("http://") || u.startsWith("https://"))) {
                openNewTab(u, incognito = false)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        current?.webView?.onResume()
        applyFullScreen()
        updateUi()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && customView == null) applyFullScreen()
    }

    /** Full screen: status bar and navigation bar hidden; a swipe from the edge shows them for a moment. */
    private fun applyFullScreen() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (Store.fullScreen) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(root)
    }

    override fun onPause() {
        super.onPause()
        current?.webView?.onPause()
        CookieManager.getInstance().flush()
        saveSession()
    }

    override fun onDestroy() {
        for (t in tabs) {
            try {
                (t.webView.parent as? ViewGroup)?.removeView(t.webView)
                t.webView.destroy()
            } catch (_: Exception) {
            }
        }
        tabs.clear()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientationLayout()
        applyPalette()
    }

    private fun saveSession() {
        val normal = tabs.filter { !it.incognito }
        val urls = normal.map { t ->
            if (t.isHome) "" else (t.pendingUrl ?: t.webView.url ?: t.url)
        }
        val idx = normal.indexOf(current).coerceAtLeast(0)
        Store.saveTabs(urls, idx)
    }

    // =====================================================================
    // Views & toolbar
    // =====================================================================
    private fun bindViews() {
        root = findViewById(R.id.root)
        tabStrip = findViewById(R.id.tabStrip)
        tabScroll = findViewById(R.id.tabScroll)
        tabsContainer = findViewById(R.id.tabsContainer)
        btnNewTab = findViewById(R.id.btnNewTab)
        toolbar = findViewById(R.id.toolbar)
        btnBack = findViewById(R.id.btnBack)
        btnForward = findViewById(R.id.btnForward)
        btnReload = findViewById(R.id.btnReload)
        btnHome = findViewById(R.id.btnHome)
        omnibox = findViewById(R.id.omnibox)
        ivSecure = findViewById(R.id.ivSecure)
        etAddress = findViewById(R.id.etAddress)
        btnStar = findViewById(R.id.btnStar)
        tvTabCount = findViewById(R.id.tvTabCount)
        btnMenu = findViewById(R.id.btnMenu)
        progressBar = findViewById(R.id.progressBar)
        content = findViewById(R.id.content)
        webContainer = findViewById(R.id.webContainer)
        homeView = findViewById(R.id.homeView)
        ivIncognito = findViewById(R.id.ivIncognito)
        tvHomeTitle = findViewById(R.id.tvHomeTitle)
        tvHomeSub = findViewById(R.id.tvHomeSub)
        homeSearchBox = findViewById(R.id.homeSearchBox)
        ivHomeSearch = findViewById(R.id.ivHomeSearch)
        etHomeSearch = findViewById(R.id.etHomeSearch)
        shortcutsGrid = findViewById(R.id.shortcutsGrid)
        accountBar = findViewById(R.id.accountBar)
        tvGmail = findViewById(R.id.tvGmail)
        tvImages = findViewById(R.id.tvImages)
        tvAvatar = findViewById(R.id.tvAvatar)
        tvGmail.setOnClickListener { openSecure("https://mail.google.com/mail/") }
        tvImages.setOnClickListener { loadInCurrent("https://images.google.com/") }
        tvAvatar.setOnClickListener { accountClicked(it) }
    }

    private fun setupToolbar() {
        btnNewTab.setOnClickListener { openNewTab(null, current?.incognito == true) }
        btnBack.setOnClickListener { goBack() }
        btnForward.setOnClickListener { current?.webView?.let { if (it.canGoForward()) it.goForward() } }
        btnReload.setOnClickListener {
            val t = current ?: return@setOnClickListener
            if (t.isHome) return@setOnClickListener
            if (t.loading) t.webView.stopLoading() else t.webView.reload()
        }
        btnHome.setOnClickListener { current?.let { showHome(it) } }
        btnStar.setOnClickListener { toggleBookmark() }
        btnMenu.setOnClickListener { showMenu() }
        tvTabCount.setOnClickListener { showTabSwitcher() }

        etAddress.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enter) {
                loadInCurrent(etAddress.text.toString())
                true
            } else false
        }
        etAddress.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) updateUi()
        }
    }

    private fun setupHome() {
        etHomeSearch.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enter) {
                val q = etHomeSearch.text.toString()
                etHomeSearch.setText("")
                loadInCurrent(q)
                true
            } else false
        }
    }

    private fun applyOrientationLayout() {
        val cfg = resources.configuration
        val wide = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE || cfg.screenWidthDp >= 600
        btnForward.isVisible = wide
        btnHome.isVisible = wide
    }

    private fun applyOrientation() {
        requestedOrientation = if (current?.desktop == true && Store.autoLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // =====================================================================
    // Tabs
    // =====================================================================
    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(incognito: Boolean): WebView {
        val wv = WebView(this)
        // Incognito tabs get their own cookie/storage profile when the phone's WebView supports it.
        if (incognito) profilesSupported = setIncognitoProfile(wv)
        wv.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        return wv
    }

    private fun openNewTab(url: String?, incognito: Boolean, select: Boolean = true, blank: Boolean = false): Tab {
        val wv = createWebView(incognito)
        val t = Tab(nextId++, incognito, wv)
        t.desktop = Store.forceDesktop
        wire(t)
        val cur = current
        val idx = if (cur != null && url != null) tabs.indexOf(cur) + 1 else tabs.size
        tabs.add(idx.coerceIn(0, tabs.size), t)
        if (url != null) {
            t.isHome = false
            t.url = prepare(t, UrlUtil.toUrl(url))
            wv.loadUrl(t.url)
        } else if (blank) {
            t.isHome = false
        }
        if (select) selectTab(t) else renderTabs()
        return t
    }

    private fun selectTab(t: Tab) {
        val prev = current
        current = t
        if (prev != null && prev !== t) prev.webView.onPause()
        webContainer.removeAllViews()
        (t.webView.parent as? ViewGroup)?.removeView(t.webView)
        webContainer.addView(t.webView)
        t.webView.onResume()
        t.pendingUrl?.let {
            t.pendingUrl = null
            t.webView.loadUrl(prepare(t, it))
        }
        if (etAddress.hasFocus()) etAddress.clearFocus()
        applyOrientation()
        applyPalette()
    }

    private val closedTabs = ArrayDeque<String>()

    private fun closeTab(t: Tab) {
        val idx = tabs.indexOf(t)
        if (idx < 0) return
        if (!t.incognito && !t.isHome && t.url.startsWith("http")) {
            closedTabs.addLast(t.url)
            if (closedTabs.size > 20) closedTabs.removeFirst()
        }
        tabs.removeAt(idx)
        try {
            t.scriptHandler?.remove()
            (t.webView.parent as? ViewGroup)?.removeView(t.webView)
            t.webView.stopLoading()
            t.webView.destroy()
        } catch (_: Exception) {
        }
        if (t.incognito && tabs.none { it.incognito }) wipeIncognito()
        if (tabs.isEmpty()) {
            current = null
            openNewTab(null, incognito = false)
            return
        }
        if (current === t) {
            current = null
            selectTab(tabs[idx.coerceAtMost(tabs.size - 1)])
        } else {
            renderTabs()
        }
    }

    private fun showTabSwitcher() {
        val titles = tabs.map { t ->
            val name = tabTitle(t)
            (if (t.incognito) "🕶 " else "") + (if (t === current) "● " else "") + name
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("${tabs.size} tabs")
            .setItems(titles) { _, which -> tabs.getOrNull(which)?.let { selectTab(it) } }
            .setPositiveButton("New tab") { _, _ -> openNewTab(null, false) }
            .setNeutralButton("Close current") { _, _ -> current?.let { closeTab(it) } }
            .show()
    }

    private fun tabTitle(t: Tab): String = when {
        t.isHome -> if (t.incognito) "Incognito tab" else "New Tab"
        t.title.isNotBlank() -> t.title
        else -> t.url
    }

    private fun renderTabs() {
        val p = palette()
        tabsContainer.removeAllViews()
        var selectedView: View? = null
        val r = dp(10f)
        for (t in tabs) {
            val v = layoutInflater.inflate(R.layout.item_tab, tabsContainer, false)
            val icon = v.findViewById<ImageView>(R.id.ivTabIcon)
            val title = v.findViewById<TextView>(R.id.tvTabTitle)
            val close = v.findViewById<ImageButton>(R.id.btnTabClose)
            title.text = tabTitle(t)
            val selected = t === current
            val bmp = t.icon
            if (bmp != null && !t.isHome) {
                icon.setImageBitmap(bmp)
                icon.imageTintList = null
            } else {
                icon.setImageResource(if (t.incognito) R.drawable.ic_incognito else R.drawable.ic_public)
                icon.imageTintList = ColorStateList.valueOf(if (t.incognito) incog.accent else p.icon)
            }
            title.setTextColor(if (selected) p.text else withAlpha(p.text, 0.7f))
            close.imageTintList = ColorStateList.valueOf(p.icon)
            v.background = if (selected) {
                GradientDrawable().apply {
                    setColor(if (t.incognito) incog.toolbar else p.tabSel)
                    cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                }
            } else null
            v.setOnClickListener { selectTab(t) }
            close.setOnClickListener { closeTab(t) }
            tabsContainer.addView(v)
            if (selected) selectedView = v
        }
        tvTabCount.text = if (tabs.size > 99) ":)" else tabs.size.toString()
        selectedView?.let { sv -> tabScroll.post { tabScroll.smoothScrollTo((sv.left - dp(40)).coerceAtLeast(0), 0) } }
    }

    // =====================================================================
    // WebView setup
    // =====================================================================
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun wire(t: Tab) {
        val wv = t.webView
        applySettings(t)
        applyDesktopScript(t)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        wv.webViewClient = Client(t)
        wv.webChromeClient = Chrome(t)
        wv.addJavascriptInterface(BlobBridge(), "DeskBlob")
        wv.addJavascriptInterface(VideoBridge(t), "ClipVideo")
        wv.setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
            startDownload(url, userAgent, contentDisposition, mimetype, t)
        }
        wv.setOnCreateContextMenuListener { menu, _, _ -> buildContextMenu(menu, t) }
        if (t.incognito) wv.setBackgroundColor(incog.frame)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applySettings(t: Tab) {
        val s = t.webView.settings
        s.javaScriptEnabled = Store.javaScript
        s.domStorageEnabled = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = t.desktop
        s.mediaPlaybackRequiresUserGesture = false
        s.allowFileAccess = false
        s.allowContentAccess = true
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.textZoom = Store.textZoom
        s.userAgentString = if (t.desktop) desktopUa() else null   // null = the phone's own browser user agent
        s.setGeolocationEnabled(true)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, Store.pageDark)
        }
        // The Sec-CH-UA-Mobile / Platform headers must say "Windows, not mobile" too, or sites still see a phone
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            try {
                if (t.phoneMetadata == null) t.phoneMetadata = WebSettingsCompat.getUserAgentMetadata(s)
                val phone = t.phoneMetadata as? androidx.webkit.UserAgentMetadata
                if (t.desktop) WebSettingsCompat.setUserAgentMetadata(s, DesktopSpoof.metadata(chromeMajor))
                else if (phone != null) WebSettingsCompat.setUserAgentMetadata(s, phone)
            } catch (_: Throwable) {
            }
        }
        if (t.incognito) s.cacheMode = WebSettings.LOAD_NO_CACHE
        // Don't tell websites which app is browsing (removes X-Requested-With header)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
        }
    }

    /** Chrome version of the phone's WebView, so the desktop user agent is never an old (unsafe-looking) browser. */
    private val chromeMajor: String by lazy {
        try {
            Regex("Chrome/(\\d+)").find(WebSettings.getDefaultUserAgent(this))?.groupValues?.get(1) ?: "131"
        } catch (e: Exception) {
            "131"
        }
    }

    private fun desktopUa() =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeMajor.0.0.0 Safari/537.36"

    private val desktopScript: String by lazy { DesktopSpoof.script(chromeMajor) }

    /** Adds / removes the desktop spoof script that runs before every page's own scripts. */
    private fun applyDesktopScript(t: Tab) {
        try {
            t.scriptHandler?.remove()
        } catch (_: Exception) {
        }
        t.scriptHandler = null
        if (t.desktop && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            t.scriptHandler = WebViewCompat.addDocumentStartJavaScript(t.webView, desktopScript, setOf("*"))
        }
    }

    private fun setDesktop(t: Tab, on: Boolean, reload: Boolean = true) {
        t.desktop = on
        applySettings(t)
        applyDesktopScript(t)
        if (t === current) applyOrientation()
        if (reload && !t.isHome) {
            if (t.pendingUrl == null) t.webView.reload()
        }
    }

    private fun setForceDesktop(on: Boolean) {
        Store.forceDesktop = on
        for (t in tabs) setDesktop(t, on, reload = t === current)
        toast(if (on) "Force Desktop Mode ON (all tabs)" else "Force Desktop Mode OFF")
    }

    // ---------- Incognito profile (separate cookies) ----------
    private fun setIncognitoProfile(wv: WebView): Boolean = try {
        if (!WebViewFeature.isFeatureSupported("MULTI_PROFILE")) {
            false
        } else {
            val storeCls = Class.forName("androidx.webkit.ProfileStore")
            val store = storeCls.getMethod("getInstance").invoke(null)
            storeCls.getMethod("getOrCreateProfile", String::class.java).invoke(store, INCOGNITO_PROFILE)
            WebViewCompat::class.java
                .getMethod("setProfile", WebView::class.java, String::class.java)
                .invoke(null, wv, INCOGNITO_PROFILE)
            true
        }
    } catch (e: Throwable) {
        false
    }

    private fun wipeIncognito() {
        try {
            val storeCls = Class.forName("androidx.webkit.ProfileStore")
            val store = storeCls.getMethod("getInstance").invoke(null)
            val profile = storeCls.getMethod("getProfile", String::class.java).invoke(store, INCOGNITO_PROFILE) ?: return
            val profileCls = Class.forName("androidx.webkit.Profile")
            (profileCls.getMethod("getCookieManager").invoke(profile) as? CookieManager)?.removeAllCookies(null)
            (profileCls.getMethod("getWebStorage").invoke(profile) as? WebStorage)?.deleteAllData()
        } catch (_: Throwable) {
        }
    }

    // =====================================================================
    // WebViewClient
    // =====================================================================
    inner class Client(private val tab: Tab) : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            if ((scheme == "http" || scheme == "https") && request.isForMainFrame) {
                return fixPage(tab, view, uri.toString())
            }
            if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "data" ||
                scheme == "blob" || scheme == "javascript"
            ) return false
            return openExternal(uri.toString())
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (url != null && fixPage(tab, view, url, started = true)) return
            synchronized(tab.media) { tab.media.clear() }
            tab.loading = true
            tab.progress = 5
            if (url != null) tab.url = url
            tab.isHome = false
            if (favicon != null) tab.icon = favicon
            // Fallback when the phone's WebView can't run document-start scripts
            if (tab.desktop && tab.scriptHandler == null) view?.evaluateJavascript(desktopScript, null)
            if (tab === current) updateUi()
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            tab.loading = false
            tab.progress = 100
            if (url != null) tab.url = url
            if (tab.desktop) view?.evaluateJavascript(desktopScript, null)
            // download button on the page's videos (not on YouTube)
            if (Store.videoButton && url != null && !VideoGrab.blocked(url)) view?.evaluateJavascript(VideoGrab.BUTTON_JS, null)
            if (tab === current) updateUi()
            renderTabs()
        }

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val u = request?.url?.toString()
            if (u != null && VideoGrab.isMedia(u)) synchronized(tab.media) {
                if (!tab.media.contains(u)) {
                    tab.media.add(u)
                    if (tab.media.size > 40) tab.media.removeAt(0)
                }
            }
            return null
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            // single-page sites change the address without loading a new page
            if (url != null && DesktopSites.realPage(url) != null && fixPage(tab, view, url)) return
            if (url != null) {
                tab.url = url
                if (!tab.incognito && !isReload && (url.startsWith("http://") || url.startsWith("https://"))) {
                    Store.addHistory(view?.title ?: "", url)
                }
            }
            if (tab === current) updateUi()
        }
    }

    // =====================================================================
    // WebChromeClient (progress, title, file upload, new windows, fullscreen video)
    // =====================================================================
    inner class Chrome(private val tab: Tab) : WebChromeClient() {

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            tab.progress = newProgress
            if (newProgress >= 100) tab.loading = false
            if (tab === current) updateProgress()
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (!title.isNullOrBlank()) {
                tab.title = title
                if (!tab.incognito) Store.updateHistoryTitle(tab.url, title)
            }
            renderTabs()
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            runOnUiThread { askSitePermission(request) }
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest?) {
            if (pendingSiteRequest === request) pendingSiteRequest = null
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
            runOnUiThread { askLocation(origin, callback) }
        }

        override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
            tab.icon = icon
            renderTabs()
        }

        // ---- FILE UPLOAD (APK / image / any file) ----
        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: WebChromeClient.FileChooserParams?
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = filePathCallback

            val multiple = fileChooserParams?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
            val accept = fileChooserParams?.acceptTypes
                ?.flatMap { it.split(',') }
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            // Only restrict when every accept type is a real MIME type (".apk" style extensions -> allow all files)
            val onlyMimes = accept.isNotEmpty() && accept.all { it.contains('/') }

            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                if (onlyMimes) putExtra(Intent.EXTRA_MIME_TYPES, accept.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            }
            return try {
                fileChooserLauncher.launch(Intent.createChooser(intent, "Choose file"))
                true
            } catch (e: Exception) {
                fileCallback = null
                toast("No file picker found")
                false
            }
        }

        // target=_blank / window.open -> new tab
        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
            if (resultMsg == null) return false
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            val nt = openNewTab(null, tab.incognito, select = true, blank = true)
            transport.webView = nt.webView
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView?) {
            tabs.firstOrNull { it.webView === window }?.let { closeTab(it) }
        }

        override fun onShowCustomView(view: View?, callback: WebChromeClient.CustomViewCallback?) {
            if (view == null) return
            if (customView != null) {
                callback?.onCustomViewHidden()
                return
            }
            customView = view
            customCallback = callback
            view.setBackgroundColor(Color.BLACK)
            (window.decorView as FrameLayout).addView(
                view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            WindowCompat.getInsetsController(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        }

        override fun onHideCustomView() {
            hideCustomView()
        }
    }

    private fun hideCustomView() {
        val v = customView ?: return
        (window.decorView as FrameLayout).removeView(v)
        customView = null
        applyFullScreen()
        customCallback?.onCustomViewHidden()
        customCallback = null
        applyOrientation()
    }

    // =====================================================================
    // Navigation
    // =====================================================================
    /** Desktop Mode on for computer-only sites, and the real page instead of a "use your computer" page. */
    private fun prepare(t: Tab, url: String): String {
        val real = DesktopSites.realPage(url) ?: url
        if (DesktopSites.needs(real) && !t.desktop) setDesktop(t, true, reload = false)
        return real
    }

    /**
     * Called for every page the tab goes to. Returns true when it sent the tab somewhere else.
     * A site that sends us back to its "use your computer" page within a few seconds is not sent again (no loop).
     */
    private fun fixPage(t: Tab, view: WebView?, url: String, started: Boolean = false): Boolean {
        if (isGoogleSignIn(url)) {
            // Google does not allow its sign-in inside an app's WebView; it opens in a secure Chrome tab
            openSecure(url)
            if (started) {
                val wv = view ?: t.webView
                wv.stopLoading()
                if (wv.canGoBack()) wv.goBack() else showHome(t)
            }
            return true
        }
        val real = DesktopSites.realPage(url)
        val wantDesktop = DesktopSites.needs(url) && !t.desktop
        if (real == null && !wantDesktop) return false
        val now = System.currentTimeMillis()
        if (now - t.lastFix < 8000) {
            if (real != null) toast("This site still thinks this is a phone. Turn on Desktop site in the menu and reload.")
            return false
        }
        t.lastFix = now
        val go = prepare(t, url)
        t.url = go
        (view ?: t.webView).loadUrl(go)
        return true
    }

    private fun isGoogleSignIn(url: String): Boolean {
        val host = try { Uri.parse(url).host?.lowercase() } catch (e: Exception) { null } ?: return false
        return host == "accounts.google.com"
    }

    /** Opens a page in a Chrome Custom Tab (Chrome's own secure page, already signed in to Google). */
    private fun openSecure(url: String) {
        val chrome = listOf("com.android.chrome", "com.chrome.beta", "com.google.android.apps.chrome")
            .firstOrNull { try { packageManager.getPackageInfo(it, 0); true } catch (e: Exception) { false } }
            ?: androidx.browser.customtabs.CustomTabsClient.getPackageName(this, null)
        if (chrome == null || chrome == packageName) {
            toast("Install Chrome to sign in to Google")
            return
        }
        val tabIntent = androidx.browser.customtabs.CustomTabsIntent.Builder().setShowTitle(true).build()
        tabIntent.intent.setPackage(chrome)
        try {
            tabIntent.launchUrl(this, Uri.parse(url))
        } catch (e: Exception) {
            toast("Could not open Chrome")
        }
    }

    private fun loadInCurrent(input: String) {
        val typed = UrlUtil.toUrl(input)
        if (typed.isEmpty()) return
        if (isGoogleSignIn(typed)) {
            openSecure(typed)
            return
        }
        val t = current ?: openNewTab(null, false)
        val url = prepare(t, typed)
        t.isHome = false
        t.pendingUrl = null
        t.url = url
        t.webView.loadUrl(url)
        hideKeyboard()
        etAddress.clearFocus()
        updateUi()
        renderTabs()
    }

    private fun showHome(t: Tab) {
        t.webView.stopLoading()
        t.isHome = true
        t.loading = false
        t.pendingUrl = null
        updateUi()
        renderTabs()
    }

    private fun goBack() {
        val t = current ?: return
        if (t.isHome) {
            if (t.webView.url != null) {
                t.isHome = false
                updateUi()
                renderTabs()
            }
            return
        }
        if (t.webView.canGoBack()) t.webView.goBack() else showHome(t)
    }

    private fun handleBack() {
        if (customView != null) {
            hideCustomView(); return
        }
        if (etAddress.hasFocus()) {
            etAddress.clearFocus(); hideKeyboard(); return
        }
        val t = current
        if (t == null) {
            finish(); return
        }
        if (!t.isHome && t.webView.canGoBack()) {
            t.webView.goBack(); return
        }
        if (!t.isHome) {
            showHome(t); return
        }
        if (tabs.size > 1) {
            closeTab(t); return
        }
        finish()
    }

    private fun openExternal(url: String): Boolean {
        try {
            val intent = if (url.startsWith("intent:")) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            try {
                startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                val fallback = intent.getStringExtra("browser_fallback_url")
                if (!fallback.isNullOrBlank()) {
                    current?.webView?.loadUrl(fallback)
                } else {
                    val pkg = intent.`package`
                    if (pkg != null) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
                        } catch (_: Exception) {
                            toast("No app can open this link")
                        }
                    } else toast("No app can open this link")
                }
            }
        } catch (_: Exception) {
            toast("Can't open this link")
        }
        return true
    }

    // =====================================================================
    // UI update + theme
    // =====================================================================
    private fun isDark(): Boolean = when (Store.theme) {
        1 -> false
        2 -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    private fun palette(): Palette = when {
        current?.incognito == true -> incog
        isDark() -> dark
        else -> light
    }

    private fun applyPalette() {
        val p = palette()
        root.setBackgroundColor(p.frame)
        tabStrip.setBackgroundColor(p.frame)
        toolbar.setBackgroundColor(p.toolbar)
        omnibox.background = rounded(p.omnibox, dp(20f))
        etAddress.setTextColor(p.text)
        etAddress.setHintTextColor(p.hint)
        val tint = ColorStateList.valueOf(p.icon)
        for (b in listOf(btnBack, btnForward, btnReload, btnHome, btnMenu, btnNewTab)) b.imageTintList = tint
        ivSecure.imageTintList = tint
        tvTabCount.setTextColor(p.icon)
        tvTabCount.background = GradientDrawable().apply {
            setStroke(dp(2), p.icon)
            cornerRadius = dp(5f)
        }
        progressBar.progressTintList = ColorStateList.valueOf(p.accent)

        // Home / New Tab page
        homeView.setBackgroundColor(p.home)
        homeSearchBox.background = rounded(p.omnibox, dp(24f)).apply {
            if (p === light) setStroke(dp(1), 0xFFDADCE0.toInt())
        }
        etHomeSearch.setTextColor(p.text)
        etHomeSearch.setHintTextColor(p.hint)
        ivHomeSearch.imageTintList = ColorStateList.valueOf(p.hint)
        val inc = current?.incognito == true
        accountBar.isVisible = !inc
        showAccount(p)
        ivIncognito.isVisible = inc
        ivIncognito.imageTintList = ColorStateList.valueOf(p.accent)
        tvHomeSub.isVisible = inc
        tvHomeSub.setTextColor(p.hint)
        if (inc) {
            tvHomeTitle.text = "You've gone Incognito"
            tvHomeTitle.textSize = 26f
            tvHomeTitle.setTextColor(p.text)
            tvHomeTitle.setTypeface(null, Typeface.NORMAL)
            tvHomeSub.text = if (profilesSupported) {
                "History is not saved. Cookies and site data of Incognito tabs are kept separate and deleted when you close all Incognito tabs. Downloads stay in your Downloads folder."
            } else {
                "History is not saved and pages are not cached. Note: your phone's WebView doesn't support separate cookies, so sign-ins are shared with normal tabs. Downloads stay in your Downloads folder."
            }
        } else {
            tvHomeTitle.textSize = 46f
            tvHomeTitle.setTypeface(null, Typeface.NORMAL)
            tvHomeTitle.text = googleLogo(p === light)
        }
        buildShortcuts(p)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = p === light
            isAppearanceLightNavigationBars = p === light
        }
        renderTabs()
        updateUi()
    }

    // =====================================================================
    // Google account
    // =====================================================================
    private fun showAccount(p: Palette) {
        tvGmail.setTextColor(p.text)
        tvImages.setTextColor(p.text)
        val email = Store.accountEmail
        if (email.isBlank()) {
            tvAvatar.text = "Sign in"
            tvAvatar.textSize = 14f
            tvAvatar.setPadding(dp(16), 0, dp(16), 0)
            tvAvatar.background = rounded(0xFF1A73E8.toInt(), dp(18f))
        } else {
            tvAvatar.text = email.take(1).uppercase()
            tvAvatar.textSize = 16f
            tvAvatar.setPadding(0, 0, 0, 0)
            val colors = intArrayOf(0xFF1A73E8.toInt(), 0xFFD93025.toInt(), 0xFF188038.toInt(), 0xFFE37400.toInt(),
                0xFF9334E6.toInt(), 0xFF007B83.toInt(), 0xFFC5221F.toInt(), 0xFF5F6368.toInt())
            tvAvatar.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colors[Math.abs(email.lowercase().hashCode()) % colors.size])
                setStroke(dp(2), p.home)
            }
        }
    }

    private fun chooseAccount() {
        val chosen = Store.accountEmail.takeIf { it.isNotBlank() }?.let { android.accounts.Account(it, "com.google") }
        val i = android.accounts.AccountManager.newChooseAccountIntent(
            chosen, null, arrayOf("com.google"), null, null, null, null
        )
        try {
            accountLauncher.launch(i)
        } catch (e: ActivityNotFoundException) {
            openSecure("https://accounts.google.com/ServiceLogin")
        }
    }

    private fun accountClicked(anchor: View) {
        val email = Store.accountEmail
        if (email.isBlank()) {
            chooseAccount()
            return
        }
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 0, 0, email).isEnabled = false
        m.menu.add(0, 1, 1, "Gmail")
        m.menu.add(0, 2, 2, "Open Gmail app")
        m.menu.add(0, 3, 3, "Manage your Google Account")
        m.menu.add(0, 4, 4, "YouTube")
        m.menu.add(0, 5, 5, "Switch account")
        m.menu.add(0, 6, 6, "Sign out")
        m.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> openSecure("https://mail.google.com/mail/")
                2 -> {
                    val gmail = packageManager.getLaunchIntentForPackage("com.google.android.gm")
                    if (gmail != null) startActivity(gmail) else toast("Gmail app is not installed")
                }
                3 -> openSecure("https://myaccount.google.com/")
                4 -> loadInCurrent("https://m.youtube.com/")
                5 -> chooseAccount()
                6 -> {
                    Store.accountEmail = ""
                    applyPalette()
                    toast("Signed out of ClipVerse Browser")
                }
            }
            true
        }
        m.show()
    }

    private fun googleLogo(lightMode: Boolean): CharSequence {
        val s = SpannableString("Google")
        val colors = if (lightMode) {
            intArrayOf(0xFF4285F4.toInt(), 0xFFEA4335.toInt(), 0xFFFBBC05.toInt(), 0xFF4285F4.toInt(), 0xFF34A853.toInt(), 0xFFEA4335.toInt())
        } else {
            IntArray(6) { 0xFFE8EAED.toInt() }
        }
        for (i in 0 until 6) s.setSpan(ForegroundColorSpan(colors[i]), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    private fun buildShortcuts(p: Palette) {
        shortcutsGrid.removeAllViews()
        val perRow = 4
        var row: LinearLayout? = null
        shortcuts.forEachIndexed { i, s ->
            if (i % perRow == 0) {
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    weightSum = perRow.toFloat()
                }
                shortcutsGrid.addView(
                    r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                row = r
            }
            val v = layoutInflater.inflate(R.layout.item_shortcut, row, false)
            val ic = v.findViewById<TextView>(R.id.tvIcon)
            val label = v.findViewById<TextView>(R.id.tvLabel)
            ic.text = s.name.take(1)
            ic.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(s.color)
            }
            label.text = s.name
            label.setTextColor(p.text)
            v.setOnClickListener {
                val t = current ?: return@setOnClickListener
                if (s.desktop && !t.desktop) setDesktop(t, true, reload = false)
                loadInCurrent(s.url)
            }
            row?.addView(v)
        }
    }

    private fun updateUi() {
        val t = current ?: return
        val p = palette()
        homeView.isVisible = t.isHome
        webContainer.isVisible = !t.isHome
        if (!etAddress.hasFocus()) {
            etAddress.setText(if (t.isHome) "" else (t.pendingUrl ?: t.url))
        }
        ivSecure.isVisible = !t.isHome && t.url.startsWith("https://")
        val canBack = !t.isHome || t.webView.url != null
        btnBack.isEnabled = canBack
        btnBack.alpha = if (canBack) 1f else 0.4f
        val canFwd = t.webView.canGoForward()
        btnForward.isEnabled = canFwd
        btnForward.alpha = if (canFwd) 1f else 0.4f
        btnReload.setImageResource(if (t.loading && !t.isHome) R.drawable.ic_close else R.drawable.ic_refresh)
        btnReload.imageTintList = ColorStateList.valueOf(p.icon)
        val marked = !t.isHome && Store.isBookmarked(t.url)
        btnStar.setImageResource(if (marked) R.drawable.ic_star else R.drawable.ic_star_border)
        btnStar.imageTintList = ColorStateList.valueOf(if (marked) p.accent else p.icon)
        btnStar.isVisible = !t.isHome
        updateProgress()
    }

    private fun updateProgress() {
        val t = current ?: return
        val show = t.loading && !t.isHome && t.progress < 100
        progressBar.isVisible = show
        if (show) progressBar.progress = t.progress.coerceAtLeast(5)
    }

    // =====================================================================
    // Menu
    // =====================================================================
    private fun showMenu() {
        val t = current
        val pm = PopupMenu(this, btnMenu)
        pm.menuInflater.inflate(R.menu.menu_main, pm.menu)
        val m = pm.menu
        m.findItem(R.id.action_desktop).isChecked = t?.desktop == true
        m.findItem(R.id.action_force_desktop).isChecked = Store.forceDesktop
        m.findItem(R.id.action_auto_landscape).isChecked = Store.autoLandscape
        m.findItem(R.id.action_bookmark_page).isChecked = t != null && !t.isHome && Store.isBookmarked(t.url)
        m.findItem(R.id.action_bookmark_page).isVisible = t != null && !t.isHome
        m.findItem(R.id.action_forward).isVisible = !btnForward.isVisible
        m.findItem(R.id.action_forward).isEnabled = t?.webView?.canGoForward() == true
        m.findItem(R.id.action_home).isVisible = !btnHome.isVisible
        m.findItem(R.id.action_page_dark).isChecked = Store.pageDark
        m.findItem(R.id.action_reopen).isVisible = closedTabs.isNotEmpty()
        val onPage = t != null && !t.isHome
        for (id in listOf(R.id.action_find, R.id.action_translate, R.id.action_reader, R.id.action_print, R.id.action_add_home, R.id.action_videos)) {
            m.findItem(id).isVisible = onPage
        }
        pm.setOnMenuItemClickListener { item ->
            onMenu(item.itemId)
            true
        }
        pm.show()
    }

    private fun onMenu(id: Int) {
        val t = current
        when (id) {
            R.id.action_new_tab -> openNewTab(null, false)
            R.id.action_new_incognito -> openNewTab(null, true)
            R.id.action_forward -> t?.webView?.let { if (it.canGoForward()) it.goForward() }
            R.id.action_home -> t?.let { showHome(it) }
            R.id.action_bookmark_page -> toggleBookmark()
            R.id.action_bookmarks -> openLibrary(LibraryActivity.MODE_BOOKMARKS)
            R.id.action_history -> openLibrary(LibraryActivity.MODE_HISTORY)
            R.id.action_downloads -> openLibrary(LibraryActivity.MODE_DOWNLOADS)
            R.id.action_desktop -> t?.let {
                setDesktop(it, !it.desktop)
                toast(if (it.desktop) "Desktop site ON" else "Desktop site OFF")
            }
            R.id.action_force_desktop -> setForceDesktop(!Store.forceDesktop)
            R.id.action_auto_landscape -> {
                Store.autoLandscape = !Store.autoLandscape
                applyOrientation()
            }
            R.id.action_zoom_in -> t?.webView?.zoomIn()
            R.id.action_zoom_out -> t?.webView?.zoomOut()
            R.id.action_share -> sharePage(null)
            R.id.action_share_whatsapp -> sharePage("com.whatsapp")
            R.id.action_find -> showFindBar()
            R.id.action_translate -> translatePage()
            R.id.action_reader -> readingMode()
            R.id.action_print -> printPage()
            R.id.action_add_home -> addToHomeScreen()
            R.id.action_reopen -> reopenTab()
            R.id.action_videos -> t?.let { showVideos(it, null) }
            R.id.action_page_dark -> {
                Store.pageDark = !Store.pageDark
                for (x in tabs) applySettings(x)
                toast(if (Store.pageDark) "Dark websites ON (works when the browser theme is dark)" else "Dark websites OFF")
            }
            R.id.action_settings -> showSettings()
            R.id.action_exit -> finishAndRemoveTask()
        }
    }

    private fun openLibrary(mode: String) {
        libraryLauncher.launch(Intent(this, LibraryActivity::class.java).putExtra(LibraryActivity.EXTRA_MODE, mode))
    }

    private fun toggleBookmark() {
        val t = current ?: return
        if (t.isHome) return
        val url = t.webView.url ?: t.url
        if (url.isBlank()) return
        val added = Store.toggleBookmark(t.title.ifBlank { url }, url)
        toast(if (added) "Bookmarked" else "Bookmark removed")
        updateUi()
    }

    private fun sharePage(pkg: String?) {
        val t = current
        if (t == null || t.isHome) {
            toast("Open a page first"); return
        }
        val url = t.webView.url ?: t.url
        val text = if (t.title.isNotBlank() && t.title != url) "${t.title}\n$url" else url
        shareText(text, t.title, pkg)
    }

    private fun shareText(text: String, subject: String, pkg: String?) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        if (pkg != null) {
            for (p in listOf(pkg, "com.whatsapp.w4b")) {
                try {
                    startActivity(Intent(i).setPackage(p))
                    return
                } catch (_: ActivityNotFoundException) {
                }
            }
            toast("WhatsApp not installed")
        }
        startActivity(Intent.createChooser(i, "Share link"))
    }

    // =====================================================================
    // Settings
    // =====================================================================
    private fun showSettings() {
        val v = layoutInflater.inflate(R.layout.dialog_settings, null)
        val swJs = v.findViewById<SwitchCompat>(R.id.swJs)
        val swForce = v.findViewById<SwitchCompat>(R.id.swForceDesktop)
        val swLand = v.findViewById<SwitchCompat>(R.id.swAutoLandscape)
        val swFull = v.findViewById<SwitchCompat>(R.id.swFullScreen)
        swFull.isChecked = Store.fullScreen
        val swVideo = v.findViewById<SwitchCompat>(R.id.swVideoButton)
        swVideo.isChecked = Store.videoButton
        val tvText = v.findViewById<TextView>(R.id.tvTextSize)
        val sbText = v.findViewById<SeekBar>(R.id.sbTextSize)
        val rg = v.findViewById<RadioGroup>(R.id.rgTheme)

        swJs.isChecked = Store.javaScript
        swForce.isChecked = Store.forceDesktop
        swLand.isChecked = Store.autoLandscape
        sbText.progress = ((Store.textZoom - 50) / 10).coerceIn(0, 15)
        tvText.text = "Text size: ${Store.textZoom}%"
        sbText.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val z = 50 + progress * 10
                tvText.text = "Text size: $z%"
                Store.textZoom = z
                for (t in tabs) t.webView.settings.textZoom = z
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        rg.check(
            when (Store.theme) {
                1 -> R.id.rbLight
                2 -> R.id.rbDark
                else -> R.id.rbSystem
            }
        )

        v.findViewById<View>(R.id.btnClearCache).setOnClickListener {
            clearCache(); toast("Cache cleared")
        }
        v.findViewById<View>(R.id.btnClearCookies).setOnClickListener {
            clearCookies(); toast("Cookies and site data cleared")
        }
        v.findViewById<View>(R.id.btnClearHistory).setOnClickListener {
            Store.clearHistory()
            for (t in tabs) t.webView.clearHistory()
            toast("History deleted")
        }
        v.findViewById<View>(R.id.btnClearAll).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear all browsing data?")
                .setMessage("History, cache, cookies and site data will be deleted. You will be signed out of websites. Bookmarks and downloaded files are kept.")
                .setPositiveButton("Clear") { _, _ ->
                    Store.clearHistory()
                    for (t in tabs) t.webView.clearHistory()
                    clearCache()
                    clearCookies()
                    toast("All browsing data cleared")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(v)
            .setPositiveButton("Done") { _, _ ->
                if (swJs.isChecked != Store.javaScript) {
                    Store.javaScript = swJs.isChecked
                    for (t in tabs) t.webView.settings.javaScriptEnabled = Store.javaScript
                    current?.let { if (!it.isHome) it.webView.reload() }
                }
                if (swForce.isChecked != Store.forceDesktop) setForceDesktop(swForce.isChecked)
                Store.videoButton = swVideo.isChecked
                if (swFull.isChecked != Store.fullScreen) {
                    Store.fullScreen = swFull.isChecked
                    applyFullScreen()
                }
                if (swLand.isChecked != Store.autoLandscape) {
                    Store.autoLandscape = swLand.isChecked
                    applyOrientation()
                }
                val theme = when (rg.checkedRadioButtonId) {
                    R.id.rbLight -> 1
                    R.id.rbDark -> 2
                    else -> 0
                }
                if (theme != Store.theme) {
                    Store.theme = theme
                    AppCompatDelegate.setDefaultNightMode(nightModeFor(theme))
                    applyPalette()
                }
            }
            .show()
    }

    private fun clearCache() {
        for (t in tabs) t.webView.clearCache(true)
    }

    private fun clearCookies() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        wipeIncognito()
    }

    // =====================================================================
    // Long press menu
    // =====================================================================
    private fun buildContextMenu(menu: ContextMenu, tab: Tab) {
        val hit = tab.webView.hitTestResult
        val extra = hit.extra ?: return
        when (hit.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> addLinkItems(menu, extra, tab)
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val msg = Handler(Looper.getMainLooper()).obtainMessage()
                tab.webView.requestFocusNodeHref(msg)
                val href = msg.data.getString("url")
                if (!href.isNullOrBlank()) addLinkItems(menu, href, tab)
                addImageItems(menu, extra, tab, header = href.isNullOrBlank())
            }
            WebView.HitTestResult.IMAGE_TYPE -> addImageItems(menu, extra, tab, header = true)
        }
    }

    private fun ContextMenu.item(title: String, action: () -> Unit) {
        add(title).setOnMenuItemClickListener {
            action()
            true
        }
    }

    private fun addLinkItems(menu: ContextMenu, url: String, tab: Tab) {
        menu.setHeaderTitle(url.take(120))
        menu.item("Open in new tab") { openNewTab(url, tab.incognito) }
        if (!tab.incognito) menu.item("Open in Incognito tab") { openNewTab(url, true) }
        menu.item("Copy link") { copyText(url) }
        menu.item("Share link") { shareText(url, "", null) }
        menu.item("Download link") { startDownload(url, tab.webView.settings.userAgentString, null, null, tab) }
    }

    private fun addImageItems(menu: ContextMenu, src: String, tab: Tab, header: Boolean) {
        if (header) menu.setHeaderTitle(if (src.startsWith("data:")) "Image" else src.take(120))
        menu.item("Download image") { startDownload(src, tab.webView.settings.userAgentString, null, null, tab) }
        if (!src.startsWith("data:")) {
            menu.item("Open image in new tab") { openNewTab(src, tab.incognito) }
            menu.item("Copy image link") { copyText(src) }
        }
    }

    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("link", text))
        if (Build.VERSION.SDK_INT < 33) toast("Link copied")
    }

    // =====================================================================
    // Downloads
    // =====================================================================
    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    private fun startDownload(url: String, userAgent: String?, contentDisposition: String?, mime: String?, tab: Tab?) {
        if (needsStoragePermission()) {
            pendingStorageAction = { startDownload(url, userAgent, contentDisposition, mime, tab) }
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        when {
            url.startsWith("blob:") -> downloadBlob(url, mime, tab)
            url.startsWith("data:") -> saveDataUrl(url, null)
            url.startsWith("http://") || url.startsWith("https://") -> {
                val name = URLUtil.guessFileName(url, contentDisposition, mime)
                try {
                    val req = DownloadManager.Request(Uri.parse(url))
                    if (!mime.isNullOrBlank()) req.setMimeType(mime)
                    val cookies = CookieManager.getInstance().getCookie(url)
                    if (!cookies.isNullOrBlank()) req.addRequestHeader("Cookie", cookies)
                    req.addRequestHeader("User-Agent", userAgent ?: tab?.webView?.settings?.userAgentString ?: desktopUa())
                    val ref = tab?.url
                    if (ref != null && ref.startsWith("http")) req.addRequestHeader("Referer", ref)
                    req.setTitle(name)
                    req.setDescription(url)
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val id = dm.enqueue(req)
                    Store.addDownload(id, name, url)
                    snack("Downloading $name")
                } catch (e: Exception) {
                    toast("Download failed: ${e.message}")
                }
            }
            else -> toast("This link can't be downloaded")
        }
    }

    private fun snack(text: String) {
        Snackbar.make(content, text, Snackbar.LENGTH_LONG)
            .setAction("View") { openLibrary(LibraryActivity.MODE_DOWNLOADS) }
            .show()
    }

    /** blob: URLs only exist inside the page, so read them with JS and send them back as base64. */
    private fun downloadBlob(url: String, mime: String?, tab: Tab?) {
        val wv = tab?.webView ?: return
        val token = UUID.randomUUID().toString()
        blobToken = token
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime ?: "") ?: "bin"
        val name = "download_${System.currentTimeMillis()}.$ext"
        val js = """
            (function(){
              var x = new XMLHttpRequest();
              x.open('GET', ${JSONObject.quote(url)}, true);
              x.responseType = 'blob';
              x.onload = function(){
                var r = new FileReader();
                r.onloadend = function(){ DeskBlob.save(${JSONObject.quote(token)}, r.result, ${JSONObject.quote(name)}); };
                r.readAsDataURL(x.response);
              };
              x.onerror = function(){ DeskBlob.fail(${JSONObject.quote(token)}); };
              x.send();
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
        toast("Saving file…")
    }

    inner class BlobBridge {
        @JavascriptInterface
        fun save(token: String, dataUrl: String, name: String) {
            if (token.isEmpty() || token != blobToken) return
            blobToken = ""
            runOnUiThread { saveDataUrl(dataUrl, name) }
        }

        @JavascriptInterface
        fun fail(token: String) {
            if (token.isEmpty() || token != blobToken) return
            blobToken = ""
            runOnUiThread { toast("Download failed") }
        }
    }

    private fun saveDataUrl(dataUrl: String, nameHint: String?) {
        try {
            val comma = dataUrl.indexOf(',')
            if (!dataUrl.startsWith("data:") || comma < 0) {
                toast("Bad file data"); return
            }
            val meta = dataUrl.substring(5, comma)
            val isB64 = meta.endsWith(";base64")
            val mime = meta.substringBefore(';').ifBlank { "application/octet-stream" }
            val payload = dataUrl.substring(comma + 1)
            val bytes = if (isB64) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
            var name = nameHint
            if (name.isNullOrBlank() || name.endsWith(".bin")) {
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
                name = "download_${System.currentTimeMillis()}.$ext"
            }
            saveBytes(bytes, name, mime)
        } catch (e: Exception) {
            toast("Save failed: ${e.message}")
        }
    }

    private fun saveBytes(bytes: ByteArray, name: String, mime: String) {
        try {
            val saved: String = if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Could not create file")
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException("Could not write file")
                uri.toString()
            } else {
                if (needsStoragePermission()) {
                    pendingStorageAction = { saveBytes(bytes, name, mime) }
                    storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    return
                }
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                val f = File(dir, name)
                f.writeBytes(bytes)
                f.absolutePath
            }
            Store.addDownload(-System.currentTimeMillis(), name, saved)
            snack("Saved to Downloads: $name")
        } catch (e: Exception) {
            toast("Save failed: ${e.message}")
        }
    }

    // =====================================================================
    // Chrome desktop features
    // =====================================================================
    private var findBar: LinearLayout? = null

    /** Find in page: a bar above the page, with the number of matches and up / down. */
    private fun showFindBar() {
        val t = current ?: return
        findBar?.let { root.removeView(it) }
        val p = palette()
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = android.view.Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(p.toolbar)
        bar.setPadding(dp(10), dp(4), dp(4), dp(4))
        val input = EditText(this)
        input.hint = "Find in page"
        input.setSingleLine()
        input.setTextColor(p.text)
        input.setHintTextColor(p.hint)
        input.background = rounded(p.omnibox, dp(16f))
        input.setPadding(dp(12), dp(6), dp(12), dp(6))
        input.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        val count = TextView(this)
        count.setTextColor(p.hint)
        count.setPadding(dp(8), 0, dp(4), 0)
        fun button(text: String, action: () -> Unit) = TextView(this).apply {
            this.text = text
            textSize = 18f
            setTextColor(p.icon)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { action() }
        }
        val wv = t.webView
        wv.setFindListener { active, matches, _ ->
            count.text = if (matches == 0) "0/0" else "${active + 1}/$matches"
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString() ?: ""
                if (q.isEmpty()) {
                    wv.clearMatches()
                    count.text = ""
                } else wv.findAllAsync(q)
            }
        })
        input.setOnEditorActionListener { _, _, _ -> wv.findNext(true); true }
        bar.addView(input, LinearLayout.LayoutParams(0, dp(40), 1f))
        bar.addView(count)
        bar.addView(button("▲") { wv.findNext(false) })
        bar.addView(button("▼") { wv.findNext(true) })
        bar.addView(button("✕") { closeFindBar() })
        root.addView(bar, root.indexOfChild(content))
        findBar = bar
        input.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0)
    }

    private fun closeFindBar() {
        val bar = findBar ?: return
        current?.webView?.clearMatches()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(bar.windowToken, 0)
        root.removeView(bar)
        findBar = null
    }

    /** Translate the whole page with Google Translate. */
    private fun translatePage() {
        val t = current ?: return
        val url = t.webView.url ?: t.url
        val names = arrayOf("Urdu (اردو)", "English", "Hindi (हिन्दी)", "Arabic (العربية)", "Punjabi", "Persian (فارسی)")
        val codes = arrayOf("ur", "en", "hi", "ar", "pa", "fa")
        AlertDialog.Builder(this)
            .setTitle("Translate page to")
            .setItems(names) { _, i ->
                loadInCurrent(
                    "https://translate.google.com/translate?sl=auto&tl=" + codes[i] + "&u=" + java.net.URLEncoder.encode(url, "UTF-8")
                )
            }
            .show()
    }

    /** Print, or "Save as PDF" in the print screen. */
    private fun printPage() {
        val t = current ?: return
        val pm = getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager
        val name = t.title.ifBlank { "Page" }.take(60)
        pm.print(name, t.webView.createPrintDocumentAdapter(name), android.print.PrintAttributes.Builder().build())
    }

    /** A shortcut to this page on the phone's home screen. */
    private fun addToHomeScreen() {
        val t = current ?: return
        val url = t.webView.url ?: t.url
        if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            toast("Your home screen does not allow shortcuts")
            return
        }
        val size = dp(96)
        val icon = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(icon)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF1A1333.toInt()
        c.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        val fav = t.icon
        if (fav != null) {
            val r = android.graphics.RectF(size * 0.22f, size * 0.22f, size * 0.78f, size * 0.78f)
            c.drawBitmap(fav, null, r, paint)
        } else {
            paint.color = 0xFFF2C14E.toInt()
            paint.textSize = size * 0.5f
            paint.textAlign = android.graphics.Paint.Align.CENTER
            val letter = (Uri.parse(url).host ?: "W").removePrefix("www.").take(1).uppercase()
            c.drawText(letter, size / 2f, size * 0.68f, paint)
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(this, MainActivity::class.java)
        val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(this, "page_" + url.hashCode())
            .setShortLabel(t.title.ifBlank { Uri.parse(url).host ?: "Page" }.take(24))
            .setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(icon))
            .setIntent(intent)
            .build()
        androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(this, info, null)
    }

    private fun reopenTab() {
        val url = closedTabs.removeLastOrNull()
        if (url == null) {
            toast("No closed tabs")
            return
        }
        openNewTab(url, false)
    }

    // ---------- reading mode with read aloud ----------
    private var tts: android.speech.tts.TextToSpeech? = null

    private val readerJs = """
(function(){
  var best = null, bestLen = 0;
  var c = document.querySelectorAll('article, main, [role=main], section, div');
  for (var i = 0; i < c.length; i++) {
    var ps = c[i].querySelectorAll(':scope > p, :scope > div > p');
    var len = 0;
    for (var j = 0; j < ps.length; j++) len += (ps[j].innerText || '').length;
    if (len > bestLen) { bestLen = len; best = c[i]; }
  }
  var out = [];
  if (best) {
    var items = best.querySelectorAll('p, h2, h3, li, blockquote');
    for (var k = 0; k < items.length; k++) { var t = (items[k].innerText || '').trim(); if (t.length > 1) out.push(t); }
  }
  if (out.length < 3) out = (document.body.innerText || '').split(/\n+/).map(function(x){ return x.trim(); }).filter(function(x){ return x.length > 40; });
  var h = document.querySelector('h1');
  return JSON.stringify({title: (h && h.innerText) || document.title || '', paras: out.slice(0, 500)});
})()
"""

    private fun readingMode() {
        val t = current ?: return
        t.webView.evaluateJavascript(readerJs) { result ->
            try {
                val json = JSONObject(org.json.JSONTokener(result).nextValue() as String)
                val arr = json.optJSONArray("paras")
                val paras = ArrayList<String>()
                if (arr != null) for (i in 0 until arr.length()) paras.add(arr.optString(i))
                if (paras.isEmpty()) toast("No article text found on this page")
                else showReader(json.optString("title"), paras)
            } catch (e: Exception) {
                toast("Reading mode is not available on this page")
            }
        }
    }

    private fun showReader(title: String, paras: List<String>) {
        val dark = palette() !== light
        val bg = if (dark) 0xFF1E1F22.toInt() else 0xFFFBF7EF.toInt()
        val fg = if (dark) 0xFFE8EAED.toInt() else 0xFF202124.toInt()
        val dialog = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar)
        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        page.setBackgroundColor(bg)
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.setPadding(dp(8), dp(6), dp(8), dp(6))
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(22), dp(12), dp(22), dp(40))
        var size = 19f
        val texts = ArrayList<TextView>()
        val head = TextView(this)
        head.text = title
        head.setTextColor(fg)
        head.textSize = 25f
        head.setTypeface(null, Typeface.BOLD)
        head.setPadding(0, 0, 0, dp(14))
        body.addView(head)
        for (pText in paras) {
            val tv = TextView(this)
            tv.text = pText
            tv.setTextColor(fg)
            tv.textSize = size
            tv.setLineSpacing(0f, 1.35f)
            tv.setPadding(0, 0, 0, dp(12))
            tv.setTextIsSelectable(true)
            body.addView(tv)
            texts.add(tv)
        }
        fun button(text: String, action: (TextView) -> Unit) {
            val b = TextView(this)
            b.text = text
            b.textSize = 15f
            b.setTextColor(fg)
            b.setPadding(dp(14), dp(8), dp(14), dp(8))
            b.setOnClickListener { action(b) }
            top.addView(b)
        }
        button("✕ Close") { dialog.dismiss() }
        button("A−") {
            size = Math.max(13f, size - 2f)
            for (x in texts) x.textSize = size
        }
        button("A+") {
            size = Math.min(34f, size + 2f)
            for (x in texts) x.textSize = size
        }
        button("🔊 Read aloud") { b ->
            if (tts?.isSpeaking == true) {
                tts?.stop()
                b.text = "🔊 Read aloud"
            } else {
                b.text = "■ Stop"
                speak(listOf(title) + paras)
            }
        }
        val scroll = ScrollView(this)
        scroll.addView(body)
        page.addView(top)
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(page)
        dialog.setOnDismissListener { tts?.stop() }
        dialog.show()
    }

    private fun speak(lines: List<String>) {
        val engine = tts
        if (engine == null) {
            tts = android.speech.tts.TextToSpeech(this) { status ->
                if (status == android.speech.tts.TextToSpeech.SUCCESS) speak(lines) else toast("Text to speech is not available")
            }
            return
        }
        engine.stop()
        for ((i, l) in lines.withIndex()) {
            engine.speak(l.take(3900), android.speech.tts.TextToSpeech.QUEUE_ADD, null, "p$i")
        }
    }

    // ---------- site permissions (camera, microphone, location) ----------
    private var pendingSiteRequest: PermissionRequest? = null
    private var pendingLocation: Pair<String, GeolocationPermissions.Callback>? = null

    private val sitePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val req = pendingSiteRequest
            pendingSiteRequest = null
            if (req != null) {
                if (result.values.all { it }) req.grant(siteResources(req)) else req.deny()
            }
            val loc = pendingLocation
            pendingLocation = null
            if (loc != null) loc.second.invoke(loc.first, result.values.any { it }, false)
        }

    private fun siteResources(req: PermissionRequest): Array<String> = req.resources.filter {
        it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
    }.toTypedArray()

    private fun askSitePermission(req: PermissionRequest?) {
        if (req == null) return
        val wanted = siteResources(req)
        if (wanted.isEmpty()) {
            req.deny()
            return
        }
        val what = wanted.joinToString(" and ") { if (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE) "camera" else "microphone" }
        AlertDialog.Builder(this)
            .setTitle((req.origin?.host ?: "This site") + " wants to use your " + what)
            .setPositiveButton("Allow") { _, _ ->
                val perms = wanted.map {
                    if (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO
                }
                val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
                if (missing.isEmpty()) req.grant(wanted)
                else {
                    pendingSiteRequest = req
                    sitePermLauncher.launch(missing.toTypedArray())
                }
            }
            .setNegativeButton("Block") { _, _ -> req.deny() }
            .setOnCancelListener { req.deny() }
            .show()
    }

    private fun askLocation(origin: String?, callback: GeolocationPermissions.Callback?) {
        if (origin == null || callback == null) return
        AlertDialog.Builder(this)
            .setTitle((Uri.parse(origin).host ?: origin) + " wants to know your location")
            .setPositiveButton("Allow") { _, _ ->
                val perms = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                if (perms.any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
                    callback.invoke(origin, true, false)
                } else {
                    pendingLocation = Pair(origin, callback)
                    sitePermLauncher.launch(perms)
                }
            }
            .setNegativeButton("Block") { _, _ -> callback.invoke(origin, false, false) }
            .setOnCancelListener { callback.invoke(origin, false, false) }
            .show()
    }

    // ---------- video download (like UC Browser) ----------
    inner class VideoBridge(private val tab: Tab) {
        @JavascriptInterface
        fun grab(json: String) {
            runOnUiThread { showVideos(tab, json) }
        }
    }

    private var hls: HlsDownload? = null

    private fun showVideos(t: Tab, json: String?) {
        val page = t.webView.url ?: t.url
        if (VideoGrab.blocked(page)) {
            toast("YouTube videos can't be downloaded (YouTube does not allow it)")
            return
        }
        val loaded = synchronized(t.media) { t.media.toList() }
        val found = VideoGrab.candidates(json, loaded)
        if (found.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("No video file found")
                .setMessage("Play the video for a few seconds and tap ⬇ again. Some sites protect their videos; those can't be saved.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val fromPage = try { JSONObject(json ?: "{}").optString("title") } catch (e: Exception) { "" }
        val title = fromPage.ifBlank { t.title }
        val labels = found.mapIndexed { i, f -> (if (i == 0) "★ " else "") + f.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Download video")
            .setItems(labels) { _, i -> downloadVideo(t, found[i], title) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun safeName(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex("\\s+"), " ").trim().take(60).ifBlank { "video" }

    private fun downloadVideo(t: Tab, f: VideoGrab.Found, title: String) {
        val name = safeName(title)
        if (!f.stream) {
            val guess = f.url.substringBefore('?').substringAfterLast('.', "mp4").lowercase()
            val ext = if (guess.length in 2..4) guess else "mp4"
            startDownload(f.url, t.webView.settings.userAgentString, "attachment; filename=\"$name.$ext\"", "video/$ext", t)
            return
        }
        if (hls != null) {
            toast("A video is already downloading")
            return
        }
        val headers = HashMap<String, String>()
        headers["User-Agent"] = t.webView.settings.userAgentString
        CookieManager.getInstance().getCookie(f.url)?.let { headers["Cookie"] = it }
        val ref = t.webView.url ?: t.url
        if (ref.startsWith("http")) headers["Referer"] = ref
        val temp = File(cacheDir, "stream_${System.currentTimeMillis()}.part")
        val bar = Snackbar.make(content, "Video download 0%", Snackbar.LENGTH_INDEFINITE)
        val job = HlsDownload(f.url, headers, temp,
            progress = { p -> runOnUiThread { bar.setText("Video download $p%") } },
            done = { error, ext ->
                runOnUiThread {
                    hls = null
                    bar.dismiss()
                    if (error != null) toast("Video not saved: $error")
                    else saveFile(temp, "$name.$ext", if (ext == "mp4") "video/mp4" else "video/mp2t")
                }
            })
        bar.setAction("Cancel") { job.cancelled = true }
        bar.show()
        hls = job
        job.start()
    }

    /** Moves a finished file into Downloads. */
    private fun saveFile(file: File, name: String, mime: String) {
        try {
            val saved: String = if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Could not create file")
                contentResolver.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } }
                    ?: throw IOException("Could not write file")
                uri.toString()
            } else {
                if (needsStoragePermission()) {
                    pendingStorageAction = { saveFile(file, name, mime) }
                    storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    return
                }
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                val f = File(dir, name)
                file.copyTo(f, overwrite = true)
                f.absolutePath
            }
            file.delete()
            Store.addDownload(-System.currentTimeMillis(), name, saved)
            snack("Saved to Downloads: $name")
        } catch (e: Exception) {
            toast("Save failed: ${e.message}")
        }
    }

    // =====================================================================
    // Helpers
    // =====================================================================
    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etAddress.windowToken, 0)
        imm.hideSoftInputFromWindow(etHomeSearch.windowToken, 0)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    private fun withAlpha(color: Int, a: Float): Int =
        Color.argb((Color.alpha(color) * a).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}
