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
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
        fun stopAll(context: Context) { setWakeEnabled(context, false); context.stopService(Intent(context, VoiceService::class.java)); HydraSession.dismiss(); State.status("HYDRA stopped") }
    }
    private var partialWake = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speech: MeteredSpeech? = null
    private var model: Model? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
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
                wakeUntil = 0L; armPending = false; partialWake = false; idleJob?.cancel()
                State.flow.update { it.copy(armed = false, micLevel = 0f, liveText = "") }
                if (onDemand) { stopSelf(); return }
                if (recording) { recording = false; speech?.stop() }
                State.flow.update { it.copy(ready = false, suspended = true, preview = "", status = "Battery saver · screen off") }
            } else if (intent?.action == Intent.ACTION_SCREEN_ON && !recording && !busy) startCapture()
        }
    }
    private fun screenOffAllowed() = getSharedPreferences("hydra", 0).getBoolean("screen_off_voice", false)
    private fun startCapture() {
        if (dead || recording || speech == null || busy) return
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
        if (!recording) { armPending = true; return }
        State.flow.update { it.copy(armed = true, liveText = "", response = "", heard = "", status = if (showOverlay) "Wake word detected · what can I do?" else "Listening · what can I do?") }
        armPending = false; wakeUntil = SystemClock.elapsedRealtime() + 15000
        speech?.setCommandMode(true)
        if (showOverlay) {
            State.flow.update { it.copy(wakeCount = it.wakeCount + 1) }
            HydraAssistantService.openOverlay()
        }
        idleJob?.cancel(); idleJob = scope.launch {
            delay(15000); wakeUntil = 0L
            State.flow.update { it.copy(armed = false, liveText = "", micLevel = 0f) }; speech?.setCommandMode(false)
            if (!busy && recording) { if (onDemand) { State.status("Voice session expired"); stopSelf() } else State.status("Listening · say Hey Hydra") }
        }
    }
    private var wakeUntil = 0L
    private var busy = false
    private var started = false
    private var dead = false
    private var resumeJob: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { setWakeEnabled(this, false); State.status("HYDRA stopped"); HydraSession.dismiss(); stopSelf(); return START_NOT_STICKY }
        if (started && intent?.action == "MANUAL") {
            if (!busy && recording) {
                val text = intent.getStringExtra("request").orEmpty()
                when (val request = CommandParser.parse(text, true)) {
                    is Heard.Execute -> execute(text) { Executor.run(this, request.command) }
                    is Heard.Query -> execute(text) { LocalRequests.answer(this, request.kind) }
                    Heard.Stop -> stopAll(this)
                    else -> State.status("Unsupported command")
                }
            } else State.status("Voice engine busy or not ready")
            return START_NOT_STICKY
        }
        if (started) { if (intent?.action == "ARM") arm(false); if (intent?.action == "DISARM") { wakeUntil = 0L; idleJob?.cancel(); speech?.setCommandMode(false); State.flow.update { it.copy(armed = false, liveText = "", micLevel = 0f) } }; return START_NOT_STICKY }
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
            tts = TextToSpeech(this) { result ->
                if (!dead && result == TextToSpeech.SUCCESS) {
                    val engine = tts
                    val voice = engine?.voices?.firstOrNull { it.locale.language == "en" && !it.isNetworkConnectionRequired }
                    if (voice != null && engine != null) { engine.voice = voice; ttsReady = true }
                }
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { scope.launch { if (utteranceId == "hydra_response") resumeListening() } }
                @Deprecated("Deprecated in Android") override fun onError(utteranceId: String?) { scope.launch { resumeListening() } }
            })
            StorageService.unpack(this, "model-en-us", "vosk", { loaded ->
                if (dead) { loaded.close() } else {
                    try {
                        model = loaded
                        speech = MeteredSpeech(loaded)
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
        resumeJob?.cancel(); resumeJob = null
        busy = false
        if (onDemand) { stopSelf(); return }
        if (recording) { speech?.setCommandMode(false); speech?.reset(); speech?.setPause(false) } else startCapture()
        if (recording) State.status("Listening · say Hey Hydra")
    }
    private fun respond(message: String) {
        State.flow.update { it.copy(status = message, response = message) }
        if (ttsReady && tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "hydra_response") == TextToSpeech.SUCCESS) {
            resumeJob = scope.launch { delay(20000); tts?.stop(); resumeListening() }
        } else resumeListening()
    }
    override fun onResult(hypothesis: String?) {
        if (dead || busy || !recording) return
        val text = runCatching { JSONObject(hypothesis ?: "{}").optString("text") }.getOrDefault("")
        partialWake = false
        if (text.isBlank()) return
        State.flow.update { it.copy(preview = if (it.diagnostics) text else "") }
        val armed = SystemClock.elapsedRealtime() < wakeUntil
        when (val heard = CommandParser.parse(text, armed)) {
            Heard.Ignore -> Unit // Never keep unrelated conversation.
            Heard.Wake -> arm(true)
            Heard.Invalid -> { if (armed) { State.flow.update { it.copy(liveText = "", status = "I did not understand. Try again.") } } else State.status("Command not recognized · say Hey Hydra again") }
            Heard.Stop -> { setWakeEnabled(this, false); State.status("HYDRA stopped"); HydraSession.dismiss(); stopSelf() }
            is Heard.Query -> execute(text) { LocalRequests.answer(this@VoiceService, heard.kind) }
            is Heard.Execute -> execute(text) { Executor.run(this@VoiceService, heard.command) }
        }
    }
    private fun execute(text: String, action: suspend () -> String) {
        wakeUntil = 0; idleJob?.cancel(); busy = true; speech?.setPause(true)
        HydraAssistantService.openOverlay()
        State.flow.update { it.copy(armed = false, micLevel = 0f, liveText = "", heard = text, response = "", status = "Executing command…") }
        scope.launch { try { respond(action()) } catch (e: CancellationException) { throw e } catch (e: Exception) { respond("Command failed: ${e.javaClass.simpleName}") } }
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
        dead = true; scope.cancel(); speech?.cancel(); speech?.shutdown(); model?.close()
        tts?.stop(); tts?.shutdown(); if (registered) unregisterReceiver(screenReceiver)
        State.flow.update { it.copy(listening = false, armed = false, micLevel = 0f, liveText = "", onDemand = false, suspended = false, ready = false, preview = "", status = if (it.status.startsWith("Listening") || it.status.startsWith("Wake")) "Stopped" else it.status) }
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy()
    }
}
