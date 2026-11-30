package com.clipverse.app.feature.editor

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records the microphone to an .m4a (AAC) file. */
class VoiceRecorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private var file: File? = null

    val recording: Boolean get() = rec != null

    fun start(): Boolean {
        stopQuiet()
        return try {
            val f = EditorFiles.newFile(ctx, "voice", "m4a")
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            rec = r
            file = f
            true
        } catch (e: Exception) {
            stopQuiet()
            false
        }
    }

    /** Returns the recorded file, or null when the recording failed / was too short. */
    fun stop(): File? {
        val r = rec ?: return null
        val f = file
        rec = null
        file = null
        return try {
            r.stop()
            r.release()
            if (f != null && f.length() > 2000) f else null
        } catch (e: Exception) {
            try { r.release() } catch (x: Exception) { }
            try { f?.delete() } catch (x: Exception) { }
            null
        }
    }

    fun stopQuiet() {
        try { stop()?.delete() } catch (e: Exception) { }
    }
}
