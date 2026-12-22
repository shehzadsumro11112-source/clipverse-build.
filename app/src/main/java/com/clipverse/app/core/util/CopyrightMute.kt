package com.clipverse.app.core.util

import com.clipverse.app.core.di.ServiceLocator
import com.clipverse.app.data.model.ShortVideo

/**
 * Copyright music: ClipVerse's server marks a video `crMuted` when its music is someone else's song.
 * The video stays, but everyone except the uploader watches it without sound (like TikTok / YouTube do).
 */
object CopyrightMute {
    fun silent(v: ShortVideo?): Boolean = v != null && v.crMuted && ServiceLocator.auth.user.value?.uid != v.uid
    fun volume(v: ShortVideo?): Float = if (silent(v)) 0f else 1f
    const val LABEL = "🔇 Sound removed: copyrighted music"
}
