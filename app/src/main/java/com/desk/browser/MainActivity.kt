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
        /** an address opened from a shortcut this browser put on the home screen */
        const val EXTRA_PINNED = "pinned"
        /** long press on the browser's icon: "New tab", "New Incognito tab" */
        const val ACTION_NEW_TAB = "com.desk.browser.NEW_TAB"
        const val ACTION_NEW_PRIVATE = "com.desk.browser.NEW_INCOGNITO_TAB"
        /** the phone may allow only the approximate place: that is enough for a website */
        private val PLACE = setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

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
        val icon: Int, val tabSel: Int, val home: Int, val hint: Int, val accent: Int, val menu: Int
    )

    private val light = Palette(
        0xFFDEE1E6.toInt(), 0xFFFFFFFF.toInt(), 0xFFF1F3F4.toInt(), 0xFF202124.toInt(),
        0xFF5F6368.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF80868B.toInt(), 0xFF1A73E8.toInt(), 0xFFFFFFFF.toInt()
    )
    private val dark = Palette(
        0xFF202124.toInt(), 0xFF35363A.toInt(), 0xFF202124.toInt(), 0xFFE8EAED.toInt(),
        0xFFC4C7C5.toInt(), 0xFF35363A.toInt(), 0xFF35363A.toInt(), 0xFF9AA0A6.toInt(), 0xFF8AB4F8.toInt(), 0xFF2B2C2F.toInt()
    )
    private val incog = Palette(
        0xFF1B0F2E.toInt(), 0xFF2E1A4F.toInt(), 0xFF22123D.toInt(), 0xFFEDE7F6.toInt(),
        0xFFD1C4E9.toInt(), 0xFF2E1A4F.toInt(), 0xFF1B0F2E.toInt(), 0xFFB39DDB.toInt(), 0xFFB388FF.toInt(), 0xFF2E1A4F.toInt()
    )

    data class Shortcut(val name: String, val url: String, val color: Int, val desktop: Boolean = false)

    private val standardShortcuts = listOf(
        Shortcut("YouTube", "https://www.youtube.com", 0xFFFF0000.toInt()),
        Shortcut("Facebook", "https://www.facebook.com", 0xFF1877F2.toInt()),
        Shortcut("WhatsApp Web", "https://web.whatsapp.com", 0xFF25D366.toInt(), desktop = true),
        Shortcut("Gmail", "https://mail.google.com", 0xFFEA4335.toInt()),
        Shortcut("Google", "https://www.google.com", 0xFF4285F4.toInt()),
        Shortcut("Instagram", "https://www.instagram.com", 0xFFC13584.toInt()),
        Shortcut("Mi Developer", "https://global.developer.mi.com", 0xFFFF6900.toInt(), desktop = true),
        Shortcut("GitHub", "https://github.com", 0xFF24292F.toInt())
    )

    /** the shortcuts of the home page: the person's own list, or the standard one until it is changed */
    private fun shortcuts(): List<Shortcut> {
        val json = Store.shortcutsJson
        if (json.isEmpty()) return standardShortcuts
        return try {
            val a = JSONArray(json)
            (0 until a.length()).map { a.getJSONObject(it) }
                .map { Shortcut(it.getString("n"), it.getString("u"), it.optInt("c"), it.optBoolean("d")) }
        } catch (e: Exception) {
            standardShortcuts
        }
    }

    private fun saveShortcuts(l: List<Shortcut>) {
        val a = JSONArray()
        for (s in l) a.put(JSONObject().put("n", s.name).put("u", s.url).put("c", s.color).put("d", s.desktop))
        Store.shortcutsJson = a.toString()
        buildShortcuts(palette())
    }

    // ---------- State ----------
    private val tabs = mutableListOf<Tab>()
    private var current: Tab? = null
    private var nextId = 1L
    private val handler = Handler(Looper.getMainLooper())
    /** saved passwords, screenshots */
    private val extras = Extras(this) { s -> toast(s) }
    private lateinit var pullWatch: PullWatcher
    private lateinit var videoCtl: VideoControls
    private var pendingSave: Runnable? = null
    private val runtime by lazy { Engine.get(this) }
    private lateinit var geckoView: PageView
    private lateinit var selection: PageSelection
    private var fullScreenTab: Tab? = null
    /** the screen with all tabs, the menu */
    private var grid: TabGrid? = null
    private var menu: PageMenu? = null
    /** room for the status bar, camera and the phone's buttons: left, top, right, bottom */
    private val edges = IntArray(4)

    private var pendingStorageAction: (() -> Unit)? = null
    private var pendingFile: Pair<PromptDelegate.FilePrompt, GeckoResult<PromptDelegate.PromptResponse>>? = null
    /** where the camera puts a new photo or video for a website */
    private var cameraFile: File? = null
    /** files in the folder that was chosen last (for the question before they are sent) */
    private var folderFiles = 0
    /** pictures that a page's own script is reading for the app, by number */
    private val grabbed = HashMap<Int, (String?) -> Unit>()
    private var grabId = 0

    // ---------- Views ----------
    private lateinit var root: LinearLayout
    private lateinit var tabStrip: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var tabsContainer: LinearLayout
    private lateinit var btnNewTab: ImageButton
    private lateinit var toolbar: SwipeBar
    private lateinit var btnBack: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnReload: ImageButton
    private lateinit var btnHome: ImageButton
    private lateinit var omnibox: LinearLayout
    private lateinit var ivSecure: ImageView
    private lateinit var etAddress: TextView
    private lateinit var btnStar: ImageButton
    private lateinit var btnTabs: FrameLayout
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
    private lateinit var etHomeSearch: TextView
    private lateinit var shortcutsGrid: LinearLayout
    private lateinit var homeCard: LinearLayout
    private lateinit var ivHomeQr: ImageView
    private lateinit var ivHomeMic: ImageView
    private lateinit var accountBar: LinearLayout
    private lateinit var tvGmail: TextView
    private lateinit var tvImages: TextView
    private lateinit var tvAvatar: TextView

    // ---------- Activity results ----------
    /** Files for a website's file box (APK, picture, any file), from the file screen or the camera. */
    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val (prompt, result) = pendingFile ?: return@registerForActivityResult
            pendingFile = null
            val photo = cameraFile
            cameraFile = null
            val data = res.data
            val clip = data?.clipData
            val picked: List<Uri> = when {
                res.resultCode != RESULT_OK -> emptyList()
                clip != null && clip.itemCount > 0 -> (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                data?.data != null -> listOfNotNull(data.data)
                photo != null && photo.length() > 0 -> listOf(Uri.fromFile(photo))
                else -> emptyList()
            }
            if (picked.isEmpty()) {
                result.complete(prompt.dismiss())
                return@registerForActivityResult
            }
            // the files are copied into the app first (like Chrome): the engine cannot read some phone
            // folders (Downloads, other apps' files) itself, and the website would get an empty file
            prepare(if (picked.size == 1) "Preparing the file" else "Preparing ${picked.size} files", { p ->
                p.total = picked.size
                picked.map { Uploads.file(this, it, p) }
            }) { files, error ->
                if (files == null) {
                    uploadProblem(error, if (picked.size == 1) "This file could not be read" else "These files could not be read")
                    result.complete(prompt.dismiss())
                } else if (files.size == 1) {
                    result.complete(prompt.confirm(this, Uri.fromFile(files[0])))
                } else {
                    result.complete(prompt.confirm(this, files.map { Uri.fromFile(it) }.toTypedArray()))
                }
            }
        }

    /**
     * Folder upload: the chosen folder is copied into the app with everything inside it, then given to the website.
     * After this the engine asks [Prompts.onFolderUploadPrompt] if the files may be sent.
     */
    private val folderLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val (prompt, result) = pendingFile ?: return@registerForActivityResult
            pendingFile = null
            val tree = res.data?.data
            if (res.resultCode != RESULT_OK || tree == null) {
                result.complete(prompt.dismiss())
                return@registerForActivityResult
            }
            prepare("Preparing the folder", { p -> Uploads.folder(this, tree, p) to p.files.get() }) { r, error ->
                when {
                    r == null -> {
                        uploadProblem(error, "This folder could not be read")
                        result.complete(prompt.dismiss())
                    }
                    r.second == 0 -> {
                        toast("This folder is empty")
                        result.complete(prompt.dismiss())
                    }
                    else -> {
                        folderFiles = r.second
                        result.complete(prompt.confirm(this, Uri.fromFile(r.first)))
                    }
                }
            }
        }

    private fun uploadProblem(e: Throwable?, text: String) {
        when (e) {
            is Uploads.Cancelled -> return
            is Uploads.NoSpace -> toast("Not enough free space on the phone (${FileJobs.size(e.need)} needed)")
            else -> {
                android.util.Log.e("RayanBrowser", "upload", e)
                toast(text)
            }
        }
    }

    /** Runs [work] off the screen's thread; when it takes longer than a moment a window shows how far it is, with Cancel. */
    private fun <T> prepare(title: String, work: (Uploads.Progress) -> T, done: (T?, Throwable?) -> Unit) {
        val p = Uploads.Progress()
        var dialog: AlertDialog? = null
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        val line = TextView(this).apply { setPadding(0, dp(6), 0, dp(6)) }
        val tick = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (dialog == null) {
                    val box = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                        addView(line)
                    }
                    dialog = AlertDialog.Builder(this@MainActivity).setTitle(title).setView(padded(box)).setCancelable(false)
                        .setNegativeButton("Cancel") { _, _ -> p.cancelled.set(true) }.show()
                }
                val bytes = p.bytes.get()
                bar.isIndeterminate = p.size <= 0
                bar.max = 1000
                if (p.size > 0) bar.progress = (bytes * 1000 / p.size).toInt()
                line.text = (if (p.total > 1) "${p.files.get()} of ${p.total} files  ·  " else "") + FileJobs.size(bytes) +
                    (if (p.size > 0) " / ${FileJobs.size(p.size)}" else "")
                handler.postDelayed(this, 200)
            }
        }
        handler.postDelayed(tick, 350)
        Thread {
            var value: T? = null
            var error: Throwable? = null
            try {
                value = work(p)
            } catch (e: Throwable) {
                error = if (p.cancelled.get() && e !is Uploads.NoSpace) Uploads.Cancelled() else e
            }
            handler.post {
                handler.removeCallbacks(tick)
                try {
                    dialog?.dismiss()
                } catch (_: Exception) {
                }
                done(value, error)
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
                if (data.getBooleanExtra(LibraryActivity.EXTRA_NEW_TAB, false)) {
                    openNewTab(url, data.getBooleanExtra(LibraryActivity.EXTRA_INCOGNITO, false) || current?.incognito == true)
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
        // TEST-ONLY-BEGIN: the test phones have a hardware keyboard; without one the engine works on another thread
        val plain = if (!android.util.Log.isLoggable("RayanNoKeys", android.util.Log.DEBUG)) this
        else android.view.ContextThemeWrapper(this, theme).also {
            it.applyOverrideConfiguration(android.content.res.Configuration().apply { keyboard = android.content.res.Configuration.KEYBOARD_NOKEYS })
        }
        geckoView = PageView(plain)
        // TEST-ONLY-END
        // window.print() of websites, and "Print" in the menu, open the phone's print screen
        geckoView.setActivityContextDelegate { this }
        selection = PageSelection(this, { q -> openNewTab(SearchEngines.searchUrl(Store.searchEngine, q), current?.incognito == true) }) { t -> shareText(t, "", null) }
        webContainer.addView(
            geckoView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // security keys and passkeys: the engine asks the phone through this screen
        runtime.activityDelegate = org.mozilla.geckoview.GeckoRuntime.ActivityDelegate { pi ->
            val r = GeckoResult<Intent>()
            keyResult?.completeExceptionally(IOException("replaced"))
            keyResult = r
            try {
                keyLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (e: Exception) {
                keyResult = null
                r.completeExceptionally(e)
            }
            r
        }
        // pull down to refresh: the engine says for every touch if the page is at its top and does not use it itself
        pullWatch = PullWatcher(webContainer)
        pullWatch.canPull = { geckoView.canPull && current?.isHome == false && fullScreenTab == null }
        pullWatch.onRefresh = { reload() }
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
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (Store.fullScreen || fullScreenTab != null) {
                // whole screen: only the buttons keep clear of the camera; the page fills every edge
                // the tabs still start below the camera, so nothing is hidden behind it
                v.setPadding(0, if (fullScreenTab != null) 0 else cut.top, 0, ime.bottom)
                tabStrip.setPaddingRelative(stripStart + cut.left, 0, cut.right, 0)
                toolbar.setPaddingRelative(barStart + cut.left, 0, barEnd + cut.right, 0)
            } else {
                v.setPadding(b.left, b.top, b.right, Math.max(b.bottom, ime.bottom))
                tabStrip.setPaddingRelative(stripStart, 0, 0, 0)
                toolbar.setPaddingRelative(barStart, 0, barEnd, 0)
            }
            edges[0] = b.left
            edges[1] = b.top
            edges[2] = b.right
            edges[3] = b.bottom
            grid?.pad(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        applyFullScreen()

        Engine.onPicturesHeld = { sites -> runOnUiThread { picturesHeld(sites) } }
        setupToolbar()
        watchNetwork()
        reader.onMessage = { m -> toast(m) }
        reader.onProgress = { i, n, done -> readBarProgress(i, n, done) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })

        applyOrientationLayout()
        // started by a link from another app: only that page is loaded, the old tabs wait
        val link = savedInstanceState == null && (intent?.action == Intent.ACTION_VIEW || intent?.action == Intent.ACTION_WEB_SEARCH)
        val last = restoreTabs()
        if (!link) selectTab(last)
        if (savedInstanceState == null) handleIntent(intent)
        if (current == null) selectTab(last)

        // downloads: tell when one ends; those that were cut off when the phone closed the browser go on
        FileJobs.onEnd = { job, open -> downloadEnded(job, open) }
        handler.postDelayed({ if (!isDestroyed) FileJobs.resumeInterrupted(this) }, 2500)
        Thread {
            Uploads.cleanOld(applicationContext)
            iconShortcuts()
        }.start()
    }

    /** the entries that a long press on the browser's icon shows, like Chrome's */
    private fun iconShortcuts() {
        fun make(id: String, label: String, icon: Int, action: String): androidx.core.content.pm.ShortcutInfoCompat {
            val size = dp(108)
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            c.drawColor(0xFFF1F3F4.toInt())
            ContextCompat.getDrawable(this, icon)?.mutate()?.let {
                it.setTint(0xFF1A73E8.toInt())
                it.setBounds(size * 3 / 10, size * 3 / 10, size * 7 / 10, size * 7 / 10)
                it.draw(c)
            }
            return androidx.core.content.pm.ShortcutInfoCompat.Builder(this, id).setShortLabel(label)
                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithAdaptiveBitmap(b))
                .setIntent(Intent(action).setClass(this, MainActivity::class.java)).build()
        }
        try {
            androidx.core.content.pm.ShortcutManagerCompat.setDynamicShortcuts(
                this, listOf(
                    make("new_tab", "New tab", R.drawable.ic_add, ACTION_NEW_TAB),
                    make("new_incognito", "New Incognito tab", R.drawable.ic_incognito, ACTION_NEW_PRIVATE)
                )
            )
        } catch (e: Exception) {
            android.util.Log.w("RayanBrowser", "icon shortcuts", e)
        }
    }

    private var keyResult: GeckoResult<Intent>? = null
    private val keyLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val k = keyResult
        keyResult = null
        val data = r.data
        if (r.resultCode == RESULT_OK && data != null) k?.complete(data) else k?.completeExceptionally(IOException("cancelled"))
    }

    /** The tabs of the last time. Only the one on the screen is loaded; the others open when they are chosen. */
    private fun restoreTabs(): Tab {
        val saved = TabStore.load(this) ?: oldTabs()
        for (s in saved.first) tabs.add(fromSaved(s))
        if (tabs.isEmpty()) tabs.add(newTab(null, incognito = false))
        return tabs[saved.second.coerceIn(0, tabs.size - 1)]
    }

    /** the list that versions before 3.3 kept */
    private fun oldTabs(): Pair<List<TabStore.Saved>, Int> {
        val groups = Store.savedGroups()
        val names = HashMap<String, String>()
        for (e in Store.history()) if (e.title.isNotBlank() && e.url !in names) names[e.url] = e.title
        val files = setOf("apk", "aab", "apks", "xapk", "zip", "rar", "7z", "gz", "tar", "exe", "msi", "dmg", "iso", "bin", "jar", "docx", "xlsx", "pptx")
        val shown = Store.savedTabIndex()
        var index = 0
        val list = ArrayList<TabStore.Saved>()
        Store.savedTabs().forEachIndexed { i, u ->
            if (i == shown) index = list.size
            if (FileNames.ext(Uri.parse(u).lastPathSegment ?: "") in files) return@forEachIndexed
            val g = groups.getOrElse(i) { "" }.split("\t", limit = 2)
            list.add(
                TabStore.Saved(
                    java.util.UUID.randomUUID().toString().take(13), u, names[u] ?: "", g.getOrElse(1) { "" }, g[0].toIntOrNull() ?: 0,
                    u.isNotEmpty() && u in Store.pinnedUrls, false, null
                )
            )
        }
        return list to index.coerceAtMost((list.size - 1).coerceAtLeast(0))
    }

    private fun fromSaved(s: TabStore.Saved): Tab {
        val desktop = s.desktop || Store.forceDesktop
        val t = Tab(nextId++, false, newSession(false, desktop))
        t.desktop = desktop
        t.key = s.key
        t.url = s.url
        t.title = s.title
        t.group = s.group
        t.groupColor = s.color.coerceIn(0, GROUP_COLORS.size - 1)
        t.pinned = s.pinned
        t.stateText = s.state
        t.isHome = s.url.isEmpty()
        t.asleep = !t.isHome
        t.committed = !t.isHome
        wire(t)
        return t
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** when a website's notification was tapped: the page may then bring its own tab to the front */
    private var noteTap = 0L

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        @Suppress("DEPRECATION")
        val note = try {
            i.getParcelableExtra<org.mozilla.geckoview.WebNotification>(SiteNotes.EXTRA)
        } catch (e: Exception) {
            null
        }
        if (note != null) {
            i.removeExtra(SiteNotes.EXTRA)
            val site = siteHost(note.source ?: "")
            grid?.close()
            val t = tabs.filter { !it.isHome && site.isNotEmpty() && siteHost(it.url) == site }
                .maxByOrNull { if (it === current) Long.MAX_VALUE else it.lastUsed }
            noteTap = System.currentTimeMillis()
            if (t != null) selectTab(t) else if ((note.source ?: "").startsWith("http")) openNewTab(note.source, false)
            try {
                note.click()
            } catch (_: Exception) {
            }
            return
        }
        if (i.action == ACTION_NEW_TAB || i.action == ACTION_NEW_PRIVATE) {
            val t = current
            val inc = i.action == ACTION_NEW_PRIVATE
            // an empty new tab that is open already is enough
            if (t == null || !t.isHome || t.incognito != inc) openNewTab(null, inc) else grid?.close()
            return
        }
        val text = when (i.action) {
            Intent.ACTION_VIEW -> i.dataString?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            Intent.ACTION_WEB_SEARCH -> i.getStringExtra(android.app.SearchManager.QUERY) ?: i.dataString
            else -> null
        }
        if (text.isNullOrBlank()) return
        fullScreenTab?.let { it.session.exitFullScreen() }
        grid?.close()
        // a shortcut on the home screen: the page is shown again if it is still open
        if (i.hasExtra(EXTRA_PINNED)) tabs.firstOrNull { !it.incognito && !it.isHome && it.url == text }?.let {
            selectTab(it)
            return
        }
        // its own tab, like Chrome; Back on its first page goes back to the app it came from
        openNewTab(text, incognito = false, atEnd = true).external = true
    }

    override fun onResume() {
        super.onResume()
        current?.let { if (it.session.isOpen && !it.isHome) it.session.setActive(true) }
        applyFullScreen()
        updateUi()
        if (current?.isHome == true) refreshHomeCard()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyFullScreen()
            paintBars()
        }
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
        // the engine tells the newest state of the page (it comes a moment later and is saved then)
        current?.let { if (it.session.isOpen && !it.isHome) it.session.flushSessionState() }
        saveSession()
        saving = true
        handler.postDelayed(saveTask, 500)
        Store.flush()
    }

    /** the phone is short of memory: only the page on the screen and the newest other pages stay awake */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level in 15..19) sleepOldTabs(1) else if (level in 10..14) sleepOldTabs(2) else if (level >= 60) sleepOldTabs(1)
        // the small pictures of the tabs are on the phone's storage too
        if (level >= 10) for (t in tabs) if (t !== current && !t.incognito) t.thumb = null
    }

    override fun onStart() {
        super.onStart()
        onScreen = true
        leftTab?.let {
            leftTab = null
            closeTab(it)
        }
        current?.let { if (it.session.isOpen && !it.isHome) it.session.setActive(true) }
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
        // a page that plays nothing rests while the browser is not on the screen (it saves battery)
        current?.let { if (it.session.isOpen && !it.mediaPlaying && !it.videoPlaying) it.session.setActive(false) }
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
        FileJobs.onEnd = null
        runtime.activityDelegate = null
        unwatchNetwork()
        reader.shutdown()
        MediaService.stop(this)
        sound.ended()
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
        menu?.close()
        applyOrientationLayout()
        applyPalette(true)
        // the row of tabs has another width now
        tabScroll.removeCallbacks(showTabTask)
        tabScroll.postDelayed(showTabTask, 250)
        // the tab screen gets other columns when the phone is turned
        if (grid?.open == true) {
            grid?.close()
            handler.postDelayed({ if (!isDestroyed) showTabGrid() }, 250)
        }
    }

    private fun saved(t: Tab): TabStore.Saved {
        val s = t.state
        if (s != null && t.stateOf !== s) {
            t.stateText = s.toString()
            t.stateOf = s
        }
        val url = if (t.isHome) "" else if (t.committed) t.url else t.loadingUrl ?: t.url
        return TabStore.Saved(t.key, url, t.title, t.group, t.groupColor, t.pinned, t.desktop, if (t.isHome) null else t.stateText)
    }

    private fun saveSession() {
        handler.removeCallbacks(saveTask)
        saving = false
        val normal = tabs.filter { !it.incognito && it !== leftTab }
        TabStore.save(this, normal.map { saved(it) }, normal.indexOf(current).coerceAtLeast(0))
    }

    private val saveTask = Runnable { if (!isDestroyed) saveSession() }

    private var saving = false

    /** the open tabs are written a few seconds after a change, so nothing is lost if the phone closes the browser */
    private fun saveSoon() {
        if (saving) return
        saving = true
        handler.postDelayed(saveTask, 3500)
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
        btnTabs = findViewById(R.id.btnTabs)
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
        ivHomeMic = findViewById(R.id.ivHomeMic)
        ivHomeMic.setOnClickListener { startVoiceSearch() }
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
        btnBack.setOnLongClickListener { historyMenu(it); true }
        btnForward.setOnClickListener { goForward() }
        btnForward.setOnLongClickListener { historyMenu(it); true }
        btnReload.setOnClickListener {
            val t = current ?: return@setOnClickListener
            if (t.loading && !t.isHome) t.session.stop() else reload()
        }
        btnHome.setOnClickListener { current?.let { showHome(it) } }
        btnStar.setOnClickListener { toggleBookmark() }
        btnMenu.setOnClickListener { showMenu() }
        btnTabs.setOnClickListener { showTabGrid() }
        btnTabs.setOnLongClickListener { tabsMenu(it); true }
        toolbar.onSide = { step -> stepTab(step) }
        toolbar.onDown = { showTabGrid() }
        ivSecure.setOnClickListener { showPageInfo() }
        // typing happens on the browser's own search page (Rayan Search)
        etAddress.setOnClickListener {
            val t = current
            openSearch(if (t == null || t.isHome) "" else (t.loadingUrl ?: t.url))
        }
        etAddress.setOnLongClickListener { addressMenu(it); true }
        homeSearchBox.setOnClickListener { openSearch("") }
        etHomeSearch.setOnClickListener { openSearch("") }
        etHomeSearch.setOnLongClickListener { addressMenu(it); true }
        ivHomeSearch.setOnClickListener { openSearch("") }
        setHints()
    }

    /** a swipe over the toolbar: the next or previous tab of the same kind */
    private fun stepTab(step: Int) {
        val t = current ?: return
        val same = tabs.filter { it.incognito == t.incognito }
        same.getOrNull(same.indexOf(t) + step)?.let { selectTab(it) }
    }

    private fun setHints() {
        val hint = "Search ${SearchEngines.name(Store.searchEngine)} or type a URL"
        etAddress.hint = hint
        etHomeSearch.hint = hint
    }

    private val searchLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val q = res.data?.getStringExtra(SearchActivity.EXTRA_QUERY)
            if (res.resultCode == RESULT_OK && !q.isNullOrBlank()) loadInCurrent(q)
        }

    private fun openSearch(prefill: String) {
        val t = current
        searchLauncher.launch(
            Intent(this, SearchActivity::class.java)
                .putExtra(SearchActivity.EXTRA_TEXT, prefill)
                .putExtra(SearchActivity.EXTRA_TITLE, if (t == null || t.isHome) "" else t.title)
                .putExtra(SearchActivity.EXTRA_INCOGNITO, t?.incognito == true)
        )
    }

    /** long press on the address: copy, share, paste */
    private fun addressMenu(anchor: View) {
        val t = current ?: return
        val pm = PopupMenu(this, anchor)
        if (!t.isHome) {
            pm.menu.add(0, 1, 0, "Copy address")
            pm.menu.add(0, 2, 1, "Share")
        }
        val clip = getSystemService(ClipboardManager::class.java)
        val text = if (clip.hasPrimaryClip() && clip.primaryClipDescription?.hasMimeType("text/*") == true) "x" else ""
        if (text.isNotEmpty()) pm.menu.add(0, 3, 2, "Paste and go")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> copyText(t.url)
                2 -> sharePage(null)
                3 -> clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let { loadInCurrent(it.take(4000)) }
            }
            true
        }
        if (pm.menu.size() > 0) pm.show()
    }

    /** long press on Back or Forward: the pages of this tab */
    private fun historyMenu(anchor: View) {
        val t = current ?: return
        val st = t.state ?: return
        if (t.isHome || st.size < 2 || !t.session.isOpen) return
        val now = st.currentIndex
        val pm = PopupMenu(this, anchor)
        for (i in st.size - 1 downTo 0) {
            if (i == now || Math.abs(i - now) > 10) continue
            val h = st[i]
            pm.menu.add(0, i, st.size - i, (h.title ?: "").ifBlank { h.uri ?: "" }.take(60))
        }
        pm.setOnMenuItemClickListener { item ->
            if (t.session.isOpen) t.session.gotoHistoryIndex(item.itemId)
            true
        }
        pm.show()
    }

    /** long press on the number of tabs */
    private fun tabsMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "New tab")
        pm.menu.add(0, 2, 1, "New Incognito tab")
        if (closedTabs.isNotEmpty()) pm.menu.add(0, 3, 2, "Reopen closed tab")
        pm.menu.add(0, 4, 3, "Close tab")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> openNewTab(null, false)
                2 -> openNewTab(null, true)
                3 -> reopenTab()
                4 -> current?.let { closeTab(it, undo = true) }
            }
            true
        }
        pm.show()
    }

    private fun applyOrientationLayout() {
        val cfg = resources.configuration
        val wide = cfg.screenWidthDp >= 560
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

    /** makes a tab (it is not in the list yet); [url] = null is the home page, [blank] an empty page for a pop-up */
    private fun newTab(url: String?, incognito: Boolean, blank: Boolean = false): Tab {
        val desktop = Store.forceDesktop
        val t = Tab(nextId++, incognito, newSession(incognito, desktop))
        t.desktop = desktop
        wire(t)
        if (url != null) {
            t.isHome = false
            t.url = prepare(t, UrlUtil.toUrl(url, Store.searchEngine))
            if (UrlUtil.guessedHttps(url, t.url)) t.guessed = t.url
            t.asleep = true
        } else if (blank) {
            t.isHome = false
        }
        return t
    }

    /**
     * A new tab next to the open one (or at the end). A tab that is not selected loads its page behind the open one,
     * like "Open in new tab" in Chrome.
     */
    private fun openNewTab(url: String?, incognito: Boolean, select: Boolean = true, blank: Boolean = false, atEnd: Boolean = false): Tab {
        val t = newTab(url, incognito, blank)
        val cur = current
        val idx = if (cur != null && (url != null || blank) && !atEnd) {
            // behind the tabs this page opened before, so they stay in their order
            var i = tabs.indexOf(cur) + 1
            while (i < tabs.size && tabs[i].opener === cur) i++
            i
        } else tabs.size
        tabs.add(idx.coerceIn(0, tabs.size), t)
        if (select) selectTab(t) else {
            if (url != null) {
                t.lastUsed = System.currentTimeMillis()
                wake(t)
                t.session.setActive(false)
            }
            renderTabs()
        }
        saveSoon()
        return t
    }

    /** "Open in new tab" of a link: it loads behind the open page */
    private fun openBehind(url: String, from: Tab, incognito: Boolean) {
        val t = openNewTab(url, incognito, select = false)
        t.opener = from
        if (from.desktop && !t.desktop) setDesktop(t, true, reload = false)
        snackAction(if (incognito && !from.incognito) "Incognito tab opened" else "Tab opened", "Switch") { if (t in tabs) selectTab(t) }
    }

    /** the tab's page is opened in the engine: as it was (with its back list and place on the page), or from its address */
    private fun wake(t: Tab) {
        // a pop-up is opened by the engine, linked to its opener (sign-in windows need that link)
        if (t.opening) return
        if (!t.session.isOpen) t.session.open(runtime)
        if (!t.asleep) return
        t.asleep = false
        if (t.isHome) return
        val state = t.state ?: t.stateText?.let {
            try {
                GeckoSession.SessionState.fromString(it)
            } catch (e: Exception) {
                null
            }
        }
        if (state != null && state.size > 0) {
            t.session.restoreState(state)
            // the browser was closed before the engine told about the last page: it is opened on top of the older ones
            fun plain(u: String) = Uri.decode(u.substringBefore('#')).trimEnd('/')
            val at = state.getOrNull(state.currentIndex)?.uri ?: ""
            if (t.url.startsWith("http") && at.isNotEmpty() && plain(at) != plain(t.url)) {
                val url = t.url
                handler.postDelayed({ if (t.session.isOpen && !t.asleep && t.url == url && t in tabs) t.session.loadUri(url) }, 600)
            }
        } else if (t.url.isNotEmpty()) {
            t.loadingUrl = t.url
            t.woken = true
            t.session.loadUri(prepare(t, t.url))
        }
    }

    private fun selectTab(t: Tab) {
        grid?.close()
        if (t === current && !t.asleep && geckoView.session === t.session) {
            updateUi()
            renderTabs()
            return
        }
        closeFindBar()
        fullScreenTab?.let { if (it !== t) setPageFullScreen(it, false) }
        val prev = current
        if (prev != null && prev !== t && prev in tabs && !prev.isHome) takePicture(prev)
        current = t
        hideVideoButton()
        if (prev != null && prev !== t && prev.session.isOpen) prev.session.setActive(false)
        try {
            geckoView.releaseSession()
        } catch (_: Exception) {
        }
        wake(t)
        geckoView.coverUntilFirstPaint(palette().home)
        geckoView.setSession(t.session)
        t.session.setActive(!t.isHome)
        // the list of open apps shows no picture of an Incognito page
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!t.incognito)
        applyOrientation()
        applyPalette()
        t.lastUsed = System.currentTimeMillis()
        sleepOldTabs()
        saveSoon()
    }

    /** Keeps the most recently used pages awake; older ones open again (as they were) when they are chosen. */
    private fun sleepOldTabs(keep: Int = 4) {
        tabs.filter {
            it !== current && !it.pinned && !it.incognito && !it.isHome && !it.opening && !it.asleep &&
                !it.loading && !it.mediaPlaying && it.session.isOpen && it.url.startsWith("http")
        }.sortedByDescending { it.lastUsed }.drop(keep).forEach {
            it.asleep = true
            it.session.close()
            it.port = null
            it.passPort = null
            it.videoPorts.clear()
            it.hasVideo = false
            playerGone(it)
        }
    }

    /** the tab's page is closed: its sound ended, and the phone's player controls for it go away */
    private fun playerGone(t: Tab) {
        val p = t.play ?: return
        t.play = null
        if (NowPlaying.now === p) {
            // another page may still be playing
            val other = tabs.firstOrNull { it !== t && it.mediaPlaying && !isYouTube(it.url) }
            if (other != null) showControls(other) else MediaService.stop(this)
        }
        handler.post { if (!isDestroyed && tabs.none { it.play != null }) sound.ended() }
    }

    /** the phone's player controls belong to this page now, so it can go on in the background (never for YouTube) */
    private fun showControls(t: Tab) {
        val p = t.play ?: return
        if (!Store.backgroundPlay || isYouTube(t.url)) return
        NowPlaying.now = p
        NowPlaying.incognito = t.incognito
        NowPlaying.page = t.title
        NowPlaying.site = siteHost(t.url)
        NowPlaying.icon = t.icon
        MediaService.refresh(this, onScreen)
    }

    /** a tab that was closed, for "Undo" and "Reopen closed tab" (never an Incognito tab) */
    private class Closed(val tab: TabStore.Saved, val index: Int)

    private val closedTabs = ArrayDeque<Closed>()

    private fun closeTab(t: Tab, undo: Boolean = false) {
        val idx = tabs.indexOf(t)
        if (idx < 0) return
        if (fullScreenTab === t) setPageFullScreen(t, false)
        val gone = if (!t.incognito && !t.isHome && t.url.startsWith("http")) Closed(saved(t), idx) else null
        if (gone != null) {
            closedTabs.addLast(gone)
            if (closedTabs.size > 25) closedTabs.removeFirst()
        }
        tabs.removeAt(idx)
        playerGone(t)
        val wasCurrent = current === t
        if (wasCurrent) {
            closeFindBar()
            hideVideoButton()
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        try {
            if (t.session.isOpen) t.session.close()
        } catch (_: Exception) {
        }
        val opener = t.opener?.takeIf { it in tabs }
        for (x in tabs) if (x.opener === t) x.opener = opener
        val open = grid?.open == true
        if (tabs.isEmpty()) {
            current = null
            tabs.add(newTab(null, incognito = false))
            showUnder(tabs[0], open)
        } else if (wasCurrent) {
            current = null
            // like Chrome: back to the page the tab was opened from, else to its neighbour (of the same kind if there is one)
            val near = tabs.withIndex().filter { it.value.incognito == t.incognito }
                .minByOrNull { Math.abs(it.index - idx) }?.value
            showUnder(opener ?: near ?: tabs[idx.coerceAtMost(tabs.size - 1)], open)
        } else {
            renderTabs()
        }
        saveSoon()
        if (undo && gone != null) snackAction("Closed ${tabTitle(t).take(40)}", "Undo") {
            if (closedTabs.remove(gone)) reopen(gone)
        }
    }

    /** chooses another tab; when that happens behind the tab screen, the tab screen stays open */
    private fun showUnder(t: Tab, gridOpen: Boolean) {
        val g = grid
        if (gridOpen) grid = null
        selectTab(t)
        if (gridOpen) {
            grid = g
            paintBars()
        }
    }

    private fun reopenTab() {
        val last = closedTabs.removeLastOrNull()
        if (last == null) toast("No closed tabs") else reopen(last)
    }

    private fun reopen(c: Closed) {
        val t = fromSaved(c.tab)
        tabs.add(c.index.coerceIn(0, tabs.size), t)
        // an empty new tab that only took the place of the last closed one goes away again
        val open = grid?.open == true
        showUnder(t, open)
        if (open) grid?.refresh()
    }

    // ---------- the screen with all tabs ----------
    private fun showTabGrid() {
        if (grid?.open == true) return
        val t = current ?: return
        hideVideoButton()
        closeFindBar()
        takePicture(t) {
            if (isFinishing || isDestroyed || grid?.open == true) return@takePicture
            val g = TabGrid(this, findViewById(android.R.id.content), if (isDark()) dark else light, incog, gridActions)
            grid = g
            g.pad(edges[0], edges[1], edges[2], edges[3])
            g.show()
            // screen readers must not read the page behind the tab screen
            root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            paintBars()
        }
    }

    private val gridActions = object : TabGrid.Actions {
        override fun tabs(): List<Tab> = tabs
        override fun current(): Tab? = current
        override fun title(t: Tab): String = tabTitle(t)
        override fun open(t: Tab) = selectTab(t)
        override fun close(t: Tab) = closeTab(t, undo = true)
        override fun menu(t: Tab, anchor: View) = tabMenu(t, anchor)
        override fun newTab(incognito: Boolean) {
            openNewTab(null, incognito)
        }

        override fun gridMenu(anchor: View, incognito: Boolean) {
            val pm = PopupMenu(this@MainActivity, anchor)
            pm.menu.add(0, 1, 0, "New tab")
            pm.menu.add(0, 2, 1, "New Incognito tab")
            if (closedTabs.isNotEmpty()) pm.menu.add(0, 3, 2, "Reopen closed tab")
            val n = tabs.count { it.incognito == incognito }
            if (n > 0) pm.menu.add(0, 4, 3, if (incognito) "Close all Incognito tabs" else "Close all tabs")
            pm.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> openNewTab(null, false)
                    2 -> openNewTab(null, true)
                    3 -> reopenTab()
                    4 -> AlertDialog.Builder(this@MainActivity)
                        .setTitle(if (incognito) "Close all $n Incognito tabs?" else "Close all $n tabs?")
                        .setPositiveButton("Close all") { _, _ ->
                            for (x in tabs.filter { it.incognito == incognito && !it.pinned }) closeTab(x)
                            grid?.refresh()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
                true
            }
            pm.show()
        }

        override fun looks() = paintBars()

        override fun closed() {
            grid = null
            root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            paintBars()
            updateUi()
            renderTabs()
        }
    }

    /** a small picture of the open page for the tab screen; [then] always runs, at the latest after 0.3 seconds */
    private fun takePicture(t: Tab, then: () -> Unit = {}) {
        if (t !== current || inPip || fullScreenTab != null) {
            then()
            return
        }
        val width = 360
        if (t.isHome) {
            if (homeView.width > 0 && homeView.height > 0) try {
                val k = width.toFloat() / homeView.width
                val b = Bitmap.createBitmap(width, (homeView.height * k).toInt().coerceIn(1, 1100), Bitmap.Config.RGB_565)
                val c = android.graphics.Canvas(b)
                c.scale(k, k)
                c.translate(0f, -homeView.scrollY.toFloat())
                homeView.draw(c)
                t.thumb = b
            } catch (_: Exception) {
            }
            then()
            return
        }
        // the page is copied small, straight from its own surface (it costs a few thousandths of a second)
        val surface = (0 until geckoView.childCount).map { geckoView.getChildAt(it) }.firstOrNull { it is android.view.SurfaceView } as? android.view.SurfaceView
        if (!t.session.isOpen || !t.committed || !webContainer.isVisible || surface == null || surface.width == 0 || !surface.holder.surface.isValid) {
            then()
            return
        }
        var told = false
        val once = Runnable {
            if (!told) {
                told = true
                then()
            }
        }
        handler.postDelayed(once, 300)
        try {
            val b = Bitmap.createBitmap(width, (surface.height.toLong() * width / surface.width).toInt().coerceIn(1, 1100), Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(surface, b, { result ->
                if (result == android.view.PixelCopy.SUCCESS) {
                    // half the memory of a normal picture: many tabs can be open
                    val small = b.copy(Bitmap.Config.RGB_565, false)
                    if (small != null) {
                        t.thumb = small
                        if (!t.incognito) TabStore.savePicture(this, t.key, small)
                    }
                }
                b.recycle()
                once.run()
            }, handler)
        } catch (e: Exception) {
            once.run()
        }
    }

    private val pictureTask = Runnable { current?.let { if (onScreen && !it.loading && !it.isHome && grid == null) takePicture(it) } }

    // ---------- the row of tabs at the top ----------
    private fun tabTitle(t: Tab): String = when {
        t.isHome -> if (t.incognito) "Incognito tab" else "New tab"
        t.title.isNotBlank() -> t.title
        else -> shortAddress(t.loadingUrl ?: t.url).ifEmpty { "New tab" }
    }

    private class StripItem(val view: View, val icon: ImageView, val title: TextView, val close: ImageButton)

    /** the view of every tab is made once and only its text, icon and colours change after that */
    private val strip = HashMap<Tab, StripItem>()

    private fun stripItem(t: Tab): StripItem = strip.getOrPut(t) {
        val v = layoutInflater.inflate(R.layout.item_tab, tabsContainer, false)
        val i = StripItem(v, v.findViewById(R.id.ivTabIcon), v.findViewById(R.id.tvTabTitle), v.findViewById(R.id.btnTabClose))
        v.setOnClickListener { selectTab(t) }
        v.setOnLongClickListener {
            tabMenu(t, v)
            true
        }
        i.close.setOnClickListener { closeTab(t, undo = true) }
        i
    }

    private fun paintTab(t: Tab) {
        val i = strip[t] ?: return
        val p = palette()
        val selected = t === current
        val name = tabTitle(t)
        i.title.text = groupLabel(t, if (t.pinned) "📌 $name" else name)
        i.view.contentDescription = name
        i.close.contentDescription = "Close tab $name"
        i.close.visibility = if (t.pinned) View.GONE else View.VISIBLE
        val bmp = if (t.isHome) null else t.icon ?: Icons.get(this, t.url) { if (t in tabs) paintTab(t) }
        if (bmp != null) {
            i.icon.setImageBitmap(bmp)
            i.icon.imageTintList = null
        } else {
            i.icon.setImageResource(if (t.incognito) R.drawable.ic_incognito else if (t.isHome) R.drawable.ic_home else R.drawable.ic_public)
            i.icon.imageTintList = ColorStateList.valueOf(if (t.incognito) incog.accent else p.icon)
        }
        i.title.setTextColor(if (selected) p.text else withAlpha(p.text, 0.7f))
        i.close.imageTintList = ColorStateList.valueOf(p.icon)
        i.view.background = if (selected) {
            val r = dp(10f)
            GradientDrawable().apply {
                setColor(if (t.incognito) incog.toolbar else p.tabSel)
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        } else null
    }

    private var shownTab: Tab? = null

    private fun renderTabs() {
        val want = tabs.map { stripItem(it).view }
        val same = tabsContainer.childCount == want.size && want.indices.all { tabsContainer.getChildAt(it) === want[it] }
        if (!same) {
            tabsContainer.removeAllViews()
            for (v in want) tabsContainer.addView(v)
            strip.keys.retainAll(tabs.toSet())
        }
        for (t in tabs) paintTab(t)
        val n = tabs.count { it.incognito == (current?.incognito == true) }
        tvTabCount.text = if (n > 99) ":D" else n.toString()
        btnTabs.contentDescription = if (n == 1) "1 tab" else "$n tabs"
        val cur = current
        if (cur != null && (!same || shownTab !== cur)) {
            shownTab = cur
            tabScroll.post(showTabTask)
        }
    }

    /** the open tab is brought into the middle of the row */
    private val showTabTask = Runnable {
        val v = strip[current ?: return@Runnable]?.view ?: return@Runnable
        tabScroll.smoothScrollTo((v.left - (tabScroll.width - v.width) / 2).coerceAtLeast(0), 0)
    }

    /** the page's helper found the site's icon */
    private fun iconFound(t: Tab, url: String, data: String) {
        val png = try {
            android.util.Base64.decode(data.substringAfter("base64,", ""), android.util.Base64.DEFAULT)
        } catch (e: Exception) {
            return
        }
        if (png.isEmpty()) return
        val b = Icons.put(this, url, png, keep = !t.incognito) ?: return
        if (Icons.host(url) == Icons.host(t.url)) t.icon = b
        paintTab(t)
        // the same site in other tabs and on the home page
        for (x in tabs) if (x !== t && x.icon == null && Icons.host(x.url) == Icons.host(url)) paintTab(x)
        homeStale = true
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
        s.promptDelegate = Prompts(t)
        s.permissionDelegate = Permissions()
        s.mediaSessionDelegate = Media(t)
        s.selectionActionDelegate = selection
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
                        when (o.optString("type")) {
                            "reader" -> handler.post { readerReply(o.optJSONObject("data")) }
                            "icon" -> handler.post { iconFound(t, o.optString("url"), o.optString("data")) }
                            "grabbed" -> handler.post { grabbed.remove(o.optInt("id"))?.invoke(o.optString("data").takeIf { it.isNotEmpty() }) }
                        }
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

    private fun applyPull() {
        if (Store.pullRefresh) pullWatch.attach() else pullWatch.detach()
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
            if (Store.pullRefresh && fullScreenTab == null) pullWatch.onTouch(v, ev)
            if (fullScreenTab != null && Store.videoGestures) videoCtl.onTouch(v, ev)
            false
        }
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
        // the page got another size (phone turned, full screen): the button goes to its new place
        webContainer.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if ((r - l != or - ol || b - t != ob - ot) && videoBtn.visibility == View.VISIBLE) handler.post { current?.let { showVideoButton(it) } }
        }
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
    /** the sound of the pages next to other apps and phone calls */
    private val sound by lazy { SoundFocus(applicationContext) { tabs.filter { it.mediaPlaying }.mapNotNull { it.media } } }

    inner class Media(private val tab: Tab) : org.mozilla.geckoview.MediaSession.Delegate {
        private fun seen() {
            tab.playerEvents++
            tab.hasVideo = true
            if (tab === current) showVideoButton(tab)
        }

        /** the page's player; a new one when the page starts another */
        private fun of(m: org.mozilla.geckoview.MediaSession): Playing =
            tab.play?.takeIf { it.media === m } ?: Playing(m).also { tab.play = it }

        /** the phone's controls show this page: tell them the news */
        private fun tell(p: Playing) {
            if (NowPlaying.now === p) MediaService.refresh(this@MainActivity, onScreen)
        }

        private fun gone(m: org.mozilla.geckoview.MediaSession) {
            if (tab.play?.media === m) playerGone(tab)
        }

        override fun onActivated(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            of(mediaSession)
            seen()
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) = gone(mediaSession)

        override fun onMetadata(
            session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession,
            meta: org.mozilla.geckoview.MediaSession.Metadata
        ) {
            val p = of(mediaSession)
            p.title = meta.title ?: ""
            p.artist = meta.artist ?: ""
            if (meta.artwork == null) p.art = null
            else meta.artwork?.getBitmap(512)?.accept({ b ->
                if (b != null && tab.play === p) {
                    p.art = b
                    tell(p)
                }
            }, { })
            tell(p)
        }

        override fun onFeatures(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession, features: Long) {
            val p = of(mediaSession)
            p.can = features
            tell(p)
        }

        override fun onPositionState(
            session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession,
            state: org.mozilla.geckoview.MediaSession.PositionState
        ) {
            val p = of(mediaSession)
            val place = p.now()
            val long = p.length
            val speed = p.speed
            p.position(state.position, state.duration, state.playbackRate)
            // the phone counts the seconds itself: it only needs to hear about jumps
            if (Math.abs(place - p.now()) > 1.5 || long != p.length || speed != p.speed) tell(p)
        }

        override fun onPlay(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            val p = of(mediaSession)
            p.playing(true)
            seen()
            sound.started(mediaSession)
            showControls(tab)
        }

        override fun onPause(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) {
            val p = of(mediaSession)
            p.playing(false)
            seen()
            tell(p)
        }

        override fun onStop(session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession) = gone(mediaSession)

        override fun onFullscreen(
            session: GeckoSession, mediaSession: org.mozilla.geckoview.MediaSession, enabled: Boolean,
            meta: org.mozilla.geckoview.MediaSession.ElementMetadata?
        ) {
            // the page tells the video's new place a moment later; the button waits for that
            tab.videoRect = null
            tab.playerEvents++
            tab.hasVideo = true
            if (tab === current) hideVideoButton()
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
            bytes < 10L shl 20 -> String.format(java.util.Locale.US, "  ·  ~%.1f MB", bytes / 1048576.0)
            else -> "  ·  ~${bytes / 1048576} MB"
        }
        return name + size
    }

    private fun mayNotify() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Android 13+: the first download asks if the browser may show notifications, once (downloads work without them) */
    private fun askNotifications() {
        if (mayNotify() || Store.noteAsked) return
        Store.noteAsked = true
        notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private var noteAnswer: ((Boolean) -> Unit)? = null
    private val notifyPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        noteAnswer?.invoke(ok)
        noteAnswer = null
    }

    /** a website may send notifications only if the phone lets the browser show them: [then] hears the answer */
    private fun withNotifications(then: (Boolean) -> Unit) {
        if (mayNotify()) {
            then(true)
            return
        }
        noteAnswer?.invoke(false)
        noteAnswer = then
        notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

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
        if (reload && !t.isHome && !t.asleep && t.session.isOpen) t.session.reload()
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
            if (Icons.host(url) != Icons.host(tab.url)) {
                tab.icon = null
                tab.appName = ""
            }
            if (url != tab.url) tab.noAlerts = false
            tab.url = url
            tab.committed = true
            tab.woken = false
            tab.loadingUrl = null
            if (tab === current) updateUi()
            paintTab(tab)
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
            if (scheme in inside) return GeckoResult.allow()
            // whatsapp:, tel:, mailto:, intent:, market: … open in their apps
            handler.post { leaveTo(uri, request.hasUserGesture || request.isDirectNavigation) }
            return GeckoResult.deny()
        }

        /** addresses the browser shows itself */
        private val inside = setOf("about", "data", "blob", "file", "resource", "moz-extension", "javascript", "view-source")

        override fun onSubframeLoadRequest(session: GeckoSession, request: NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
            val scheme = Uri.parse(request.uri).scheme?.lowercase()
            if (scheme != null && scheme != "http" && scheme != "https" && scheme !in inside && scheme != "ws" && scheme != "wss") {
                handler.post { leaveTo(request.uri, request.hasUserGesture) }
                return GeckoResult.deny()
            }
            return GeckoResult.allow()
        }

        /** a page that opens another app without being touched must ask first (ads do that) */
        private fun leaveTo(uri: String, touched: Boolean) {
            if (tab !== current || isFinishing || isDestroyed) return
            if (touched && !tab.incognito) {
                openExternal(uri)
                return
            }
            val name = siteHost(tab.url).ifEmpty { "This page" }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Open another app?")
                .setMessage("$name wants to open another app on your phone." + if (tab.incognito) "\n\nWhat you do there is not Incognito." else "")
                .setPositiveButton("Open") { _, _ -> openExternal(uri) }
                .setNegativeButton("Stay here", null)
                .show()
        }

        // target=_blank / window.open -> new tab
        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            val nt = openNewTab(null, tab.incognito, select = false, blank = true)
            nt.url = uri
            nt.opener = tab
            nt.loadingUrl = uri.takeIf { it.startsWith("http") }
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
            // the address was typed without https:// and the secure one does not answer: the plain one is tried (like Chrome)
            val typed = tab.guessed
            tab.guessed = null
            // with "Always use secure connections" on, the engine then shows its question (ErrorPages, HTTPS_ONLY)
            if (typed != null && uri != null && Icons.host(uri) == Icons.host(typed) && online() &&
                (error.category == WebRequestError.ERROR_CATEGORY_SECURITY || error.code in noHttps)
            ) {
                val plain = "http://" + typed.removePrefix("https://")
                handler.post {
                    if (tab in tabs && tab.session.isOpen) {
                        tab.loadingUrl = plain
                        tab.session.loadUri(plain)
                    }
                }
                return GeckoResult.fromValue(null)
            }
            tab.failed = true
            tab.offlineError = !online() || ErrorPages.offline(error)
            return GeckoResult.fromValue(ErrorPages.make(uri, error, Store.httpsOnly, palette() !== light, online()))
        }

        private val noHttps = setOf(
            WebRequestError.ERROR_CONNECTION_REFUSED, WebRequestError.ERROR_NET_TIMEOUT, WebRequestError.ERROR_NET_RESET, WebRequestError.ERROR_NET_INTERRUPT
        )
    }

    private fun online(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ---------- progress ----------
    inner class Progress(private val tab: Tab) : ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            tab.hasVideo = false
            tab.watching = false
            tab.videoRect = null
            tab.offlineError = false
            tab.failed = false
            tab.alerts = 0
            if (tab === current) hideVideoButton()
            tab.loading = true
            tab.progress = 5
            if (tab === current) updateUi()
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            tab.loading = false
            tab.progress = 100
            tab.loadingUrl = null
            if (success) tab.guessed = null
            if (tab === current) {
                updateUi()
                if (success && !tab.failed) {
                    handler.removeCallbacks(pictureTask)
                    handler.postDelayed(pictureTask, 1500)
                }
            }
            paintTab(tab)
            saveSoon()
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            tab.progress = progress
            if (progress >= 100) tab.loading = false
            if (tab === current) updateProgress()
        }

        override fun onSecurityChange(session: GeckoSession, securityInfo: ProgressDelegate.SecurityInformation) {
            tab.secure = securityInfo.isSecure
            tab.security = securityInfo
            if (tab === current) updateUi()
        }

        /** the back and forward list, the place on the page, typed text: kept so the tab can come back as it was */
        override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
            tab.state = sessionState
            saveSoon()
        }
    }

    // ---------- title, video full screen, long press, downloads ----------
    inner class Content(private val tab: Tab) : ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            if (!title.isNullOrBlank()) {
                tab.title = title
                if (!tab.incognito && !tab.failed) Store.updateHistoryTitle(tab.url, title)
                if (tab.play != null && NowPlaying.now === tab.play) {
                    NowPlaying.page = title
                    MediaService.refresh(this@MainActivity, onScreen)
                }
            }
            paintTab(tab)
            grid?.let { if (it.open) it.refresh() }
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            setPageFullScreen(tab, fullScreen)
        }

        override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: ContentDelegate.ContextElement) {
            showContextMenu(tab, element)
        }

        override fun onWebAppManifest(session: GeckoSession, manifest: JSONObject) {
            tab.appName = manifest.optString("short_name").ifBlank { manifest.optString("name") }
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            val opener = tab.opener?.takeIf { it in tabs }
            download(response, if (tab.committed) tab.url else opener?.url ?: "", tab.incognito)
            tab.loadingUrl = null
            tab.loading = false
            if (tab.committed && !tab.woken || tab !in tabs) {
                if (tab === current) updateUi()
                return
            }
            // nothing but the file was opened here. Like Chrome: a tab that a link opened only for the file closes again
            // and the page it came from stays on the screen; in a new tab the home page comes back
            handler.post {
                if (tab !in tabs || tab.committed && !tab.woken) return@post
                if ((opener != null || tab.external) && tabs.size > 1) closeTab(tab)
                else {
                    tab.isHome = true
                    tab.url = ""
                    tab.title = ""
                    if (tab === current) applyPalette()
                    renderTabs()
                }
            }
        }

        override fun onCloseRequest(session: GeckoSession) {
            closeTab(tab)
        }

        /** window.focus(): only followed right after a tap on the site's notification */
        override fun onFocusRequest(session: GeckoSession) {
            if (tab !== current && tab in tabs && System.currentTimeMillis() - noteTap < 4000) selectTab(tab)
        }

        override fun onCrash(session: GeckoSession) {
            restartTab(tab)
        }

        override fun onKill(session: GeckoSession) {
            restartTab(tab)
        }

        /** a script of the page blocks it for a long time */
        override fun onSlowScript(session: GeckoSession, scriptFileName: String): GeckoResult<org.mozilla.geckoview.SlowScriptResponse>? {
            if (tab !== current) return null
            val r = GeckoResult<org.mozilla.geckoview.SlowScriptResponse>()
            AlertDialog.Builder(this@MainActivity)
                .setTitle("This page isn't responding")
                .setMessage(siteHost(tab.url))
                .setPositiveButton("Wait") { _, _ -> r.complete(org.mozilla.geckoview.SlowScriptResponse.CONTINUE) }
                .setNegativeButton("Stop its script") { _, _ -> r.complete(org.mozilla.geckoview.SlowScriptResponse.STOP) }
                .setOnCancelListener { r.complete(org.mozilla.geckoview.SlowScriptResponse.CONTINUE) }
                .show()
            return r
        }
    }

    /**
     * The page's engine stopped (crash or low memory): a fresh one opens the same page again. A tab that is not on the
     * screen waits until it is chosen; a page that stops again and again is not opened a third time by itself.
     */
    private fun restartTab(t: Tab) {
        if (t !in tabs) return
        val wasCurrent = t === current
        if (fullScreenTab === t) setPageFullScreen(t, false)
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
        val now = System.currentTimeMillis()
        t.crashes = if (now - t.crashTime < 30_000) t.crashes + 1 else 1
        t.crashTime = now
        t.session = newSession(t.incognito, t.desktop)
        t.port = null
        t.passPort = null
        t.videoPorts.clear()
        playerGone(t)
        t.loading = false
        t.opening = false
        wire(t)
        t.asleep = !t.isHome && t.url.startsWith("http")
        if (!wasCurrent) return
        if (t.crashes < 3 || !t.asleep) {
            selectTab(t)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("This page keeps stopping")
            .setMessage(siteHost(t.url))
            .setPositiveButton("Try again") { _, _ -> if (t in tabs) selectTab(t) }
            .setNegativeButton("Close tab") { _, _ -> closeTab(t) }
            .setOnCancelListener { if (t in tabs) showHome(t) }
            .show()
    }

    // ---------- history ----------
    inner class History(private val tab: Tab) : HistoryDelegate {
        override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
            val top = flags and HistoryDelegate.VISIT_TOP_LEVEL != 0
            val redirect = flags and (HistoryDelegate.VISIT_REDIRECT_SOURCE or HistoryDelegate.VISIT_REDIRECT_SOURCE_PERMANENT) != 0
            val error = flags and HistoryDelegate.VISIT_UNRECOVERABLE_ERROR != 0
            if (!tab.incognito && top && !redirect && !error && (url.startsWith("http://") || url.startsWith("https://"))) {
                // the title of the new page comes a moment later (onTitleChange)
                Store.addHistory("", url)
            }
            return GeckoResult.fromValue(true)
        }

        override fun getVisited(session: GeckoSession, urls: Array<String>): GeckoResult<BooleanArray>? {
            if (tab.incognito) return GeckoResult.fromValue(BooleanArray(urls.size))
            val seen = Store.history().mapTo(HashSet()) { it.url }
            return GeckoResult.fromValue(BooleanArray(urls.size) { urls[it] in seen })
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
        t.loadingUrl = go
        handler.post { if (t.session.isOpen) t.session.loadUri(go) }
        return true
    }

    private fun loadInCurrent(input: String) {
        val typed = UrlUtil.toUrl(input, Store.searchEngine)
        if (typed.isEmpty()) return
        // links to other apps typed or pasted here (tel:, whatsapp: …)
        val scheme = Uri.parse(typed).scheme?.lowercase()
        if (scheme in setOf("mailto", "tel", "sms", "whatsapp", "geo", "intent", "market")) {
            openExternal(typed)
            return
        }
        val t = current ?: openNewTab(null, false)
        val url = prepare(t, typed)
        val fromHome = t.isHome
        t.isHome = false
        t.loadingUrl = url
        t.guessed = if (UrlUtil.guessedHttps(input, url)) url else null
        t.asleep = false
        if (!t.session.isOpen) t.session.open(runtime)
        if (geckoView.session !== t.session) {
            // the page's engine had stopped: the new one gets the screen
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
            geckoView.setSession(t.session)
        }
        t.session.setActive(true)
        t.session.loadUri(url)
        hideKeyboard()
        if (fromHome) applyPalette() else updateUi()
        renderTabs()
    }

    private fun reload() {
        val t = current ?: return
        if (t.isHome || !t.session.isOpen) return
        if (t.committed) t.session.reload() else (t.loadingUrl ?: t.url).takeIf { it.isNotEmpty() }?.let { t.session.loadUri(it) }
    }

    private fun showHome(t: Tab) {
        if (t.isHome) return
        if (t === current) takePicture(t)
        closeFindBar()
        hideVideoButton()
        if (t.session.isOpen) {
            t.session.stop()
            if (t.mediaPlaying || t.videoPlaying) t.media?.pause()
            t.session.setActive(false)
        }
        t.isHome = true
        t.loading = false
        t.loadingUrl = null
        applyPalette()
        refreshHomeCard()
        saveSoon()
    }

    /** from the home page back to the page of this tab */
    private fun leaveHome(t: Tab) {
        t.isHome = false
        if (t.session.isOpen) t.session.setActive(true)
        applyPalette()
    }

    /** the tab still has a page behind its home page */
    private fun hasPage(t: Tab) = t.isHome && t.committed && t.session.isOpen && t.url.startsWith("http")

    private fun goForward() {
        val t = current ?: return
        if (hasPage(t)) leaveHome(t) else if (t.canForward && !t.isHome) t.session.goForward()
    }

    /** the Back button of the toolbar */
    private fun goBack() {
        val t = current ?: return
        when {
            t.isHome -> if (hasPage(t)) leaveHome(t)
            t.canBack -> t.session.goBack()
            t.opener in tabs -> closeTab(t)
            else -> showHome(t)
        }
    }

    /** a tab that another app opened and Back left: it is closed when the browser is on the screen again */
    private var leftTab: Tab? = null

    /** the phone's Back button or gesture */
    private fun handleBack() {
        val full = fullScreenTab
        val t = current
        when {
            grid?.open == true -> grid?.close()
            full != null -> full.session.exitFullScreen()
            findBar != null -> closeFindBar()
            t == null -> finish()
            !t.isHome && t.canBack -> t.session.goBack()
            // the first page of a tab that a link opened: back to the page with the link
            !t.isHome && t.opener in tabs -> closeTab(t)
            // opened by another app: back to that app
            !t.isHome && t.external -> {
                leftTab = t
                moveTaskToBack(true)
            }
            !t.isHome -> showHome(t)
            // the home page: out of the browser, which stays ready in the background (like Chrome)
            else -> moveTaskToBack(true)
        }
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
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            }
            // a link that leads back to this browser would go round in circles
            if (intent.`package` == packageName) intent.`package` = null
            try {
                startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                val fallback = intent.getStringExtra("browser_fallback_url")
                val pkg = intent.`package`
                if (!fallback.isNullOrBlank() && (fallback.startsWith("https://") || fallback.startsWith("http://"))) {
                    current?.let { t -> if (t.session.isOpen) t.session.loadUri(fallback) }
                } else if (pkg != null) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
                    } catch (_: Exception) {
                        toast("No app can open this link")
                    }
                } else toast("No app can open this link")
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

    private var painted: Palette? = null
    /** the home page's shortcuts must be drawn again (a new icon, other colours) */
    private var homeStale = true

    /** Colours of the whole screen. They are only set again when they change (another kind of tab, another theme). */
    private fun applyPalette(force: Boolean = false) {
        val p = palette()
        if (force || painted !== p) {
            painted = p
            homeStale = true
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
            pullWatch.colors(p.menu, p.accent)

            // Home / New Tab page
            homeView.setBackgroundColor(p.home)
            homeSearchBox.background = rounded(p.omnibox, dp(24f)).apply {
                if (p === light) setStroke(dp(1), 0xFFDADCE0.toInt())
            }
            etHomeSearch.setTextColor(p.text)
            etHomeSearch.setHintTextColor(p.hint)
            for (i in listOf(ivHomeSearch, ivHomeQr, ivHomeMic)) i.imageTintList = ColorStateList.valueOf(p.hint)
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
                tvHomeSub.text = "History is not saved. Cookies and site data of Incognito tabs are kept separate and deleted when you close all Incognito tabs. Downloads stay in your Downloads folder."
            } else {
                tvHomeTitle.textSize = 46f
                tvHomeTitle.setTextColor(p.text)
                tvHomeTitle.text = if (Store.searchEngine == SearchEngines.GOOGLE) googleLogo(p === light) else SearchEngines.name(Store.searchEngine)
            }
            tvHomeTitle.setTypeface(null, Typeface.NORMAL)
        }
        if (homeStale && current?.isHome == true) {
            homeStale = false
            buildShortcuts(p)
            refreshHomeCard()
        }
        paintBars()
        renderTabs()
        updateUi()
    }

    /** dark or light icons in the phone's status bar */
    private fun paintBars() {
        val g = grid
        val bright = if (g?.open == true) !isDark() && !g.incognito else palette() === light
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = bright
            isAppearanceLightNavigationBars = bright
        }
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

    private val letterColors = intArrayOf(
        0xFF1A73E8.toInt(), 0xFFD93025.toInt(), 0xFF188038.toInt(), 0xFFE37400.toInt(), 0xFF9334E6.toInt(), 0xFF007B83.toInt(), 0xFFC5221F.toInt(), 0xFF5F6368.toInt()
    )

    private fun buildShortcuts(p: Palette) {
        shortcutsGrid.removeAllViews()
        val list = shortcuts()
        val perRow = if (resources.configuration.screenWidthDp >= 560) 6 else 4
        val tiles = list.size + if (list.size < 24) 1 else 0
        var row: LinearLayout? = null
        for (i in 0 until ((tiles + perRow - 1) / perRow) * perRow) {
            if (i % perRow == 0) {
                val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                shortcutsGrid.addView(
                    r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                row = r
            }
            val v = layoutInflater.inflate(R.layout.item_shortcut, row, false)
            row?.addView(v)
            val letter = v.findViewById<TextView>(R.id.tvIcon)
            val pic = v.findViewById<ImageView>(R.id.ivIcon)
            val label = v.findViewById<TextView>(R.id.tvLabel)
            label.setTextColor(p.text)
            fun circle(color: Int) = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            when {
                i < list.size -> {
                    val s = list[i]
                    letter.text = s.name.take(1).uppercase()
                    letter.background = circle(if (s.color != 0) s.color else letterColors[Math.abs(siteHost(s.url).hashCode()) % letterColors.size])
                    label.text = s.name
                    v.contentDescription = s.name
                    // the site's own icon as soon as it was seen once
                    fun show(b: Bitmap) {
                        letter.text = ""
                        letter.background = circle(if (p === light) 0xFFF1F3F4.toInt() else 0xFFE8EAED.toInt())
                        pic.setImageBitmap(b)
                        pic.isVisible = true
                    }
                    Icons.get(this, s.url) { show(it) }?.let { show(it) }
                    v.setOnClickListener {
                        val t = current ?: return@setOnClickListener
                        if (s.desktop && !t.desktop) setDesktop(t, true, reload = false)
                        loadInCurrent(s.url)
                    }
                    v.setOnLongClickListener {
                        shortcutMenu(s, v)
                        true
                    }
                }
                i == list.size -> {
                    letter.text = ""
                    letter.background = circle(p.omnibox)
                    pic.setImageResource(R.drawable.ic_add)
                    pic.imageTintList = ColorStateList.valueOf(p.icon)
                    pic.isVisible = true
                    label.text = "Add"
                    v.contentDescription = "Add shortcut"
                    v.setOnClickListener { editShortcut(null) }
                }
                else -> v.visibility = View.INVISIBLE
            }
        }
    }

    private fun shortcutMenu(s: Shortcut, anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Open in new tab")
        pm.menu.add(0, 2, 1, "Open in Incognito tab")
        pm.menu.add(0, 3, 2, "Edit")
        pm.menu.add(0, 4, 3, "Remove")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1, 2 -> {
                    val t = openNewTab(null, item.itemId == 2)
                    if (s.desktop && !t.desktop) setDesktop(t, true, reload = false)
                    loadInCurrent(s.url)
                }
                3 -> editShortcut(s)
                4 -> {
                    val before = shortcuts()
                    saveShortcuts(before - s)
                    snackAction("Shortcut removed", "Undo") { saveShortcuts(before) }
                }
            }
            true
        }
        pm.show()
    }

    /** a new shortcut on the home page ([old] = null), or another name and address for one */
    private fun editShortcut(old: Shortcut?) {
        val name = EditText(this).apply {
            hint = "Name"
            setSingleLine()
            setText(old?.name ?: "")
        }
        val address = EditText(this).apply {
            hint = "Address (example.com)"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(old?.url ?: "")
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(address)
        }
        val d = AlertDialog.Builder(this)
            .setTitle(if (old == null) "Add shortcut" else "Edit shortcut")
            .setView(padded(box))
            .setPositiveButton("Done", null)
            .setNegativeButton("Cancel", null)
            .show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val url = address.text.toString().trim()
            if (!UrlUtil.isAddress(url)) {
                address.error = "Type the address of a website"
                return@setOnClickListener
            }
            val full = UrlUtil.toUrl(url)
            val s = Shortcut(
                name.text.toString().trim().ifEmpty { siteHost(full).ifEmpty { full } }.take(40), full,
                if (old != null && siteHost(old.url) == siteHost(full)) old.color else 0, old?.desktop == true
            )
            val l = shortcuts().toMutableList()
            val i = if (old == null) -1 else l.indexOf(old)
            if (i >= 0) l[i] = s else l.add(s)
            saveShortcuts(l)
            d.dismiss()
        }
    }

    /** "vercel.com/new": the address without https:// and www. */
    private fun shortAddress(url: String): String {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return url
        val s = url.substringAfter("://").removePrefix("www.")
        return if (s.endsWith("/") && s.indexOf('/') == s.length - 1) s.dropLast(1) else s
    }

    /** the address for the bar: the site's name strong, the rest lighter, like Chrome */
    private fun addressText(url: String, p: Palette): CharSequence {
        if (url.isEmpty() || url.startsWith("about:")) return ""
        val s = SpannableString(shortAddress(url).take(300))
        if (url.startsWith("http")) {
            val end = s.indexOfFirst { it == '/' || it == '?' || it == '#' }
            if (end > 0) s.setSpan(ForegroundColorSpan(p.hint), end, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }

    private fun updateUi() {
        val t = current ?: return
        val p = palette()
        homeView.isVisible = t.isHome
        webContainer.isVisible = !t.isHome
        homeCard.isVisible = t.isHome && !t.incognito && Store.homeCard
        val shown = t.loadingUrl ?: t.url
        etAddress.text = if (t.isHome) "" else addressText(shown, p)
        // lock: secure; triangle: http:// (others can read along); i: a page of the browser itself
        ivSecure.isVisible = !t.isHome
        val plain = t.committed && t.url.startsWith("http://") && !UrlUtil.isLocal(Uri.parse(t.url).host ?: "")
        val bad = plain || t.security?.isException == true
        ivSecure.setImageResource(if (bad) R.drawable.ic_warning else if (t.committed && t.secure) R.drawable.ic_lock else R.drawable.ic_info)
        ivSecure.imageTintList = ColorStateList.valueOf(if (t.security?.isException == true) 0xFFD93025.toInt() else p.icon)
        ivSecure.contentDescription = if (bad) "Not secure. Site information" else "Site information"
        val canBack = !t.isHome || hasPage(t)
        btnBack.isEnabled = canBack
        btnBack.alpha = if (canBack) 1f else 0.4f
        val canFwd = (!t.isHome && t.canForward) || hasPage(t)
        btnForward.isEnabled = canFwd
        btnForward.alpha = if (canFwd) 1f else 0.4f
        val busy = t.loading && !t.isHome
        btnReload.setImageResource(if (busy) R.drawable.ic_close else R.drawable.ic_refresh)
        btnReload.contentDescription = if (busy) "Stop" else "Reload"
        btnReload.isEnabled = !t.isHome
        btnReload.alpha = if (t.isHome) 0.4f else 1f
        val marked = !t.isHome && Store.isBookmarked(t.url)
        btnStar.setImageResource(if (marked) R.drawable.ic_star else R.drawable.ic_star_border)
        btnStar.imageTintList = ColorStateList.valueOf(if (marked) p.accent else p.icon)
        btnStar.contentDescription = if (marked) "Remove bookmark" else "Bookmark"
        // on a phone held upright the address needs the room: the star is in the menu's first row there
        btnStar.isVisible = !t.isHome && resources.configuration.screenWidthDp >= 560
        updateProgress()
    }

    private fun updateProgress() {
        val t = current ?: return
        val show = t.loading && !t.isHome && t.progress < 100 && fullScreenTab == null && !inPip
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

    /** Long press on a tab (in the row at the top or on the tab screen). */
    private fun tabMenu(t: Tab, anchor: View) {
        val pm = PopupMenu(this, anchor)
        val i = tabs.indexOf(t)
        if (i > 0) pm.menu.add(0, 1, 0, "Move left")
        if (i >= 0 && i < tabs.size - 1) pm.menu.add(0, 2, 1, "Move right")
        if (!t.incognito && !t.isHome) {
            pm.menu.add(0, 4, 2, if (t.pinned) "Unpin tab" else "Pin tab")
            pm.menu.add(0, 9, 3, "Duplicate tab")
        }
        pm.menu.add(0, 5, 4, if (t.group.isBlank()) "Add to group…" else "Move to another group…")
        if (t.group.isNotBlank()) {
            pm.menu.add(0, 6, 5, "Remove from group")
            pm.menu.add(0, 7, 6, "Rename group…")
            pm.menu.add(0, 8, 7, "Close all tabs in group")
        }
        val others = tabs.filter { it !== t && it.incognito == t.incognito && !it.pinned }
        if (others.isNotEmpty()) pm.menu.add(0, 10, 8, "Close other tabs")
        pm.menu.add(0, 3, 9, "Close tab")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                3 -> closeTab(t, undo = true)
                4 -> {
                    t.pinned = !t.pinned
                    tabs.remove(t)
                    tabs.add(tabs.count { it.pinned }, t)
                }
                5 -> groupDialog(t)
                6 -> t.group = ""
                7 -> renameGroup(t)
                8 -> closeGroup(t)
                9 -> {
                    val s = saved(t)
                    val copy = fromSaved(TabStore.Saved(java.util.UUID.randomUUID().toString().take(13), s.url, s.title, s.group, s.color, false, s.desktop, s.state))
                    tabs.add(tabs.indexOf(t) + 1, copy)
                    selectTab(copy)
                }
                10 -> {
                    if (current !== t) showUnder(t, grid?.open == true)
                    for (x in others) closeTab(x)
                    toast(if (others.size == 1) "1 tab closed" else "${others.size} tabs closed")
                }
                else -> java.util.Collections.swap(tabs, i, if (item.itemId == 1) i - 1 else i + 1)
            }
            renderTabs()
            grid?.refresh()
            saveSoon()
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

    /** the browser's menu (see [PageMenu]) */
    private fun showMenu() {
        val t = current ?: return
        if (menu?.open == true) return
        hideVideoButton()
        val page = !t.isHome
        val web = page && t.url.startsWith("http")
        fun item(id: Int, icon: Int, title: String, checked: Boolean? = null, enabled: Boolean = true) = PageMenu.Item(id, icon, title, checked, enabled)
        val marked = page && Store.isBookmarked(t.url)
        val top = listOf(
            item(M.FORWARD, R.drawable.ic_arrow_forward, "Forward", enabled = (page && t.canForward) || hasPage(t)),
            item(M.STAR, if (marked) R.drawable.ic_star else R.drawable.ic_star_border, if (marked) "Remove bookmark" else "Bookmark", if (marked) true else null, page),
            item(M.OFFLINE, R.drawable.ic_download, "Save page for offline reading", enabled = web),
            item(M.INFO, R.drawable.ic_info, "Site information", enabled = page),
            if (page && t.loading) item(M.RELOAD, R.drawable.ic_close, "Stop") else item(M.RELOAD, R.drawable.ic_refresh, "Reload", enabled = page)
        )
        val site = if (web) siteHost(t.url) else ""
        val groups = listOf(
            listOfNotNull(
                item(M.NEW_TAB, R.drawable.ic_add, "New tab"),
                item(M.NEW_PRIVATE, R.drawable.ic_incognito, "New Incognito tab"),
                if (closedTabs.isNotEmpty()) item(M.REOPEN, R.drawable.ic_undo, "Reopen closed tab") else null
            ),
            listOf(
                item(M.HISTORY, R.drawable.ic_history, "History"),
                item(M.DOWNLOADS, R.drawable.ic_download, "Downloads"),
                item(M.BOOKMARKS, R.drawable.ic_bookmarks, "Bookmarks")
            ),
            listOfNotNull(
                if (page && !btnHome.isVisible) item(M.HOME, R.drawable.ic_home, "Home page") else null,
                if (page) item(M.SHARE, R.drawable.ic_share, "Share…") else null,
                if (page) item(M.FIND, R.drawable.ic_find, "Find in page") else null,
                if (web) item(M.TRANSLATE, R.drawable.ic_translate, "Translate…") else null,
                if (web) item(M.ADD_HOME, R.drawable.ic_addhome, "Add to Home screen") else null,
                if (web && t.hasVideo && Store.videoButton && !isYouTube(t.url)) item(M.VIDEO, R.drawable.ic_video_download, "Download video") else null,
                item(M.DESKTOP, R.drawable.ic_desktop, "Desktop site", t.desktop)
            ),
            listOf(
                item(M.SETTINGS, R.drawable.ic_settings, "Settings"),
                item(M.EXIT, R.drawable.ic_exit, "Exit")
            )
        )
        val more = listOf(
            listOfNotNull(
                if (web) item(M.READER, R.drawable.ic_reader, "Reading mode") else null,
                if (web) item(M.LISTEN, R.drawable.ic_volume, "Listen to this page") else null,
                if (page) item(M.PDF, R.drawable.ic_pdf, "Save as PDF") else null,
                if (page) item(M.PRINT, R.drawable.ic_doc, "Print…") else null,
                item(M.SCREENSHOT, R.drawable.ic_screenshot, "Screenshot"),
                if (web) item(M.LONG_SHOT, R.drawable.ic_image, "Screenshot of the whole page") else null,
                if (canPip(t)) item(M.PIP, R.drawable.ic_pip, "Floating video") else null
            ),
            listOfNotNull(
                item(M.DARK, R.drawable.ic_dark, "Dark websites", Store.pageDark),
                item(M.SAVER, R.drawable.ic_saver, "Data Saver", Store.dataSaver),
                if (Engine.saverActive && site.isNotEmpty()) item(M.PICTURES, R.drawable.ic_image, "Show pictures on this site", site in Store.imageSites) else null,
                item(M.ALWAYS_DESKTOP, R.drawable.ic_desktop, "Always desktop site", Store.forceDesktop)
            ),
            listOf(
                item(M.QR, R.drawable.ic_qr, "Scan QR code"),
                item(M.VOICE, R.drawable.ic_mic, "Voice search"),
                item(M.OFFLINE_PAGES, R.drawable.ic_offline, "Offline pages"),
                item(M.PASSWORDS, R.drawable.ic_key, "Passwords")
            ),
            listOfNotNull(
                if (page) item(M.WHATSAPP, R.drawable.ic_share, "Share on WhatsApp") else null,
                if (web) item(M.SOURCE, R.drawable.ic_code, "View page source") else null,
                if (web) item(M.CLEAR_SITE, R.drawable.ic_delete, "Delete this site's data") else null
            )
        )
        val m = PageMenu(this, palette()) { id -> onMenu(id) }
        menu = m
        m.show(btnMenu, top, groups, more)
    }

    /** numbers of the menu's entries */
    private object M {
        const val FORWARD = 1
        const val STAR = 2
        const val OFFLINE = 3
        const val INFO = 4
        const val RELOAD = 5
        const val NEW_TAB = 6
        const val NEW_PRIVATE = 7
        const val REOPEN = 8
        const val HISTORY = 9
        const val DOWNLOADS = 10
        const val BOOKMARKS = 11
        const val HOME = 12
        const val SHARE = 13
        const val FIND = 14
        const val TRANSLATE = 15
        const val ADD_HOME = 16
        const val VIDEO = 17
        const val DESKTOP = 18
        const val SETTINGS = 19
        const val EXIT = 20
        const val READER = 21
        const val LISTEN = 22
        const val PDF = 23
        const val PRINT = 24
        const val SCREENSHOT = 25
        const val PIP = 26
        const val DARK = 27
        const val SAVER = 28
        const val PICTURES = 29
        const val ALWAYS_DESKTOP = 30
        const val QR = 31
        const val VOICE = 32
        const val OFFLINE_PAGES = 33
        const val PASSWORDS = 34
        const val WHATSAPP = 35
        const val SOURCE = 36
        const val CLEAR_SITE = 37
        const val LONG_SHOT = 38
    }

    private fun onMenu(id: Int) {
        val t = current ?: return
        when (id) {
            M.FORWARD -> goForward()
            M.STAR -> toggleBookmark()
            M.OFFLINE -> askReader("offline")
            M.INFO -> showPageInfo()
            M.RELOAD -> if (t.loading) t.session.stop() else reload()
            M.NEW_TAB -> openNewTab(null, false)
            M.NEW_PRIVATE -> openNewTab(null, true)
            M.REOPEN -> reopenTab()
            M.HISTORY -> openLibrary(LibraryActivity.MODE_HISTORY)
            M.DOWNLOADS -> openLibrary(LibraryActivity.MODE_DOWNLOADS)
            M.BOOKMARKS -> openLibrary(LibraryActivity.MODE_BOOKMARKS)
            M.HOME -> showHome(t)
            M.SHARE -> sharePage(null)
            M.WHATSAPP -> sharePage("com.whatsapp")
            M.FIND -> showFindBar()
            M.TRANSLATE -> translatePage()
            M.ADD_HOME -> addToHomeScreen()
            M.VIDEO -> askVideo()
            M.DESKTOP -> switchDesktop(t)
            M.SETTINGS -> openSettings()
            M.EXIT -> finishAndRemoveTask()
            M.READER -> askReader("view")
            M.LISTEN -> askReader("listen")
            M.PDF -> savePdf()
            M.PRINT -> printPage()
            M.SCREENSHOT -> extras.screenshot(content) { shotDone(it) }
            M.LONG_SHOT -> longScreenshot()
            M.PIP -> enterPip(fromUser = true)
            M.DARK -> {
                Store.pageDark = !Store.pageDark
                Engine.applySettings(this)
                toast(if (Store.pageDark) "Dark websites ON (light sites are turned dark too)" else "Dark websites OFF")
            }
            M.SAVER -> {
                Store.dataSaver = !Store.dataSaver
                Engine.updateSaver(this, metered)
                toast(
                    when {
                        !Store.dataSaver -> "Data Saver OFF"
                        Engine.saverActive -> "Data Saver ON: no pictures, videos start only when you tap them"
                        else -> "Data Saver ON (works on mobile data; you are on Wi-Fi now)"
                    }
                )
                reload()
            }
            M.PICTURES -> {
                val host = siteHost(t.url)
                val set = Store.imageSites.toMutableSet()
                if (!set.remove(host)) set.add(host)
                Store.imageSites = set
                Engine.pushSettings()
                toast(if (host in set) "Pictures ON for $host" else "Pictures OFF for $host")
                reload()
            }
            M.ALWAYS_DESKTOP -> setForceDesktop(!Store.forceDesktop)
            M.QR -> scanQr()
            M.VOICE -> startVoiceSearch()
            M.OFFLINE_PAGES -> openLibrary(LibraryActivity.MODE_OFFLINE)
            M.PASSWORDS -> extras.showPasswords()
            M.SOURCE -> openNewTab("view-source:" + t.url, t.incognito).opener = t
            M.CLEAR_SITE -> clearSite(t)
        }
    }

    private fun switchDesktop(t: Tab) {
        setDesktop(t, !t.desktop)
        // remembered for this site, like Chrome: next time it opens as desktop by itself
        if (!t.isHome) DesktopSites.remember(t.url, t.desktop)
        toast(if (t.desktop) "Desktop site ON" else "Desktop site OFF")
    }

    /** what the lock in the address bar opens */
    private fun showPageInfo() {
        val t = current ?: return
        if (t.isHome) return
        PageInfo(this, palette(), runtime).show(
            t.url, t.title, t.icon ?: Icons.get(this, t.url), t.secure, t.security, t.desktop, t.incognito,
            object : PageInfo.Actions {
                override fun copy() = copyText(t.url)
                override fun share() = sharePage(null)
                override fun desktop() = switchDesktop(t)
                override fun clear() = clearSite(t)
            }
        )
    }

    private fun clearSite(tab: Tab) {
        val host = Uri.parse(tab.url).host ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete the data of ${host.removePrefix("www.")}?")
            .setMessage("Cookies, sign-in, stored files and permissions of this site are deleted from the phone.")
            .setPositiveButton("Delete") { _, _ ->
                val sc = runtime.storageController
                val all = StorageController.ClearFlags.ALL
                val bare = host.removePrefix("www.")
                Store.forgetDevices(bare)
                Store.popupSites = Store.popupSites - bare
                sc.clearDataFromHost(bare, all).accept({
                    sc.clearDataFromHost("www.$bare", all).accept({
                        toast("Deleted: $bare")
                        if (tab in tabs && tab.session.isOpen && !tab.isHome) tab.session.reload()
                    }, { toast("Some data could not be deleted") })
                }, { toast("The data could not be deleted") })
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- settings page ----------
    /** the settings as they were when the page was opened, to see what must be done after it */
    private class Before {
        val js = Store.javaScript
        val force = Store.forceDesktop
        val saver = Engine.saverActive
        val fast = Store.fastMode
        val https = Store.httpsOnly
        val full = Store.fullScreen
        val sites = Store.desktopSites
    }

    private var before: Before? = null

    private val settingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val b = before
        before = null
        if (b != null) settingsChanged(b)
        res.data?.getStringExtra(SettingsActivity.EXTRA_URL)?.let { openNewTab(it, false) }
    }

    private fun openSettings() {
        before = Before()
        settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
    }

    private fun settingsChanged(b: Before) {
        Engine.updateSaver(this, metered)
        if (b.js != Store.javaScript) for (t in tabs) t.session.settings.setAllowJavascript(Store.javaScript)
        val desktop = b.force != Store.forceDesktop || b.sites != Store.desktopSites
        if (desktop) for (t in tabs) setDesktop(t, Store.forceDesktop || DesktopSites.needs(t.url), reload = false)
        if (b.full != Store.fullScreen) applyFullScreen()
        if (!Store.backgroundPlay) MediaService.stop(this)
        if (!Store.videoButton) hideVideoButton()
        applyPull()
        applyOrientation()
        setHints()
        applyPalette(true)
        if (desktop || b.js != Store.javaScript || b.saver != Engine.saverActive || b.fast != Store.fastMode || b.https != Store.httpsOnly) reload()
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
    // Page dialogs: alert, confirm, text, password, dropdown (<select>), date, colour, file upload
    // =====================================================================
    inner class Prompts(private val tab: Tab) : PromptDelegate {
        private fun dialog(title: String?, message: String?) = AlertDialog.Builder(this@MainActivity).apply {
            // "The page at https://www.example.com says:" -> "example.com says"
            val site = Regex("^The page at (\\S+) says:?$").find(title?.trim() ?: "")?.groupValues?.get(1)
            if (site != null) setTitle("${shortAddress(site)} says")
            else if (!title.isNullOrBlank()) setTitle(title)
            if (!message.isNullOrBlank()) setMessage(message)
        }

        /** a page that opens one message window after the other can be stopped (from the third one on) */
        private fun AlertDialog.Builder.stoppable(stop: () -> Unit) = apply {
            if (++tab.alerts > 2) setNeutralButton("Block more messages") { _, _ ->
                tab.noAlerts = true
                stop()
            }
        }

        override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            if (tab.noAlerts) return GeckoResult.fromValue(prompt.dismiss())
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            dialog(prompt.title, prompt.message)
                .setPositiveButton("OK") { _, _ -> r.complete(prompt.dismiss()) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .stoppable { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            if (tab.noAlerts) return GeckoResult.fromValue(prompt.dismiss())
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            dialog(prompt.title, prompt.message)
                .setPositiveButton("OK") { _, _ -> r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)) }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .stoppable { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            if (tab.noAlerts) return GeckoResult.fromValue(prompt.dismiss())
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val input = EditText(this@MainActivity)
            input.setText(prompt.defaultValue ?: "")
            input.setSingleLine()
            dialog(prompt.title, prompt.message)
                .setView(padded(input))
                .setPositiveButton("OK") { _, _ -> r.complete(prompt.confirm(input.text.toString())) }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .stoppable { r.complete(prompt.dismiss()) }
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
            user.setSingleLine()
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
            // groups (<optgroup>) are shown with their name in front; separators and disabled items are left out
            val list = ArrayList<Pair<PromptDelegate.ChoicePrompt.Choice, String>>()
            fun add(items: Array<PromptDelegate.ChoicePrompt.Choice>?, group: String) {
                if (items == null) return
                for (c in items) {
                    if (c.separator) continue
                    if (c.items != null) add(c.items, c.label) else if (!c.disabled) list.add(c to group)
                }
            }
            add(prompt.choices, "")
            val labels = list.map { (c, g) -> if (g.isEmpty()) c.label else "$g  ›  ${c.label}" }.toTypedArray()
            val b = dialog(prompt.title, prompt.message)
            if (prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
                val checked = BooleanArray(list.size) { list[it].first.selected }
                b.setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
                    .setPositiveButton("OK") { _, _ ->
                        r.complete(prompt.confirm(list.filterIndexed { i, _ -> checked[i] }.map { it.first }.toTypedArray()))
                    }
                    .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
            } else {
                val sel = list.indexOfFirst { it.first.selected }
                b.setSingleChoiceItems(labels, sel) { d, i ->
                    r.complete(prompt.confirm(list[i].first))
                    d.dismiss()
                }
            }
            b.setOnCancelListener { r.complete(prompt.dismiss()) }.show()
            return r
        }

        override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val box = LinearLayout(this@MainActivity)
            box.orientation = LinearLayout.VERTICAL
            val input = EditText(this@MainActivity)
            input.setSingleLine()
            input.setText(prompt.defaultValue ?: "#000000")
            val sample = View(this@MainActivity)
            fun show() {
                val c = try {
                    Color.parseColor(input.text.toString().trim())
                } catch (e: Exception) {
                    return
                }
                sample.background = rounded(c, dp(8f))
            }
            input.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = show()
            })
            val list = (prompt.predefinedValues ?: emptyArray()).toList().ifEmpty {
                listOf(
                    "#000000", "#5f6368", "#ffffff", "#d93025", "#e37400", "#f9ab00", "#188038", "#12b5cb",
                    "#1a73e8", "#1a237e", "#9334e6", "#d01884", "#795548", "#ff8a80", "#a7ffeb", "#82b1ff"
                )
            }
            for (part in list.take(32).chunked(8)) {
                val row = LinearLayout(this@MainActivity)
                for (c in part) {
                    val v = View(this@MainActivity)
                    v.contentDescription = c
                    v.background = GradientDrawable().apply {
                        cornerRadius = dp(6f)
                        setColor(try { Color.parseColor(c) } catch (e: Exception) { 0 })
                        setStroke(dp(1), 0x55808080)
                    }
                    v.setOnClickListener { input.setText(c) }
                    row.addView(v, LinearLayout.LayoutParams(0, dp(32), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
                }
                box.addView(row)
            }
            box.addView(sample, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(8) })
            box.addView(input)
            show()
            dialog(prompt.title?.ifBlank { null } ?: "Choose a colour", null)
                .setView(padded(box))
                .setPositiveButton("OK") { _, _ ->
                    val c = input.text.toString().trim().lowercase()
                    r.complete(if (Regex("#[0-9a-f]{6}").matches(c)) prompt.confirm(c) else prompt.dismiss())
                }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.dismiss()) }
                .setOnCancelListener { r.complete(prompt.dismiss()) }
                .show()
            return r
        }

        override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val us = java.util.Locale.US
            val cal = java.util.Calendar.getInstance()
            val value = prompt.defaultValue ?: ""
            Regex("(\\d{4,})-(\\d{2})(?:-(\\d{2}))?").find(value)?.let {
                cal.set(it.groupValues[1].toInt(), it.groupValues[2].toInt() - 1, it.groupValues[3].toIntOrNull() ?: 1)
            }
            Regex("(\\d{2}):(\\d{2})").find(value)?.let {
                cal.set(java.util.Calendar.HOUR_OF_DAY, it.groupValues[1].toInt())
                cal.set(java.util.Calendar.MINUTE, it.groupValues[2].toInt())
            }
            fun day(then: (Int, Int, Int) -> Unit) {
                val d = android.app.DatePickerDialog(
                    this@MainActivity, { _, y, m, dd -> then(y, m + 1, dd) },
                    cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)
                )
                // the first and last day the page allows
                fun ms(s: String?): Long? = Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(s ?: "")?.let {
                    java.util.Calendar.getInstance().apply {
                        clear()
                        set(it.groupValues[1].toInt(), it.groupValues[2].toInt() - 1, it.groupValues[3].toInt())
                    }.timeInMillis
                }
                try {
                    ms(prompt.minValue)?.let { d.datePicker.minDate = it }
                    ms(prompt.maxValue)?.let { d.datePicker.maxDate = it }
                } catch (_: Exception) {
                }
                d.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Clear") { _, _ -> r.complete(prompt.confirm("")) }
                d.setOnCancelListener { r.complete(prompt.dismiss()) }
                d.show()
            }
            fun time(then: (Int, Int) -> Unit) {
                val d = android.app.TimePickerDialog(
                    this@MainActivity, { _, h, m -> then(h, m) }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE),
                    android.text.format.DateFormat.is24HourFormat(this@MainActivity)
                )
                d.setOnCancelListener { r.complete(prompt.dismiss()) }
                d.show()
            }
            when (prompt.type) {
                PromptDelegate.DateTimePrompt.Type.DATE -> day { y, m, d -> r.complete(prompt.confirm(String.format(us, "%04d-%02d-%02d", y, m, d))) }
                PromptDelegate.DateTimePrompt.Type.TIME -> time { h, m -> r.complete(prompt.confirm(String.format(us, "%02d:%02d", h, m))) }
                PromptDelegate.DateTimePrompt.Type.MONTH -> day { y, m, _ -> r.complete(prompt.confirm(String.format(us, "%04d-%02d", y, m))) }
                PromptDelegate.DateTimePrompt.Type.WEEK -> day { y, m, d ->
                    val date = java.time.LocalDate.of(y, m, d)
                    val f = java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR
                    r.complete(prompt.confirm(String.format(us, "%04d-W%02d", date.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR), date.get(f))))
                }
                else -> day { y, m, d -> time { h, min -> r.complete(prompt.confirm(String.format(us, "%04d-%02d-%02dT%02d:%02d", y, m, d, h, min))) } }
            }
            return r
        }

        // ---- FILE UPLOAD (APK / image / any file) ----
        override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            pendingFile?.let { (p, old) -> old.complete(p.dismiss()) }
            pendingFile = Pair(prompt, r)
            fun none(text: String) {
                pendingFile = null
                toast(text)
                r.complete(prompt.dismiss())
            }
            // a website asks for a whole folder (Vercel Drop, Netlify Drop, Drive "upload folder"):
            // the phone's folder picker; the folder is copied for the website, with its sub-folders
            if (prompt.type == PromptDelegate.FilePrompt.Type.FOLDER) {
                try {
                    folderLauncher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
                } catch (e: Exception) {
                    none("No folder picker found")
                }
                return r
            }
            val accept = (prompt.mimeTypes ?: emptyArray()).flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            // Only restrict when every accept type is a real MIME type (".apk" style extensions -> allow all files)
            val onlyMimes = accept.isNotEmpty() && accept.all { it.contains('/') }
            val many = prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE
            val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (onlyMimes && accept.size == 1) accept[0] else "*/*"
                if (onlyMimes) putExtra(Intent.EXTRA_MIME_TYPES, accept.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many)
            }
            // pictures and videos can also come from the camera
            val photo = accept.any { it.startsWith("image/") || it in listOf(".jpg", ".jpeg", ".png") }
            val film = accept.any { it.startsWith("video/") || it == ".mp4" }
            if (!photo && !film) {
                try {
                    fileChooserLauncher.launch(Intent.createChooser(pick, "Choose file"))
                } catch (e: Exception) {
                    none("No file picker found")
                }
                return r
            }
            withCamera(prompt.capture != PromptDelegate.FilePrompt.Capture.NONE) { allowed ->
                val shots = ArrayList<Intent>()
                if (allowed) {
                    val dir = File(cacheDir, "shared").apply { mkdirs() }
                    val f = File(dir, (if (photo) "photo-" else "video-") + System.currentTimeMillis() + (if (photo) ".jpg" else ".mp4"))
                    cameraFile = f
                    val i = Intent(if (photo) MediaStore.ACTION_IMAGE_CAPTURE else MediaStore.ACTION_VIDEO_CAPTURE)
                        .putExtra(MediaStore.EXTRA_OUTPUT, Shared.uri(this@MainActivity, f))
                        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (i.resolveActivity(packageManager) != null) shots.add(i)
                }
                try {
                    // the page asks for a new photo (capture): the camera opens at once
                    if (prompt.capture != PromptDelegate.FilePrompt.Capture.NONE && shots.isNotEmpty()) fileChooserLauncher.launch(shots[0])
                    else fileChooserLauncher.launch(
                        Intent.createChooser(pick, "Choose file").putExtra(Intent.EXTRA_INITIAL_INTENTS, shots.toTypedArray<android.os.Parcelable>())
                    )
                } catch (e: Exception) {
                    none("No file picker found")
                }
            }
            return r
        }

        /** after a folder was chosen: all files in it go to the site, so the person is asked first (as Chrome does) */
        override fun onFolderUploadPrompt(session: GeckoSession, prompt: PromptDelegate.FolderUploadPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val r = GeckoResult<PromptDelegate.PromptResponse>()
            val n = folderFiles
            val name = prompt.directoryName?.substringAfterLast('/')?.ifBlank { null } ?: "this folder"
            dialog(
                if (n == 1) "Upload 1 file to this site?" else "Upload $n files to this site?",
                "All files of \"$name\" are sent to ${siteHost(tab.url).ifEmpty { "this site" }}. Only do this if you trust the site."
            )
                .setPositiveButton("Upload") { _, _ -> r.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
                .setNegativeButton("Cancel") { _, _ -> r.complete(prompt.confirm(AllowOrDeny.DENY)) }
                .setOnCancelListener { r.complete(prompt.confirm(AllowOrDeny.DENY)) }
                .show()
            return r
        }

        /** a window the page opens without being touched (mostly ads): held back, with "Show" */
        override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val site = siteHost(tab.url)
            if (site.isNotEmpty() && site in Store.popupSites) return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))
            val target = prompt.targetUri
            if (tab === current) snackAction("Pop-up blocked", "Show") {
                if (site.isNotEmpty()) Store.popupSites = Store.popupSites + site
                if (target != null && target.startsWith("http") && tab in tabs) openNewTab(target, tab.incognito).opener = tab
                else toast("Pop-ups of $site are allowed now")
            }
            return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
        }

        /** a frame of the page (mostly an ad) wants to send the whole page somewhere else */
        override fun onRedirectPrompt(session: GeckoSession, prompt: PromptDelegate.RedirectPrompt): GeckoResult<PromptDelegate.PromptResponse>? {
            val target = prompt.targetUri
            if (tab === current && target != null && target.startsWith("http")) {
                snackAction("Redirect blocked: ${siteHost(target)}", "Open") { if (tab in tabs) openNewTab(target, tab.incognito).opener = tab }
            }
            return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
        }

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
            val text = listOfNotNull(prompt.text, prompt.uri).filter { it.isNotBlank() }.joinToString("\n")
            shareText(text, prompt.title ?: "", null)
            return GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.SUCCESS))
        }
    }

    // ---------- the camera for websites ----------
    private var cameraAnswer: ((Boolean) -> Unit)? = null
    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        cameraAnswer?.invoke(ok)
        cameraAnswer = null
    }

    /** [then] hears if the camera may be used; the person is only asked when the page wants a new photo ([ask]) */
    private fun withCamera(ask: Boolean, then: (Boolean) -> Unit) {
        val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (ok || (!ask && Store.cameraAsked)) {
            then(ok)
            return
        }
        Store.cameraAsked = true
        cameraAnswer = then
        cameraLauncher.launch(Manifest.permission.CAMERA)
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
                if (result.all { it.value || it.key in PLACE && hasPlace() }) cb.grant() else {
                    cb.reject()
                    phoneSaysNo(result.filterValues { !it }.keys)
                }
            }
        }

    /** the phone does not ask any more if the browser may use something: only its settings can change that, so say where */
    private fun phoneSaysNo(missing: Set<String>) {
        if (missing.isEmpty() || missing.any { shouldShowRequestPermissionRationale(it) }) return
        val cam = Manifest.permission.CAMERA in missing
        val mic = Manifest.permission.RECORD_AUDIO in missing
        val what = when {
            cam && mic -> "Camera and microphone are"
            cam -> "Camera is"
            mic -> "Microphone is"
            missing.any { it in PLACE } -> "Location is"
            else -> return
        }
        snackAction("$what not allowed for Rayan Browser", "Settings") {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
            }
        }
    }

    /** Location is switched off on the phone, so nothing in the browser can know the place: say so, with the way to turn it on */
    private fun locationIsOff(): Boolean {
        val lm = getSystemService(android.location.LocationManager::class.java) ?: return false
        if (androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)) return false
        snackAction("Location is off on this phone", "Turn on") {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            } catch (_: Exception) {
            }
        }
        return true
    }

    private fun hasPlace() = PLACE.any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    inner class Permissions : PermissionDelegate {
        override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: PermissionDelegate.Callback) {
            val missing = (permissions ?: emptyArray()).filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED && !(it in PLACE && hasPlace())
            }
            if (missing.isEmpty()) {
                callback.grant(); return
            }
            androidPermCallback?.reject()
            androidPermCallback = callback
            sitePermLauncher.launch(missing.toTypedArray())
        }

        override fun onContentPermissionRequest(session: GeckoSession, perm: PermissionDelegate.ContentPermission): GeckoResult<Int>? {
            val host = Uri.parse(perm.uri).host?.removePrefix("www.") ?: "This site"
            return when (perm.permission) {
                PermissionDelegate.PERMISSION_GEOLOCATION -> ask("$host wants to know your location") { done ->
                    locationIsOff()
                    done(true)
                }
                PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> ask("$host wants to send you notifications") { withNotifications(it) }
                PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> ask("$host wants to connect to apps and services on this phone")
                PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> ask("$host wants to find and connect to devices in your home network")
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
            val site = Uri.parse(uri).authority?.lowercase() ?: ""
            val host = siteHost(uri).ifEmpty { "This site" }
            val want = listOfNotNull(if (video != null) "camera" else null, if (audio != null) "microphone" else null)
            fun give() {
                val cam = video?.firstOrNull { it.source == PermissionDelegate.MediaSource.SOURCE_CAMERA } ?: video?.firstOrNull()
                callback.grant(cam, audio?.firstOrNull())
            }
            // like Chrome: a site is asked once, its answer stands behind the lock in the address bar (Incognito forgets it)
            val keeps = site.isNotEmpty() && tabs.firstOrNull { it.session === session }?.incognito == false
            fun keep(v: Int) {
                if (keeps) for (w in want) Store.setDevice(site, w, v)
            }
            val known = if (keeps) want.map { Store.device(site, it) } else listOf(0)
            if (known.all { it == 1 }) {
                give()
                return
            }
            val no = want.filterIndexed { i, _ -> known.getOrNull(i) == 2 }
            if (no.isNotEmpty()) {
                callback.reject()
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - blockedNote > 10_000L) snackAction("${no.joinToString(" and ").replaceFirstChar { it.uppercase() }} blocked for $host", "Allow") {
                    for (w in no) Store.setDevice(site, w, 1)
                    toast("Allowed. Try it again on the page")
                }
                blockedNote = now
                return
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("$host wants to use your ${want.joinToString(" and ")}")
                .setPositiveButton("Allow") { _, _ ->
                    keep(1)
                    give()
                }
                .setNegativeButton("Block") { _, _ ->
                    keep(2)
                    callback.reject()
                }
                .apply { if (keeps) setNeutralButton("Only this time") { _, _ -> give() } }
                .setOnCancelListener { callback.reject() }
                .show()
        }

        /** when the person was told last that a site is blocked (some pages ask again and again) */
        private var blockedNote = 0L
    }

    /** the browser's own question for a website; [phone] = the phone's permission that is needed for it too */
    private fun ask(title: String, phone: (((Boolean) -> Unit) -> Unit)? = null): GeckoResult<Int> {
        val r = GeckoResult<Int>()
        AlertDialog.Builder(this)
            .setTitle(title)
            .setPositiveButton("Allow") { _, _ ->
                if (phone == null) r.complete(PermissionDelegate.ContentPermission.VALUE_ALLOW)
                else phone { ok ->
                    r.complete(if (ok) PermissionDelegate.ContentPermission.VALUE_ALLOW else PermissionDelegate.ContentPermission.VALUE_DENY)
                }
            }
            .setNegativeButton("Block") { _, _ -> r.complete(PermissionDelegate.ContentPermission.VALUE_DENY) }
            .setOnCancelListener { r.complete(PermissionDelegate.ContentPermission.VALUE_DENY) }
            .show()
        return r
    }

    // =====================================================================
    // Long press menu (links and pictures)
    // =====================================================================
    private fun showContextMenu(tab: Tab, e: ContentDelegate.ContextElement) {
        val link = e.linkUri?.takeIf { it.isNotBlank() }
        val src = if (e.type == ContentDelegate.ContextElement.TYPE_IMAGE) e.srcUri?.takeIf { it.isNotBlank() } else null
        val media = if (e.type == ContentDelegate.ContextElement.TYPE_VIDEO || e.type == ContentDelegate.ContextElement.TYPE_AUDIO) e.srcUri else null
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (link != null) {
            val scheme = Uri.parse(link).scheme?.lowercase() ?: ""
            when (scheme) {
                "http", "https" -> {
                    items.add("Open in new tab" to { openBehind(link, tab, tab.incognito) })
                    if (!tab.incognito) items.add("Open in Incognito tab" to { openBehind(link, tab, true) })
                }
                "mailto", "tel", "sms" -> items.add((if (scheme == "mailto") "Send email" else if (scheme == "tel") "Call" else "Send message") to { openExternal(link); Unit })
            }
            val text = e.linkText?.trim() ?: ""
            when (scheme) {
                "mailto" -> items.add("Copy email address" to { copyText(Uri.decode(link.removePrefix("mailto:").substringBefore('?')), "Copied") })
                "tel", "sms" -> items.add("Copy phone number" to { copyText(Uri.decode(link.substringAfter(':').substringBefore('?')), "Copied") })
                else -> items.add("Copy link address" to { copyText(link) })
            }
            if (text.isNotEmpty()) items.add("Copy link text" to { copyText(text, "Copied") })
            if (scheme == "http" || scheme == "https") {
                items.add("Download link" to { downloadUrl(link, tab) })
                items.add("Share link" to { shareText(link, text, null) })
            }
        }
        if (src != null) {
            if (src.startsWith("http")) items.add("Open image in new tab" to { openBehind(src, tab, tab.incognito) })
            items.add("Copy image" to { copyImage(tab, src) })
            items.add("Download image" to { downloadUrl(src, tab) })
            items.add("Share image" to { shareImage(tab, src) })
            if (src.startsWith("http")) {
                items.add("Search with Google Lens" to {
                    openNewTab("https://lens.google.com/uploadbyurl?url=" + java.net.URLEncoder.encode(src, "UTF-8"), tab.incognito).opener = tab
                })
                items.add("Copy image address" to { copyText(src) })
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
        if (!media.isNullOrBlank() && media.startsWith("http")) items.add("Copy video address" to { copyText(media) })
        if (items.isEmpty()) return

        // like Chrome: what was pressed at the top (its picture or icon, its text and address)
        val p = palette()
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(8))
        }
        val pic = ImageView(this).apply {
            val b = Icons.get(this@MainActivity, link ?: "")
            if (b != null) setImageBitmap(b) else {
                setImageResource(if (src != null) R.drawable.ic_image else R.drawable.ic_link)
                imageTintList = ColorStateList.valueOf(p.hint)
            }
        }
        head.addView(pic, LinearLayout.LayoutParams(dp(if (src != null) 48 else 28), dp(if (src != null) 48 else 28)))
        if (src != null) picture(tab, src, 6_000_000) { bytes, _ ->
            val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
            val small = bytes?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size, if (it.size > 200_000) o else null) }
            if (small != null) {
                pic.imageTintList = null
                pic.setImageBitmap(small)
            }
        }
        val name = listOf(e.linkText, e.title, e.altText).firstOrNull { !it.isNullOrBlank() }?.trim() ?: ""
        val where = link ?: src ?: media ?: ""
        head.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (name.isNotEmpty()) addView(TextView(context).apply {
                text = name
                textSize = 16f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(TextView(context).apply {
                text = if (where.startsWith("data:")) "Picture" else shortAddress(where)
                textSize = 13f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                alpha = 0.7f
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
        AlertDialog.Builder(this)
            .setCustomTitle(head)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun copyText(text: String, said: String = "Link copied") {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        try {
            cm.setPrimaryClip(ClipData.newPlainText("text", text))
        } catch (e: Exception) {
            toast("This could not be copied")
            return
        }
        // Android 13 and newer show it themselves
        if (Build.VERSION.SDK_INT < 33) toast(said)
    }

    // ---------- pictures of a page, whatever kind of address they have ----------
    /** the bytes and the type of a picture; null when it cannot be read or is bigger than [max] */
    private fun picture(tab: Tab, src: String, max: Int, done: (ByteArray?, String) -> Unit) {
        when {
            src.startsWith("data:") -> {
                val d = fromData(src)
                done(d?.second?.takeIf { it.size <= max }, d?.first ?: "")
            }
            src.startsWith("blob:") -> grab(tab, src) { data ->
                val d = data?.let { fromData(it) }
                done(d?.second?.takeIf { it.size <= max }, d?.first ?: "")
            }
            src.startsWith("http") -> {
                val b = WebRequest.Builder(src)
                if (tab.url.startsWith("http")) b.referrer(tab.url)
                val flags = if (tab.incognito) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
                GeckoWebExecutor(runtime).fetch(b.build(), flags).accept({ res ->
                    val body = res?.body
                    if (res == null || body == null || res.statusCode !in 200..299) done(null, "") else Thread {
                        val bytes = try {
                            body.use { s ->
                                val out = java.io.ByteArrayOutputStream()
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = s.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    if (out.size() > max) throw IOException("too big")
                                }
                                out.toByteArray()
                            }
                        } catch (e: Exception) {
                            null
                        }
                        val type = res.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value ?: ""
                        handler.post { if (!isDestroyed) done(bytes, type.substringBefore(';').trim().lowercase()) }
                    }.start()
                }, { done(null, "") })
            }
            else -> done(null, "")
        }
    }

    /** "data:image/png;base64,…" -> type and bytes */
    private fun fromData(uri: String): Pair<String, ByteArray>? = try {
        val comma = uri.indexOf(',')
        val head = uri.substring(5, comma)
        val type = head.substringBefore(';').lowercase().ifEmpty { "text/plain" }
        val text = uri.substring(comma + 1)
        type to if (head.endsWith(";base64", true)) android.util.Base64.decode(Uri.decode(text), android.util.Base64.DEFAULT)
        else Uri.decode(text).toByteArray()
    } catch (e: Exception) {
        null
    }

    /** a picture or file that exists only inside the page ("blob:"): the page's helper reads it */
    private fun grab(tab: Tab, url: String, done: (String?) -> Unit) {
        val port = tab.port
        if (port == null) {
            done(null)
            return
        }
        val id = ++grabId
        grabbed[id] = done
        try {
            port.postMessage(JSONObject().put("type", "grab").put("url", url).put("id", id))
        } catch (e: Exception) {
            grabbed.remove(id)?.invoke(null)
        }
        handler.postDelayed({ grabbed.remove(id)?.invoke(null) }, 30_000)
    }

    private fun endingOf(type: String): String = when (type) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/svg+xml" -> "svg"
        else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "png"
    }

    private fun copyImage(tab: Tab, src: String) = picture(tab, src, 40_000_000) { bytes, type ->
        if (bytes == null) toast("This picture could not be copied") else try {
            val f = Shared.file(this, "image-${System.currentTimeMillis()}.${endingOf(type)}")
            f.writeBytes(bytes)
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(contentResolver, "image", Shared.uri(this, f)))
            if (Build.VERSION.SDK_INT < 33) toast("Image copied")
        } catch (e: Exception) {
            toast("This picture could not be copied")
        }
    }

    private fun shareImage(tab: Tab, src: String) = picture(tab, src, 40_000_000) { bytes, type ->
        if (bytes == null) shareText(src.takeIf { it.startsWith("http") } ?: tab.url, "", null) else try {
            val f = Shared.file(this, "image-${System.currentTimeMillis()}.${endingOf(type)}")
            f.writeBytes(bytes)
            sharePicture(Shared.uri(this, f), type.ifEmpty { "image/*" })
        } catch (e: Exception) {
            toast("This picture could not be shared")
        }
    }

    private fun sharePicture(uri: Uri, type: String) {
        val i = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("", uri)
        startActivity(Intent.createChooser(i, "Share image"))
    }

    // =====================================================================
    // Downloads (the engine hands the file over; FileJobs saves it in Downloads)
    // =====================================================================
    private fun needsStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    private fun snack(text: String) = snackAction(text, "View") { openLibrary(LibraryActivity.MODE_DOWNLOADS) }

    private fun shut(r: WebResponse) {
        Thread {
            try {
                r.body?.close()
            } catch (_: Exception) {
            }
        }.start()
    }

    /** A file the server is sending: it is saved in Downloads, also while another app is open (see [FileJobs]). */
    private fun download(response: WebResponse, page: String, incognito: Boolean, name: String? = null) {
        if (response.body == null) {
            toast("Nothing to download")
            return
        }
        if (needsStoragePermission()) {
            pendingStorageAction = { download(response, page, incognito, name) }
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        if (response.statusCode >= 400) {
            shut(response)
            toast("The file could not be downloaded (the server answered ${response.statusCode})")
            return
        }
        // a file that comes over http:// to a secure page could be changed on its way: the person decides (like Chrome)
        val from = Uri.parse(response.uri)
        if (page.startsWith("https://") && from.scheme == "http" && !UrlUtil.isLocal(from.host ?: "")) {
            AlertDialog.Builder(this)
                .setTitle("This file can't be downloaded securely")
                .setMessage("${name ?: from.lastPathSegment ?: "The file"} comes from ${from.host} over a connection that is not private. Someone could have changed it on the way.")
                .setPositiveButton("Keep") { _, _ -> keep(response, page, incognito, name) }
                .setNegativeButton("Discard") { _, _ -> shut(response) }
                .setOnCancelListener { shut(response) }
                .show()
            return
        }
        keep(response, page, incognito, name)
    }

    private fun keep(response: WebResponse, page: String, incognito: Boolean, name: String?) {
        // the same link tapped twice
        val same = FileJobs.list.firstOrNull { it.working && it.url.isNotEmpty() && it.url == response.uri }
        if (same != null) {
            shut(response)
            snack("Already downloading ${same.name}")
            return
        }
        val job = FileJobs.start(this, response, page, incognito, name)
        if (job == null) {
            toast("Nothing to download")
            return
        }
        askNotifications()
        snack("Downloading ${job.name}" + if (job.total > 0) "  ·  ${FileJobs.size(job.total)}" else "")
    }

    /** "Download link", "Download image", videos: the engine fetches the file with the site's cookies. */
    private fun downloadUrl(url: String, tab: Tab, name: String? = null) {
        if (url.startsWith("data:") || url.startsWith("blob:")) {
            val done = { d: Pair<String, ByteArray>? ->
                if (d == null) toast("This file could not be saved") else {
                    val n = name ?: ("image-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + "." + endingOf(d.first))
                    FileJobs.startBytes(this, d.second.inputStream(), d.second.size.toLong(), n, d.first, tab.url, tab.incognito)
                }
            }
            if (url.startsWith("data:")) done(fromData(url)) else grab(tab, url) { data -> done(data?.let { fromData(it) }) }
            return
        }
        val b = WebRequest.Builder(url)
        if (tab.url.startsWith("http")) b.referrer(tab.url)
        val flags = if (tab.incognito) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
        val page = tab.url
        val incognito = tab.incognito
        toast("Downloading…")
        GeckoWebExecutor(runtime).fetch(b.build(), flags).accept({ res -> if (res != null) download(res, page, incognito, name) }, {
            toast(if (online()) "The server does not answer. Try again." else "No internet")
        })
    }

    /** a download ended: "Download complete" with Open (like Chrome), or why it stopped */
    private fun downloadEnded(job: FileJob, open: Intent?) {
        if (isFinishing || isDestroyed) return
        if (job.state == FileJob.FAILED) {
            snack("${job.name}: ${job.error}")
            return
        }
        val can = open != null && open.resolveActivity(packageManager) != null
        if (job.openAfter && can && onScreen) {
            try {
                startActivity(open)
                return
            } catch (_: Exception) {
            }
        }
        snackAction("Download complete: ${job.name}", if (can) "Open" else "View") {
            try {
                if (can) startActivity(open) else openLibrary(LibraryActivity.MODE_DOWNLOADS)
            } catch (_: Exception) {
                openLibrary(LibraryActivity.MODE_DOWNLOADS)
            }
        }
    }

    // =====================================================================
    // Chrome desktop features
    // =====================================================================
    private var findBar: LinearLayout? = null

    /** Find in page: a bar above the page, with the number of matches and up / down. */
    private fun showFindBar() {
        val t = current ?: return
        if (t.isHome || !t.session.isOpen) return
        closeFindBar()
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
        input.setPadding(dp(14), dp(6), dp(14), dp(6))
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        val count = TextView(this)
        count.setTextColor(p.hint)
        count.setPadding(dp(8), 0, dp(4), 0)
        fun button(icon: Int, name: String, turn: Float, action: () -> Unit) = ImageView(this).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(p.icon)
            contentDescription = name
            rotation = turn
            setPadding(dp(9), dp(9), dp(9), dp(9))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { action() }
        }
        val finder = t.session.finder
        // every match on the page is marked, like Chrome
        finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        fun show(r: GeckoSession.FinderResult?) {
            count.text = if (r == null || !r.found) "0/0" else "${r.current}/${r.total}"
            count.setTextColor(if (r != null && r.found) p.hint else 0xFFD93025.toInt())
        }
        var last = ""
        fun find(q: String?, flags: Int) {
            finder.find(q, flags).accept({ r -> show(r) }, { _ -> count.text = "" })
        }
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                last = s?.toString() ?: ""
                if (last.isEmpty()) {
                    finder.clear()
                    count.text = ""
                } else find(last, 0)
            }
        })
        fun next(flags: Int) {
            if (last.isNotEmpty()) find(null, flags)
        }
        input.setOnEditorActionListener { _, _, _ ->
            next(0)
            hideKeyboard()
            true
        }
        bar.addView(input, LinearLayout.LayoutParams(0, dp(40), 1f))
        bar.addView(count)
        bar.addView(button(R.drawable.ic_chevron, "Previous match", -90f) { next(GeckoSession.FINDER_FIND_BACKWARDS) })
        bar.addView(button(R.drawable.ic_chevron, "Next match", 90f) { next(0) })
        bar.addView(button(R.drawable.ic_close, "Close", 0f) { closeFindBar() })
        root.addView(bar, root.indexOfChild(content))
        findBar = bar
        findTab = t
        input.requestFocus()
        handler.postDelayed({ (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0) }, 100)
    }

    /** the tab the find bar belongs to */
    private var findTab: Tab? = null

    private fun closeFindBar() {
        val bar = findBar ?: return
        findTab?.let { t -> if (t.session.isOpen) t.session.finder.clear() }
        findTab = null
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
        val name = FileNames.clean((t.title.ifBlank { siteHost(t.url).ifEmpty { "Page" } }).replace('/', ' ').take(80) + ".pdf")
        if (needsStoragePermission()) {
            pendingStorageAction = { savePdf() }
            storagePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        toast("Making the PDF…")
        t.session.saveAsPdf().accept({ stream ->
            if (stream != null) FileJobs.startBytes(this, stream, -1L, name, "application/pdf", t.url, t.incognito) else toast("The PDF could not be made")
        }, { e -> toast("The PDF could not be made: ${e?.message ?: "error"}") })
    }

    /** the phone's print screen (printers, or "Save as PDF" with a choice of pages and paper) */
    private fun printPage() {
        val t = current ?: return
        t.session.didPrintPageContent().accept({ }, { toast("This page can't be printed") })
    }

    private fun shotDone(uri: Uri) = snackAction("Screenshot saved in Pictures", "Share") {
        try {
            sharePicture(if (uri.scheme == "file") Shared.uri(this, File(uri.path ?: "")) else uri, "image/png")
        } catch (e: Exception) {
            toast("The screenshot could not be shared")
        }
    }

    private fun longScreenshot() {
        toast("Taking a picture of the whole page…")
        try {
            geckoView.captureFullPage().accept({ b ->
                if (b == null) toast("This page is too long for one picture") else extras.savePicture(b) { shotDone(it) }
            }, { toast("This page is too long for one picture") })
        } catch (e: Exception) {
            toast("The picture could not be taken")
        }
    }

    /** A shortcut to this page on the phone's home screen, with the site's own icon. */
    private fun addToHomeScreen() {
        val t = current ?: return
        val url = t.url
        if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            toast("Your home screen does not allow shortcuts")
            return
        }
        val name = EditText(this).apply {
            setSingleLine()
            setText(t.appName.ifBlank { t.title.ifBlank { siteHost(url) } }.take(40))
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("Add to Home screen")
            .setView(padded(name))
            .setPositiveButton("Add") { _, _ ->
                val label = name.text.toString().trim().ifEmpty { siteHost(url).ifEmpty { "Page" } }
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(this, MainActivity::class.java).putExtra(EXTRA_PINNED, true)
                val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(this, "page_" + url.hashCode())
                    .setShortLabel(label)
                    .setIcon(androidx.core.graphics.drawable.IconCompat.createWithAdaptiveBitmap(launcherIcon(t)))
                    .setIntent(intent)
                    .build()
                try {
                    androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(this, info, null)
                } catch (e: Exception) {
                    toast("The home screen did not take the shortcut")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** the site's icon on white (or its first letter in colour), in the shape the home screen cuts out itself */
    private fun launcherIcon(t: Tab): Bitmap {
        val size = dp(108)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val icon = t.icon ?: Icons.get(this, t.url)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        if (icon != null) {
            c.drawColor(Color.WHITE)
            val s = dp(50f)
            val at = (size - s) / 2f
            c.drawBitmap(icon, null, android.graphics.RectF(at, at, at + s, at + s), paint)
        } else {
            val host = siteHost(t.url)
            c.drawColor(letterColors[Math.abs(host.hashCode()) % letterColors.size])
            paint.color = Color.WHITE
            paint.textSize = size * 0.38f
            paint.textAlign = android.graphics.Paint.Align.CENTER
            c.drawText(host.take(1).uppercase().ifEmpty { "W" }, size / 2f, size * 0.63f, paint)
        }
        return b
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
            b.textSize = 16f
            b.setTextColor(fg)
            b.gravity = Gravity.CENTER
            b.setPadding(dp(14), 0, dp(14), 0)
            b.setOnClickListener { action(b) }
            top.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        }
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = ColorStateList.valueOf(fg)
            contentDescription = "Close reading mode"
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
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
        // the page's colour goes behind the phone's bars; the text keeps clear of them (Android 15 draws every window that way)
        dialog.window?.let { w ->
            WindowCompat.setDecorFitsSystemWindows(w, false)
            @Suppress("DEPRECATION")
            w.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            w.navigationBarColor = Color.TRANSPARENT
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bg))
            WindowCompat.getInsetsController(w, w.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(page) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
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
        grid?.close()
        menu?.close()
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

            // the internet is back: a page that could not open without it is loaded again
            override fun onAvailable(network: android.net.Network) {
                handler.postDelayed({
                    current?.let { if (it.offlineError && !it.isHome && it.session.isOpen) it.session.reload() }
                }, 900)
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
        if (isFinishing || isDestroyed) return
        val s = Snackbar.make(content, text, 5000).setAction(action) { run() }
        // up to Android 10 the phone does not tell this message where its own buttons are: it is lifted above them here
        if (Build.VERSION.SDK_INT < 30) (s.view.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.bottomMargin += edges[3]
            s.view.layoutParams = it
        }
        s.show()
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
        if (current?.isHome == true) refreshHomeCard()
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
                if (last != null) useLocation(last) else if (!locationIsOff()) toast("Location not found. Try again outside or with Wi-Fi on.")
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
        imm.hideSoftInputFromWindow(root.windowToken, 0)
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

