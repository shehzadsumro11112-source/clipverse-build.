package com.desk.browser

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ClipData
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.textclassifier.TextClassifier
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import com.google.android.gms.ads.AdView

/**
 * Rayan Search: the browser's own search page, opened from the address bar. While typing it shows the address or
 * search itself, pages from history and bookmarks, and suggestions of the search engine; with nothing typed the link
 * that was copied and the recent searches. AdMob banners would be shown on this page only (they are off, see Ads).
 */
class SearchActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_TEXT = "text"
        const val EXTRA_TITLE = "title"
        const val EXTRA_INCOGNITO = "incognito"
        /** what to open: a search or an address */
        const val EXTRA_QUERY = "query"
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var input: EditText
    private lateinit var list: LinearLayout
    private lateinit var clear: ImageView
    private lateinit var mic: ImageView
    private lateinit var qr: ImageView
    private val ads = ArrayList<AdView>()
    private var incognito = false
    private var asked = ""
    private var dark = false
    /** the page the browser shows now */
    private var pageUrl = ""
    private var pageTitle = ""
    private var suggestions: List<String> = emptyList()
    private val textColor get() = if (dark) 0xFFE8EAED.toInt() else 0xFF202124.toInt()
    private val hintColor get() = if (dark) 0xFF9AA0A6.toInt() else 0xFF5F6368.toInt()
    private val accent get() = if (incognito) 0xFFB388FF.toInt() else if (dark) 0xFF8AB4F8.toInt() else 0xFF1A73E8.toInt()

    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            ?.takeIf { it.isNotBlank() }?.let { go(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        AppCompatDelegate.setDefaultNightMode(MainActivity.nightModeFor(Store.theme))
        super.onCreate(savedInstanceState)
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        incognito = intent.getBooleanExtra(EXTRA_INCOGNITO, false)
        val bg = if (incognito) 0xFF1B0F2E.toInt() else if (dark) 0xFF202124.toInt() else 0xFFFFFFFF.toInt()
        if (incognito) dark = true
        pageUrl = intent.getStringExtra(EXTRA_TEXT) ?: ""
        pageTitle = intent.getStringExtra(EXTRA_TITLE) ?: ""

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bg)

        val topAd = FrameLayout(this)
        root.addView(topAd, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // search row
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(4), dp(6), dp(10), dp(6))
        row.addView(icon(R.drawable.ic_arrow_back, "Back", textColor) { finish() })
        val field = LinearLayout(this)
        field.orientation = LinearLayout.HORIZONTAL
        field.gravity = Gravity.CENTER_VERTICAL
        field.background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(if (incognito) 0xFF2E1A4F.toInt() else if (dark) 0xFF303134.toInt() else 0xFFF1F3F4.toInt())
        }
        input = EditText(this)
        input.setSingleLine()
        input.textSize = 17f
        input.setTextColor(textColor)
        input.setHintTextColor(hintColor)
        input.hint = "Search ${SearchEngines.name(Store.searchEngine)} or type a URL"
        input.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            (if (incognito) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0)
        input.inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_CLASS_TEXT
        input.background = null
        input.setPadding(dp(18), dp(10), dp(6), dp(10))
        field.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        clear = icon(R.drawable.ic_close, "Clear", hintColor) { input.setText("") }
        mic = icon(R.drawable.ic_mic, "Voice search", hintColor) { speak() }
        qr = icon(R.drawable.ic_qr, "Scan QR code", hintColor) { scan() }
        field.addView(clear)
        field.addView(mic)
        field.addView(qr)
        row.addView(field, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(row)

        val label = TextView(this)
        label.text = "Rayan Search  ·  results by ${SearchEngines.name(Store.searchEngine)}" + if (incognito) "  ·  Incognito" else ""
        label.textSize = 12f
        label.setTextColor(hintColor)
        label.setPadding(dp(20), 0, dp(20), dp(4))
        root.addView(label)

        val scroll = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(0, 0, 0, dp(16))
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottomAd = FrameLayout(this)
        root.addView(bottomAd, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        // the phone draws this page under the status bar (Android 15+): keep it below the camera, above the keyboard
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout() or
                    androidx.core.view.WindowInsetsCompat.Type.ime()
            )
            v.setPadding(b.left, b.top, b.right, b.bottom)
            androidx.core.view.WindowInsetsCompat.CONSUMED
        }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }

        input.setText(pageUrl)
        input.selectAll()
        input.setOnEditorActionListener { _, actionId, event ->
            val enter = event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE || enter) {
                go(input.text.toString()); true
            } else false
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                buttons()
                show()
                main.removeCallbacks(suggestTask)
                main.postDelayed(suggestTask, 180)
            }
        })
        buttons()
        input.requestFocus()
        main.postDelayed({
            getSystemService(InputMethodManager::class.java)?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }, 150)
        show()

        Ads.start(this) {
            if (isFinishing || isDestroyed) return@start
            ads.add(Ads.banner(this, topAd, Ads.BANNER_TOP))
            ads.add(Ads.banner(this, bottomAd, Ads.BANNER_BOTTOM))
        }
    }

    private fun buttons() {
        val empty = input.text.isEmpty()
        clear.isVisible = !empty
        mic.isVisible = empty
        qr.isVisible = empty
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun speak() {
        try {
            voice.launch(
                Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            )
        } catch (e: Exception) {
            toast("Voice search is not available on this phone")
        }
    }

    private fun scan() {
        try {
            com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this).startScan()
                .addOnSuccessListener { code -> (code.rawValue ?: code.displayValue ?: "").trim().takeIf { it.isNotEmpty() }?.let { go(it) } }
                .addOnFailureListener { toast("The QR scanner could not open (it needs Google Play services)") }
        } catch (e: Throwable) {
            toast("The QR scanner is not available on this phone")
        }
    }

    private val suggestTask = Runnable { suggest(input.text.toString()) }

    /** suggestions from the chosen engine (like every browser's address bar) */
    private fun suggest(text: String) {
        val q = text.trim()
        asked = q
        if (q.isEmpty() || q == pageUrl || q.startsWith("http://") || q.startsWith("https://")) {
            if (suggestions.isNotEmpty()) {
                suggestions = emptyList()
                show()
            }
            return
        }
        val engine = Store.searchEngine
        Thread {
            val got = try {
                val c = java.net.URL(SearchEngines.suggestUrl(engine, q)).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 5000
                val type = c.contentType ?: ""
                val set = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(type)?.groupValues?.get(1)
                val cs = try { java.nio.charset.Charset.forName(set ?: "UTF-8") } catch (e: Exception) { Charsets.UTF_8 }
                val body = if (c.responseCode == 200) c.inputStream.bufferedReader(cs).use { it.readText() } else ""
                c.disconnect()
                SearchEngines.parseSuggest(body)
            } catch (e: Exception) {
                emptyList()
            }
            main.post {
                if (asked == q && !isDestroyed) {
                    suggestions = got
                    show()
                }
            }
        }.start()
    }

    // ---------- the list ----------
    private fun show() {
        list.removeAllViews()
        val typed = input.text.toString().trim()
        val same = typed == pageUrl
        if (pageUrl.isNotEmpty() && (same || typed.isEmpty())) {
            // the open page: its address can be copied and shared from here, like in Chrome
            val r = item(R.drawable.ic_public, pageTitle.ifBlank { bare(pageUrl) }, bare(pageUrl), Icons.get(this, pageUrl), pageUrl) { finish() }
            r.addView(icon(R.drawable.ic_share, "Share address", hintColor) {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, pageUrl), "Share link"))
            })
            r.addView(icon(R.drawable.ic_copy, "Copy address", hintColor) {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", pageUrl))
                if (Build.VERSION.SDK_INT < 33) toast("Link copied")
            })
            r.addView(icon(R.drawable.ic_edit, "Edit address", hintColor) {
                input.setText(pageUrl)
                input.setSelection(input.text.length)
            })
            list.addView(r)
        }
        if (typed.isEmpty() || same) {
            copiedLink()
            if (!incognito) recent()
            return
        }
        // what was typed, as it will be opened
        if (UrlUtil.isAddress(typed)) list.addView(item(R.drawable.ic_public, typed, "Open this address", Icons.get(this, UrlUtil.toUrl(typed)), null) { go(typed) })
        else list.addView(item(R.drawable.ic_search, typed, "${SearchEngines.name(Store.searchEngine)} search") { go(typed) })
        for (e in Store.matches(typed, 5)) {
            val r = item(if (Store.isBookmarked(e.url)) R.drawable.ic_star else R.drawable.ic_history, e.title.ifBlank { bare(e.url) }, bare(e.url), Icons.get(this, e.url), e.url) { go(e.url) }
            r.addView(fill(e.url))
            list.addView(r)
        }
        for (s in suggestions) {
            if (s.equals(typed, true)) continue
            val r = item(R.drawable.ic_search, bold(s, typed), null) { go(s) }
            r.addView(fill("$s "))
            list.addView(r)
        }
    }

    /** the part that is not typed yet is strong, like in Chrome */
    private fun bold(s: String, typed: String): CharSequence {
        if (!s.startsWith(typed, true) || s.length == typed.length) return s
        return SpannableString(s).apply { setSpan(StyleSpan(Typeface.BOLD), typed.length, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** "Link you copied": the phone says that a link is in the clipboard; it is only read when the row is tapped */
    private fun copiedLink() {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        val d = cm.primaryClipDescription ?: return
        if (!cm.hasPrimaryClip() || !(d.hasMimeType("text/*"))) return
        val text: String?
        if (Build.VERSION.SDK_INT >= 31) {
            if (d.classificationStatus != ClipDescription.CLASSIFICATION_COMPLETE || d.getConfidenceScore(TextClassifier.TYPE_URL) < 0.8f) return
            text = null
        } else {
            text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim()
            if (text.isNullOrEmpty() || !UrlUtil.isAddress(text) || text == pageUrl) return
        }
        list.addView(item(R.drawable.ic_paste, "Link you copied", text?.let { bare(it) }) {
            val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim() ?: ""
            if (t.isNotEmpty()) go(Regex("https?://\\S+").find(t)?.value ?: t)
        })
    }

    private fun recent() {
        val recent = Store.recentSearches()
        if (recent.isEmpty()) return
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(20), dp(10), dp(8), 0)
        val h = TextView(this)
        h.text = "Recent searches"
        h.textSize = 13f
        h.setTypeface(null, Typeface.BOLD)
        h.setTextColor(hintColor)
        head.addView(h, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val clearAll = TextView(this)
        clearAll.text = "Clear all"
        clearAll.textSize = 13f
        clearAll.setTextColor(accent)
        clearAll.setPadding(dp(12), dp(10), dp(12), dp(10))
        clearAll.setOnClickListener { Store.clearRecentSearches(); show() }
        head.addView(clearAll)
        list.addView(head)
        for (r in recent) {
            val v = item(R.drawable.ic_history, r, null) { go(r) }
            v.addView(icon(R.drawable.ic_close, "Remove $r", hintColor) { Store.removeRecentSearch(r); show() })
            list.addView(v)
        }
    }

    private fun bare(u: String) = u.substringAfter("://").removePrefix("www.").trimEnd('/')

    /** puts the text in the box to change it or add more words */
    private fun fill(text: String) = icon(R.drawable.ic_north_west, "Edit $text", hintColor) {
        input.setText(text)
        input.setSelection(input.text.length)
    }

    private fun icon(res: Int, name: String, tint: Int, click: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        contentDescription = name
        setPadding(dp(10), dp(10), dp(10), dp(10))
        layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        val v = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, v, true)
        setBackgroundResource(v.resourceId)
        setOnClickListener { click() }
    }

    private fun item(res: Int, text: CharSequence, sub: String?, bmp: Bitmap? = null, site: String? = null, click: () -> Unit): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = dp(52)
        row.setPadding(dp(20), dp(5), dp(8), dp(5))
        val bg = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, bg, true)
        row.setBackgroundResource(bg.resourceId)
        row.setOnClickListener { click() }
        val i = ImageView(this)
        fun picture(b: Bitmap) {
            i.imageTintList = null
            i.setImageBitmap(b)
        }
        i.setImageResource(res)
        i.imageTintList = ColorStateList.valueOf(hintColor)
        if (bmp != null) picture(bmp) else if (site != null) Icons.get(this, site) { picture(it) }
        row.addView(i, LinearLayout.LayoutParams(dp(22), dp(22)))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(TextView(this).apply {
            this.text = text
            textSize = 16f
            maxLines = if (sub == null) 2 else 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(textColor)
        })
        if (!sub.isNullOrEmpty()) box.addView(TextView(this).apply {
            this.text = sub
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(if (site != null) accent else hintColor)
        })
        row.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(18); marginEnd = dp(6) })
        return row
    }

    private fun go(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        if (!incognito && !UrlUtil.isAddress(q)) Store.addRecentSearch(q)
        setResult(RESULT_OK, Intent().putExtra(EXTRA_QUERY, q))
        finish()
    }

    override fun onPause() {
        ads.forEach { it.pause() }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        ads.forEach { it.resume() }
    }

    override fun onDestroy() {
        ads.forEach { it.destroy() }
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
