package com.hydra.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update

class HydraAssistantService : VoiceInteractionService() {
    companion object {
        private var active: HydraAssistantService? = null
        fun selected(context: Context): Boolean = runCatching {
            VoiceInteractionService.isActiveService(context, ComponentName(context, HydraAssistantService::class.java))
        }.getOrDefault(false)
        fun bound() = active != null
        fun openManual(){
            val service=active?.takeIf{selected(it)}
            if(service==null){State.flow.update{it.copy(sessionError="Select HYDRA as default assistant first")};return}
            runCatching{service.showSession(Bundle(),0)}.onSuccess{State.flow.update{it.copy(sessionError="")}}.onFailure{State.flow.update{it.copy(sessionError="Assistant overlay unavailable")}}
        }
        fun requestScreen():Boolean {
            val service=active?.takeIf{selected(it)}?:return false
            return runCatching{service.showSession(Bundle().apply{putBoolean("fromWake",true);putBoolean("screenRequest",true)},VoiceInteractionSession.SHOW_WITH_ASSIST)}.isSuccess
        }
        fun launchInstalled(context: Context, intent: Intent): Boolean {
            val launcher = active?.takeIf { selected(it) } ?: context
            return runCatching {
                launcher.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                HydraSession.dismissAfterLaunch()
            }.isSuccess
        }
        fun openOverlay() {
            if (HydraSession.visible()) return
            val service = active
            if (service == null || !selected(service)) { State.flow.update { it.copy(sessionError = "Select HYDRA as default assistant, then reopen the app") }; return }
            runCatching { service.showSession(Bundle().apply { putBoolean("fromWake", true) }, 0) }
                .onSuccess { State.flow.update { it.copy(sessionError = "") } }
                .onFailure { State.flow.update { state -> state.copy(sessionError = "Overlay unavailable: ${it.javaClass.simpleName}") } }
        }
    }
    override fun onReady() {
        super.onReady(); active = this
        State.flow.update { it.copy(sessionError = "") }
        if (VoiceService.wakeEnabled(this) && !State.flow.value.listening && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            runCatching { ContextCompat.startForegroundService(this, Intent(this, VoiceService::class.java)) }
                .onFailure { State.flow.update { state -> state.copy(sessionError = "Open HYDRA and tap Enable Hey Hydra") } }
        }
    }
    override fun onShutdown() { if (active === this) { active = null; stopService(Intent(this, VoiceService::class.java)) }; super.onShutdown() }
    override fun onDestroy() { if (active === this) active = null; super.onDestroy() }
}

class HydraSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = HydraSession(this)
}

