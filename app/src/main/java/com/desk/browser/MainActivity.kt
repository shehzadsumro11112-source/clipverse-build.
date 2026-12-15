package com.desk.browser

import android.Manifest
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
import android.provider.MediaStore
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.MimeTypeMap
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
import com.google.android.material.snackbar.Snackbar
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ContentDelegate
import org.mozilla.geckoview.GeckoSession.HistoryDelegate
import org.mozilla.geckoview.GeckoSession.NavigationDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.ProgressDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * ClipVerse Browser on GeckoView (Firefox's engine). Google sign-in works inside the browser,
 * which an Android WebView browser is not allowed to do.
 */
class MainActivity : AppCompatActivity() {

    companion object {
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
    private val handler = Handler(Looper.getMainLooper())
    private val runtime by lazy { Engine.get(this) }
    private lateinit var geckoView: GeckoView
    private var fullScreenTab: Tab? = null

    private var pendingStorageAction: (() -> Unit)? = null
    private var pendingFile: Pair<PromptDelegate.FilePrompt, GeckoResult<PromptDelegate.PromptResponse>>? = null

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
    /** File upload (APK, picture, any file) for a website's file box. */
    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val pending = pendingFile ?: return@registerForActivityResult
            pendingFile = null
            val (prompt, result) = pending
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
            if (uris.isNullOrEmpty()) result.complete(prompt.dismiss())
            else if (uris.size == 1) result.complete(prompt.confirm(this, uris[0]))
            else result.complete(prompt.confirm(this, uris))
        }

    /** The phone's own Google account picker (the same accounts Chrome and Gmail use). */
    private val accountLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val email = r.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
            if (email.isNullOrBlank()) return@registerForActivityResult
            Store.accountEmail = email
            applyPalette()
            toast("Signed in as $email")
            // Google sign-in now works inside the browser, so the websites get signed in too
            loadInCurrent(
                "https://accounts.google.com/ServiceLogin?Email=" + java.net.URLEncoder.encode(email, "UTF-8") +
                    "&continue=" + java.net.URLEncoder.encode("https://myaccount.google.com/", "UTF-8")
            )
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
        geckoView = GeckoView(this)
        webContainer.addView(
            geckoView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        WindowCompat.setDecorFitsSystemWindows(window, false)
        // the page may go under the camera notch too, so no black band is left at any edge
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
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
            if (Store.fullScreen || fullScreenTab != null) {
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
        current?.session?.setActive(true)
        applyFullScreen()
        updateUi()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyFullScreen()
    }

    /** Full screen: status bar and navigation bar hidden; a swipe from the edge shows them for a moment. */
    private fun applyFullScreen() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (Store.fullScreen || fullScreenTab != null) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(root)
    }

    override fun onPause() {
        super.onPause()
        saveSession()
    }

    override fun onDestroy() {
        try {
            geckoView.releaseSession()
        } catch (_: Exception) {
        }
        for (t in tabs) {
            try {
                if (t.session.isOpen) t.session.close()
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
        val urls = normal.map { t -> if (t.isHome) "" else (t.pendingUrl ?: t.url) }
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
        tvGmail.setOnClickListener { loadInCurrent("https://mail.google.com/mail/") }
        tvImages.setOnClickListener { loadInCurrent("https://images.google.com/") }
        tvAvatar.setOnClickListener { accountClicked(it) }
    }

    private fun setupToolbar() {
        btnNewTab.setOnClickListener { openNewTab(null, current?.incognito == true) }
        btnBack.setOnClickListener { goBack() }
        btnForward.setOnClickListener { current?.let { if (it.canForward) it.session.goForward() } }
        btnReload.setOnClickListener {
            val t = current ?: return@setOnClickListener
            if (t.isHome) return@setOnClickListener
            if (t.loading) t.session.stop() else t.session.reload()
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
    private fun newSession(incognito: Boolean, desktop: Boolean): GeckoSession {
        val b = GeckoSessionSettings.Builder()
            .usePrivateMode(incognito)
            .allowJavascript(Store.javaScript)
            .userAgentMode(if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        if (desktop) b.userAgentOverride(Engine.desktopUa())
        return GeckoSession(b.build())
    }

    private fun openNewTab(url: String?, incognito: Boolean, select: Boolean = true, blank: Boolean = false): Tab {
        val desktop = Store.forceDesktop
        val t = Tab(nextId++, incognito, newSession(incognito, desktop))
        t.desktop = desktop
        wire(t)
        val cur = current
        val idx = if (cur != null && url != null) tabs.indexOf(cur) + 1 else tabs.size
        tabs.add(idx.coerceIn(0, tabs.size), t)
        if (url != null) {
            t.isHome = false
            t.url = prepare(t, UrlUtil.toUrl(url))
            t.pendingUrl = t.url
        } else if (blank) {
            t.isHome = false
        }
        if (select) selectTab(t) else renderTabs()
        return t
    }

    private fun ensureOpen(t: Tab) {
        if (!t.session.isOpen) t.session.open(runtime)
    }

    private fun selectTab(t: Tab) {
        val prev = current
        current = t
        if (prev != null && prev !== t && prev.session.isOpen) prev.session.setActive(false)
        try {
            geckoView.releaseSession()
        } catch (_: Exception) {
        }
        ensureOpen(t)
        geckoView.coverUntilFirstPaint(palette().home)
        geckoView.setSession(t.session)
        t.session.setActive(true)
        t.pendingUrl?.let {
            t.pendingUrl = null
            t.session.loadUri(prepare(t, it))
        }
        if (etAddress.hasFocus()) etAddress.clearFocus()
        closeFindBar()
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
        if (current === t) {
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        try {
            if (t.session.isOpen) t.session.close()
        } catch (_: Exception) {
        }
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
    // Gecko session setup
    // =====================================================================
    private fun wire(t: Tab) {
        val s = t.session
        s.navigationDelegate = Navigation(t)
        s.progressDelegate = Progress(t)
        s.contentDelegate = Content(t)
        s.historyDelegate = History(t)
        s.promptDelegate = Prompts()
        s.permissionDelegate = Permissions()
        Engine.withHelper { ext -> connectHelper(t, ext) }
    }

    /** Reading mode talks to the page through the built-in helper extension. */
    private fun connectHelper(t: Tab, ext: WebExtension) {
        t.session.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                t.port = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val o = message as? JSONObject ?: return
                        if (o.optString("type") == "reader") handler.post { readerReply(o.optJSONObject("data")) }
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        if (t.port === port) t.port = null
                    }
                })
            }
        }, "clipverse")
    }

    private fun setDesktop(t: Tab, on: Boolean, reload: Boolean = true) {
        t.desktop = on
        val s = t.session.settings
        s.setUserAgentMode(if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
        s.setViewportMode(if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        s.setUserAgentOverride(if (on) Engine.desktopUa() else null)
        if (t === current) applyOrientation()
        if (reload && !t.isHome && t.pendingUrl == null && t.session.isOpen) t.session.reload()
    }

    private fun setForceDesktop(on: Boolean) {
        Store.forceDesktop = on
        for (t in tabs) setDesktop(t, on, reload = t === current)
        toast(if (on) "Force Desktop Mode ON (all tabs)" else "Force Desktop Mode OFF")
    }

    // ---------- navigation ----------
    inner class Navigation(private val tab: Tab) : NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean
        ) {
            if (url == null || url == "about:blank") return
            // single-page sites change the address without loading a new page
            if (DesktopSites.realPage(url) != null && fixPage(tab, url)) return
            tab.url = url
            if (!url.startsWith("about:")) tab.isHome = false
            if (tab === current) updateUi()
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            tab.canBack = canGoBack
            if (tab === current) updateUi()
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            tab.canForward = canGoForward
            if (tab === current) updateUi()
        }

        override fun onLoadRequest(session: GeckoSession, request: NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
            val uri = request.uri
            val scheme = Uri.parse(uri).scheme?.lowercase() ?: return GeckoResult.allow()
            if (scheme == "http" || scheme == "https") {
                return if (fixPage(tab, uri)) GeckoResult.deny() else GeckoResult.allow()
            }
            if (scheme in listOf("about", "data", "blob", "file", "resource", "moz-extension", "javascript")) return GeckoResult.allow()
            // whatsapp:, tel:, mailto:, intent:, market: … open in their apps
            handler.post { openExternal(uri) }
            return GeckoResult.deny()
        }

        override fun onSubframeLoadRequest(session: GeckoSession, request: NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
            val scheme = Uri.parse(request.uri).scheme?.lowercase()
            if (scheme == "intent" || scheme == "market" || scheme == "whatsapp" || scheme == "tel" || scheme == "mailto") {
                handler.post { openExternal(request.uri) }
                return GeckoResult.deny()
            }
            return GeckoResult.allow()
        }

        // target=_blank / window.open -> new tab
        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            val nt = openNewTab(null, tab.incognito, select = false, blank = true)
            nt.url = uri
            handler.post { if (tabs.contains(nt)) selectTab(nt) }
            return GeckoResult.fromValue(nt.session)
        }

        override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
            val why = when (error.category) {
                WebRequestError.ERROR_CATEGORY_NETWORK -> "No internet, or the site is not answering."
                WebRequestError.ERROR_CATEGORY_SECURITY -> "The site's security certificate is not valid."
                WebRequestError.ERROR_CATEGORY_URI -> "This address is not correct."
                WebRequestError.ERROR_CATEGORY_CONTENT -> "The page could not be shown."
                WebRequestError.ERROR_CATEGORY_PROXY -> "A proxy problem stopped the page."
                WebRequestError.ERROR_CATEGORY_SAFEBROWSING -> "This site is reported as dangerous."
                else -> "The page could not be opened."
            }
            val safe = (uri ?: "").replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
            val html = "<html><head><meta name='viewport' content='width=device-width'><title>Page not opened</title></head>" +
                "<body style='font-family:sans-serif;padding:24px;color:#202124'>" +
                "<h2 style='font-weight:normal'>This page didn't open</h2><p>$why</p>" +
                "<p style='color:#5f6368;word-break:break-all'>$safe</p>" +
                "<p><a href=\"$safe\" style='display:inline-block;padding:10px 22px;background:#1a73e8;color:#fff;border-radius:20px;text-decoration:none'>Try again</a></p>" +
                "</body></html>"
            return GeckoResult.fromValue("data:text/html;charset=utf-8," + Uri.encode(html))
        }
    }

    // ---------- progress ----------
    inner class Progress(private val tab: Tab) : ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            tab.loading = true
            tab.progress = 5
            if (url != "about:blank") {
                tab.url = url
                tab.isHome = false
            }
            if (tab === current) updateUi()
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            tab.loading = false
            tab.progress = 100
            if (tab === current) updateUi()
            renderTabs()
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            tab.progress = progress
            if (progress >= 100) tab.loading = false
            if (tab === current) updateProgress()
        }

        override fun onSecurityChange(session: GeckoSession, securityInfo: ProgressDelegate.SecurityInformation) {
            tab.secure = securityInfo.isSecure
            if (tab === current) updateUi()
        }
    }

    // ---------- title, video full screen, long press, downloads ----------
    inner class Content(private val tab: Tab) : ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            if (!title.isNullOrBlank()) {
                tab.title = title
                if (!tab.incognito) Store.updateHistoryTitle(tab.url, title)
            }
            renderTabs()
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            setPageFullScreen(tab, fullScreen)
        }

        override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: ContentDelegate.ContextElement) {
            showContextMenu(tab, element)
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            saveResponse(response)
        }

        override fun onCloseRequest(session: GeckoSession) {
            closeTab(tab)
        }

        override fun onCrash(session: GeckoSession) {
            restartTab(tab)
        }

        override fun onKill(session: GeckoSession) {
            restartTab(tab)
        }
    }

    /** The page's engine stopped (crash or low memory): a fresh one loads the same page again. */
    private fun restartTab(t: Tab) {
        if (!tabs.contains(t)) return
        val wasCurrent = t === current
        if (wasCurrent) {
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        try {
            t.session.close()
        } catch (_: Exception) {
        }
        t.session = newSession(t.incognito, t.desktop)
        wire(t)
        if (!t.isHome && t.url.startsWith("http")) t.pendingUrl = t.url
        if (wasCurrent) selectTab(t)
    }

    // ---------- history ----------
    inner class History(private val tab: Tab) : HistoryDelegate {
        override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
            val top = flags and HistoryDelegate.VISIT_TOP_LEVEL != 0
            val redirect = flags and HistoryDelegate.VISIT_REDIRECT_SOURCE != 0
            if (!tab.incognito && top && !redirect && (url.startsWith("http://") || url.startsWith("https://"))) {
                Store.addHistory(tab.title, url)
            }
            return GeckoResult.fromValue(true)
        }
    }

    // ---------- video full screen ----------
    private fun setPageFullScreen(t: Tab, on: Boolean) {
        fullScreenTab = if (on) t else null
        tabStrip.isVisible = !on
        toolbar.isVisible = !on
        findBar?.isVisible = !on
        if (on) progressBar.isVisible = false
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        applyFullScreen()
        if (!on) {
            applyOrientation()
            updateUi()
        }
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
    private fun fixPage(t: Tab, url: String): Boolean {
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
        handler.post { if (t.session.isOpen) t.session.loadUri(go) }
        return true
    }

    private fun loadInCurrent(input: String) {
        val typed = UrlUtil.toUrl(input)
        if (typed.isEmpty()) return
        val t = current ?: openNewTab(null, false)
        val url = prepare(t, typed)
        t.isHome = false
        t.pendingUrl = null
        t.url = url
        ensureOpen(t)
        t.session.loadUri(url)
        hideKeyboard()
        etAddress.clearFocus()
        updateUi()
        renderTabs()
    }

    private fun showHome(t: Tab) {
        if (t.session.isOpen) t.session.stop()
        t.isHome = true
        t.loading = false
        t.pendingUrl = null
        updateUi()
        renderTabs()
    }

    private fun goBack() {
        val t = current ?: return
        if (t.isHome) {
            if (t.url.startsWith("http")) {
                t.isHome = false
                updateUi()
                renderTabs()
            }
            return
        }
        if (t.canBack) t.session.goBack() else showHome(t)
    }

    private fun handleBack() {
        val full = fullScreenTab
        if (full != null) {
            full.session.exitFullScreen(); return
        }
        if (findBar != null) {
            closeFindBar(); return
        }
        if (etAddress.hasFocus()) {
            etAddress.clearFocus(); hideKeyboard(); return
        }
        val t = current
        if (t == null) {
            finish(); return
        }
        if (!t.isHome && t.canBack) {
            t.session.goBack(); return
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
                    current?.let { t -> t.session.loadUri(fallback) }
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
            tvHomeSub.text = "History is not saved. Cookies and site data of Incognito tabs are kept separate and deleted when you close all Incognito tabs. Downloads stay in your Downloads folder."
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
            loadInCurrent("https://accounts.google.com/ServiceLogin")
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
                1 -> loadInCurrent("https://mail.google.com/mail/")
                2 -> {
                    val gmail = packageManager.getLaunchIntentForPackage("com.google.android.gm")
                    if (gmail != null) startActivity(gmail) else toast("Gmail app is not installed")
                }
                3 -> loadInCurrent("https://myaccount.google.com/")
                4 -> loadInCurrent("https://m.youtube.com/")
                5 -> chooseAccount()
                6 -> {
                    Store.accountEmail = ""
                    applyPalette()
                    loadInCurrent("https://accounts.google.com/Logout")
                    toast("Signed out")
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
        ivSecure.isVisible = !t.isHome && t.secure
        val canBack = !t.isHome || t.url.startsWith("http")
        btnBack.isEnabled = canBack
        btnBack.alpha = if (canBack) 1f else 0.4f
        val canFwd = !t.isHome && t.canForward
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
        val show = t.loading && !t.isHome && t.progress < 100 && fullScreenTab == null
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
        m.findItem(R.id.action_forward).isEnabled = t?.canForward == true
        m.findItem(R.id.action_home).isVisible = !btnHome.isVisible
        m.findItem(R.id.action_page_dark).isChecked = Store.pageDark
        m.findItem(R.id.action_reopen).isVisible = closedTabs.isNotEmpty()
        val onPage = t != null && !t.isHome
        for (id in listOf(R.id.action_find, R.id.action_translate, R.id.action_reader, R.id.action_print, R.id.action_add_home)) {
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
            R.id.action_forward -> t?.let { if (it.canForward) it.session.goForward() }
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
            R.id.action_share -> sharePage(null)
            R.id.action_share_whatsapp -> sharePage("com.whatsapp")
            R.id.action_find -> showFindBar()
            R.id.action_translate -> translatePage()
            R.id.action_reader -> readingMode()
            R.id.action_print -> savePdf()
            R.id.action_add_home -> addToHomeScreen()
            R.id.action_reopen -> reopenTab()
            R.id.action_page_dark -> {
                Store.pageDark = !Store.pageDark
                Engine.applySettings(this)
                toast(if (Store.pageDark) "Dark websites ON (sites that have a dark look use it)" else "Dark websites OFF")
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
        val url = t.url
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
        val url = t.url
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
                Engine.applySettings(this@MainActivity)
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
            toast("History deleted")
        }
        v.findViewById<View>(R.id.btnClearAll).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear all browsing data?")
                .setMessage("History, cache, cookies and site data will be deleted. You will be signed out of websites. Bookmarks and downloaded files are kept.")
                .setPositiveButton("Clear") { _, _ ->
                    Store.clearHistory()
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
                    Engine.applySettings(this)
                    for (t in tabs) t.session.settings.setAllowJavascript(Store.javaScript)
                    current?.let { if (!it.isHome) it.session.reload() }
                }
                if (swForce.isChecked != Store.forceDesktop) setForceDesktop(swForce.isChecked)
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
        runtime.storageController.clearData(StorageController.ClearFlags.ALL_CACHES)
    }

    private fun clearCookies() {
        runtime.storageController.clearData(StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.SITE_DATA)
    }

    // =====================================================================
    // Page dialogs: alert, confirm, text, password, dropdown (<select>), date, colour, file upload
    // =====================================================================
    inner class Prompts : PromptDelegate {
        private fun dialog(title: String?, message: String?) = AlertDialog.Builder(this@MainActivity).apply {
            if (!title.isNullOrBlank()) setTitle(title)
            if (!message.isNullOrBlank()) setMessage(message)
        }

        override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            dialog(prompt.title, prompt.message)
                .setPositiveButton("OK") { _, _ -> r.complete(prompt.dismiss()) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            dialog(prompt.title, prompt.message)
                .setPositiveButton("OK") { _, _ -> r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)) }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val input = EditText(this@MainActivity)
            input.setText(prompt.defaultValue ?: "")
            input.setSingleLine()
            dialog(prompt.title, prompt.message)
                .setView(padded(input))
                .setPositiveButton("OK") { _, _ -> r.complete(prompt.confirm(input.text.toString())) }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val onlyPassword = prompt.authOptions.flags and PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
            val box = LinearLayout(this@MainActivity)
            box.orientation = LinearLayout.VERTICAL
            val user = EditText(this@MainActivity)
            user.hint = "User name"
            user.setText(prompt.authOptions.username ?: "")
            val pass = EditText(this@MainActivity)
            pass.hint = "Password"
            pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (!onlyPassword) box.addView(user)
            box.addView(pass)
            dialog(prompt.title ?: "Sign in", prompt.message)
                .setView(padded(box))
                .setPositiveButton("Sign in") { _, _ ->
                    r.complete(
                        if (onlyPassword) prompt.confirm(pass.text.toString())
                        else prompt.confirm(user.text.toString(), pass.text.toString())
                    )
                }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            // groups (<optgroup>) are flattened; separators and disabled items are left out
            val list = ArrayList<PromptDelegate.ChoicePrompt.Choice>()
            fun add(items: Array<PromptDelegate.ChoicePrompt.Choice>?, indent: String) {
                if (items == null) return
                for (c in items) {
                    if (c.separator) continue
                    if (c.items != null) add(c.items, "$indent  ") else if (!c.disabled) list.add(c)
                }
            }
            add(prompt.choices, "")
            val labels = list.map { it.label }.toTypedArray()
            val b = dialog(prompt.title, prompt.message)
            if (prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
                val checked = BooleanArray(list.size) { list[it].selected }
                b.setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
                    .setPositiveButton("OK") { _, _ ->
                        r.complete(prompt.confirm(list.filterIndexed { i, _ -> checked[i] }.toTypedArray()))
                    }
                    .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
            } else {
                val sel = list.indexOfFirst { it.selected }
                b.setSingleChoiceItems(labels, sel) { d, i ->
                    r.complete(prompt.confirm(list[i]))
                    d.dismiss()
                }
            }
            b.setOnCancelListener { r.complete(prompt.dismiss()) }.show()
            return r
        }

        override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val input = EditText(this@MainActivity)
            input.setText(prompt.defaultValue ?: "#000000")
            dialog(prompt.title ?: "Colour (#rrggbb)", null)
                .setView(padded(input))
                .setPositiveButton("OK") { _, _ -> r.complete(prompt.confirm(input.text.toString())) }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val cal = java.util.Calendar.getInstance()
            val value = prompt.defaultValue ?: ""
            when (prompt.type) {
                PromptDelegate.DateTimePrompt.Type.DATE -> {
                    Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(value)?.let {
                        cal.set(it.groupValues[1].toInt(), it.groupValues[2].toInt() - 1, it.groupValues[3].toInt())
                    }
                    val d = android.app.DatePickerDialog(this@MainActivity, { _, y, m, day ->
                        r.complete(prompt.confirm(String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m + 1, day)))
                    }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH))
                    d.setOnCancelListener { r.complete(prompt.dismiss()) }
                    d.show()
                }
                PromptDelegate.DateTimePrompt.Type.TIME -> {
                    Regex("(\\d{2}):(\\d{2})").find(value)?.let {
                        cal.set(java.util.Calendar.HOUR_OF_DAY, it.groupValues[1].toInt())
                        cal.set(java.util.Calendar.MINUTE, it.groupValues[2].toInt())
                    }
                    val d = android.app.TimePickerDialog(this@MainActivity, { _, h, min ->
                        r.complete(prompt.confirm(String.format(java.util.Locale.US, "%02d:%02d", h, min)))
                    }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), true)
                    d.setOnCancelListener { r.complete(prompt.dismiss()) }
                    d.show()
                }
                else -> {
                    // month, week, date + time: typed as text in the format the page uses
                    val input = EditText(this@MainActivity)
                    input.setText(value)
                    input.hint = when (prompt.type) {
                        PromptDelegate.DateTimePrompt.Type.MONTH -> "2026-12"
                        PromptDelegate.DateTimePrompt.Type.WEEK -> "2026-W51"
                        else -> "2026-12-15T09:30"
                    }
                    dialog(prompt.title, null)
                        .setView(padded(input))
                        .setPositiveButton("OK") { _, _ -> r.complete(prompt.confirm(input.text.toString())) }
                        .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
                        .setOnCancelListener { r.complete(prompt.dismiss()) }
                        .show()
                }
            }
            return r
        }

        // ---- FILE UPLOAD (APK / image / any file) ----
        override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            pendingFile?.let { (p, old) -> old.complete(p.dismiss()) }
            val accept = (prompt.mimeTypes ?: emptyArray()).flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
            // Only restrict when every accept type is a real MIME type (".apk" style extensions -> allow all files)
            val onlyMimes = accept.isNotEmpty() && accept.all { it.contains('/') }
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                if (onlyMimes) putExtra(Intent.EXTRA_MIME_TYPES, accept.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE)
            }
            pendingFile = Pair(prompt, r)
            try {
                fileChooserLauncher.launch(Intent.createChooser(intent, "Choose file"))
            } catch (e: Exception) {
                pendingFile = null
                toast("No file picker found")
                r.complete(prompt.dismiss())
            }
            return r
        }

        override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt): GeckoResult<PromptDelegate.PromptResponse>? =
            GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

        override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            dialog("Leave this page?", "Changes you made may not be saved.")
                .setPositiveButton("Leave") { _, _ -> r.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
                .setNegativeButton("Stay") { _, _ -> r.complete(prompt.confirm(AllowOrDeny.DENY)) }
                .setOnCancelListener { r.complete(prompt.confirm(AllowOrDeny.DENY)) }
                .show()
            return r
        }

        override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            dialog("Send the form again?", "This page needs the information you entered before.")
                .setPositiveButton("Send") { _, _ -> r.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.confirm(AllowOrDeny.DENY)) }
                .setOnCancelListener { r.complete(prompt.confirm(AllowOrDeny.DENY)) }
                .show()
            return r
        }

        override fun onSharePrompt(session: GeckoSession, prompt: PromptDelegate.SharePrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val text = listOfNotNull(prompt.text, prompt.uri).joinToString("\n")
            shareText(text, prompt.title ?: "", null)
            return GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.SUCCESS))
        }
    }

    private fun padded(v: View): View {
        val f = FrameLayout(this)
        f.setPadding(dp(20), dp(8), dp(20), 0)
        f.addView(v)
        return f
    }

    // =====================================================================
    // Site permissions (camera, microphone, location, …)
    // =====================================================================
    private var androidPermCallback: PermissionDelegate.Callback? = null

    private val sitePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val cb = androidPermCallback
            androidPermCallback = null
            if (cb != null) {
                if (result.values.all { it }) cb.grant() else cb.reject()
            }
        }

    inner class Permissions : PermissionDelegate {
        override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: PermissionDelegate.Callback) {
            val missing = (permissions ?: emptyArray()).filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isEmpty()) {
                callback.grant(); return
            }
            androidPermCallback?.reject()
            androidPermCallback = callback
            sitePermLauncher.launch(missing.toTypedArray())
        }

        override fun onContentPermissionRequest(session: GeckoSession, perm: PermissionDelegate.ContentPermission): GeckoResult<Int>? {
            val host = Uri.parse(perm.uri).host ?: "This site"
            return when (perm.permission) {
                PermissionDelegate.PERMISSION_GEOLOCATION -> ask("$host wants to know your location")
                PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_DENY)
                else -> GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_ALLOW)
            }
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession,
            uri: String,
            video: Array<out PermissionDelegate.MediaSource>?,
            audio: Array<out PermissionDelegate.MediaSource>?,
            callback: PermissionDelegate.MediaCallback
        ) {
            val host = Uri.parse(uri).host ?: "This site"
            val what = listOfNotNull(if (video != null) "camera" else null, if (audio != null) "microphone" else null).joinToString(" and ")
            AlertDialog.Builder(this@MainActivity)
                .setTitle("$host wants to use your $what")
                .setPositiveButton("Allow") { _, _ ->
                    val cam = video?.firstOrNull { it.source == PermissionDelegate.MediaSource.SOURCE_CAMERA } ?: video?.firstOrNull()
                    callback.grant(cam, audio?.firstOrNull())
                }
                .setNegativeButton("Block") { _, _ -> callback.reject() }
                .setOnCancelListener { callback.reject() }
                .show()
        }
    }

    private fun ask(title: String): GeckoResult<Int> {
        val r = GeckoResult<Int>()
        AlertDialog.Builder(this)
            .setTitle(title)
            .setPositiveButton("Allow") { _, _ -> r.complete(PermissionDelegate.ContentPermission.VALUE_ALLOW) }
            .setNegativeButton("Block") { _, _ -> r.complete(PermissionDelegate.ContentPermission.VALUE_DENY) }
            .setOnCancelListener { r.complete(PermissionDelegate.ContentPermission.VALUE_DENY) }
            .show()
        return r
    }

    // =====================================================================
    // Long press menu (links and pictures)
    // =====================================================================
    private fun showContextMenu(tab: Tab, e: ContentDelegate.ContextElement) {
        val link = e.linkUri
        val src = if (e.type == ContentDelegate.ContextElement.TYPE_IMAGE) e.srcUri else null
        val media = if (e.type == ContentDelegate.ContextElement.TYPE_VIDEO || e.type == ContentDelegate.ContextElement.TYPE_AUDIO) e.srcUri else null
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (!link.isNullOrBlank()) {
            items.add("Open in new tab" to { openNewTab(link, tab.incognito); Unit })
            if (!tab.incognito) items.add("Open in Incognito tab" to { openNewTab(link, true); Unit })
            items.add("Copy link" to { copyText(link) })
            items.add("Share link" to { shareText(link, "", null) })
            items.add("Download link" to { downloadUrl(link, tab) })
        }
        if (!src.isNullOrBlank()) {
            items.add("Download image" to { downloadUrl(src, tab) })
            if (!src.startsWith("data:")) {
                items.add("Open image in new tab" to { openNewTab(src, tab.incognito); Unit })
                items.add("Copy image link" to { copyText(src) })
            }
        }
        if (!media.isNullOrBlank() && media.startsWith("http")) items.add("Copy video link" to { copyText(media) })
        if (items.isEmpty()) return
        val title = (link ?: src ?: media ?: "").take(120)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("link", text))
        if (Build.VERSION.SDK_INT < 33) toast("Link copied")
    }

    // =====================================================================
    // Downloads (the engine hands the file over; it is saved in Downloads)
    // =====================================================================
    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    private fun snack(text: String) {
        Snackbar.make(content, text, Snackbar.LENGTH_LONG)
            .setAction("View") { openLibrary(LibraryActivity.MODE_DOWNLOADS) }
            .show()
    }

    /** "Download link" / "Download image": the engine fetches it with the site's cookies. */
    private fun downloadUrl(url: String, tab: Tab) {
        if (url.startsWith("data:")) {
            toast("This picture can't be saved")
            return
        }
        val req = WebRequest.Builder(url).referrer(tab.url).build()
        toast("Downloading…")
        GeckoWebExecutor(runtime).fetch(req).accept({ res -> if (res != null) saveResponse(res) }, { e ->
            toast("Download failed: ${e?.message ?: "error"}")
        })
    }

    /** Name of the file from the server's headers or the address. */
    private fun fileName(response: WebResponse, mime: String): String {
        val cd = response.headers.entries.firstOrNull { it.key.equals("content-disposition", true) }?.value ?: ""
        var name = Regex("filename\\*=(?:UTF-8'')?([^;]+)", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
            ?.let { Uri.decode(it.trim('"', ' ')) }
            ?: Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)?.trim()
            ?: Uri.parse(response.uri).lastPathSegment
            ?: ""
        name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(120)
        if (name.isBlank()) name = "download_${System.currentTimeMillis()}"
        if (!name.contains('.')) {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { name += ".$it" }
        }
        return name
    }

    private fun saveResponse(response: WebResponse) {
        val body: InputStream? = response.body
        if (body == null) {
            toast("Nothing to download")
            return
        }
        if (needsStoragePermission()) {
            pendingStorageAction = { saveResponse(response) }
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        val type = response.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value
        var mime = (type ?: "application/octet-stream").substringBefore(';').trim()
        val name = fileName(response, mime)
        if (name.endsWith(".apk", true)) mime = "application/vnd.android.package-archive"
        val total = response.headers.entries.firstOrNull { it.key.equals("content-length", true) }?.value?.toLongOrNull() ?: -1L
        val bar = Snackbar.make(content, "Downloading $name", Snackbar.LENGTH_INDEFINITE)
        bar.show()
        Thread {
            try {
                val saved: String
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("Could not create file")
                    contentResolver.openOutputStream(uri)?.use { os -> copyWithProgress(body, os, total, name, bar) }
                        ?: throw IOException("Could not write file")
                    saved = uri.toString()
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    val f = File(dir, name)
                    f.outputStream().use { os -> copyWithProgress(body, os, total, name, bar) }
                    saved = f.absolutePath
                }
                handler.post {
                    bar.dismiss()
                    Store.addDownload(-System.currentTimeMillis(), name, saved)
                    snack("Saved to Downloads: $name")
                }
            } catch (e: Exception) {
                handler.post {
                    bar.dismiss()
                    toast("Download failed: ${e.message}")
                }
            } finally {
                try {
                    body.close()
                } catch (_: Exception) {
                }
            }
        }.start()
    }

    private fun copyWithProgress(input: InputStream, out: java.io.OutputStream, total: Long, name: String, bar: Snackbar) {
        val buf = ByteArray(64 * 1024)
        var done = 0L
        var lastShown = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            val now = System.currentTimeMillis()
            if (now - lastShown > 500) {
                lastShown = now
                val text = if (total > 0) "Downloading $name  ${done * 100 / total}%" else "Downloading $name  ${done / 1024} KB"
                handler.post { bar.setText(text) }
            }
        }
    }

    /** Saves a stream (for example a page as PDF) into Downloads. */
    private fun saveStream(input: InputStream, name: String, mime: String) {
        val bar = Snackbar.make(content, "Saving $name", Snackbar.LENGTH_INDEFINITE)
        bar.show()
        Thread {
            try {
                val saved: String
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("Could not create file")
                    contentResolver.openOutputStream(uri)?.use { os -> input.copyTo(os) } ?: throw IOException("Could not write file")
                    saved = uri.toString()
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    val f = File(dir, name)
                    f.outputStream().use { os -> input.copyTo(os) }
                    saved = f.absolutePath
                }
                handler.post {
                    bar.dismiss()
                    Store.addDownload(-System.currentTimeMillis(), name, saved)
                    snack("Saved to Downloads: $name")
                }
            } catch (e: Exception) {
                handler.post {
                    bar.dismiss()
                    toast("Save failed: ${e.message}")
                }
            } finally {
                try {
                    input.close()
                } catch (_: Exception) {
                }
            }
        }.start()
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
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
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
        val finder = t.session.finder
        fun show(r: GeckoSession.FinderResult?) {
            count.text = if (r == null || !r.found) "0/0" else "${r.current}/${r.total}"
        }
        fun find(q: String?, flags: Int) {
            finder.find(q, flags).accept({ r -> show(r) }, { _ -> count.text = "" })
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString() ?: ""
                if (q.isEmpty()) {
                    finder.clear()
                    count.text = ""
                } else find(q, 0)
            }
        })
        input.setOnEditorActionListener { _, _, _ -> find(null, 0); true }
        bar.addView(input, LinearLayout.LayoutParams(0, dp(40), 1f))
        bar.addView(count)
        bar.addView(button("▲") { find(null, GeckoSession.FINDER_FIND_BACKWARDS) })
        bar.addView(button("▼") { find(null, 0) })
        bar.addView(button("✕") { closeFindBar() })
        root.addView(bar, root.indexOfChild(content))
        findBar = bar
        input.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0)
    }

    private fun closeFindBar() {
        val bar = findBar ?: return
        current?.let { t -> if (t.session.isOpen) t.session.finder.clear() }
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(bar.windowToken, 0)
        root.removeView(bar)
        findBar = null
    }

    /** Translate the whole page with Google Translate. */
    private fun translatePage() {
        val t = current ?: return
        val url = t.url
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

    /** The page as a PDF file in Downloads. */
    private fun savePdf() {
        val t = current ?: return
        val name = (t.title.ifBlank { Uri.parse(t.url).host ?: "Page" })
            .replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(60) + ".pdf"
        toast("Making PDF…")
        t.session.saveAsPdf().accept({ stream ->
            if (stream != null) saveStream(stream, name, "application/pdf") else toast("PDF could not be made")
        }, { e -> toast("PDF could not be made: ${e?.message ?: "error"}") })
    }

    /** A shortcut to this page on the phone's home screen. */
    private fun addToHomeScreen() {
        val t = current ?: return
        val url = t.url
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
        paint.color = 0xFFF2C14E.toInt()
        paint.textSize = size * 0.5f
        paint.textAlign = android.graphics.Paint.Align.CENTER
        val letter = (Uri.parse(url).host ?: "W").removePrefix("www.").take(1).uppercase()
        c.drawText(letter, size / 2f, size * 0.68f, paint)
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

    private fun readingMode() {
        val port = current?.port
        if (port == null) {
            toast("Reading mode is not ready on this page yet. Try again when the page has loaded.")
            return
        }
        port.postMessage(JSONObject().put("type", "reader"))
    }

    private fun readerReply(data: JSONObject?) {
        if (data == null) {
            toast("Reading mode is not available on this page"); return
        }
        val arr = data.optJSONArray("paras")
        val paras = ArrayList<String>()
        if (arr != null) for (i in 0 until arr.length()) paras.add(arr.optString(i))
        if (paras.isEmpty()) toast("No article text found on this page")
        else showReader(data.optString("title"), paras)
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

