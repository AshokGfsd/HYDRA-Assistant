package com.hydra.assistant

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class HydraPhase { IDLE, LISTENING, THINKING, PROCESSING, SPEAKING }
data class AssistantState(val voiceStatus:String="Not tested",val voiceError:String="",val execution:ExecutionReport=ExecutionReport(),val wakePhrase:String="Hey Hydra or Hey Assistant",val wakeDecoder:String="Focused wake",val lastWakeText:String="",val wakeConfidence:Float=-1f,val wakeRejections:Int=0,val followUp:Boolean=false,val turnsLeft:Int=0,val planSteps:List<String> = emptyList(),val speechEngine: String = "", val speechTest: Boolean = false, val speechResult: String = "", val speechConfidence: Float = -1f, val speechError: String = "",val phase: HydraPhase = HydraPhase.IDLE, val bands: List<Float> = List(8) { 0f }, val settingsRequest: String = "", val pendingAction: String = "",val listening: Boolean = false, val wakeCount: Int = 0, val sessionError: String = "", val armed: Boolean = false, val overlayVisible: Boolean = false, val micLevel: Float = 0f, val liveText: String = "", val onDemand: Boolean = false, val suspended: Boolean = false, val ready: Boolean = false, val diagnostics: Boolean = false, val preview: String = "", val status: String = "Offline · tap Start listening", val heard: String = "", val response: String = "", val history: List<String> = emptyList())
object State {
    val flow = MutableStateFlow(AssistantState())
    fun status(value: String) = flow.update { it.copy(status = value) }
    fun log(value: String) = flow.update { it.copy(history = (listOf(value) + it.history).take(30)) }
}
