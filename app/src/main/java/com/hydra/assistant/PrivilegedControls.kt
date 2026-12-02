package com.hydra.assistant

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

class PrivilegedControls : IPrivilegedControls.Stub() {
    override fun setMobileData(enabled: Boolean): String {
        // Fixed argument allowlist, no external shell strings.
        return try {
            val process = ProcessBuilder("/system/bin/svc", "data", if (enabled) "enable" else "disable").redirectErrorStream(true).start()
            if (!process.waitFor(8, TimeUnit.SECONDS)) { process.destroyForcibly(); "ERROR: command timed out" }
            else if (process.exitValue() == 0) "REQUESTED" else "ERROR: Android rejected data command (${process.exitValue()})"
        } catch (e: Exception) { "ERROR: ${e.javaClass.simpleName}" }
    }
    override fun destroy() { kotlin.system.exitProcess(0) }
}

object ShizukuControls {
    @Volatile private var remote: IPrivilegedControls? = null
    private var binding = false
    private var args: Shizuku.UserServiceArgs? = null
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) { remote = IPrivilegedControls.Stub.asInterface(service); binding = false }
        override fun onServiceDisconnected(name: ComponentName) { remote = null; binding = false }
    }
    fun available(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun granted(): Boolean = runCatching { available() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
    fun request() { if (available() && !granted()) Shizuku.requestPermission(42) }
    suspend fun setData(context: Context, enabled: Boolean): String = withContext(Dispatchers.Main) {
        if (!granted()) return@withContext "Code B: start Shizuku and grant permission first"
        if (remote?.asBinder()?.isBinderAlive != true && !binding) {
            remote = null
            binding = true
            try {
                val serviceArgs = Shizuku.UserServiceArgs(ComponentName(context, PrivilegedControls::class.java)).processNameSuffix("controls").daemon(false).version(1)
                args = serviceArgs
                Shizuku.bindUserService(serviceArgs, connection)
            } catch (e: Exception) { binding = false; return@withContext "Code B: Shizuku connection failed" }
        }
        repeat(40) { if (remote == null) delay(100) }
        val service = remote ?: run { binding = false; return@withContext "Code B: Shizuku connection timed out" }
        val result = withContext(Dispatchers.IO) { runCatching { service.setMobileData(enabled) }.getOrDefault("ERROR: Shizuku disconnected") }
        if (result != "REQUESTED") return@withContext "Code B: $result"
        val telephony = context.getSystemService(android.telephony.TelephonyManager::class.java)
        repeat(10) {
            val actual = runCatching { telephony?.isDataEnabled }.getOrNull()
            if (actual == enabled) return@withContext "Code B: mobile data ${if (enabled) "on" else "off"} (verified)"
            delay(300)
        }
        "Code B: data request sent; state could not be verified"
    }
}
