package com.hydra.assistant

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update

object AiRouter {
    private val actions = mapOf("lock" to "Lock the phone", "data_on" to "Open mobile data settings to turn on", "data_off" to "Open mobile data settings to turn off",
        "hotspot_on" to "Open hotspot settings to turn on", "hotspot_off" to "Open hotspot settings to turn off",
        "torch_on" to "Turn on flashlight", "torch_off" to "Turn off flashlight", "volume_up" to "Increase media volume", "volume_down" to "Decrease media volume",
        "internet_settings" to "Open Internet settings")
    private var pending: String? = null
    private var expires = 0L
    fun clear() { pending = null; expires = 0; State.flow.update { it.copy(pendingAction = "") } }
    suspend fun query(context: Context, kind: String): String = when (kind) {
        "cancel action" -> { clear(); "Cancelled." }
        "confirm action" -> {
            val value = pending?.takeIf { SystemClock.elapsedRealtime() < expires }
            clear()
            if (value == null) "No pending action. Ask again." else if (context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) "Unlock your phone first." else execute(context, value)
        }
        else -> LocalRequests.answer(context, kind)
    }
    private suspend fun execute(context: Context, action: String): String {
        State.flow.update { it.copy(phase = HydraPhase.PROCESSING) }
        return when (action) {
            "lock" -> Executor.run(context, Command(listOf(Code.A), true))
            "data_on", "data_off" -> Executor.run(context, Command(listOf(Code.B), action == "data_on"))
            "hotspot_on", "hotspot_off" -> Executor.run(context, Command(listOf(Code.C), action == "hotspot_on"))
            else -> NativeActions.run(context, action)
        }
    }
    suspend fun ask(context: Context, text: String): String {
        clear()
        AppRequests.target(text)?.let { return NativeActions.run(context, "app:$it") }
        val config = AiConfig.load(context)
        if (!config.enabled || !config.valid()) return "AI is not configured. Use offline commands or enable Instabox AI in settings."
        if (text.isBlank() || text.contains("[unk]")) return "I did not catch that. Try again."
        if (context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) return "Unlock your phone before sending a request to AI."
        State.flow.update { it.copy(phase = HydraPhase.THINKING) }
        return try {
            val answer = AiClient.ask(config, text)
            if (answer.action == "none") answer.reply.ifBlank { "I did not get an answer." }
            else {
                val label = actions[answer.action] ?: return "AI proposed an unsupported action. Nothing was executed."
                pending = answer.action; expires = SystemClock.elapsedRealtime() + 30000
                State.flow.update { it.copy(pendingAction = label) }
                "$label? Say Hey Hydra, confirm action, or tap Confirm."
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            "Instabox AI is unavailable. Offline commands still work."
        }
    }
}
