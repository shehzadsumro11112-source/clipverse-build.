package com.desk.browser

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Pictures that are given to other apps (share, copy, camera) through the app's own file provider. */
object Shared {
    fun uri(c: Context, f: File): Uri = FileProvider.getUriForFile(c, c.packageName + ".files", f)

    /** a place for one picture; files older than a day are removed */
    fun file(c: Context, name: String): File {
        val dir = File(c.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L) it.delete() }
        return File(dir, name)
    }
}
