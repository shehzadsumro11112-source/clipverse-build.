package com.clipverse.app.core.util

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * HYBRID: pages that are not native yet (Home, Upload, Profile ...) open the existing web app
 * through the old Trusted Web Activity that is still declared in AndroidManifest.xml.
 */
object WebLauncher {
    private const val TWA_ACTIVITY = "com.google.androidbrowserhelper.trusted.LauncherActivity"
    private const val WEB_URL = "https://clipverse-pwa-v7.vercel.app/"

    fun openWebApp(context: Context) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(WEB_URL))
            i.setClassName(context.packageName, TWA_ACTIVITY)
            context.startActivity(i)
        } catch (e: Exception) {
            // Last resort: the normal browser.
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEB_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
            }
        }
    }
}
