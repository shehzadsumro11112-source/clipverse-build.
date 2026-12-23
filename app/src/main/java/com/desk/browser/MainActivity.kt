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
import android.view.Gravity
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
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.snackbar.Snackbar
import org.json.JSONArray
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
 * Rayan Browser on GeckoView (Firefox's engine). Google sign-in works inside the browser,
 * which an Android WebView browser is not allowed to do.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        /** tab group colours (the index is saved with the tab) */
        val GROUP_COLORS = listOf(
            Color.parseColor("#1A73E8"), Color.parseColor("#D93025"), Color.parseColor("#F9AB00"), Color.parseColor("#1E8E3E"),
            Color.parseColor("#D01884"), Color.parseColor("#9334E6"), Color.parseColor("#12B5CB"), Color.parseColor("#FA7B17")
        )
        val GROUP_NAMES = arrayOf("Blue", "Red", "Yellow", "Green", "Pink", "Purple", "Cyan", "Orange")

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
    /** screens added in 3.1 (passwords, privacy & security, backup, screenshot) */
    private val extras = Extras(this, { s -> toast(s) }, { restartApp() })
    private lateinit var pullWatch: PullWatcher
    private lateinit var videoCtl: VideoControls
    private var pendingSave: Runnable? = null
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
    private lateinit var homeCard: LinearLayout
    private lateinit var ivHomeQr: ImageView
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
            if (uris.isNullOrEmpty()) {
                result.complete(prompt.dismiss())
                return@registerForActivityResult
            }
            // the files are copied into the app first (like Chrome): the engine cannot read some phone
            // folders (Downloads, other apps' files) itself, and the website then got an empty file
            val picked: Array<Uri> = uris
            Thread {
                val copies = picked.mapNotNull { u -> try { FolderCopy.copyFile(this, u) } catch (e: Exception) { null } }
                runOnUiThread {
                    when {
                        copies.isEmpty() -> {
                            toast("This file could not be read")
                            result.complete(prompt.dismiss())
                        }
                        copies.size == 1 -> result.complete(prompt.confirm(this, Uri.fromFile(copies[0])))
                        else -> result.complete(prompt.confirm(this, copies.map { Uri.fromFile(it) }.toTypedArray()))
                    }
                }
            }.start()
        }

    /** Folder upload: the chosen folder (and everything inside) is copied into the app, then given to the website. */
    private val folderLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val pending = pendingFile ?: return@registerForActivityResult
            pendingFile = null
            val (prompt, result) = pending
            val tree = res.data?.data
            if (res.resultCode != RESULT_OK || tree == null) {
                result.complete(prompt.dismiss())
                return@registerForActivityResult
            }
            // A normal folder is copied into the app first (with its sub-folders): the website then gets plain
            // files from the app's own storage, which works for every folder of the phone. A very big folder
            // is handed to the engine, which reads it itself.
            toast("Preparing the folder…")
            Thread {
                val dir = try { FolderCopy.copy(this, tree, 400, 200L * 1024 * 1024) } catch (e: Exception) { null }
                val hasFiles = dir != null && dir.walkTopDown().any { it.isFile }
                runOnUiThread {
                    if (dir != null && hasFiles) {
                        result.complete(prompt.confirm(this, Uri.fromFile(dir)))
                    } else {
                        try {
                            result.complete(prompt.confirm(this, tree))
                        } catch (e: Exception) {
                            toast("This folder could not be read")
                            result.complete(prompt.dismiss())
                        }
                    }
                }
            }.start()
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
            val offline = data?.getLongExtra(LibraryActivity.EXTRA_OFFLINE, 0L) ?: 0L
            if (res.resultCode == RESULT_OK && offline != 0L) {
                val page = OfflinePages.load(this, offline)
                if (page != null) showReader(page.title, page.paras) else toast("This saved page could not be opened")
            } else if (res.resultCode == RESULT_OK && !url.isNullOrBlank()) {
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
        Vault.init(this)
        AppCompatDelegate.setDefaultNightMode(nightModeFor(Store.theme))
        super.onCreate(savedInstanceState)
        // the engine starts while the screen is built, so the first page is not kept waiting
        Engine.warmUp(this)
        HlsService.listener = { name, uri, error ->
            if (uri != null) snack("Saved to Downloads: $name") else if (error != "Cancelled") toast("Download failed: $error")
        }
        setContentView(R.layout.activity_main)
        bindViews()
        geckoView = GeckoView(this)
        webContainer.addView(
            geckoView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // pull down to refresh: nothing is installed on the page unless the setting is ON
        pullWatch = PullWatcher(webContainer)
        pullWatch.atTop = { (current?.scrollY ?: 0) <= 0 && current?.isHome == false }
        pullWatch.onRefresh = { current?.let { if (!it.isHome && it.session.isOpen) it.session.reload() } }
        // full screen video: volume / brightness / jump gestures, turn-screen and speed buttons
        videoCtl = VideoControls(
            this, webContainer,
            { fullScreenTab?.let { it.hasVideo || isYouTube(it.url) } == true }
        ) { msg ->
            fullScreenTab?.let { ft ->
                for (port in ft.videoPorts.toList()) {
                    try {
                        port.postMessage(msg)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        applyPull()
        setupVideoButton()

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
                // the tabs still start below the camera, so nothing is hidden behind it
                v.setPadding(0, if (fullScreenTab != null) 0 else cut.top, 0, ime.bottom)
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

        Engine.onPicturesHeld = { sites -> runOnUiThread { picturesHeld(sites) } }
        setupToolbar()
        setupHome()
        watchNetwork()
        reader.onMessage = { m -> toast(m) }
        reader.onProgress = { i, n, done -> readBarProgress(i, n, done) }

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
                    t.pinned = u in Store.pinnedUrls
                    t.url = u
                    t.title = u
                }
            }
            Store.savedGroups().forEachIndexed { i, g ->
                val tab = tabs.getOrNull(i)
                if (tab != null && g.isNotBlank()) {
                    val parts = g.split("\t", limit = 2)
                    tab.groupColor = (parts[0].toIntOrNull() ?: 0).coerceIn(0, GROUP_COLORS.size - 1)
                    tab.group = parts.getOrElse(1) { "" }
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
        if (current?.isHome == true) refreshHomeCard()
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
        Store.flush()
    }

    /** the phone is short of memory: only the page on the screen and the newest other pages stay awake */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level in 15..19) sleepOldTabs(1) else if (level in 10..14) sleepOldTabs(2) else if (level >= 60) sleepOldTabs(1)
    }

    /** closes the app and starts it again (the engine reads HTTPS-only and secure DNS only when it starts) */
    private fun restartApp() {
        saveSession()
        Store.flush()
        val i = packageManager.getLaunchIntentForPackage(packageName) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val pi = android.app.PendingIntent.getActivity(
            this, 7, i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_CANCEL_CURRENT
        )
        (getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager)
            .set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 500, pi)
        finishAndRemoveTask()
        handler.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 250)
    }

    override fun onStart() {
        super.onStart()
        onScreen = true
    }

    override fun onStop() {
        super.onStop()
        onScreen = false
        if (inPip) {
            // the floating window was closed: the video stops
            current?.media?.pause()
            return
        }
        // YouTube never plays in the background; other sites only when the setting is on
        for (t in tabs) {
            if ((t.mediaPlaying || t.videoPlaying) && (isYouTube(t.url) || !Store.backgroundPlay)) t.media?.pause()
        }
    }

    /** Home button or app switch while a video plays: it becomes a small floating window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val t = current ?: return
        if (Store.autoPip && (t.mediaPlaying || t.videoPlaying) && canPip(t) && !inPip) enterPip(fromUser = false)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        val t = current
        if (inPip) {
            hideVideoButton()
            tabStrip.isVisible = false
            toolbar.isVisible = false
            progressBar.isVisible = false
            findBar?.isVisible = false
            readBar?.isVisible = false
        } else {
            t?.let { tab -> for (p in tab.videoPorts) p.postMessage(JSONObject().put("type", "pip").put("on", false)) }
            val full = fullScreenTab != null
            tabStrip.isVisible = !full
            toolbar.isVisible = !full
            findBar?.isVisible = !full
            readBar?.isVisible = reader.speaking || reader.paused
            updateUi()
        }
    }

    override fun onDestroy() {
        Engine.onPicturesHeld = null
        unwatchNetwork()
        reader.shutdown()
        MediaService.stop(this)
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
        Store.saveGroups(normal.map { if (it.group.isBlank()) "" else "${it.groupColor}\t${it.group}" })
        Store.pinnedUrls = normal.filter { it.pinned }.map { it.pendingUrl ?: it.url }.toSet()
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
        homeCard = findViewById(R.id.homeCard)
        ivHomeQr = findViewById(R.id.ivHomeQr)
        ivHomeQr.setOnClickListener { scanQr() }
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
        // typing happens on the browser's own search page (Rayan Search)
        etAddress.isFocusable = false
        etAddress.isFocusableInTouchMode = false
        etAddress.setOnClickListener {
            val t = current
            openSearch(if (t == null || t.isHome) "" else (t.pendingUrl ?: t.url))
        }
    }

    private val searchLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val q = res.data?.getStringExtra(SearchActivity.EXTRA_QUERY)
            if (res.resultCode == RESULT_OK && !q.isNullOrBlank()) loadInCurrent(q)
        }

    private fun openSearch(prefill: String) {
        searchLauncher.launch(
            Intent(this, SearchActivity::class.java)
                .putExtra(SearchActivity.EXTRA_TEXT, prefill)
                .putExtra(SearchActivity.EXTRA_INCOGNITO, current?.incognito == true)
        )
    }

    private fun setupHome() {
        etHomeSearch.isFocusable = false
        etHomeSearch.isFocusableInTouchMode = false
        etHomeSearch.setOnClickListener { openSearch("") }
        homeSearchBox.setOnClickListener { openSearch("") }
        ivHomeSearch.setOnClickListener { openSearch("") }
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
            t.url = prepare(t, UrlUtil.toUrl(url, Store.searchEngine))
            t.pendingUrl = t.url
        } else if (blank) {
            t.isHome = false
        }
        if (select) selectTab(t) else renderTabs()
        return t
    }

    private fun ensureOpen(t: Tab) {
        // a pop-up is opened by the engine, linked to its opener (sign-in windows need that link)
        if (t.opening) return
        if (!t.session.isOpen) t.session.open(runtime)
    }

    private fun selectTab(t: Tab) {
        val prev = current
        current = t
        hideVideoButton()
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
        t.lastUsed = System.currentTimeMillis()
        sleepOldTabs()
    }

    /** Keeps the 5 most recently used pages awake; older ones reload when opened again. */
    private fun sleepOldTabs(keep: Int = 4) {
        tabs.filter {
            it !== current && !it.pinned && !it.incognito && !it.isHome && !it.opening &&
                !it.loading && !it.mediaPlaying && it.pendingUrl == null &&
                it.session.isOpen && it.url.startsWith("http")
        }.sortedByDescending { it.lastUsed }.drop(keep).forEach {
            it.pendingUrl = it.url
            it.session.close()
            it.port = null
            it.videoPorts.clear()
            it.hasVideo = false
            it.canBack = false
            it.canForward = false
        }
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
        // its sound stops with it, and so does the notification
        if (t.media != null && NowPlaying.media === t.media) MediaService.stop(this)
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
            (if (t.incognito) "🕶 " else "") + (if (t === current) "● " else "") +
                (if (t.group.isNotBlank()) "[${t.group}] " else "") + name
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
            title.text = groupLabel(t, if (t.pinned) "📌 " + tabTitle(t) else tabTitle(t))
            close.visibility = if (t.pinned) View.GONE else View.VISIBLE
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
            v.setOnLongClickListener {
                tabMenu(t, v)
                true
            }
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
        s.mediaSessionDelegate = Media(t)
        applyScrollWatch(t)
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
        // the video download button (every frame of the page connects on its own)
        t.session.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                t.videoPorts.add(port)
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val o = message as? JSONObject ?: return
                        when (o.optString("type")) {
                            "state" -> handler.post { videoState(t, o) }
                            "video" -> handler.post { videoReplies.add(o) }
                            "pipsize" -> handler.post { pipSize(t, o.optInt("w"), o.optInt("h")) }
                        }
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        t.videoPorts.remove(port)
                    }
                })
            }
        }, "clipverse_video")
        // saved passwords (fill on sign-in pages, ask to save after a sign-in)
        t.session.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                t.passPort = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val o = message as? JSONObject ?: return
                        handler.post { passMessage(t, port, o) }
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        if (t.passPort === port) t.passPort = null
                    }
                })
            }
        }, "rayan_pass")
    }

    /**
     * Only while "Pull down to refresh" is ON the page tells the app how far it is scrolled.
     * When it is OFF no scroll listener is installed at all, so scrolling is exactly as before.
     */
    private fun applyPull() {
        if (Store.pullRefresh) pullWatch.attach() else pullWatch.detach()
        for (x in tabs) applyScrollWatch(x)
        updateTouchWatch()
    }

    /**
     * The one touch watcher of the page. It never takes a touch away from the page (it always answers "not
     * handled"). It (1) shows the video button again after a tap, as before, (2) feeds pull to refresh while that
     * setting is ON, (3) feeds the video controls while a video is full screen.
     */
    private fun updateTouchWatch() {
        geckoView.setOnTouchListener { v, ev ->
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) current?.let { if (it.hasVideo) showVideoButton(it) }
            if (Store.pullRefresh) pullWatch.onTouch(v, ev)
            if (fullScreenTab != null && Store.videoGestures) videoCtl.onTouch(v, ev)
            false
        }
    }

    private fun applyScrollWatch(t: Tab) {
        t.scrollY = 0
        t.session.scrollDelegate = if (Store.pullRefresh) object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                t.scrollY = scrollY
            }
        } else null
    }

    private fun passMessage(t: Tab, port: WebExtension.Port, o: JSONObject) {
        // private tabs never save or fill anything
        if (t.incognito || !Vault.available) return
        when (o.optString("type")) {
            "need" -> {
                // a password box is on the page: if a sign-in was just sent, it probably did not work
                pendingSave?.let { handler.removeCallbacks(it) }
                pendingSave = null
                if (!o.optBoolean("secure")) return
                val host = o.optString("host")
                val logins = Vault.forHost(host)
                if (logins.isEmpty()) return
                fun reply(l: Vault.Login) {
                    try {
                        port.postMessage(
                            JSONObject().put("type", "fill")
                                .put("logins", JSONArray().put(JSONObject().put("u", l.user).put("p", l.pass)))
                        )
                    } catch (_: Exception) {
                    }
                }
                if (logins.size == 1) reply(logins[0]) else extras.choose(host, logins) { l -> if (l != null) reply(l) }
            }
            "save" -> {
                if (!Store.savePasswords) return
                val host = Vault.clean(o.optString("host"))
                val user = o.optString("user")
                val pass = o.optString("pass")
                if (host.isEmpty() || pass.isEmpty() || host in Vault.never()) return
                val res = Vault.check(host, user, pass)
                if (res == Vault.Result.SAME) return
                pendingSave?.let { handler.removeCallbacks(it) }
                val r = Runnable {
                    pendingSave = null
                    if (!isFinishing) extras.askSave(host, user, pass, res == Vault.Result.UPDATED)
                }
                pendingSave = r
                handler.postDelayed(r, 1800)
            }
        }
    }

    // ---------- the video download button (drawn by the app over the page, like UC) ----------
    private lateinit var videoBtn: ImageView
    private val hideVideoBtn = Runnable { hideVideoButton() }
    private val videoReplies = ArrayList<JSONObject>()

    private fun setupVideoButton() {
        videoBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_video_download)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x99000000.toInt())
            }
            val pad = dp(10)
            setPadding(pad, pad, pad, pad)
            elevation = dp(4f)
            contentDescription = "Download video"
            visibility = View.GONE
            setOnClickListener { askVideo() }
        }
        webContainer.addView(videoBtn, FrameLayout.LayoutParams(dp(44), dp(44)))
        // a tap on the page shows the button again while the page has a video (done in updateTouchWatch)
        updateTouchWatch()
    }

    private fun hideVideoButton() {
        if (!::videoBtn.isInitialized) return
        handler.removeCallbacks(hideVideoBtn)
        if (videoBtn.visibility != View.VISIBLE) return
        videoBtn.animate().alpha(0f).setDuration(220).withEndAction { videoBtn.visibility = View.GONE }.start()
    }

    private fun isSearchPage(url: String): Boolean {
        val u = try { Uri.parse(url) } catch (e: Exception) { return false }
        val host = (u.host ?: "").lowercase().removePrefix("www.").removePrefix("m.")
        val path = u.path ?: ""
        return (host.startsWith("google.") && (path.startsWith("/search") || path == "/" || path.isEmpty())) ||
            (host == "bing.com" && path.startsWith("/search")) || host == "duckduckgo.com" ||
            host.endsWith("search.yahoo.com")
    }

    private fun showVideoButton(t: Tab) {
        if (!::videoBtn.isInitialized || !Store.videoButton || inPip || t !== current || t.isHome || isYouTube(t.url)) return
        // only on a video stream the user is watching: not on search pages, previews or silent clips
        if (!t.watching || isSearchPage(t.url)) {
            hideVideoButton()
            return
        }
        val w = webContainer.width
        val h = webContainer.height
        if (w == 0 || h == 0) return
        val size = dp(44)
        val r = t.videoRect
        var x: Float
        var y: Float
        if (r != null && r[2] - r[0] > dp(100) && r[3] - r[1] > dp(60) && r[3] > 0 && r[1] < h) {
            // bottom right corner of the video, above the player's own control bar
            x = r[2] - size - dp(10)
            y = r[3] - size - dp(48)
            if (y < r[1] + dp(8)) y = r[1] + dp(8)
        } else {
            x = (w - size - dp(16)).toFloat()
            y = (h - size - dp(96)).toFloat()
        }
        x = x.coerceIn(dp(4).toFloat(), (w - size - dp(4)).toFloat())
        y = y.coerceIn(dp(4).toFloat(), (h - size - dp(4)).toFloat())
        videoBtn.x = x
        videoBtn.y = y
        videoBtn.bringToFront()
        if (videoBtn.visibility != View.VISIBLE) {
            videoBtn.alpha = 0f
            videoBtn.visibility = View.VISIBLE
        }
        videoBtn.animate().alpha(1f).setDuration(180).start()
        handler.removeCallbacks(hideVideoBtn)
        handler.postDelayed(hideVideoBtn, 3500)
    }

    /** The page (or one of its frames) says it has a video, and where it is. */
    private fun videoState(t: Tab, o: JSONObject) {
        val first = !t.hasVideo
        t.hasVideo = true
        t.videoReports++
        t.videoPlaying = o.optBoolean("playing")
        // a real video being watched: playing with sound, longer than a minute (or live), not a small preview
        val dur = o.optDouble("duration", 0.0)
        if (t.videoPlaying && !o.optBoolean("muted") && (dur >= 60 || dur < 0) &&
            o.optDouble("cw", 0.0) >= 200 && o.optDouble("ch", 0.0) >= 110
        ) t.watching = true
        if (o.optInt("w") > 0 && o.optInt("h") > 0) {
            t.videoW = o.optInt("w")
            t.videoH = o.optInt("h")
            // the size arrived after the video went full screen: turn to landscape now (only if the person did not turn it)
            if (fullScreenTab === t && Store.videoAutoLandscape && t.videoW > t.videoH &&
                requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR
            ) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        if (o.optBoolean("top")) {
            val a = o.optJSONArray("rect")
            if (a != null && a.length() == 4) t.videoRect = FloatArray(4) { a.optDouble(it).toFloat() }
        }
        if (t !== current) return
        when (o.optString("why")) {
            // while the video just plays, the button stays hidden after its few seconds (like UC);
            // scrolling only moves it if it is showing
            "poll" -> if (first) showVideoButton(t)
            "scroll" -> if (videoBtn.visibility == View.VISIBLE) showVideoButton(t)
            else -> showVideoButton(t)
        }
    }

    /** Button tapped: every frame of the page answers with its video; the best answer opens the sheet. */
    private fun askVideo(fromMenu: Boolean = false) {
        val t = current ?: return
        if (t.isHome) return
        if (isYouTube(t.url)) {
            toast("YouTube videos can't be downloaded")
            return
        }
        if (t.videoPorts.isEmpty()) {
            // the page helper is not running in this page: say what we know, offer a reload
            AlertDialog.Builder(this)
                .setTitle("Video finder status")
                .setMessage(videoStatus(t) + "\n\nThe video finder is not connected to this page. Reload the page and play the video again.")
                .setPositiveButton("Reload") { _, _ -> t.session.reload() }
                .setNegativeButton("Close", null)
                .show()
            return
        }
        handler.removeCallbacks(hideVideoBtn)
        videoReplies.clear()
        val msg = JSONObject().put("type", "collect")
        for (p in t.videoPorts.toList()) try {
            p.postMessage(msg)
        } catch (_: Exception) {
        }
        handler.postDelayed({
            hideVideoButton()
            if (current !== t) return@postDelayed
            val withFile = videoReplies.filter { (it.optJSONArray("items")?.length() ?: 0) > 0 }
            val withStream = videoReplies.filter { (it.optJSONArray("streams")?.length() ?: 0) > 0 }
            val best = withFile.firstOrNull { it.optBoolean("top") } ?: withFile.firstOrNull()
                ?: withStream.firstOrNull { it.optBoolean("top") }?.also { top ->
                    // the playlist is often found by a frame (the player), the title by the page
                    if (top.optString("title").isBlank()) top.put("title", t.title)
                } ?: withStream.firstOrNull()?.also { f ->
                    videoReplies.firstOrNull { it.optBoolean("top") }?.optString("title")?.takeIf { it.isNotBlank() }?.let { f.put("title", it) }
                }
                ?: videoReplies.firstOrNull { it.optBoolean("top") } ?: videoReplies.firstOrNull()
                ?: JSONObject().put("title", t.title).put("page", t.url).put("streamed", false)
            if (best.optString("title").isBlank()) best.put("title", t.title)
            showVideoSheet(t, best)
        }, 700)
    }

    // the page's sound and video player: a playing video shows the download button
    inner class Media(private val tab: Tab) : org.mozilla.geckoview.MediaSession.Delegate {
        private fun seen() {
            tab.playerEvents++
            tab.hasVideo = true
            if (tab === current) showVideoButton(tab)
        }

        override fun onActivated(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            tab.media = mediaSession
            seen()
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            if (tab.media === mediaSession) tab.media = null
            tab.mediaPlaying = false
            if (NowPlaying.media === mediaSession) MediaService.stop(this@MainActivity)
        }

        override fun onMetadata(
            session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession,
            meta: org.mozilla.geckoview.MediaSession.Metadata
        ) {
            tab.mediaTitle = meta.title ?: ""
            if (NowPlaying.media === mediaSession) {
                NowPlaying.title = tab.mediaTitle.ifBlank { tab.title }
                MediaService.refresh(this@MainActivity, onScreen)
            }
        }

        override fun onPlay(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            tab.media = mediaSession
            tab.mediaPlaying = true
            seen()
            // notification with Play / Pause, so it can go on in the background (never for YouTube)
            if (Store.backgroundPlay && !isYouTube(tab.url) && !tab.incognito) {
                NowPlaying.media = mediaSession
                NowPlaying.title = tab.mediaTitle.ifBlank { tab.title }
                NowPlaying.site = Uri.parse(tab.url).host?.removePrefix("www.") ?: ""
                NowPlaying.playing = true
                MediaService.refresh(this@MainActivity, onScreen)
            }
        }

        override fun onPause(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            tab.mediaPlaying = false
            seen()
            if (NowPlaying.media === mediaSession) {
                NowPlaying.playing = false
                MediaService.refresh(this@MainActivity, onScreen)
            }
        }

        override fun onStop(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            tab.mediaPlaying = false
            if (NowPlaying.media === mediaSession) MediaService.stop(this@MainActivity)
        }
        override fun onFullscreen(
            session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession, enabled: Boolean,
            meta: org.mozilla.geckoview.MediaSession.ElementMetadata?
        ) {
            tab.videoRect = null
            seen()
        }
    }

    private fun isYouTube(url: String): Boolean {
        val h = (Uri.parse(url).host ?: "").lowercase()
        return listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "youtubekids.com", "googlevideo.com")
            .any { h == it || h.endsWith(".$it") }
    }

    /** The sheet that opens from the video button: title, length, quality and "Download to device". */
    private fun videoStatus(t: Tab): String =
        "Browser " + (try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }) + "\nHelper: " + Engine.helperStatus +
            "\nPage connections: " + t.videoPorts.size + "\nVideo reports: " + t.videoReports +
            "\nPlayer events: " + t.playerEvents + "\nVideo seen: " + (if (t.hasVideo) "yes" else "no")

    private fun showVideoSheet(t: Tab, o: JSONObject) {
        if (!Store.videoButton) return
        val page = o.optString("page")
        if (isYouTube(page) || isYouTube(t.url)) {
            toast("YouTube videos can't be downloaded")
            return
        }
        val list = o.optJSONArray("items")
        val items = ArrayList<Pair<String, String>>()
        if (list != null) for (i in 0 until list.length()) {
            val it = list.optJSONObject(i) ?: continue
            val u = it.optString("url")
            if (u.startsWith("http") && !isYouTube(u)) items.add(u to it.optString("label", "Video"))
        }
        val p = palette()
        val dialog = BottomSheetDialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
            background = rounded(p.toolbar, dp(18f))
        }
        fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        box.addView(text("Download video", 18f, p.text, true).apply { gravity = android.view.Gravity.CENTER })
        val title = o.optString("title").ifBlank { Uri.parse(page).host ?: "Video" }
        box.addView(text(title, 14f, p.text).apply { maxLines = 2; setPadding(0, dp(12), 0, 0) })
        val secs = o.optDouble("duration", 0.0).toInt()
        val length = if (secs >= 3600) String.format("%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60)
        else String.format("%d:%02d", secs / 60, secs % 60)
        if (secs > 0) box.addView(text(length + "   •   " + (Uri.parse(page).host ?: ""), 12f, p.hint))
        val streams = ArrayList<String>()
        o.optJSONArray("streams")?.let { a -> for (i in 0 until a.length()) a.optString(i).takeIf { it.startsWith("http") && !isYouTube(it) }?.let { streams.add(it) } }
        if (items.isEmpty() && streams.isNotEmpty()) {
            streamSheet(t, dialog, box, title, page, streams, secs, ::text)
        } else if (items.isEmpty()) {
            box.addView(text(
                if (o.optBoolean("streamed")) "This site plays the video in small pieces (streaming), so it can't be saved as one file."
                else "No video file found on this page.", 14f, p.text
            ).apply { setPadding(0, dp(16), 0, dp(4)) })
            box.addView(text(videoStatus(t), 11f, p.hint).apply { setPadding(0, dp(8), 0, dp(8)) })
            box.addView(com.google.android.material.button.MaterialButton(this).apply {
                text = "OK"
                setOnClickListener { dialog.dismiss() }
            })
        } else {
            var chosen = 0
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, dp(14)) }
            val chips = ArrayList<TextView>()
            fun paint() {
                for ((i, c) in chips.withIndex()) {
                    c.background = rounded(if (i == chosen) withAlpha(p.accent, 0.18f) else p.omnibox, dp(8f))
                    c.setTextColor(if (i == chosen) p.accent else p.text)
                }
            }
            for ((i, item) in items.withIndex()) {
                val c = text(item.second.uppercase(), 13f, p.text, true).apply {
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    setOnClickListener { chosen = i; paint() }
                }
                row.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
                chips.add(c)
            }
            paint()
            box.addView(HorizontalScrollView(this).apply { addView(row) })
            box.addView(com.google.android.material.button.MaterialButton(this).apply {
                text = "Download to device"
                setOnClickListener {
                    dialog.dismiss()
                    downloadUrl(items[chosen].first, t, videoName(title, items[chosen].first))
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
            box.addView(text("Only save videos you have the right to keep.", 11f, p.hint).apply {
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(8), 0, 0)
            })
        }
        dialog.setContentView(box)
        dialog.show()
    }

    /**
     * A streamed video: reads its playlists (in the background), shows the qualities and saves the chosen one
     * as an MP4 with the download service. Protected (encrypted) and live streams are refused.
     */
    private fun streamSheet(
        t: Tab, dialog: BottomSheetDialog, box: LinearLayout, title: String, page: String, streams: List<String>,
        secs: Int, label: (String, Float, Int, Boolean) -> TextView
    ) {
        val p = palette()
        val status = label("Finding the video qualities…", 14f, p.text, false).apply { setPadding(0, dp(16), 0, dp(8)) }
        box.addView(status)
        val bar = ProgressBar(this).apply { isIndeterminate = true }
        box.addView(bar, LinearLayout.LayoutParams(dp(36), dp(36)).apply { gravity = android.view.Gravity.CENTER_HORIZONTAL })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, dp(12)) }
        val scroll = HorizontalScrollView(this).apply { addView(row); visibility = View.GONE }
        box.addView(scroll)
        val go = com.google.android.material.button.MaterialButton(this).apply {
            text = "Download to device"
            isEnabled = false
        }
        box.addView(go, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        box.addView(label("Saved as MP4 in Downloads. You can close the browser while it downloads.\nOnly save videos you have the right to keep.", 11f, p.hint, false).apply {
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
        val executor = GeckoWebExecutor(runtime)
        fun read(url: String): String? = try {
            val res = executor.fetch(WebRequest.Builder(url).referrer(page).build()).poll(30_000)
            if (res != null && res.statusCode in 200..299) res.body?.use { String(it.readBytes()) } else null
        } catch (e: Throwable) {
            null
        }
        Thread {
            var found: List<HlsVariant> = emptyList()
            var problem: String? = null
            // a master playlist (with qualities) first; else one quality playlist
            val hls = streams.filter { !Regex("\\.mpd(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            for (u in hls) {
                val body = read(u) ?: continue
                if (!Hls.isPlaylist(body)) continue
                if (Hls.isMaster(body)) {
                    found = Hls.variants(body, u)
                    if (found.isNotEmpty()) break
                } else if (found.isEmpty()) {
                    val m = Hls.media(body, u)
                    when {
                        m.encrypted -> problem = "This video is protected (encrypted), so it can't be saved."
                        m.live -> problem = "This is a live stream, so it can't be saved."
                        m.segments.isNotEmpty() -> found = listOf(HlsVariant(u, 0, 0, 0, null))
                    }
                }
            }
            if (found.isEmpty() && problem == null) {
                problem = if (hls.isEmpty()) "This site uses a stream type (DASH) that can't be saved yet."
                else "The video's stream could not be read. Play the video for a few seconds and try again."
            }
            handler.post {
                bar.visibility = View.GONE
                if (found.isEmpty()) {
                    status.text = problem
                    go.text = "OK"
                    go.isEnabled = true
                    go.setOnClickListener { dialog.dismiss() }
                    return@post
                }
                status.text = "Choose the quality:"
                var chosen = 0
                val chips = ArrayList<TextView>()
                fun paint() {
                    for ((i, c) in chips.withIndex()) {
                        c.background = rounded(if (i == chosen) withAlpha(p.accent, 0.18f) else p.omnibox, dp(8f))
                        c.setTextColor(if (i == chosen) p.accent else p.text)
                    }
                }
                for ((i, v) in found.withIndex()) {
                    val c = label(qualityName(v, secs), 13f, p.text, true).apply {
                        setPadding(dp(16), dp(8), dp(16), dp(8))
                        setOnClickListener { chosen = i; paint() }
                    }
                    row.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
                    chips.add(c)
                }
                paint()
                scroll.visibility = View.VISIBLE
                go.isEnabled = true
                go.setOnClickListener {
                    dialog.dismiss()
                    val v = found[chosen]
                    askNotifications()
                    HlsService.start(this, v.url, v.audioUrl, title, page)
                    snack("Downloading: $title — tap View to see it in Downloads")
                }
            }
        }.start()
    }

    /** "720p · ~1.3 GB" or "5.0 Mbps · ~3.6 GB" (size from the stream's bit rate and the video's length). */
    private fun qualityName(v: HlsVariant, secs: Int): String {
        val rate = if (v.bandwidth > 0) String.format(java.util.Locale.US, "%.1f Mbps", v.bandwidth / 1e6) else ""
        val name = if (v.height > 0) "${v.height}p" else rate.ifEmpty { "Video" }
        val bytes = if (v.bandwidth > 0 && secs > 0) v.bandwidth * secs / 8 else 0L
        val size = when {
            bytes <= 0 -> ""
            bytes >= 1L shl 30 -> String.format(java.util.Locale.US, "  ·  ~%.1f GB", bytes / 1073741824.0)
            else -> "  ·  ~${bytes / 1048576} MB"
        }
        return name + size
    }

    /** Android 13+: the download notification needs this permission (the download works without it). */
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private val notifyPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun videoName(title: String, url: String): String {
        val ext = Uri.parse(url).lastPathSegment?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it in listOf("mp4", "webm", "mkv", "mov", "m4v", "3gp", "ogv") } ?: "mp4"
        val base = title.replace(Regex("[\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim().take(80)
        return (base.ifBlank { "video_" + System.currentTimeMillis() }) + "." + ext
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
            nt.opener = tab
            if (tab.desktop && !nt.desktop) setDesktop(nt, true, reload = false)
            // the engine opens the pop-up itself and keeps it linked to this page ("Continue with Google",
            // payment windows): it is shown only after that, never opened a second time by the browser
            nt.opening = true
            fun show(tries: Int) {
                if (!tabs.contains(nt)) return
                if (nt.session.isOpen || tries > 150) {
                    nt.opening = false
                    selectTab(nt)
                } else handler.postDelayed({ show(tries + 1) }, 20)
            }
            handler.post { show(0) }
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
            val httpsNote = if (Store.httpsOnly && (uri ?: "").startsWith("http"))
                "<p style='color:#5f6368'>HTTPS-only mode is ON (Menu, Privacy &amp; security). Sites that only work with http:// do not open while it is on.</p>"
            else ""
            val safe = (uri ?: "").replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
            val html = "<html><head><meta name='viewport' content='width=device-width'><title>Page not opened</title></head>" +
                "<body style='font-family:sans-serif;padding:24px;color:#202124'>" +
                "<h2 style='font-weight:normal'>This page didn't open</h2><p>$why</p>" + httpsNote +
                "<p style='color:#5f6368;word-break:break-all'>$safe</p>" +
                "<p><a href=\"$safe\" style='display:inline-block;padding:10px 22px;background:#1a73e8;color:#fff;border-radius:20px;text-decoration:none'>Try again</a></p>" +
                "</body></html>"
            return GeckoResult.fromValue("data:text/html;charset=utf-8," + Uri.encode(html))
        }
    }

    // ---------- progress ----------
    inner class Progress(private val tab: Tab) : ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            tab.scrollY = 0
            tab.hasVideo = false
            tab.watching = false
            tab.videoRect = null
            if (tab === current) hideVideoButton()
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
            // the link opened a new tab only to download: like Chrome, close it and stay on the page
            val opener = tab.opener
            if (opener != null && !tab.painted && tabs.contains(tab)) {
                handler.post {
                    closeTab(tab)
                    if (tabs.contains(opener) && current !== opener) selectTab(opener)
                }
            }
        }

        override fun onFirstContentfulPaint(session: GeckoSession) {
            tab.painted = true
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
        requestedOrientation = if (on) {
            // a wide video turns the phone to landscape by itself (the turn button at the top right changes it)
            if (Store.videoAutoLandscape && (isYouTube(t.url) || t.videoW > t.videoH)) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR
        } else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (on && Store.videoGestures) videoCtl.activate() else videoCtl.deactivate()
        updateTouchWatch()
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
        val typed = UrlUtil.toUrl(input, Store.searchEngine)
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
        refreshHomeCard()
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
        ivHomeQr.imageTintList = ColorStateList.valueOf(p.hint)
        buildHomeCard(p)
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
        homeCard.isVisible = t.isHome && !t.incognito && Store.homeCard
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
    private val voiceLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val said = res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!said.isNullOrBlank()) loadInCurrent(said)
        }

    private fun startVoiceSearch() {
        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
        try {
            voiceLauncher.launch(i)
        } catch (e: android.content.ActivityNotFoundException) {
            toast("Voice search is not available on this phone")
        }
    }

    /** Long press on a tab: move it left or right. */
    private fun tabMenu(t: Tab, anchor: View) {
        val pm = PopupMenu(this, anchor)
        val i = tabs.indexOf(t)
        if (i > 0) pm.menu.add(0, 1, 0, "Move left")
        if (i >= 0 && i < tabs.size - 1) pm.menu.add(0, 2, 1, "Move right")
        pm.menu.add(0, 3, 2, "Close tab")
        if (!t.incognito && !t.isHome) pm.menu.add(0, 4, 3, if (t.pinned) "Unpin tab" else "Pin tab")
        pm.menu.add(0, 5, 4, if (t.group.isBlank()) "Add to group…" else "Move to another group…")
        if (t.group.isNotBlank()) {
            pm.menu.add(0, 6, 5, "Remove from group")
            pm.menu.add(0, 7, 6, "Rename group…")
            pm.menu.add(0, 8, 7, "Close all tabs in group")
        }
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                3 -> closeTab(t)
                4 -> {
                    t.pinned = !t.pinned
                    tabs.remove(t)
                    tabs.add(tabs.count { it.pinned }, t)
                    renderTabs()
                    saveSession()
                }
                5 -> groupDialog(t)
                6 -> {
                    t.group = ""
                    renderTabs()
                    saveSession()
                }
                7 -> renameGroup(t)
                8 -> closeGroup(t)
                else -> {
                    val to = if (item.itemId == 1) i - 1 else i + 1
                    java.util.Collections.swap(tabs, i, to)
                    renderTabs()
                    saveSession()
                }
            }
            true
        }
        pm.show()
    }

    // ---------- tab groups ----------
    /** the tab's title with a coloured dot (the first tab of a group also shows the group's name) */
    private fun groupLabel(t: Tab, base: CharSequence): CharSequence {
        if (t.group.isBlank()) return base
        val first = tabs.firstOrNull { it.group == t.group } === t
        val c = GROUP_COLORS[t.groupColor.coerceIn(0, GROUP_COLORS.size - 1)]
        val head = if (first) "● ${t.group.take(12)} · " else "● "
        val sp = SpannableString(head + base)
        sp.setSpan(ForegroundColorSpan(c), 0, head.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sp
    }

    private fun groupDialog(t: Tab) {
        val names = tabs.filter { it !== t || it.group != t.group }.map { it.group }.filter { it.isNotBlank() }.distinct()
        val items = (names + "New group…").toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Add to group")
            .setItems(items) { _, which ->
                if (which < names.size) {
                    val color = tabs.firstOrNull { it.group == names[which] }?.groupColor ?: 0
                    putInGroup(t, names[which], color)
                } else {
                    newGroup(t)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun newGroup(t: Tab) {
        val et = EditText(this)
        et.hint = "Group name"
        et.setSingleLine()
        AlertDialog.Builder(this)
            .setTitle("New group")
            .setView(padded(et))
            .setPositiveButton("Next") { _, _ ->
                val name = et.text.toString().trim()
                if (name.isEmpty()) {
                    toast("Type a name for the group")
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("Group colour")
                        .setItems(GROUP_NAMES) { _, which -> putInGroup(t, name, which) }
                        .show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun putInGroup(t: Tab, name: String, color: Int) {
        t.group = name
        t.groupColor = color
        // the tabs of a group sit next to each other
        if (!t.pinned && tabs.any { it !== t && it.group == name }) {
            tabs.remove(t)
            tabs.add(tabs.indexOfLast { it.group == name } + 1, t)
        }
        renderTabs()
        saveSession()
    }

    private fun renameGroup(t: Tab) {
        val old = t.group
        val et = EditText(this)
        et.setText(old)
        et.setSingleLine()
        AlertDialog.Builder(this)
            .setTitle("Rename group")
            .setView(padded(et))
            .setPositiveButton("OK") { _, _ ->
                val name = et.text.toString().trim()
                if (name.isNotEmpty()) {
                    for (x in tabs) if (x.group == old) x.group = name
                    renderTabs()
                    saveSession()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun closeGroup(t: Tab) {
        val g = t.group
        val members = tabs.filter { it.group == g && !it.pinned }
        AlertDialog.Builder(this)
            .setTitle("Close ${members.size} tabs of \"$g\"?")
            .setPositiveButton("Close") { _, _ -> members.toList().forEach { closeTab(it) } }
            .setNegativeButton("Cancel", null)
            .show()
    }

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
        for (id in listOf(
            R.id.action_find, R.id.action_translate, R.id.action_reader, R.id.action_print, R.id.action_add_home,
            R.id.action_video_download, R.id.action_listen, R.id.action_save_offline, R.id.action_source, R.id.action_site_clear
        )) {
            m.findItem(id).isVisible = onPage
        }
        m.findItem(R.id.action_pip).isVisible = t != null && canPip(t)
        m.findItem(R.id.action_data_saver).isChecked = Store.dataSaver
        val site = if (onPage) siteHost(t!!.url) else ""
        m.findItem(R.id.action_site_images).isVisible = Engine.saverActive && site.isNotEmpty()
        m.findItem(R.id.action_site_images).isChecked = site in Store.imageSites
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
            R.id.action_video_download -> askVideo(fromMenu = true)
            R.id.action_desktop -> t?.let {
                setDesktop(it, !it.desktop)
                // remembered for this site, like Chrome: next time it opens as desktop by itself
                DesktopSites.remember(it.url, it.desktop)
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
            R.id.action_voice -> startVoiceSearch()
            R.id.action_site_clear -> t?.let { tab ->
                val host = siteHost(tab.url)
                if (!tab.isHome && host.isNotEmpty()) AlertDialog.Builder(this)
                    .setTitle("Clear data of $host?")
                    .setMessage("Cookies, sign-in, cache and permissions of this site will be removed.")
                    .setPositiveButton("Clear") { _, _ ->
                        runtime.storageController.clearDataFromHost(
                            host, org.mozilla.geckoview.StorageController.ClearFlags.ALL
                        ).accept {
                            toast("Cleared: $host")
                            if (tab.session.isOpen) tab.session.reload()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            R.id.action_source -> t?.let {
                if (!it.isHome) openNewTab("view-source:" + it.url, it.incognito)
            }
            R.id.action_translate -> translatePage()
            R.id.action_reader -> readingMode()
            R.id.action_listen -> askReader("listen")
            R.id.action_save_offline -> askReader("offline")
            R.id.action_offline_pages -> openLibrary(LibraryActivity.MODE_OFFLINE)
            R.id.action_qr -> scanQr()
            R.id.action_pip -> enterPip(fromUser = true)
            R.id.action_data_saver -> {
                Store.dataSaver = !Store.dataSaver
                Engine.updateSaver(this, metered)
                toast(
                    when {
                        !Store.dataSaver -> "Data Saver OFF"
                        Engine.saverActive -> "Data Saver ON: no pictures, videos start only when you tap them"
                        else -> "Data Saver ON (works on mobile data; you are on Wi-Fi now)"
                    }
                )
                current?.let { if (!it.isHome) it.session.reload() }
            }
            R.id.action_site_images -> t?.let {
                val host = siteHost(it.url)
                val set = Store.imageSites.toMutableSet()
                if (!set.remove(host)) set.add(host)
                Store.imageSites = set
                Engine.pushSettings()
                toast(if (host in set) "Pictures ON for $host" else "Pictures OFF for $host")
                it.session.reload()
            }
            R.id.action_print -> savePdf()
            R.id.action_add_home -> addToHomeScreen()
            R.id.action_reopen -> reopenTab()
            R.id.action_page_dark -> {
                Store.pageDark = !Store.pageDark
                Engine.applySettings(this)
                toast(if (Store.pageDark) "Dark websites ON (light sites are turned dark too)" else "Dark websites OFF")
            }
            R.id.action_screenshot -> extras.screenshot(content)
            R.id.action_passwords -> extras.showPasswords()
            R.id.action_security -> extras.showSecurity { applyPull() }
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
        val swFast = v.findViewById<SwitchCompat>(R.id.swFast)
        swFast.isChecked = Store.fastMode
        val swZoom = v.findViewById<SwitchCompat>(R.id.swZoom)
        swZoom.isChecked = Store.alwaysZoom
        val swVideo = v.findViewById<SwitchCompat>(R.id.swVideoButton)
        swVideo.isChecked = Store.videoButton
        val swSaver = v.findViewById<SwitchCompat>(R.id.swDataSaver)
        swSaver.isChecked = Store.dataSaver
        val swSaverMobile = v.findViewById<SwitchCompat>(R.id.swSaverMobile)
        swSaverMobile.isChecked = Store.saverMobileOnly
        swSaverMobile.isEnabled = swSaver.isChecked
        swSaver.setOnCheckedChangeListener { _, on -> swSaverMobile.isEnabled = on }
        v.findViewById<TextView>(R.id.tvDataToday).text = dataTodayText()
        val swBg = v.findViewById<SwitchCompat>(R.id.swBackgroundPlay)
        swBg.isChecked = Store.backgroundPlay
        val swPip = v.findViewById<SwitchCompat>(R.id.swAutoPip)
        swPip.isChecked = Store.autoPip
        val swCard = v.findViewById<SwitchCompat>(R.id.swHomeCard)
        swCard.isChecked = Store.homeCard
        val rgEngine = v.findViewById<android.widget.RadioGroup>(R.id.rgEngine)
        rgEngine.check(
            when (Store.searchEngine) {
                SearchEngines.BING -> R.id.rbBing
                SearchEngines.DUCKDUCKGO -> R.id.rbDuck
                else -> R.id.rbGoogle
            }
        )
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
                if (swSaver.isChecked != Store.dataSaver || swSaverMobile.isChecked != Store.saverMobileOnly) {
                    Store.dataSaver = swSaver.isChecked
                    Store.saverMobileOnly = swSaverMobile.isChecked
                    val was = Engine.saverActive
                    Engine.updateSaver(this, metered)
                    if (was != Engine.saverActive) current?.let { if (!it.isHome) it.session.reload() }
                }
                Store.backgroundPlay = swBg.isChecked
                if (!Store.backgroundPlay) MediaService.stop(this)
                Store.autoPip = swPip.isChecked
                Store.searchEngine = when (rgEngine.checkedRadioButtonId) {
                    R.id.rbBing -> SearchEngines.BING
                    R.id.rbDuck -> SearchEngines.DUCKDUCKGO
                    else -> SearchEngines.GOOGLE
                }
                etHomeSearch.hint = "Search ${SearchEngines.name(Store.searchEngine)} or type a URL"
                if (swCard.isChecked != Store.homeCard) {
                    Store.homeCard = swCard.isChecked
                    updateUi()
                }
                if (swVideo.isChecked != Store.videoButton) {
                    Store.videoButton = swVideo.isChecked
                    if (!Store.videoButton) hideVideoButton()
                }
                if (swZoom.isChecked != Store.alwaysZoom) {
                    Store.alwaysZoom = swZoom.isChecked
                    Engine.applySettings(this)
                }
                if (swFast.isChecked != Store.fastMode) {
                    Store.fastMode = swFast.isChecked
                    Engine.applySettings(this)
                    current?.let { if (!it.isHome) it.session.reload() }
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
            // a website asks for a whole folder (Vercel Drop, Netlify Drop, Drive "upload folder"):
            // the phone's folder picker; the folder is copied for the website, with its sub-folders
            if (prompt.type == PromptDelegate.FilePrompt.Type.FOLDER) {
                pendingFile = Pair(prompt, r)
                try {
                    folderLauncher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
                } catch (e: Exception) {
                    pendingFile = null
                    toast("No folder picker found")
                    r.complete(prompt.dismiss())
                }
                return r
            }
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
                // data saver: videos start only when you tap play
                PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE, PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ->
                    GeckoResult.fromValue(
                        if (Engine.saverActive) PermissionDelegate.ContentPermission.VALUE_DENY
                        else PermissionDelegate.ContentPermission.VALUE_ALLOW
                    )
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
        if (e.type == ContentDelegate.ContextElement.TYPE_VIDEO && Store.videoButton && !isYouTube(tab.url)) {
            tab.hasVideo = true
            items.add(0, "Download video" to {
                val u = media ?: ""
                val o = JSONObject().put("title", tab.title).put("page", tab.url)
                if (u.startsWith("http") && !Regex("\\.(m3u8|mpd)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)) {
                    o.put("items", org.json.JSONArray().put(JSONObject().put("url", u).put("label", "Video")))
                } else o.put("streamed", u.isNotEmpty())
                showVideoSheet(tab, o)
            })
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
    private fun downloadUrl(url: String, tab: Tab, name: String? = null) {
        if (url.startsWith("data:")) {
            toast("This picture can't be saved")
            return
        }
        val req = WebRequest.Builder(url).referrer(tab.url).build()
        toast("Downloading…")
        GeckoWebExecutor(runtime).fetch(req).accept({ res -> if (res != null) saveResponse(res, name) }, { e ->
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

    private fun saveResponse(response: WebResponse, nameOverride: String? = null) {
        val body: InputStream? = response.body
        if (body == null) {
            toast("Nothing to download")
            return
        }
        if (needsStoragePermission()) {
            pendingStorageAction = { saveResponse(response, nameOverride) }
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        val type = response.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value
        var mime = (type ?: "application/octet-stream").substringBefore(';').trim()
        val name = nameOverride ?: fileName(response, mime)
        if (name.endsWith(".apk", true)) mime = "application/vnd.android.package-archive"
        val total = response.headers.entries.firstOrNull { it.key.equals("content-length", true) }?.value?.toLongOrNull() ?: -1L
        // like Chrome: a short message, the progress is in the notification (nothing stays over the page)
        askNotifications()
        val noteId = 40_000 + (System.currentTimeMillis() % 100_000).toInt()
        Snackbar.make(content, "Downloading $name…", Snackbar.LENGTH_SHORT).show()
        FileNotes.progress(this, noteId, name, if (total > 0) 0 else -1)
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
                    contentResolver.openOutputStream(uri)?.use { os -> copyWithProgress(body, os, total, name, noteId) }
                        ?: throw IOException("Could not write file")
                    saved = uri.toString()
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    val f = File(dir, name)
                    f.outputStream().use { os -> copyWithProgress(body, os, total, name, noteId) }
                    saved = f.absolutePath
                }
                handler.post {
                    Store.addDownload(-System.currentTimeMillis(), name, saved)
                    val open = FileNotes.openIntent(saved, mime)
                    FileNotes.done(this, noteId, name, open)
                    downloadDone(name, open)
                }
            } catch (e: Exception) {
                handler.post {
                    FileNotes.cancel(this, noteId)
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

    /** "Download complete" with Open (like Chrome); without an app for the file it opens Downloads. */
    private fun downloadDone(name: String, open: Intent?) {
        Snackbar.make(content, "Download complete: $name", Snackbar.LENGTH_LONG)
            .setAction("Open") {
                try {
                    if (open != null) startActivity(open) else openLibrary(LibraryActivity.MODE_DOWNLOADS)
                } catch (_: Exception) {
                    openLibrary(LibraryActivity.MODE_DOWNLOADS)
                }
            }
            .show()
    }

    private fun copyWithProgress(input: InputStream, out: java.io.OutputStream, total: Long, name: String, noteId: Int) {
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
                FileNotes.progress(this, noteId, name, if (total > 0) (done * 100 / total).toInt() else -1)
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

    /** what the page's text is wanted for: "view" (reading mode), "listen" or "offline" */
    private var readerPurpose = "view"

    private fun readingMode() = askReader("view")

    private fun askReader(purpose: String) {
        val port = current?.port
        if (port == null) {
            toast("The page is not ready yet. Try again when it has loaded.")
            return
        }
        readerPurpose = purpose
        port.postMessage(JSONObject().put("type", "reader"))
    }

    private fun readerReply(data: JSONObject?) {
        if (data == null) {
            toast("No text found on this page"); return
        }
        val arr = data.optJSONArray("paras")
        val paras = ArrayList<String>()
        if (arr != null) for (i in 0 until arr.length()) paras.add(arr.optString(i))
        if (paras.isEmpty()) {
            toast("No article text found on this page"); return
        }
        val title = data.optString("title").ifBlank { current?.title ?: "" }
        when (readerPurpose) {
            "listen" -> startReadAloud(title, paras)
            "offline" -> {
                val t = current ?: return
                OfflinePages.save(this, title, t.url, paras)
                snackAction("Saved for offline reading", "Open") { openLibrary(LibraryActivity.MODE_OFFLINE) }
            }
            else -> showReader(title, paras)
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
            if (reader.speaking) {
                reader.stop()
                hideReadBar()
                b.text = "🔊 Read aloud"
            } else {
                b.text = "■ Stop"
                startReadAloud(title, paras)
            }
        }
        val scroll = ScrollView(this)
        scroll.addView(body)
        page.addView(top)
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(page)
        dialog.setOnDismissListener { if (reader.speaking) reader.stop(); hideReadBar() }
        dialog.show()
    }

    // ---------- listen to a page (read aloud bar at the bottom) ----------
    private val reader by lazy { ReadAloud(this) }
    private var readBar: LinearLayout? = null
    private var readBarText: TextView? = null
    private var readBarPlay: TextView? = null

    private fun startReadAloud(title: String, paras: List<String>) {
        showReadBar(title)
        reader.start(listOf(title) + paras)
    }

    private fun showReadBar(title: String) {
        val p = palette()
        var bar = readBar
        if (bar == null) {
            bar = LinearLayout(this)
            bar.orientation = LinearLayout.HORIZONTAL
            bar.gravity = Gravity.CENTER_VERTICAL
            bar.setPadding(dp(12), dp(6), dp(6), dp(6))
            bar.elevation = dp(8f)
            val text = TextView(this)
            text.maxLines = 2
            text.textSize = 13f
            bar.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fun btn(label: String, action: (TextView) -> Unit): TextView {
                val b = TextView(this)
                b.text = label
                b.textSize = 15f
                b.setPadding(dp(12), dp(10), dp(12), dp(10))
                b.setOnClickListener { action(b) }
                bar.addView(b)
                return b
            }
            readBarPlay = btn("⏸") { b ->
                if (reader.paused) {
                    reader.resume(); b.text = "⏸"
                } else if (reader.speaking) {
                    reader.pause(); b.text = "▶"
                }
            }
            btn(speedLabel()) { b ->
                val speeds = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                val i = speeds.indexOfFirst { Math.abs(it - Store.speechRate) < 0.01f }
                Store.speechRate = speeds[(i + 1) % speeds.size]
                reader.setRate(Store.speechRate)
                b.text = speedLabel()
            }
            btn("✕") { reader.stop(); hideReadBar() }
            readBarText = text
            content.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            readBar = bar
        }
        bar.background = rounded(p.toolbar, dp(14f))
        readBarText?.setTextColor(p.text)
        for (i in 1 until bar.childCount) (bar.getChildAt(i) as? TextView)?.setTextColor(p.accent)
        readBarText?.text = "🔊 $title"
        readBarPlay?.text = "⏸"
        bar.isVisible = !inPip
        bar.bringToFront()
    }

    private fun speedLabel() = (if (Store.speechRate % 1f == 0f) Store.speechRate.toInt().toString() else Store.speechRate.toString()) + "x"

    private fun readBarProgress(i: Int, n: Int, done: Boolean) {
        val text = readBarText ?: return
        val title = text.text.toString().substringBefore("\n")
        if (done) {
            text.text = "$title\nFinished"
            readBarPlay?.text = "▶"
            handler.postDelayed({ if (!reader.speaking && !reader.paused) hideReadBar() }, 3000)
        } else {
            text.text = "$title\n${Math.min(i + 1, n)} / $n"
        }
    }

    private fun hideReadBar() {
        readBar?.isVisible = false
    }


    // =====================================================================
    // Floating video (picture in picture)
    // =====================================================================
    private var inPip = false
    /** the browser is on the screen (not behind another app) */
    private var onScreen = false

    private fun canPip(t: Tab): Boolean =
        Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) &&
            !t.isHome && (t.hasVideo || t.media != null) && !isYouTube(t.url)

    private fun pipParams(t: Tab): android.app.PictureInPictureParams {
        var w = if (t.videoW > 0) t.videoW else 16
        var h = if (t.videoH > 0) t.videoH else 9
        // the phone allows shapes between 2.39 : 1 and 1 : 2.39
        val r = w.toDouble() / h
        if (r > 2.39) { w = 239; h = 100 } else if (r < 1 / 2.39) { w = 100; h = 239 }
        return android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(w, h)).build()
    }

    private fun enterPip(fromUser: Boolean) {
        val t = current ?: return
        if (!canPip(t)) {
            if (fromUser) toast(if (isYouTube(t.url)) "Floating video is not available for YouTube" else "No video on this page")
            return
        }
        for (p in t.videoPorts) p.postMessage(JSONObject().put("type", "pip").put("on", true))
        val ok = try {
            enterPictureInPictureMode(pipParams(t))
        } catch (e: Exception) {
            false
        }
        if (!ok) {
            for (p in t.videoPorts) p.postMessage(JSONObject().put("type", "pip").put("on", false))
            if (fromUser) toast("Floating windows are off for this app. Turn on: phone Settings › Apps › Rayan Browser › Picture-in-picture")
        }
    }

    /** the page told the real shape of its video */
    private fun pipSize(t: Tab, w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        t.videoW = w
        t.videoH = h
        if (inPip && t === current) {
            try {
                setPictureInPictureParams(pipParams(t))
            } catch (_: Exception) {
            }
        }
    }

    // =====================================================================
    // Data saver (mobile data or Wi-Fi)
    // =====================================================================
    /** on mobile data (or another network that costs per MB) */
    private var metered = true
    private var netCallback: android.net.ConnectivityManager.NetworkCallback? = null

    private fun watchNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        metered = cm.isActiveNetworkMetered
        Engine.updateSaver(this, metered)
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                val m = !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                handler.post {
                    if (m != metered) {
                        metered = m
                        Engine.updateSaver(this@MainActivity, m)
                    }
                }
            }

            override fun onLost(network: android.net.Network) {
                handler.post {
                    metered = cm.isActiveNetworkMetered
                    Engine.updateSaver(this@MainActivity, metered)
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        } catch (e: Exception) {
            android.util.Log.e("RayanBrowser", "network watch", e)
        }
    }

    private fun unwatchNetwork() {
        val cb = netCallback ?: return
        netCallback = null
        try {
            getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    private fun siteHost(url: String): String = (Uri.parse(url).host ?: "").lowercase().removePrefix("www.")

    private fun mb(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
        else -> "${bytes / 1024} KB"
    }

    /** "Today: 120.5 MB used · 340 pictures not downloaded" (real counts from the phone) */
    private fun dataTodayText(): String {
        val uid = android.os.Process.myUid()
        val rx = android.net.TrafficStats.getUidRxBytes(uid)
        val tx = android.net.TrafficStats.getUidTxBytes(uid)
        if (rx < 0 || tx < 0) return ""
        val used = Store.dataToday(rx + tx)
        val blocked = Store.blockedToday
        return "Today: ${mb(used)} used" +
            (if (blocked > 0) "  ·  $blocked pictures not downloaded" else "") +
            (if (Engine.saverActive) "  ·  Data Saver ON" else "")
    }

    /** sites already told this time that Data saver keeps their pictures off */
    private val picturesHinted = HashSet<String>()

    /** Data saver held back pictures on the open site: say so once, with a button that shows them there. */
    private fun picturesHeld(sites: List<String>) {
        val t = current ?: return
        if (t.isHome || !Engine.saverActive) return
        val host = siteHost(t.url)
        if (host.isEmpty() || host in picturesHinted || host in Store.imageSites) return
        if (sites.none { it == host || it.endsWith(".$host") || host.endsWith(".$it") }) return
        picturesHinted.add(host)
        snackAction("Data saver: pictures are off on $host", "Show pictures") {
            val set = Store.imageSites.toMutableSet()
            set.add(host)
            Store.imageSites = set
            Engine.pushSettings()
            toast("Pictures ON for $host")
            t.session.reload()
        }
    }

    private fun snackAction(text: String, action: String, run: () -> Unit) {
        Snackbar.make(content, text, Snackbar.LENGTH_LONG).setAction(action) { run() }.show()
    }

    // =====================================================================
    // QR code scanner (Google's scanner screen; no camera permission needed here)
    // =====================================================================
    private fun scanQr() {
        try {
            com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this).startScan()
                .addOnSuccessListener { code -> qrResult(code.rawValue ?: code.displayValue ?: "") }
                .addOnFailureListener { e ->
                    toast("QR scanner could not open (it needs Google Play services): " + (e.message ?: ""))
                }
        } catch (e: Throwable) {
            toast("QR scanner is not available on this phone")
        }
    }

    private fun qrResult(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        if (Regex("^(https?://|www\\.)", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            loadInCurrent(text)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("QR code")
            .setMessage(text)
            .setPositiveButton("Search") { _, _ -> loadInCurrent(text) }
            .setNeutralButton("Copy") { _, _ -> copyText(text) }
            .setNegativeButton("Close", null)
            .show()
    }

    // =====================================================================
    // Home page card: prayer times, weather and data used today
    // =====================================================================
    private var cardPalette: Palette? = null
    private var weatherLoading = false

    private val locPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
            if (r.values.any { it }) findLocation() else toast("Location is needed for prayer times and weather")
        }

    private val cardTicker = object : Runnable {
        override fun run() {
            if (current?.isHome == true && onScreen) refreshHomeCard()
            handler.postDelayed(this, 60_000)
        }
    }

    private fun buildHomeCard(p: Palette) {
        cardPalette = p
        refreshHomeCard()
        handler.removeCallbacks(cardTicker)
        handler.postDelayed(cardTicker, 60_000)
    }

    private fun refreshHomeCard() {
        if (!::homeCard.isInitialized) return
        val p = cardPalette ?: palette()
        homeCard.removeAllViews()
        homeCard.background = rounded(p.omnibox, dp(18f)).apply {
            if (p === light) setStroke(dp(1), 0xFFDADCE0.toInt())
        }
        homeCard.setPadding(dp(16), dp(12), dp(16), dp(12))
        homeCard.setOnLongClickListener { homeCardSettings(); true }
        fun line(text: CharSequence, size: Float, color: Int, bold: Boolean = false): TextView {
            val tv = TextView(this)
            tv.text = text
            tv.textSize = size
            tv.setTextColor(color)
            if (bold) tv.setTypeface(null, Typeface.BOLD)
            homeCard.addView(tv)
            return tv
        }
        // Islamic date as kept in Pakistan (moon sighting); it needs no location
        val todayDay = java.time.LocalDate.now().toEpochDay()
        val hijri = HijriPk.of(todayDay, Store.hijriShift)
        val hijriLine = line("🌙 ${hijri.day} ${hijri.monthName} ${hijri.year} AH", 15f, p.text, bold = true)
        hijriLine.setPadding(0, 0, 0, dp(6))
        val lat = Store.homeLat
        val lng = Store.homeLng
        if (lat.isNaN() || lng.isNaN()) {
            line("🕌 Prayer times  ·  ☀️ Weather", 15f, p.text, bold = true)
            line("Tap to show them for your area (uses your location)", 13f, p.hint)
            homeCard.setOnClickListener { askLocation() }
        } else {
            homeCard.setOnClickListener(null)
            val cal = java.util.Calendar.getInstance()
            val h24 = android.text.format.DateFormat.is24HourFormat(this)
            val method = PrayerTimes.methods[Store.prayerMethod.coerceIn(0, PrayerTimes.methods.size - 1)]
            fun timesFor(c: java.util.Calendar): DoubleArray {
                val noon = c.clone() as java.util.Calendar
                noon.set(java.util.Calendar.HOUR_OF_DAY, 12)
                val tz = java.util.TimeZone.getDefault().getOffset(noon.timeInMillis) / 3600000.0
                return PrayerTimes.compute(
                    c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH),
                    lat, lng, tz, method, Store.asrHanafi
                )
            }
            val times = timesFor(cal)
            val now = cal.get(java.util.Calendar.HOUR_OF_DAY) + cal.get(java.util.Calendar.MINUTE) / 60.0
            val prayers = listOf(0, 2, 3, 4, 5)
            var next = prayers.firstOrNull { !times[it].isNaN() && times[it] > now }
            val nextTime: Double
            if (next == null) {
                next = 0
                val tomorrow = cal.clone() as java.util.Calendar
                tomorrow.add(java.util.Calendar.DAY_OF_MONTH, 1)
                nextTime = timesFor(tomorrow)[0] + 24
            } else nextTime = times[next]
            // the Islamic day starts at Maghrib
            if (!times[4].isNaN() && now >= times[4]) {
                val tonight = HijriPk.of(todayDay + 1, Store.hijriShift)
                hijriLine.text = "🌙 ${hijri.day} ${hijri.monthName} ${hijri.year} AH  ·  tonight ${tonight.day} ${tonight.monthName}"
            }
            val left = Math.max(0, Math.round((nextTime - now) * 60).toInt())
            val inText = if (left >= 60) "in ${left / 60} h ${left % 60} min" else "in $left min"
            line(
                "🕌 Next: ${PrayerTimes.names[next]}  ${PrayerTimes.format(nextTime, h24)}  ·  $inText",
                15f, p.text, bold = true
            )
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(0, dp(8), 0, dp(4))
            for (i in PrayerTimes.names.indices) {
                val col = LinearLayout(this)
                col.orientation = LinearLayout.VERTICAL
                col.gravity = Gravity.CENTER_HORIZONTAL
                val isNext = i == next
                val n = TextView(this)
                n.text = PrayerTimes.names[i]
                n.textSize = 11f
                n.setTextColor(if (isNext) p.accent else p.hint)
                n.gravity = Gravity.CENTER
                val tv = TextView(this)
                tv.text = PrayerTimes.format(times[i], h24).replace(" AM", "").replace(" PM", "")
                tv.textSize = 13f
                tv.gravity = Gravity.CENTER
                tv.setTextColor(if (isNext) p.accent else p.text)
                if (isNext) tv.setTypeface(null, Typeface.BOLD)
                col.addView(n)
                col.addView(tv)
                row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            homeCard.addView(row)
            val place = Store.homePlace.ifBlank { String.format(java.util.Locale.US, "%.2f, %.2f", lat, lng) }
            line("📍 $place  ·  ${method.name.substringBefore(" (")}${if (Store.asrHanafi) " · Hanafi Asr" else ""}  ·  hold to change", 11f, p.hint)

            // weather (kept for 45 minutes)
            val w = Store.weatherJson.takeIf { it.isNotBlank() }?.let { Weather.parse(it) }
            val fresh = System.currentTimeMillis() - Store.weatherTime < 45 * 60_000L
            if (!fresh) loadWeather()
            if (w != null) {
                val tv = line("${w.emoji}  ${Math.round(w.tempC)}°C  ${w.text}", 15f, p.text, bold = true)
                tv.setPadding(0, dp(10), 0, 0)
                line(Weather.CREDIT, 10f, p.hint)
            } else if (weatherLoading) {
                line("Weather loading…", 13f, p.hint).setPadding(0, dp(10), 0, 0)
            }
        }
        val data = dataTodayText()
        if (data.isNotEmpty()) line("📶 $data", 12f, p.hint).setPadding(0, dp(8), 0, 0)
    }

    private fun askLocation() {
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (coarse) findLocation()
        else locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun findLocation() {
        val lm = getSystemService(android.location.LocationManager::class.java) ?: return
        try {
            val providers = listOf(
                android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.GPS_PROVIDER,
                android.location.LocationManager.PASSIVE_PROVIDER
            ).filter { it in lm.allProviders }
            val last = providers.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
            if (last != null && System.currentTimeMillis() - last.time < 6 * 3600_000L) {
                useLocation(last)
                return
            }
            val provider = providers.firstOrNull { it != android.location.LocationManager.PASSIVE_PROVIDER && lm.isProviderEnabled(it) }
            if (provider == null) {
                if (last != null) useLocation(last) else toast("Turn on Location in phone settings, then tap again")
                return
            }
            toast("Finding your area…")
            if (Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(provider, null, mainExecutor) { loc ->
                    if (loc != null) useLocation(loc) else if (last != null) useLocation(last) else toast("Location not found. Try again outside or with Wi-Fi on.")
                }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, { loc -> useLocation(loc) }, Looper.getMainLooper())
            }
        } catch (e: SecurityException) {
            toast("Location is needed for prayer times and weather")
        }
    }

    private fun useLocation(l: android.location.Location) {
        // about 1 km is enough for prayer times and weather
        Store.homeLat = Math.round(l.latitude * 1000) / 1000.0
        Store.homeLng = Math.round(l.longitude * 1000) / 1000.0
        Store.weatherTime = 0L
        Store.homePlace = ""
        refreshHomeCard()
        val lat = l.latitude
        val lng = l.longitude
        Thread {
            val name = try {
                @Suppress("DEPRECATION")
                android.location.Geocoder(this).getFromLocation(lat, lng, 1)?.firstOrNull()?.let {
                    it.locality ?: it.subAdminArea ?: it.adminArea
                }
            } catch (e: Exception) {
                null
            }
            if (!name.isNullOrBlank()) handler.post {
                Store.homePlace = name
                if (current?.isHome == true) refreshHomeCard()
            }
        }.start()
    }

    private fun loadWeather() {
        val lat = Store.homeLat
        val lng = Store.homeLng
        if (weatherLoading || lat.isNaN() || lng.isNaN()) return
        weatherLoading = true
        Thread {
            var body: String? = null
            try {
                val c = java.net.URL(Weather.url(lat, lng)).openConnection() as java.net.HttpURLConnection
                c.setRequestProperty("User-Agent", Weather.USER_AGENT)
                c.connectTimeout = 15_000
                c.readTimeout = 15_000
                if (c.responseCode == 200) body = c.inputStream.bufferedReader().use { it.readText() }
                c.disconnect()
            } catch (_: Exception) {
            }
            handler.post {
                weatherLoading = false
                val b = body
                if (b != null && Weather.parse(b) != null) {
                    Store.weatherJson = b
                    Store.weatherTime = System.currentTimeMillis()
                } else {
                    // try again in a few minutes, not on every screen change
                    Store.weatherTime = System.currentTimeMillis() - 40 * 60_000L
                }
                if (current?.isHome == true) refreshHomeCard()
            }
        }.start()
    }

    private fun homeCardSettings() {
        val method = PrayerTimes.methods[Store.prayerMethod.coerceIn(0, PrayerTimes.methods.size - 1)]
        val items = arrayOf(
            "Update my location",
            "Prayer method: ${method.name}",
            "Asr time: " + if (Store.asrHanafi) "Hanafi" else "Standard (Shafi, Maliki, Hanbali)",
            "Islamic date: " + when (Store.hijriShift) { 1 -> "1 day ahead"; -1 -> "1 day back"; else -> "Pakistan moon sighting" },
            "Hide this card"
        )
        AlertDialog.Builder(this)
            .setTitle("Home card")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> askLocation()
                    1 -> AlertDialog.Builder(this)
                        .setTitle("Prayer method")
                        .setSingleChoiceItems(PrayerTimes.methods.map { it.name }.toTypedArray(), Store.prayerMethod) { d, i ->
                            Store.prayerMethod = i
                            d.dismiss()
                            refreshHomeCard()
                        }
                        .show()
                    2 -> {
                        Store.asrHanafi = !Store.asrHanafi
                        refreshHomeCard()
                    }
                    3 -> AlertDialog.Builder(this)
                        .setTitle("Islamic date")
                        .setSingleChoiceItems(
                            arrayOf("1 day back", "Pakistan moon sighting (Ruet-e-Hilal)", "1 day ahead"),
                            Store.hijriShift + 1
                        ) { d, i ->
                            Store.hijriShift = i - 1
                            d.dismiss()
                            refreshHomeCard()
                        }
                        .show()
                    4 -> {
                        Store.homeCard = false
                        updateUi()
                        toast("Card hidden. Turn it on again in Settings.")
                    }
                }
            }
            .show()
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

