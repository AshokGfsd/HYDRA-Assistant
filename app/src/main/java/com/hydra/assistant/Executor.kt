package com.hydra.assistant

import android.app.KeyguardManager
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object Executor {
    private val mutex = Mutex()
    suspend fun run(context: Context, command: Command): String = mutex.withLock {
        val results = mutableListOf<String>()
        for (code in command.codes) {
            val result = try {
                val locked = requireNotNull(context.getSystemService(KeyguardManager::class.java)).isKeyguardLocked
                when (code) {
                    Code.A -> if (ControlsAccessibility.instance?.lock() == true) "Code A: lock requested" else "Code A: enable HYDRA accessibility service"
                    Code.B -> if (locked && !context.getSharedPreferences("hydra", 0).getBoolean("locked_data", false)) "Code B: unlock phone first (lock-screen data control disabled)" else ShizukuControls.setData(context, command.enable)
                    Code.C -> ControlsAccessibility.instance?.setHotspot(command.enable) ?: "Code C: enable HYDRA accessibility service"
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { "Code $code: ${e.javaClass.simpleName}" }
            results += result
            State.log(result)
        }
        results.joinToString(". ")
    }
}
