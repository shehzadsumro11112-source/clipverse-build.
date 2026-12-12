package com.clipverse.app.feature.proeditor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Edit home > Projects: the project to open; the upload screen picks it up and starts the editor with it. */
object OpenProject {
    var id by mutableStateOf<String?>(null)
}
