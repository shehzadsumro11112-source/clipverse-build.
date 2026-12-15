package com.desk.browser

import android.content.Context
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension

/** One Gecko (Firefox) engine for the whole app. */
object Engine {
    private var runtime: GeckoRuntime? = null

    /** the small built-in helper extension (reading mode) */
    var helper: WebExtension? = null
        private set
    private val waiting = ArrayList<(WebExtension) -> Unit>()

    fun get(context: Context): GeckoRuntime {
        runtime?.let { return it }
        Store.init(context)
        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(Store.javaScript)
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(Store.textZoom / 100f)
            .preferredColorScheme(colorScheme())
            .aboutConfigEnabled(false)
            .consoleOutput(false)
            .build()
        val rt = GeckoRuntime.create(context.applicationContext, settings)
        runtime = rt
        rt.webExtensionController
            .ensureBuiltIn("resource://android/assets/ext/clipverse/", "helper@clipverse.app")
            .accept({ ext ->
                if (ext != null) {
                    helper = ext
                    for (w in waiting) w(ext)
                    waiting.clear()
                }
            }, { e -> android.util.Log.e("ClipVerse", "helper extension", e) })
        return rt
    }

    /** Runs [action] with the helper extension as soon as it is installed. */
    fun withHelper(action: (WebExtension) -> Unit) {
        val h = helper
        if (h != null) action(h) else waiting.add(action)
    }

    fun colorScheme(): Int =
        if (Store.pageDark) GeckoRuntimeSettings.COLOR_SCHEME_DARK else GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM

    fun applySettings(context: Context) {
        val s = get(context).settings
        s.setJavaScriptEnabled(Store.javaScript)
        s.setFontSizeFactor(Store.textZoom / 100f)
        s.setPreferredColorScheme(colorScheme())
    }

    /** Firefox version of the engine, e.g. "162". */
    val major: String
        get() = try {
            org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION.substringBefore('.')
        } catch (e: Throwable) {
            "140"
        }

    /** Desktop Firefox on Windows: what computer-only sites expect. */
    fun desktopUa(): String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:$major.0) Gecko/20100101 Firefox/$major.0"
}
