package com.desk.browser

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.gms.ads.AdView

/**
 * Rayan Search: the browser's own search page. Typing happens here (with suggestions and recent
 * searches); the result then opens with the search engine chosen in Settings. AdMob banners are shown
 * at the top and bottom of this page only.
 */
class SearchActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_TEXT = "text"
        const val EXTRA_INCOGNITO = "incognito"
        /** what to open: a search or an address */
        const val EXTRA_QUERY = "query"
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var input: EditText
    private lateinit var list: LinearLayout
    private val ads = ArrayList<AdView>()
    private var incognito = false
    private var asked = ""
    private var dark = false
    private val textColor get() = if (dark) 0xFFE8EAED.toInt() else 0xFF202124.toInt()
    private val hintColor get() = if (dark) 0xFF9AA0A6.toInt() else 0xFF5F6368.toInt()
    private val accent get() = if (dark) 0xFF8AB4F8.toInt() else 0xFF1A73E8.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        AppCompatDelegate.setDefaultNightMode(MainActivity.nightModeFor(Store.theme))
        super.onCreate(savedInstanceState)
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        incognito = intent.getBooleanExtra(EXTRA_INCOGNITO, false)
        val bg = if (incognito) 0xFF202124.toInt() else if (dark) 0xFF202124.toInt() else 0xFFFFFFFF.toInt()
        if (incognito) dark = true

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bg)

        val topAd = FrameLayout(this)
        root.addView(topAd, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // search row
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(6), dp(8), dp(10), dp(8))
        val back = TextView(this)
        back.text = "←"
        back.textSize = 22f
        back.setTextColor(textColor)
        back.setPadding(dp(10), dp(4), dp(12), dp(4))
        back.setOnClickListener { finish() }
        row.addView(back)
        input = EditText(this)
        input.setSingleLine()
        input.textSize = 17f
        input.setTextColor(textColor)
        input.setHintTextColor(hintColor)
        input.hint = "Search ${SearchEngines.name(Store.searchEngine)} or type a URL"
        input.imeOptions = EditorInfo.IME_ACTION_GO
        input.inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI or android.text.InputType.TYPE_CLASS_TEXT
        input.background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(if (dark) 0xFF303134.toInt() else 0xFFF1F3F4.toInt())
        }
        input.setPadding(dp(18), dp(10), dp(18), dp(10))
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val clear = TextView(this)
        clear.text = "✕"
        clear.textSize = 18f
        clear.setTextColor(hintColor)
        clear.setPadding(dp(12), dp(6), dp(6), dp(6))
        clear.setOnClickListener { input.setText("") }
        row.addView(clear)
        root.addView(row)

        val label = TextView(this)
        label.text = "Rayan Search  ·  results by ${SearchEngines.name(Store.searchEngine)}" + if (incognito) "  ·  Incognito" else ""
        label.textSize = 12f
        label.setTextColor(hintColor)
        label.setPadding(dp(20), 0, dp(20), dp(6))
        root.addView(label)

        // AdSense for Search goes here once it is approved (Ads.AFS_PUBLISHER_ID); empty until then
        val afsSlot = FrameLayout(this)
        afsSlot.visibility = View.GONE
        root.addView(afsSlot)

        val scroll = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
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

        input.setText(intent.getStringExtra(EXTRA_TEXT) ?: "")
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
                main.removeCallbacks(suggestTask)
                main.postDelayed(suggestTask, 200)
            }
        })
        input.requestFocus()
        main.postDelayed({
            getSystemService(InputMethodManager::class.java)?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }, 150)
        show(emptyList())
        if (input.text.isNotBlank()) main.post(suggestTask)

        Ads.start(this) {
            if (isFinishing || isDestroyed) return@start
            ads.add(Ads.banner(this, topAd, Ads.BANNER_TOP))
            ads.add(Ads.banner(this, bottomAd, Ads.BANNER_BOTTOM))
        }
    }

    private val suggestTask = Runnable { suggest(input.text.toString()) }

    /** suggestions from the chosen engine (like every browser's address bar) */
    private fun suggest(text: String) {
        val q = text.trim()
        asked = q
        if (q.isEmpty() || q.startsWith("http://") || q.startsWith("https://")) {
            show(emptyList()); return
        }
        val engine = Store.searchEngine
        Thread {
            val got = try {
                val c = java.net.URL(SearchEngines.suggestUrl(engine, q)).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 5000
                val body = if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else ""
                c.disconnect()
                SearchEngines.parseSuggest(body)
            } catch (e: Exception) {
                emptyList()
            }
            main.post { if (asked == q && !isDestroyed) show(got) }
        }.start()
    }

    private fun show(suggestions: List<String>) {
        list.removeAllViews()
        val typed = input.text.toString().trim()
        for (s in suggestions) list.addView(item("🔍", s, s) { go(s) })
        if (typed.isEmpty() && !incognito) {
            val recent = Store.recentSearches()
            if (recent.isNotEmpty()) {
                val head = LinearLayout(this)
                head.orientation = LinearLayout.HORIZONTAL
                head.setPadding(dp(20), dp(14), dp(20), dp(6))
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
                clearAll.setOnClickListener { Store.clearRecentSearches(); show(emptyList()) }
                head.addView(clearAll)
                list.addView(head)
                for (r in recent) list.addView(item("🕘", r, r, removable = true) { go(r) })
            }
        }
    }

    private fun item(icon: String, text: String, fill: String, removable: Boolean = false, click: () -> Unit): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(20), dp(12), dp(12), dp(12))
        row.setOnClickListener { click() }
        val i = TextView(this)
        i.text = icon
        i.textSize = 15f
        i.setPadding(0, 0, dp(16), 0)
        row.addView(i)
        val t = TextView(this)
        t.text = text
        t.textSize = 16f
        t.maxLines = 2
        t.setTextColor(textColor)
        row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val action = TextView(this)
        action.textSize = 16f
        action.setTextColor(hintColor)
        action.setPadding(dp(14), dp(4), dp(8), dp(4))
        if (removable) {
            action.text = "✕"
            action.setOnClickListener { Store.removeRecentSearch(text); show(emptyList()) }
        } else {
            // put the suggestion in the box to add more words
            action.text = "↖"
            action.setOnClickListener {
                input.setText("$fill ")
                input.setSelection(input.text.length)
            }
        }
        row.addView(action)
        return row
    }

    private fun go(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        if (!incognito) Store.addRecentSearch(q)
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
