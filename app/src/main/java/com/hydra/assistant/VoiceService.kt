package com.hydra.assistant

import android.app.*
import android.content.Intent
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
import org.json.JSONArray
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.util.Locale

class VoiceService : Service(), RecognitionListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var speech: SpeechService? = null
    private var recognizer: Recognizer? = null
    private var model: Model? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeUntil = 0L
    private var busy = false
    private var started = false
    private var dead = false
    private var resumeJob: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (started) return START_NOT_STICKY
        started = true
        val nm = requireNotNull(getSystemService(NotificationManager::class.java))
        nm.createNotificationChannel(NotificationChannel("hydra_listen", "Assistant listening", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 2, Intent(this, VoiceService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, "hydra_listen").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("HYDRA Assistant").setContentText("Microphone active • Tap to manage").setOngoing(true).setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop).build()
        try { startForeground(11, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) }
        catch (e: Exception) { State.status("Cannot start microphone: ${e.javaClass.simpleName}"); stopSelf(); return START_NOT_STICKY }
        State.flow.update { it.copy(listening = true, ready = false, preview = "", status = "Loading offline voice model…") }
        try {
            wakeLock = requireNotNull(getSystemService(PowerManager::class.java)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hydra:voice").apply { setReferenceCounted(false); acquire() }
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
                        recognizer = Recognizer(loaded, 16000f, JSONArray(CommandParser.voicePhrases()).toString())
                        speech = SpeechService(recognizer!!, 16000f)
                        if (speech?.startListening(this) != true) error("Microphone unavailable")
                        State.flow.update { it.copy(ready = true, status = "Listening · say Hey Assistant") }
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
        speech?.reset(); speech?.setPause(false); busy = false
        State.status("Listening · say Hey Assistant")
    }
    private fun respond(message: String) {
        State.status(message)
        if (ttsReady && tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "hydra_response") == TextToSpeech.SUCCESS) {
            resumeJob = scope.launch { delay(20000); tts?.stop(); resumeListening() }
        } else resumeListening()
    }
    override fun onResult(hypothesis: String?) {
        if (dead || busy) return
        val text = runCatching { JSONObject(hypothesis ?: "{}").optString("text") }.getOrDefault("")
        if (text.isBlank()) return
        State.flow.update { it.copy(preview = if (it.diagnostics) text else "") }
        val armed = SystemClock.elapsedRealtime() < wakeUntil
        when (val heard = CommandParser.parse(text, armed)) {
            Heard.Ignore -> Unit // Never keep unrelated conversation.
            Heard.Wake -> { wakeUntil = SystemClock.elapsedRealtime() + 15000; State.status("Wake word detected · say activate code A within 15 seconds"); scope.launch { delay(15000); if (!busy && SystemClock.elapsedRealtime() >= wakeUntil) State.status("Listening · say Hey Assistant") } }
            Heard.Invalid -> { wakeUntil = 0; State.status("Command not recognized · say Hey Assistant again") }
            is Heard.Execute -> {
                wakeUntil = 0; busy = true; speech?.setPause(true)
                State.flow.update { it.copy(heard = text, status = "Executing command…") }
                scope.launch { respond(Executor.run(this@VoiceService, heard.command)) }
            }
        }
    }
    override fun onPartialResult(hypothesis: String?) {
        if (dead || busy || !State.flow.value.diagnostics) return
        val partial = runCatching { JSONObject(hypothesis ?: "{}").optString("partial") }.getOrDefault("")
        if (partial.isNotBlank()) State.flow.update { it.copy(preview = if (it.diagnostics) partial else "") }
        // Diagnostics only: partial text cannot trigger actions.
    }
    override fun onFinalResult(hypothesis: String?) { /* Don't execute after stopping. */ }
    override fun onError(exception: Exception?) { if (!dead) fail("Microphone error: ${exception?.message}") }
    override fun onTimeout() { if (!dead) fail("Voice recognition stopped") }
    override fun onDestroy() {
        dead = true; scope.cancel(); speech?.cancel(); speech?.shutdown(); recognizer?.close(); model?.close()
        tts?.stop(); tts?.shutdown(); wakeLock?.let { if (it.isHeld) it.release() }
        State.flow.update { it.copy(listening = false, ready = false, preview = "", status = if (it.status.startsWith("Listening") || it.status.startsWith("Wake")) "Stopped" else it.status) }
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy()
    }
}
