package com.clipverse.app.feature.upload

import android.annotation.SuppressLint
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.util.Range
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.Preview
import androidx.camera.core.impl.SessionConfig
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import com.clipverse.app.feature.glam.Light

/** What the camera says about the picture it has just made. */
class CameraInfo {
    /** which start of the camera is told about: the last pictures of the one before do not count */
    @Volatile var start = 0
    @Volatile var ns = 0L; @Volatile var iso = 0; @Volatile var range: Range<Int>? = null; /** what was asked for */ @Volatile var asked: Range<Int>? = null; @Volatile var intent = -1; @Volatile var pictures = 0
    /** the camera has found its own light (it looks for it for a moment after every start) */
    @Volatile var settled = false
    companion object { /** the small line on the camera page: only in the test app */ @Volatile var line = com.clipverse.app.BuildConfig.APPLICATION_ID.endsWith(".test"); /** all pictures of all cameras, for tests */ @Volatile var seen = 0 }
    override fun toString() = (if (ns > 0) "1/${(1e9 / ns).toInt()}s " else "") + "ISO $iso ${range?.let { "${it.lower}-${it.upper}" } ?: "?"} fps, intent $intent" + (if (asked != range) " (asked ${asked?.lower}-${asked?.upper})" else "")
}

/**
 * The camera in a dark room. When a filter is on, the screen and the video come from one stream, and the camera library asks for it like for a video: exactly
 * 30 pictures a second. Then no picture can get more light than 1/30 second gives, and on a real phone the face was almost black (27 December), while the
 * same camera without a filter, and other apps, showed it well. So with a filter the camera is asked like for the screen, and it may take fewer pictures when it is dark.
 */
@OptIn(ExperimentalCamera2Interop::class)
object CameraLight {
    /** tells [info] about every picture of this camera */
    fun listen(b: Preview.Builder, info: CameraInfo): Preview.Builder {
        val mine = ++info.start; info.settled = false
        Camera2Interop.Extender(b).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, r: TotalCaptureResult) {
                if (info.start != mine) return
                info.ns = r.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
                info.iso = ((r.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0) * (r.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST) ?: 100)) / 100
                info.range = r.get(CaptureResult.CONTROL_AE_TARGET_FPS_RANGE); info.asked = request.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE); info.intent = r.get(CaptureResult.CONTROL_CAPTURE_INTENT) ?: -1; info.pictures++; CameraInfo.seen++
                val ae = r.get(CaptureResult.CONTROL_AE_STATE); info.settled = ae == null || ae == CaptureResult.CONTROL_AE_STATE_CONVERGED || ae == CaptureResult.CONTROL_AE_STATE_LOCKED || ae == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED || ae == CaptureResult.CONTROL_AE_STATE_INACTIVE
            }
        })
        return b
    }

    /** the video part of the camera; [likeScreen] = the camera is asked for pictures like for the screen, not like for a video */
    @SuppressLint("RestrictedApi")
    fun video(out: Recorder, likeScreen: Boolean): VideoCapture<Recorder> =
        if (!likeScreen) VideoCapture.withOutput(out)
        else VideoCapture.Builder(out).setDefaultSessionConfig(SessionConfig.Builder().apply { setTemplateType(CameraDevice.TEMPLATE_PREVIEW) }.build()).build()

    /** the camera may look longer: down to [lowest] pictures a second. Returns what was chosen (null = the camera has nothing better). */
    fun longer(c: Camera, lowest: Int): Range<Int>? = runCatching {
        val all = Camera2CameraInfo.from(c.cameraInfo).getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList() ?: return null
        // (less than 10 pictures a second is no video any more)
        val r = Light.range(all, lowest)?.takeIf { lowest >= 15 || it.lower % 1000 >= lowest || it.lower >= lowest * 1000 } ?: return null
        Camera2CameraControl.from(c.cameraControl).captureRequestOptions = CaptureRequestOptions.Builder().setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, r).build(); r
    }.getOrNull()

    /** as the camera library wants it */
    fun usual(c: Camera) { runCatching { val k = Camera2CameraControl.from(c.cameraControl); if (k.captureRequestOptions.getCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, null) != null) k.clearCaptureRequestOptions() } }
}
