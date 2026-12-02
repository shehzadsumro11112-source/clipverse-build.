package com.clipverse.app

import android.app.Application
import com.clipverse.app.core.di.ServiceLocator

/** Creates the shared objects (repositories) once when the app process starts. */
class ClipVerseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
    }
}
