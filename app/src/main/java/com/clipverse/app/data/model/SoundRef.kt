package com.clipverse.app.data.model

/** A sound that can be used on a new video: the audio of an existing video (same idea as the website's "Use this sound"). */
data class SoundRef(val id: String, val url: String, val by: String) {
    companion object {
        /** Same rule as the website: if the video already uses a sound, that sound; otherwise the video's own audio. */
        fun of(v: ShortVideo): SoundRef =
            if (v.soundUrl.isNotBlank()) SoundRef(v.soundId.ifBlank { v.id }, v.soundUrl, v.soundBy.ifBlank { v.user })
            else SoundRef(v.id, v.url, v.user)
    }
}

/** The video a person wants to make a Duet with. */
data class DuetRef(val id: String, val url: String, val name: String)
