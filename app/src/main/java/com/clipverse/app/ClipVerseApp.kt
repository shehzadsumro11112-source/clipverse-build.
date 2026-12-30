package com.clipverse.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.core.util.DataUrlMapper

/** Creates the shared objects (repositories) once when the app process starts. */
class ClipVerseApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        com.clipverse.app.core.util.CrashReport.install(this)
        ServiceLocator.init(this)
        com.clipverse.app.feature.join.Gift.begin(this)
        com.clipverse.app.core.push.PushChannel.ensure(this)
        com.clipverse.app.core.ads.ExportAd.init(this)
        // Settings > Video quality
        com.clipverse.app.core.util.VideoUrls.quality = com.clipverse.app.feature.settings.AppPrefs.quality(this)
    }

    /** Pictures saved by the website (data URLs) must show in the app too. */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(DataUrlMapper()) }
            .build()
}
