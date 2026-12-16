package com.clipverse.app.vexora

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * The two apps talk to each other:
 *  - ClipVerse "VEXORA" button: opens the VEXORA editor app, or its Play Store page when it is not installed.
 *  - VEXORA "Post to ClipVerse": hands the finished video to the ClipVerse app (its post screen opens),
 *    or opens ClipVerse's Play Store page when it is not installed.
 */
object VexoraLink {
    const val VEXORA_PACKAGE = "com.vexora.studio"
    const val CLIPVERSE_PACKAGE = "com.clipverse.app"

    private fun installed(context: Context, pkg: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(pkg) != null

    /** the Play Store page of [pkg] (the Play app, else the website) */
    fun openStore(context: Context, pkg: String) {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(market)
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** ClipVerse: open VEXORA (the test copy too, when that is the one on the phone). */
    fun openVexora(context: Context) {
        val pkg = listOf(VEXORA_PACKAGE, "$VEXORA_PACKAGE.test").firstOrNull { installed(context, it) }
        if (pkg == null) {
            openStore(context, VEXORA_PACKAGE)
            return
        }
        context.startActivity(context.packageManager.getLaunchIntentForPackage(pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * VEXORA: send [video] to ClipVerse's post screen. Returns false when ClipVerse is not installed
     * (its Play Store page opens instead).
     */
    fun postToClipVerse(context: Context, video: File): Boolean {
        val pkg = listOf(CLIPVERSE_PACKAGE, "$CLIPVERSE_PACKAGE.test").firstOrNull { installed(context, it) }
        if (pkg == null) {
            openStore(context, CLIPVERSE_PACKAGE)
            return false
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", video)
        val send = Intent(Intent.ACTION_SEND)
            .setPackage(pkg)
            .setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(send)
            true
        } catch (e: ActivityNotFoundException) {
            openStore(context, CLIPVERSE_PACKAGE)
            false
        }
    }
}
