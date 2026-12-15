package com.clipverse.geckotest

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/** A small browser on GeckoView (Firefox's engine), to test Google sign-in. */
class MainActivity : Activity() {

    companion object {
        private var runtime: GeckoRuntime? = null
        const val START = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmyaccount.google.com%2F"
    }

    private lateinit var session: GeckoSession
    private lateinit var address: EditText
    private var canBack = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.fitsSystemWindows = true

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(0xFF1A1333.toInt())
        bar.setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        val back = TextView(this)
        back.text = "←"
        back.textSize = 22f
        back.setTextColor(0xFFF2C14E.toInt())
        back.setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
        back.setOnClickListener { if (canBack) session.goBack() }
        address = EditText(this)
        address.setSingleLine()
        address.textSize = 14f
        address.setTextColor(Color.WHITE)
        address.setHintTextColor(0xFF9A93B5.toInt())
        address.hint = "Type a web address"
        address.imeOptions = EditorInfo.IME_ACTION_GO
        address.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                go(address.text.toString()); true
            } else false
        }
        val google = Button(this)
        google.text = "Google login"
        google.setOnClickListener { go(START) }
        bar.addView(back)
        bar.addView(address, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(google)

        val view = GeckoView(this)
        root.addView(bar)
        root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        val rt = runtime ?: GeckoRuntime.create(this).also { runtime = it }
        session = GeckoSession()
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (url != null && !address.hasFocus()) address.setText(url)
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                canBack = canGoBack
            }
        }
        session.open(rt)
        view.setSession(session)
        go(intent?.dataString ?: START)
    }

    private fun go(text: String) {
        var url = text.trim()
        if (url.isEmpty()) return
        if (!url.startsWith("http")) {
            url = if (url.contains('.') && !url.contains(' ')) "https://$url"
            else "https://www.google.com/search?q=" + java.net.URLEncoder.encode(url, "UTF-8")
        }
        address.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(address.windowToken, 0)
        session.loadUri(url)
    }

    @Deprecated("Back button")
    override fun onBackPressed() {
        if (canBack) session.goBack() else super.onBackPressed()
    }
}
