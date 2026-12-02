package com.hydra.assistant

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.Process
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import kotlin.math.sqrt

/** Owns all recognizer operations on one audio worker; no PCM is stored. */
class MeteredSpeech(private val model: Model) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var commandMode = false
    @Volatile private var resetRequested = false
    @Volatile private var generation = 0
    private var thread: Thread? = null
    private var recorder: AudioRecord? = null
    private val rate = 16000
    private val idleGrammar = JSONArray(CommandParser.wakePhrases()).toString()
    private val activeGrammar = JSONArray(CommandParser.voicePhrases()).toString()
    fun setCommandMode(value: Boolean) { commandMode = value }
    fun reset() { resetRequested = true }
    fun setPause(value: Boolean) { paused = value; if (value) resetRequested = true }
    @SuppressLint("MissingPermission")
    fun startListening(listener: RecognitionListener): Boolean {
        if (thread?.isAlive == true) return false
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, 6400))
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return false }
        recorder = record
        running = true; paused = false; resetRequested = false
        val token = ++generation
        try { record.startRecording(); if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) error("Microphone did not start") }
        catch (e: Exception) { running = false; recorder = null; record.release(); throw e }
        thread = Thread({
            var recognizer: Recognizer? = null
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                var mode = commandMode
                recognizer = Recognizer(model, rate.toFloat(), if (mode) activeGrammar else idleGrammar)
                val data = ShortArray(1600)
                var meterFrames = 0
                var lastPartial = ""
                while (running && generation == token) {
                    val count = record.read(data, 0, data.size)
                    if (count <= 0) { if (running) error("Microphone read failed: $count"); break }
                    if (!running || generation != token) break
                    val state = State.flow.value
                    if (state.overlayVisible && ++meterFrames % 2 == 0) {
                        var squares = 0.0
                        if (!paused) for (i in 0 until count) { val x = data[i] / 32768.0; squares += x*x }
                        val level = (sqrt(squares / count) * 6.0).coerceIn(0.0, 1.0).toFloat()
                        State.flow.update { if (it.overlayVisible) it.copy(micLevel = level) else it }
                    }
                    if (paused) continue
                    if (mode != commandMode) {
                        mode = commandMode
                        recognizer.reset()
                        recognizer.setGrammar(if (mode) activeGrammar else idleGrammar)
                        lastPartial = ""
                    }
                    if (resetRequested) { resetRequested = false; recognizer.reset(); lastPartial = "" }
                    if (recognizer.acceptWaveForm(data, count)) {
                        val result = recognizer.result
                        lastPartial = ""
                        main.post { if (running && generation == token && !paused) listener.onResult(result) }
                    } else if (state.diagnostics || state.armed) {
                        val partial = recognizer.partialResult
                        if (partial != lastPartial) {
                            lastPartial = partial
                            main.post { if (running && generation == token && !paused) listener.onPartialResult(partial) }
                        }
                    }
                }
            } catch (e: Exception) {
                main.post { if (running && generation == token) listener.onError(e) }
            } finally { recognizer?.close() }
        }, "HydraOfflineAudio").also { it.start() }
        return true
    }
    fun stop() {
        running = false; generation++
        val record = recorder
        if (record != null) runCatching { record.stop() }
        val worker = thread
        if (worker != null && worker !== Thread.currentThread()) {
            try { worker.join() } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        }
        thread = null; recorder = null
        record?.release()
        State.flow.update { it.copy(micLevel = 0f) }
    }
    fun cancel() = stop()
    fun shutdown() = stop()
}
