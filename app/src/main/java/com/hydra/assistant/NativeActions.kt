package com.hydra.assistant
import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import androidx.core.content.ContextCompat
object NativeActions {
    fun run(context: Context, action: String): String {
        return try {
            if (context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return "Unlock your phone first."
            if (action.startsWith("app:")) return AppLauncher.open(context, action.removePrefix("app:"))
            when (action) {
                "torch_on", "torch_off" -> {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return "Allow flashlight permission in HYDRA settings."
                    val camera = context.getSystemService(CameraManager::class.java) ?: return "Flashlight unavailable"
                    val id = camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return "No flashlight found"
                    camera.setTorchMode(id, action == "torch_on")
                    if (action == "torch_on") "Flashlight enabled." else "Flashlight disabled."
                }
                "volume_up", "volume_down" -> {
                    val audio = context.getSystemService(AudioManager::class.java) ?: return "Audio controls unavailable"
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (action == "volume_up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
                    "Media volume: ${audio.getStreamVolume(AudioManager.STREAM_MUSIC)} of ${audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}."
                }
                "internet_settings" -> DeviceControls.requestInternet(context, true)
                else -> "Unsupported action."
            }
        } catch (e: Exception) { "Android could not complete the action: ${e.javaClass.simpleName}" }
    }
}
