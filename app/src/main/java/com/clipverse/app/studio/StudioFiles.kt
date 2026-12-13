package com.clipverse.app.studio

import android.content.Context
import java.io.File

/** Temporary files of the Studio editor, kept apart from the rest of the app. */
internal fun studioCache(context: Context): File = File(context.cacheDir, "studio").apply { mkdirs() }
