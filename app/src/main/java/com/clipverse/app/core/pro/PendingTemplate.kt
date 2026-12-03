package com.clipverse.app.core.pro

import com.clipverse.app.feature.proeditor.EditorTemplate

/** A template picked on the Templates page: the editor applies it as soon as the chosen video is loaded. */
object PendingTemplate {
    @Volatile var template: EditorTemplate? = null
}
