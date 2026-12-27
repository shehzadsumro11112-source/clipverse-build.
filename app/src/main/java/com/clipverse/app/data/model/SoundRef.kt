package com.clipverse.app.data.model

/**
 * A sound that can be used on a new video: a song everybody may use, or the audio of an existing video (same idea as the website's "Use this sound").
 * [startMs] = where the chosen part begins, [name] = what is shown while it is chosen, [sung] = the phone played it while the video was filmed
 * (then the song takes the place of what the microphone heard).
 */
data class SoundRef(val id: String, val url: String, val by: String, val startMs: Long = 0L, val name: String = "", val sung: Boolean = false) {
    companion object {
        /** Same rule as the website: if the video already uses a sound, that sound; otherwise the video's own audio. */
        fun of(v: ShortVideo): SoundRef =
            if (v.soundUrl.isNotBlank()) SoundRef(v.soundId.ifBlank { v.id }, v.soundUrl, v.soundBy.ifBlank { v.user })
            else SoundRef(v.id, v.url, v.user)
    }
}

/** The video a person wants to make a Duet with. */
data class DuetRef(val id: String, val url: String, val name: String)
