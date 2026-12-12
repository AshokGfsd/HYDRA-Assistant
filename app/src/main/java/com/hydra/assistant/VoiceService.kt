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
        fun stopAll(context: Context) { setWakeEnabled(context, false); context.stopService(Intent(context, VoiceService::class.java)); AiRouter.resetConversation(); ScreenReader.cancel(); ShizukuTouch.cancel(); HydraSession.dismiss(); State.status("HYDRA stopped") }
    }
    private val conversation=ConversationWindow()
    private var followJob:Job?=null
    private var pendingIdleJob:Job?=null
    private var microphoneRetries=0
    private var retryJob:Job?=null
    private fun now()=SystemClock.elapsedRealtime()
    private fun unlocked()=getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=true
    private fun interactive()=getSystemService(PowerManager::class.java)?.isInteractive==true
    private fun endWindow(){followJob?.cancel();followJob=null;conversation.end();AiRouter.clearContext();State.flow.update{it.copy(followUp=false,turnsLeft=0)}}
    private fun cancelPendingIdle(){pendingIdleJob?.cancel();pendingIdleJob=null}
    private fun canFollow()=conversation.canFollow(now(),options.followUps&&!options.testOnly,State.flow.value.overlayVisible,unlocked()&&interactive(),State.flow.value.pendingAction.isNotBlank()||State.flow.value.settingsRequest.isNotBlank())
    private fun isEnd(text:String)=text in setOf("end conversation","that is all","thats all","goodbye hydra")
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
    private fun cancelNative(){ nativeGeneration++;nativeJob?.cancel();if(nativeJob?.isCompleted==true)nativeJob=null }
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
            if(intent?.action==Intent.ACTION_SCREEN_OFF&&screenOffAllowed()){
                finishSession();return
            }
            if (intent?.action == Intent.ACTION_SCREEN_OFF && !screenOffAllowed()) {
                wakeUntil = 0L; armPending = false; idleJob?.cancel(); endWindow();cancelPendingIdle();cancelNative();val old=workJob;workJob=null;old?.cancel();busy=true;AiRouter.clear()
                State.flow.update { it.copy(phase = HydraPhase.IDLE, armed = false, micLevel = 0f, liveText = "", bands = List(8) { 0f }) }
                if (onDemand) { stopSelf(); return }
                if (recording) { recording = false; speech?.stop() }
                State.flow.update { it.copy(ready = false, suspended = true, preview = "", status = "Battery saver · screen off") }
                scope.launch{old?.join();if(!dead){busy=false;if(interactive())startCapture()}}
            } else if (intent?.action == Intent.ACTION_SCREEN_ON && !recording && !busy) startCapture()
        }
    }
    private fun screenOffAllowed() = getSharedPreferences("hydra", 0).getBoolean("screen_off_voice", false)
    private fun startCapture() {
        if (dead || recording || speech == null || busy) return
        val previous=nativeJob
        if(previous!=null&&!previous.isCompleted){scope.launch{previous.join();if(nativeJob===previous)nativeJob=null;startCapture()};return}
        nativeJob=null
        if(onDemand&&!armPending&&!wakeEnabled(this))return
        if (getSystemService(PowerManager::class.java)?.isInteractive != true && !screenOffAllowed()) {
            State.flow.update { it.copy(ready = false, suspended = true, status = "Battery saver · screen off") }; return
        }
        try {
            speech?.setCommandMode(false); speech?.reset(); speech?.setPause(false)
            if (speech?.startListening(this) != true) error("Microphone unavailable")
            recording = true
            State.flow.update { it.copy(ready = true, suspended = false, status = "Listening · ${options.wakePhrase.title}") }
            loadTimeout?.cancel(); loadTimeout = null
            if (armPending) arm(false)
        } catch (e: Exception) { recoverMic("Voice engine: ${e.message}") }
    }
    private fun recoverMic(message:String){
        if(dead)return
        val wasArmed=State.flow.value.armed
        if(wasArmed){endWindow();wakeUntil=0L;idleJob?.cancel();armPending=false;State.flow.update{it.copy(armed=false,phase=HydraPhase.IDLE,liveText="")}}
        recording=false
        speech?.stop()
        if(onDemand&&!wakeEnabled(this)&&!armPending){fail(message);return}
        if(microphoneRetries>=2){fail(message);return}
        microphoneRetries++
        State.flow.update{it.copy(ready=false,status="Microphone unavailable · retry $microphoneRetries/2")}
        retryJob?.cancel();retryJob=scope.launch{delay(500L*microphoneRetries);if(!dead&&!busy)startCapture()}
    }
    private fun arm(showOverlay: Boolean, follow:Boolean=false) {
        if (dead || busy) return
        if(nativeJob?.isCompleted==false)return
        if(!interactive()||!unlocked()){
            if(showOverlay)State.status("Wake detected · unlock the phone to give a command")
            endWindow();return
        }
        followJob?.cancel();followJob=null;cancelPendingIdle()
        if(!follow){conversation.start(now());State.flow.update{it.copy(followUp=false,turnsLeft=if(options.followUps)conversation.remaining(now())else 0)}}
        if (!recording) {
            if(follow){
                if(nativeSelected()&&unlocked()&&State.flow.value.pendingAction.isBlank()){armPending=false;prepareArm(false,true);beginNative();return}
                returnToWake();return
            }
            armPending=true;startCapture();return
        }
        prepareArm(showOverlay,follow)
        armPending = false; wakeUntil = now() + commandWindow(follow)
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
        speech?.reset();speech?.setPause(false)
        if (showOverlay) {
            State.flow.update { it.copy(wakeCount = it.wakeCount + 1) }
            HydraAssistantService.openOverlay()
        }
        idleJob?.cancel(); idleJob = scope.launch {
            delay(commandWindow(follow)); wakeUntil = 0L; endWindow()
            State.flow.update { it.copy(phase = HydraPhase.IDLE, armed = false, liveText = "", micLevel = 0f, bands = List(8) { 0f }) }; speech?.setCommandMode(false)
            if (!busy && recording) {
                if (onDemand) {
                    State.status("Voice session expired")
                    stopSelf()
                } else {
                    State.status("Listening · ${options.wakePhrase.title}")
                }
            }
        }
    }
    private fun commandWindow(follow:Boolean)=if(follow)minOf(12000L,conversation.timeLeft(now()).coerceAtLeast(1000L))else 20000L
    private fun prepareArm(showOverlay:Boolean,follow:Boolean){
        State.flow.update{it.copy(phase=HydraPhase.LISTENING,armed=true,liveText="",response="",heard="",settingsRequest="",speechError="",followUp=follow,turnsLeft=if(options.followUps)conversation.remaining(now())else 0,status=if(follow)"Follow-up · speak now" else if(showOverlay)"Wake word detected · what can I do?" else "Listening · what can I do?")}
    }
    private fun beginNative(){
        idleJob?.cancel();cancelNative()
        if(recording){recording=false;speech?.stop()}
        val ticket=++nativeGeneration
        State.flow.update{it.copy(ready=false,speechEngine=options.engine.title,speechError="",liveText="Preparing speech engine…",micLevel=0f,bands=List(8){0f})}
        nativeJob=scope.launch {
            delay(220)
            val follow=State.flow.value.followUp
            suspend fun recognize()=NativeSpeech.recognize(this@VoiceService,options,
                partial={ text -> if(ticket==nativeGeneration)State.flow.update{it.copy(liveText=text,preview=if(it.diagnostics)text else "")} },
                meter={ level -> if(ticket==nativeGeneration)State.flow.update{it.copy(micLevel=level,bands=List(8){0f})} },
                ready={ if(ticket==nativeGeneration)State.flow.update{it.copy(ready=true,liveText="",status=if(follow)"Follow-up · speak now" else "Listening · speak now")} },timeoutMs=if(follow)commandWindow(true)else 18000L)
            var result=recognize()
            if(!follow&&result.errorCode in setOf(android.speech.SpeechRecognizer.ERROR_AUDIO,android.speech.SpeechRecognizer.ERROR_RECOGNIZER_BUSY)&&ticket==nativeGeneration){
                State.status("Microphone handover · retrying once");delay(350);result=recognize()
            }
            if(dead||ticket!=nativeGeneration)return@launch
            nativeJob=null;wakeUntil=0L
            if(!unlocked()||!interactive()||(follow&&!conversation.active(now()))){endWindow();returnToWake();return@launch}
            if(result.error.isNotBlank()){
                endWindow()
                State.flow.update{it.copy(speechError=result.error,response=result.error,status=result.error,armed=false,phase=HydraPhase.IDLE,micLevel=0f,liveText="")}
                if(onDemand&&!wakeEnabled(this@VoiceService))stopSelf() else {delay(200);startCapture()}
                return@launch
            }
            microphoneRetries=0
            rememberTranscript(result.text,result.confidence)
            if(!options.testOnly && result.confidence>=0f && result.confidence<.35f){
                endWindow()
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
        if (intent?.action == "STOP") { AiRouter.resetConversation(); ScreenReader.cancel(); ShizukuTouch.cancel(); setWakeEnabled(this, false); State.status("HYDRA stopped"); HydraSession.dismiss(); stopSelf(); return START_NOT_STICKY }
        if (started && intent?.action == "MANUAL") {
            if (!busy && model!=null && unlocked() && interactive()) {
                cancelNative();cancelPendingIdle()
                val text = intent.getStringExtra("request").orEmpty()
                if(isEnd(CommandParser.normalize(text))){finishSession();return START_NOT_STICKY}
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
        if(started){
            when(intent?.action){
                "ARM" -> {
                    if(busy){
                        val old=workJob
                        scope.launch{
                            old?.cancelAndJoin()
                            if(dead)return@launch
                            busy=false;speech?.setPause(false);speech?.reset();arm(false)
                        }
                    }else arm(false)
                }
                "DISARM","END_SESSION" -> finishSession()
                null -> if(wakeEnabled(this)){onDemand=false;State.flow.update{it.copy(onDemand=false)};if(!recording&&!busy)startCapture()}
            }
            return START_NOT_STICKY
        }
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
            State.flow.update{it.copy(speechEngine=options.engine.title,speechTest=options.testOnly,speechError="",wakePhrase=options.wakePhrase.title,wakeDecoder=options.wakeDecoder.title,lastWakeText="",wakeConfidence=-1f,wakeRejections=0,followUp=false,turnsLeft=0)}
            voice = ResponseVoice(this)
            StorageService.unpack(this, "model-en-us", "vosk", { loaded ->
                if (dead) { loaded.close() } else {
                    try {
                        model = loaded
                        speech = MeteredSpeech(loaded, options.engine==SpeechEngine.VOSK && ai.enabled && ai.valid(), options, ::remoteAudio)
                        startCapture()
                    } catch (e: Exception) { fail("Voice engine: ${e.message}") }
                }
            }, { e -> if (!dead) fail("Offline model missing or invalid. Run model setup. ${e.message}") })
        } catch (e: Exception) { fail("Startup failed: ${e.message}") }
        return START_NOT_STICKY
    }
    private fun fail(message: String) { State.status(message); State.log(message); stopSelf() }
    private fun finishSession(){
        endWindow();cancelPendingIdle();retryJob?.cancel();wakeUntil=0L;armPending=false;idleJob?.cancel()
        cancelNative();AiRouter.clear()
        val old=workJob;workJob=null
        busy=true
        speech?.setPause(true)
        State.flow.update{it.copy(phase=HydraPhase.IDLE,armed=false,liveText="",micLevel=0f,bands=List(8){0f},settingsRequest="",status="Conversation ended")}
        scope.launch{
            old?.cancelAndJoin()
            if(dead)return@launch
            busy=false
            if(onDemand&&!wakeEnabled(this@VoiceService)){stopSelf();return@launch}
            onDemand=false
            speech?.setCommandMode(false);speech?.reset();speech?.setPause(false)
            if(!recording)startCapture()
        }
    }
    private fun resumeListening(){
        if(dead)return
        busy=false;cancelNative()
        State.flow.update{it.copy(phase=HydraPhase.IDLE,armed=false,micLevel=0f,bands=List(8){0f})}
        if(canFollow()){
            // Do not recognize the assistant's own response or continue after the panel closes.
            followJob?.cancel()
            followJob=scope.launch{
                delay(400)
                followJob=null
                if(dead||busy)return@launch
                if(canFollow())arm(false,true) else returnToWake()
            }
        }else returnToWake()
    }
    private fun returnToWake(){
        endWindow()
        if(onDemand&&!wakeEnabled(this)){
            if(State.flow.value.pendingAction.isNotBlank()&&State.flow.value.overlayVisible){
                if(recording){recording=false;speech?.stop()}
                State.flow.update{it.copy(ready=false,status="Review the pending plan · tap Confirm or Cancel")}
                cancelPendingIdle()
                pendingIdleJob=scope.launch{delay(60000);AiRouter.clear();stopSelf()}
                return
            }
            stopSelf();return
        }
        onDemand=false
        if(recording){speech?.setCommandMode(false);speech?.reset();speech?.setPause(false)}else startCapture()
        if(recording)State.status("Listening · ${options.wakePhrase.title}")
    }
    private suspend fun respond(message: String) {
        State.flow.update { it.copy(status = message, response = message) }
        try { voice?.speak(message) } catch(e: CancellationException){throw e} catch(e:Exception){State.flow.update{it.copy(voiceError="Voice output failed: ${e.javaClass.simpleName}",voiceStatus="Voice output failed")}}
        resumeListening()
    }
    private fun remoteAudio(pcm: ByteArray) {
        if (dead || busy || SystemClock.elapsedRealtime() >= wakeUntil || !State.flow.value.armed || getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
            pcm.fill(0);speech?.setCommandMode(false); speech?.reset(); speech?.setPause(false); return
        }
        execute("Voice request") {
            State.flow.update { it.copy(phase = HydraPhase.THINKING, status = "Understanding your speech…") }
            val text = try { AiClient.transcribe(ai, pcm,SpeechProfile.load(this),options.language) } catch(e: CancellationException){throw e} catch(_:Exception){endWindow();return@execute "Speech server unavailable. Select another speech engine in settings."} finally { pcm.fill(0) }
            if(text.isBlank()){endWindow();return@execute "I did not catch that."}
            rememberTranscript(text)
            State.flow.update { it.copy(heard = text) }
            if(options.testOnly)return@execute "Speech test only. Heard: $text"
            when(val parsed = CommandParser.parse(text, true)){
                is Heard.Query -> if(isEnd(parsed.kind)){endWindow(); "Conversation ended."}else AiRouter.query(this, parsed.kind)
                is Heard.Native -> NativeActions.run(this,parsed.action)
                is Heard.Execute -> Executor.run(this,parsed.command)
                Heard.Wake -> "I am listening. Ask your next command."
                Heard.Stop -> { setWakeEnabled(this,false); AiRouter.clear(); ShizukuTouch.cancel(); stopSelf(); "HYDRA stopped." }
                else -> AiRouter.ask(this,text)
            }
        }
    }
    override fun onResult(hypothesis:String?){
        if(dead||busy||!recording)return
        val result=runCatching{JSONObject(hypothesis?:"{}")}.getOrNull()?:return
        val text=result.optString("text").trim()
        if(text.isBlank())return
        microphoneRetries=0
        val armed=now()<wakeUntil&&State.flow.value.armed
        if(!armed){
            val words=result.optJSONArray("result")
            val scores=(0 until (words?.length()?:0)).mapNotNull{i->words?.optJSONObject(i)?.optDouble("conf")?.takeIf{it.isFinite()}?.toFloat()}
            val confidence=scores.takeIf{it.isNotEmpty()}?.minOrNull()
            val accepted=WakePolicy.accept(text,options.wakePhrase,confidence)
            State.flow.update{it.copy(lastWakeText=if(it.diagnostics)text else if(accepted)text else "",wakeConfidence=if(it.diagnostics||accepted)confidence?:-1f else -1f,wakeRejections=it.wakeRejections+if(!accepted&&WakePolicy.matches(text,options.wakePhrase))1 else 0,preview=if(it.diagnostics)text else "")}
            if(accepted)arm(true)
            return
        }
        State.flow.update{it.copy(preview=if(it.diagnostics)text else "")}
        dispatchText(text,true)
    }
    private fun dispatchText(text:String,armed:Boolean){
        val parsed=CommandParser.parse(text,armed)
        if(parsed==Heard.Ignore){endWindow();returnToWake();return}
        if(parsed is Heard.Query&&isEnd(parsed.kind)){finishSession();return}
        if(!unlocked()||!interactive()){finishSession();return}
        if(parsed!=Heard.Wake){rememberTranscript(text,if(nativeSelected()&&!recording)State.flow.value.speechConfidence else -1f)}
        if(options.testOnly && parsed!=Heard.Wake && parsed!=Heard.Stop){execute(text){"Speech test only. Heard: $text"};return}
        when (val heard = parsed) {
            Heard.Ignore -> Unit // Never keep unrelated conversation.
            Heard.Wake -> { if(!recording){endWindow();returnToWake()}else arm(true) }
            Heard.Invalid -> { if (armed || text.startsWith("hey hydra ") || text.startsWith("hey assistant ") || text.startsWith("hey high draw ") || text.startsWith("hey hydro ")) execute(text) { AiRouter.ask(this, text.removePrefix("hey hydra ").removePrefix("hey assistant ").removePrefix("hey high draw ").removePrefix("hey hydro ")) } else State.status("Command not recognized · say Hey Hydra again") }
            Heard.Stop -> { setWakeEnabled(this, false); ShizukuTouch.cancel(); State.status("HYDRA stopped"); HydraSession.dismiss(); stopSelf() }
            is Heard.Query -> execute(text) { AiRouter.query(this@VoiceService, heard.kind) }
            is Heard.Native -> execute(text) { NativeActions.run(this@VoiceService, heard.action) }
            is Heard.Execute -> execute(text) { Executor.run(this@VoiceService, heard.command) }
        }
    }
    private fun execute(text: String, action: suspend () -> String) {
        conversation.consume(now())
        State.flow.update{it.copy(turnsLeft=if(options.followUps)conversation.remaining(now())else 0)}
        wakeUntil = 0; idleJob?.cancel(); followJob?.cancel();followJob=null;cancelPendingIdle();cancelNative(); busy = true; speech?.setPause(true)
        HydraAssistantService.openOverlay()
        State.flow.update { it.copy(phase = HydraPhase.PROCESSING, armed = false, micLevel = 0f, bands = List(8) { 0f }, liveText = "", heard = text, response = "", settingsRequest = "", status = "Executing command…") }
        workJob = scope.launch { try { respond(action()) } catch (e: CancellationException) { throw e } catch (e: Exception) { respond("Command failed: ${e.javaClass.simpleName}") } }
    }
    override fun onPartialResult(hypothesis: String?) {
        if (dead || busy || !recording) return
        val partial = runCatching { JSONObject(hypothesis ?: "{}").optString("partial") }.getOrDefault("")
        // Only a final accepted wake can show or arm the assistant.
        if (partial.isNotBlank() && (State.flow.value.diagnostics || State.flow.value.armed)) State.flow.update { it.copy(preview = if (it.diagnostics) partial else "", liveText = if (it.armed && it.overlayVisible) partial else "") }
        // Partial text may show the assistant only; actions require a final result.
    }
    override fun onFinalResult(hypothesis: String?) { /* Don't execute after stopping. */ }
    override fun onError(exception: Exception?) { if (!dead && recording) recoverMic("Microphone error: ${exception?.message}") }
    override fun onTimeout() { if (!dead) fail("Voice recognition stopped") }
    override fun onDestroy() {
        dead = true; endWindow();cancelPendingIdle();retryJob?.cancel();ScreenReader.cancel(); AiRouter.resetConversation(); cancelNative(); scope.cancel(); speech?.cancel(); speech?.shutdown(); model?.close()
        voice?.close(); if (registered) unregisterReceiver(screenReceiver)
        State.flow.update { it.copy(phase = HydraPhase.IDLE, listening = false, armed = false, micLevel = 0f, bands = List(8) { 0f }, liveText = "", onDemand = false, suspended = false, ready = false, preview = "", status = if (it.status.startsWith("Listening") || it.status.startsWith("Wake")) "Stopped" else it.status) }
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy()
    }
}
