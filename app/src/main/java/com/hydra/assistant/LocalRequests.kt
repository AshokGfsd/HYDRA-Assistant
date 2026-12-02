package com.hydra.assistant
import android.content.Context
import android.os.BatteryManager
import java.text.DateFormat
import java.util.Date
object LocalRequests {
    fun answer(context: Context, kind: String): String = when(kind) {
        "what time is it" -> "It is " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        "what is the date" -> DateFormat.getDateInstance(DateFormat.FULL).format(Date())
        "battery level" -> context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }?.let { "Battery is $it percent" } ?: "Battery level unavailable"
        else -> "I can lock your phone, control mobile data, request a hotspot change, tell time, date, battery level, or stop listening."
    }
}
