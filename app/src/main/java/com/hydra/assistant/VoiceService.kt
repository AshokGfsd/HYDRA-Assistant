package com.hydra.assistant

import android.app.*
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import org.vosk.Model
import org.vosk.android.RecognitionListener
import org.vosk.android.StorageService
import java.util.Locale

class VoiceService : Service(), RecognitionListener {
    companion object {
        fun wakeEnabled(context: Context) = context.getSharedPreferences("hydra", 0).getBoolean("wake_enabled", false)
        fun setWakeEnabled(context: Context, enabled: Boolean) { context.getSharedPreferences("hydra", 0).edit().putBoolean("wake_enabled", enabled).apply() }
        fun stopAll(context: Context) { setWakeEnabled(context, false); context.stopService(Intent(context, VoiceService::class.java)); AiRouter.resetConversation(); ScreenReader.cancel(); HydraSession.dismiss(); State.status("HYDRA stopped") }
    }
    private var partialWake = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speech: MeteredSpeech? = null
    private var model: Model? = null
    private var voice: ResponseVoice? = null
    private var ai = AiConfig("", "", false, false)
    private var workJob: Job? = null
    private var nativeJob: Job? = null
    private var nativeGeneration=0
    private var options = SpeechOptions(SpeechEngine.VOSK,SpeechLanguage.ENGLISH,false)
    private fun nativeSelected() = options.engine == SpeechEngine.SYSTEM || options.engine == SpeechEngine.ON_DEVICE
    private fun cancelNative(){ nativeGeneration++;nativeJob?.cancel();nativeJob=null }
    private fun rememberTranscript(text:String,score:Float=-1f){ State.flow.update{it.copy(speechResult=text,speechConfidence=score,speechError="")} }
    private var recording = false
    private var registered = false
    private var onDemand = false
    private var idleJob: Job? = null
    private var loadTimeout: Job? = null
    private var armPending = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (dead) return
            if (intent?.action == Intent.ACTION_SCREEN_OFF && !screenOffAllowed()) {
                wakeUntil = 0L; armPending = false; partialWake = false; idleJob?.cancel(); cancelNative()
                State.flow.update { it.copy(phase = HydraPhase.IDLE, armed = false, micLevel = 0f, liveText = "", bands = List(8) { 0f }) }
                if (onDemand) { stopSelf(); return }
                if (recording) { recording = false; speech?.stop() }
                State.flow.update { it.copy(ready = false, suspended = true, preview = "", status = "Battery saver · screen off") }
            } else if (intent?.action == Intent.ACTION_SCREEN_ON && !recording && !busy) startCapture()
        }
    }
    private fun screenOffAllowed() = getSharedPreferences("hydra", 0).getBoolean("screen_off_voice", false)
    private fun startCapture() {
        if (dead || recording || speech == null || busy || nativeJob?.isActive == true) return
        if (getSystemService(PowerManager::class.java)?.isInteractive != true && !screenOffAllowed()) {
            State.flow.update { it.copy(ready = false, suspended = true, status = "Battery saver · screen off") }; return
        }
        try {
            speech?.setCommandMode(armPending || onDemand); speech?.reset(); speech?.setPause(false)
            if (speech?.startListening(this) != true) error("Microphone unavailable")
            recording = true
            State.flow.update { it.copy(ready = true, suspended = false, status = "Listening · say Hey Hydra") }
            loadTimeout?.cancel(); loadTimeout = null
            if (armPending || onDemand) arm(false)
        } catch (e: Exception) { fail("Voice engine: ${e.message}") }
    }
    private fun arm(showOverlay: Boolean) {
        if (dead || busy) return
        if(nativeJob?.isActive==true)return
        if (!recording) { armPending = true; startCapture(); return }
        State.flow.update { it.copy(phase = HydraPhase.LISTENING, armed = true, liveText = "", response = "", heard = "", settingsRequest = "", status = if (showOverlay) "Wake word detected · what can I do?" else "Listening · what can I do?") }
        armPending = false; wakeUntil = SystemClock.elapsedRealtime() + 20000
        val unlocked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true
        val pending=State.flow.value.pendingAction.isNotBlank()
        if(nativeSelected() && unlocked && !pending){
            beginNative()
            if(showOverlay){State.flow.update{it.copy(wakeCount=it.wakeCount+1)};HydraAssistantService.openOverlay()}
            return
        }
        val remote = options.engine==SpeechEngine.SERVER && ai.valid() && unlocked && !pending
        State.flow.update { it.copy(speechEngine=if(remote)SpeechEngine.SERVER.title else SpeechEngine.VOSK.title) }
        speech?.setCommandMode(true, remote)
        if (showOverlay) {
            State.flow.update { it.copy(wakeCount = it.wakeCount + 1) }
            HydraAssistantService.openOverlay()
        }
        idleJob?.cancel(); idleJob = scope.launch {
            delay(20000); wakeUntil = 0L
            State.flow.update { it.copy(phase = HydraPhase.IDLE, armed = false, liveText = "", micLevel = 0f, bands = List(8) { 0f }) }; speech?.setCommandMode(false)
            if (!busy && recording) {
                if (onDemand) {
                    State.status("Voice session expired")
                    stopSelf()
                } else {
                    State.status("Listening · say Hey Hydra")
                }
            }
        }
    }
    private fun beginNative(){
        idleJob?.cancel();cancelNative()
        recording=false;speech?.stop()
        val ticket=++nativeGeneration
        State.flow.update{it.copy(speechEngine=options.engine.title,speechError="",liveText="Preparing speech engine…",micLevel=0f,bands=List(8){0f})}
        nativeJob=scope.launch {
            delay(180)
            val result=NativeSpeech.recognize(this@VoiceService,options,
                partial={ text -> if(ticket==nativeGeneration)State.flow.update{it.copy(liveText=text,preview=if(it.diagnostics)text else "")} },
                meter={ level -> if(ticket==nativeGeneration)State.flow.update{it.copy(micLevel=level,bands=List(8){0f})} },
                ready={ if(ticket==nativeGeneration)State.flow.update{it.copy(liveText="",status="Listening · speak now")} })
            if(dead||ticket!=nativeGeneration)return@launch
            nativeJob=null;wakeUntil=0L
            if(result.error.isNotBlank()){
                State.flow.update{it.copy(speechError=result.error,response=result.error,status=result.error,armed=false,phase=HydraPhase.IDLE,micLevel=0f,liveText="")}
                if(onDemand&&!wakeEnabled(this@VoiceService))stopSelf() else startCapture()
                return@launch
            }
            rememberTranscript(result.text,result.confidence)
            if(!options.testOnly && result.confidence>=0f && result.confidence<.35f){
                execute(result.text){ "I am not confident I heard you correctly. Please repeat." }
            }else dispatchText(result.text,true)
        }
    }
    private var wakeUntil = 0L
    private var busy = false
    private var started = false
    private var dead = false
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { AiRouter.resetConversation(); ScreenReader.cancel(); setWakeEnabled(this, false); State.status("HYDRA stopped"); HydraSession.dismiss(); stopSelf(); return START_NOT_STICKY }
        if (started && intent?.action == "MANUAL") {
            if (!busy && (recording || nativeJob?.isActive == true)) {
                cancelNative()
                val text = intent.getStringExtra("request").orEmpty()
                if(options.testOnly){rememberTranscript(text);execute(text){"Speech test only. Heard: $text"};return START_NOT_STICKY}
                when (val request = CommandParser.parse(text, true)) {
                    is Heard.Execute -> execute(text) { Executor.run(this, request.command) }
                    is Heard.Query -> execute(text) { AiRouter.query(this, request.kind) }
                    is Heard.Native -> execute(text) { NativeActions.run(this, request.action) }
                    Heard.Stop -> stopAll(this)
                    else -> execute(text) { AiRouter.ask(this, text) }
                }
            } else State.status("Voice engine busy or not ready")
            return START_NOT_STICKY
        }
        if (started) { if (intent?.action == "ARM") { if(busy) scope.launch { workJob?.cancelAndJoin(); busy=false; speech?.setPause(false); speech?.reset(); arm(false) } else arm(false) }; if(intent?.action == null && wakeEnabled(this)) { onDemand=false; State.flow.update { it.copy(onDemand=false) } }; if (intent?.action == "DISARM") { cancelNative(); wakeUntil = 0L; idleJob?.cancel(); workJob?.cancel(); busy = false; AiRouter.clear(); speech?.setCommandMode(false); speech?.reset(); speech?.setPause(false); State.flow.update { it.copy(phase = HydraPhase.IDLE, armed = false, liveText = "", micLevel = 0f, bands = List(8) { 0f }, settingsRequest = "") }; if(!recording)startCapture() }; return START_NOT_STICKY }
        started = true
        onDemand = intent?.action == "ARM" && !wakeEnabled(this)
        armPending = intent?.action == "ARM"
        val nm = requireNotNull(getSystemService(NotificationManager::class.java))
        nm.createNotificationChannel(NotificationChannel("hydra_listen", "Assistant listening", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 2, Intent(this, VoiceService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, "hydra_listen").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("HYDRA Assistant").setContentText("Voice service • Tap to manage or stop").setOngoing(true).setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop).build()
        try { startForeground(11, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
        catch (e: Exception) { State.status("Cannot start microphone: ${e.javaClass.simpleName}"); stopSelf(); return START_NOT_STICKY }
        State.flow.update { it.copy(listening = true, onDemand = onDemand, suspended = false, ready = false, preview = "", response = "", heard = "", status = "Loading offline voice model…") }
        loadTimeout = scope.launch { delay(60000); if (!recording && (onDemand || model == null)) fail("Voice startup timed out") }
        try {
            ContextCompat.registerReceiver(this, screenReceiver, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
            ai = AiConfig.load(this)
            options=SpeechOptions.load(this)
            State.flow.update{it.copy(speechEngine=options.engine.title,speechTest=options.testOnly,speechError="")}
            voice = ResponseVoice(this)
            StorageService.unpack(this, "model-en-us", "vosk", { loaded ->
                if (dead) { loaded.close() } else {
                    try {
                        model = loaded
                        speech = MeteredSpeech(loaded, options.engine==SpeechEngine.VOSK && ai.enabled && ai.valid(), nativeSelected(), ::remoteAudio)
                        startCapture()
                    } catch (e: Exception) { fail("Voice engine: ${e.message}") }
                }
            }, { e -> if (!dead) fail("Offline model missing or invalid. Run model setup. ${e.message}") })
        } catch (e: Exception) { fail("Startup failed: ${e.message}") }
        return START_NOT_STICKY
    }
    private fun fail(message: String) { State.status(message); State.log(message); stopSelf() }
    private fun resumeListening() {
        if (dead) return
        busy = false
        cancelNative()
        State.flow.update { it.copy(phase = HydraPhase.IDLE, armed = false, micLevel = 0f, bands = List(8) { 0f }) }
        if (onDemand && !wakeEnabled(this)) { stopSelf(); return }
        onDemand=false
        if (recording) { speech?.setCommandMode(false); speech?.reset(); speech?.setPause(false) } else startCapture()
        if (recording) State.status("Listening · say Hey Hydra")
    }
    private suspend fun respond(message: String) {
        State.flow.update { it.copy(status = message, response = message) }
        try { voice?.speak(message) } catch(e: CancellationException){throw e} catch(_:Exception){}
        resumeListening()
    }
    private fun remoteAudio(pcm: ByteArray) {
        if (dead || busy || SystemClock.elapsedRealtime() >= wakeUntil || !State.flow.value.armed || getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
            speech?.setCommandMode(false); speech?.reset(); speech?.setPause(false); return
        }
        execute("Voice request") {
            State.flow.update { it.copy(phase = HydraPhase.THINKING, status = "Understanding your speech…") }
            val text = try { AiClient.transcribe(ai, pcm) } catch(e: CancellationException){throw e} catch(_:Exception){return@execute "Speech server unavailable. Disable server speech to use offline English commands."}
            if(text.isBlank())return@execute "I did not catch that."
            rememberTranscript(text)
            State.flow.update { it.copy(heard = text) }
            if(options.testOnly)return@execute "Speech test only. Heard: $text"
            when(val parsed = CommandParser.parse(text, true)){
                is Heard.Query -> AiRouter.query(this, parsed.kind)
                is Heard.Native -> if(parsed.action.startsWith("app:")) NativeActions.run(this,parsed.action) else AiRouter.ask(this,text)
                Heard.Stop -> { setWakeEnabled(this,false); AiRouter.clear(); stopSelf(); "HYDRA stopped." }
                else -> AiRouter.ask(this,text)
            }
        }
    }
    override fun onResult(hypothesis: String?) {
        if (dead || busy || !recording) return
        val text = runCatching { JSONObject(hypothesis ?: "{}").optString("text") }.getOrDefault("")
        partialWake = false
        if (text.isBlank()) return
        State.flow.update { it.copy(preview = if (it.diagnostics) text else "") }
        val armed = SystemClock.elapsedRealtime() < wakeUntil
        dispatchText(text,armed)
    }
    private fun dispatchText(text:String,armed:Boolean){
        val parsed=CommandParser.parse(text,armed)
        if(parsed==Heard.Ignore)return
        if(parsed!=Heard.Wake){rememberTranscript(text,if(nativeSelected()&&!recording)State.flow.value.speechConfidence else -1f)}
        if(options.testOnly && parsed!=Heard.Wake && parsed!=Heard.Stop){execute(text){"Speech test only. Heard: $text"};return}
        when (val heard = parsed) {
            Heard.Ignore -> Unit // Never keep unrelated conversation.
            Heard.Wake -> arm(true)
            Heard.Invalid -> { if (armed || text.startsWith("hey hydra ") || text.startsWith("hey assistant ") || text.startsWith("hey high draw ") || text.startsWith("hey hydro ")) execute(text) { AiRouter.ask(this, text.removePrefix("hey hydra ").removePrefix("hey assistant ").removePrefix("hey high draw ").removePrefix("hey hydro ")) } else State.status("Command not recognized · say Hey Hydra again") }
            Heard.Stop -> { setWakeEnabled(this, false); State.status("HYDRA stopped"); HydraSession.dismiss(); stopSelf() }
            is Heard.Query -> execute(text) { AiRouter.query(this@VoiceService, heard.kind) }
            is Heard.Native -> execute(text) { NativeActions.run(this@VoiceService, heard.action) }
            is Heard.Execute -> execute(text) { Executor.run(this@VoiceService, heard.command) }
        }
    }
    private fun execute(text: String, action: suspend () -> String) {
        wakeUntil = 0; idleJob?.cancel(); cancelNative(); busy = true; speech?.setPause(true)
        HydraAssistantService.openOverlay()
        State.flow.update { it.copy(phase = HydraPhase.PROCESSING, armed = false, micLevel = 0f, bands = List(8) { 0f }, liveText = "", heard = text, response = "", settingsRequest = "", status = "Executing command…") }
        workJob = scope.launch { try { respond(action()) } catch (e: CancellationException) { throw e } catch (e: Exception) { respond("Command failed: ${e.javaClass.simpleName}") } }
    }
    override fun onPartialResult(hypothesis: String?) {
        if (dead || busy || !recording) return
        val partial = runCatching { JSONObject(hypothesis ?: "{}").optString("partial") }.getOrDefault("")
        if (!State.flow.value.armed && !partialWake && CommandParser.isExactWake(partial)) {
            // An interim exact wake can show the panel, but cannot arm or execute a device action.
            partialWake = true
            HydraAssistantService.openOverlay()
        }
        if (partial.isNotBlank() && (State.flow.value.diagnostics || State.flow.value.armed)) State.flow.update { it.copy(preview = if (it.diagnostics) partial else "", liveText = if (it.armed && it.overlayVisible) partial else "") }
        // Partial text may show the assistant only; actions require a final result.
    }
    override fun onFinalResult(hypothesis: String?) { /* Don't execute after stopping. */ }
    override fun onError(exception: Exception?) { if (!dead && recording) fail("Microphone error: ${exception?.message}") }
    override fun onTimeout() { if (!dead) fail("Voice recognition stopped") }
    override fun onDestroy() {
        dead = true; ScreenReader.cancel(); AiRouter.resetConversation(); cancelNative(); scope.cancel(); speech?.cancel(); speech?.shutdown(); model?.close()
        voice?.close(); if (registered) unregisterReceiver(screenReceiver)
        State.flow.update { it.copy(phase = HydraPhase.IDLE, listening = false, armed = false, micLevel = 0f, bands = List(8) { 0f }, liveText = "", onDemand = false, suspended = false, ready = false, preview = "", status = if (it.status.startsWith("Listening") || it.status.startsWith("Wake")) "Stopped" else it.status) }
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy()
    }
}