class HydraSession(private val ctx: Context) : VoiceInteractionSession(ctx) {
    companion object {
        private var current: HydraSession? = null
        fun dismiss() { current?.hide() }
        fun dismissAfterLaunch() {
            val session=current ?: return
            session.scheduleLaunchDismissal()
        }
        fun visible() = current != null
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null
    private var hud: LauncherAgentOverlay? = null
    private var actionJob: Job? = null
    private var launchDismissJob: Job? = null
    private fun scheduleLaunchDismissal(){
        launchDismissJob?.cancel()
        val started=android.os.SystemClock.elapsedRealtime()
        launchDismissJob=scope.launch{
            // Prevent the fixed 350ms close from interrupting local TTS/verification.
            delay(LaunchDismissPolicy.MIN_DELAY_MS)
            while(current===this@HydraSession){
                val elapsed=android.os.SystemClock.elapsedRealtime()-started
                if(LaunchDismissPolicy.shouldDismiss(State.flow.value.phase,elapsed)){
                    hide()
                    break
                }
                delay(100)
            }
        }
    }
    private fun startMic() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            State.status("Open HYDRA and grant microphone permission first"); return
        }
        if (actionJob?.isActive == true) return
        runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, VoiceService::class.java).setAction("ARM")) }
            .onFailure { State.status("Open HYDRA to start microphone: ${it.javaClass.simpleName}") }
    }
    private fun toggleMic(){
        val state=State.flow.value
        if(state.phase==HydraPhase.LISTENING&&state.armed){runCatching{ctx.startService(Intent(ctx,VoiceService::class.java).setAction("END_SESSION"))};return}
        startMic()
    }
    private fun manual(text: String) {
        if (actionJob?.isActive == true) return
        val request = CommandParser.parse(text, true)
        if (request == Heard.Stop) { VoiceService.stopAll(ctx); hide(); return }
        if (State.flow.value.listening) {
            runCatching { ctx.startService(Intent(ctx, VoiceService::class.java).setAction("MANUAL").putExtra("request", text)) }.onFailure { State.status("Could not send command") }
            return
        }
        State.flow.update { it.copy(phase = HydraPhase.PROCESSING, armed = false, liveText = "", response = "", heard = text, status = "Executing command…") }
        actionJob = scope.launch {
            val answer = try {
                when (request) {
                    is Heard.Execute -> Executor.run(ctx, request.command)
                    is Heard.Query -> AiRouter.query(ctx, request.kind)
                    is Heard.Native -> NativeActions.run(ctx, request.action)
                    else -> AiRouter.ask(ctx, text)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { "Command failed: ${e.javaClass.simpleName}" }
            State.flow.update { it.copy(response = answer, status = answer) }
            val responseVoice=ResponseVoice(ctx)
            try { responseVoice.speak(answer) } catch(e:CancellationException){throw e} catch(e:Exception){State.flow.update{it.copy(voiceError="Voice output failed: ${e.javaClass.simpleName}",voiceStatus="Voice output failed")}} finally { responseVoice.close();State.flow.update{it.copy(phase=HydraPhase.IDLE)} }
        }
    }
    init { setTheme(R.style.HydraGlassSession) }
    override fun onCreate() {
        super.onCreate()
        setDisabledShowContext(SHOW_WITH_SCREENSHOT)
    }
    override fun onHandleAssist(state:AssistState){
        super.onHandleAssist(state)
        if(ScreenReader.requested()&&state.isFocused)ScreenReader.receive(ctx,state.assistStructure)
    }
    override fun onCreateContentView(): View {
        val view = LauncherAgentOverlay(ctx, onSpeak = { toggleMic() }, onCommand = { manual(it) }, onSettings = {
            runCatching { startAssistantActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            hide()
        }, onNetwork = { kind ->
            val intent = DeviceControls.settingsIntent(kind).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startAssistantActivity(intent) }.onFailure { runCatching { DeviceControls.openNetwork(ctx,kind) } }
            State.flow.update { it.copy(settingsRequest = "") }; hide()
        }, onClose = { hide() }, onStop = {
            actionJob?.cancel(); VoiceService.stopAll(ctx); hide()
        })
        hud = view
        return view
    }
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        launchDismissJob?.cancel(); launchDismissJob=null
        current = this
        window?.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0f)
            statusBarColor = Color.TRANSPARENT; navigationBarColor = Color.TRANSPARENT
            setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        }
        State.flow.update { it.copy(overlayVisible = true) }
        watcher?.cancel()
        watcher = scope.launch { State.flow.collect { state -> hud?.render(state) } }
        hud?.active(true)
        if (args?.getBoolean("fromWake") != true) startMic()
    }
    override fun onHide() {
        launchDismissJob?.cancel(); launchDismissJob=null
        watcher?.cancel(); hud?.active(false)
        ScreenReader.cancel()
        actionJob?.cancel()
        if (current === this) current = null
        val state = State.flow.value
        AiRouter.clear()
        State.flow.update { it.copy(phase = HydraPhase.IDLE, overlayVisible = false, liveText = "", micLevel = 0f, bands = List(8) { 0f }, settingsRequest = "") }
        if (state.onDemand) ctx.stopService(Intent(ctx, VoiceService::class.java))
        else if (state.listening) runCatching { ctx.startService(Intent(ctx, VoiceService::class.java).setAction("DISARM")) }
        super.onHide()
    }
    override fun onDestroy() {
        watcher?.cancel(); scope.cancel(); hud?.active(false); hud?.dispose(); hud = null
        if (current === this) { current = null; State.flow.update { it.copy(overlayVisible = false, liveText = "", micLevel = 0f) } }
        super.onDestroy()
    }
}

// Legacy Android 11 role compatibility; external dictation is deliberately unsupported.
class HydraRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    override fun onStopListening(listener: Callback?) {}
    override fun onCancel(listener: Callback?) {}
}

class StopTile : TileService() {
    override fun onStartListening() { super.onStartListening(); qsTile?.apply { state = if (State.flow.value.listening) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() } }
    override fun onClick() {
        super.onClick()
        VoiceService.stopAll(this)
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }
}
