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
import kotlinx.coroutines.flow.update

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

    fun requestInternet(context: Context, enabled: Boolean): String = requestNetwork(context, "internet", enabled)
    fun requestHotspot(context: Context, enabled: Boolean): String = requestNetwork(context, "hotspot", enabled)
    private fun requestNetwork(context: Context, kind: String, enabled: Boolean): String {
        val action = if (enabled) "on" else "off"
        val name = if (kind == "internet") "mobile data" else "hotspot"
        val message = "Open $name settings and turn it $action manually."
        State.flow.update { it.copy(settingsRequest = kind) }
        val nm = context.getSystemService(NotificationManager::class.java) ?: return message
        if (!nm.areNotificationsEnabled()) return message
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return message
        nm.createNotificationChannel(NotificationChannel("hydra_network", "Network requests", NotificationManager.IMPORTANCE_DEFAULT))
        val id = if (kind == "internet") 31 else 32
        val open = PendingIntent.getActivity(context, id, settingsIntent(kind), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(id, NotificationCompat.Builder(context, "hydra_network")
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Turn $name $action")
            .setContentText("Tap to open system settings.").setContentIntent(open).setAutoCancel(true).build())
        return message
    }
    fun settingsIntent(kind: String): Intent = if (kind == "internet") Intent(android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent("android.settings.TETHER_SETTINGS")
    fun openNetwork(context: Context, kind: String) {
        val intent = settingsIntent(kind).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(intent) } catch (e: android.content.ActivityNotFoundException) {
            context.startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
