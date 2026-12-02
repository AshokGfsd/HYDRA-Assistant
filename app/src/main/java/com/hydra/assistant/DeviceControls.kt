package com.hydra.assistant

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class HydraDeviceAdmin : DeviceAdminReceiver()

object DeviceControls {
    private fun admin(context: Context) = ComponentName(context, HydraDeviceAdmin::class.java)
    fun adminActive(context: Context): Boolean =
        context.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(admin(context)) == true

    fun lock(context: Context): String {
        val manager = context.getSystemService(DevicePolicyManager::class.java)
            ?: return "Code A: device admin unavailable"
        if (!adminActive(context)) return "Code A: enable screen lock admin in HYDRA first"
        return try {
            manager.lockNow()
            "Code A: lock requested"
        } catch (e: SecurityException) {
            "Code A: system denied screen lock"
        }
    }

    fun requestHotspot(context: Context, enabled: Boolean): String {
        val action = if (enabled) "on" else "off"
        val message = "Code C: open HYDRA hotspot settings and turn hotspot $action manually"
        val nm = context.getSystemService(NotificationManager::class.java) ?: return message
        if (!nm.areNotificationsEnabled()) return message
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return message
        nm.createNotificationChannel(NotificationChannel("hydra_hotspot", "Hotspot requests", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 31, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, "hydra_hotspot")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Turn hotspot $action manually")
            .setContentText("Open HYDRA and tap Open hotspot settings.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(31, notification)
        return message
    }
}
