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

/** Microphone ownership remains in one foreground service. No microphone data is saved. */
class MeteredSpeech(private val model: Model, private val freeFormEnabled: Boolean, private val options: SpeechOptions, private val onRemoteAudio: (ByteArray)->Unit) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var commandMode = false
    @Volatile private var remoteMode = false
    @Volatile private var resetRequested = false
    @Volatile private var generation = 0
    private var thread: Thread? = null
    private var recorder: AudioRecord? = null
    private val rate = 16000
    private val grammar = JSONArray(CommandParser.voicePhrases()).toString()
    private val wakeGrammar = JSONArray(options.wakePhrase.variants + "[unk]").toString()
    private fun newDecoder(mode:Int):Recognizer = (if(mode==2 || (mode==0&&options.wakeDecoder==WakeDecoder.FLEXIBLE)) Recognizer(model,rate.toFloat()) else Recognizer(model,rate.toFloat(),if(mode==0)wakeGrammar else grammar)).apply{setWords(mode==0)}
    @Volatile private var modeEpoch=0
    fun setCommandMode(value: Boolean, remote: Boolean = false) { if(commandMode!=value||remoteMode!=(value&&remote)){modeEpoch++;resetRequested=true};commandMode = value; remoteMode = value && remote }
    fun reset() { modeEpoch++;resetRequested = true }
    fun setPause(value: Boolean) { if(paused!=value){modeEpoch++;resetRequested=true};paused = value }
    @SuppressLint("MissingPermission")
    fun startListening(listener: RecognitionListener): Boolean {
        if (thread?.isAlive == true) return false
        val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return false
        val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, 6400))
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return false }
        recorder = record; running = true; paused = false; resetRequested = false
        val token = ++generation
        try { record.startRecording(); if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) error("Microphone did not start") }
        catch (e: Exception) { running = false; recorder = null; record.release(); throw e }
        thread = Thread({
            var recognizer: Recognizer? = null
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                var decoderMode = 0
                recognizer = newDecoder(0)
                val data = ShortArray(800)
                val spectrum = AudioSpectrum()
                val capture = ShortArray(rate * 8)
                var used=0;var voiced=0;var silent=0;var capturing=false
                var lastPartial=""
                var noiseFloor=.003
                var wakeQuiet=0
                var wakeCandidate=""
                while (running && generation == token) {
                    val count = record.read(data, 0, data.size)
                    if (count <= 0) { if (running) error("Microphone read failed: $count"); break }
                    if (!running || generation != token) break
                    val epoch=modeEpoch
                    val state = State.flow.value
                    if (!paused && state.overlayVisible && state.phase == HydraPhase.LISTENING) {
                        val meter=spectrum.analyze(data,count,rate)
                        State.flow.update { if (it.overlayVisible && it.phase==HydraPhase.LISTENING) it.copy(micLevel=meter.level,bands=meter.bands) else it }
                    }
                    if (paused) { used=0;voiced=0;silent=0;capturing=false;wakeQuiet=0;wakeCandidate="";continue }
                    if (remoteMode) {
                        if (!capturing||resetRequested) { resetRequested=false;used=0;voiced=0;silent=0;noiseFloor=.003;capturing=true;checkNotNull(recognizer).reset();lastPartial="" }
                        var squares=0.0
                        for(i in 0 until count){val x=data[i]/32768.0;squares+=x*x}
                        val rms=sqrt(squares/count)
                        val speech=rms >= maxOf(.0055,noiseFloor*2.7)
                        if(speech){voiced+=count;silent=0}else if(voiced>0)silent+=count else noiseFloor=(noiseFloor*.94+rms*.06).coerceIn(.001,.02)
                        val copy=minOf(count,capture.size-used)
                        data.copyInto(capture,used,0,copy);used+=copy
                        if(voiced==0 && used>rate/3){val keep=rate/4;capture.copyInto(capture,0,used-keep,used);used=keep}
                        if((voiced>0 && silent>=rate*9/10) || used==capture.size){
                            if(voiced>=rate/5 && remoteMode){
                                val pcm=ByteArray(used*2)
                                for(i in 0 until used){val x=capture[i].toInt();pcm[2*i]=x.toByte();pcm[2*i+1]=(x shr 8).toByte()}
                                remoteMode=false;paused=true
                                main.post { if(running&&generation==token&&modeEpoch==epoch)onRemoteAudio(pcm) else pcm.fill(0) }
                            }
                            used=0;voiced=0;silent=0;capturing=false
                        }
                        continue
                    }
                    if(capturing){used=0;voiced=0;silent=0;capturing=false}
                    val nextMode=if(!commandMode)0 else if(freeFormEnabled && State.flow.value.pendingAction.isBlank())2 else 1
                    if(nextMode!=decoderMode){
                        checkNotNull(recognizer).close()
                        recognizer = null
                        recognizer = newDecoder(nextMode)
                        decoderMode=nextMode;lastPartial=""
                    }
                    if(resetRequested){resetRequested=false;checkNotNull(recognizer).reset();lastPartial="";wakeQuiet=0;wakeCandidate=""}
                    if(checkNotNull(recognizer).acceptWaveForm(data,count)){
                        val result=checkNotNull(recognizer).result;lastPartial="";wakeQuiet=0;wakeCandidate=""
                        main.post { if(running&&generation==token&&modeEpoch==epoch&&!paused)listener.onResult(result) }
                    }else{
                        val partial=checkNotNull(recognizer).partialResult
                        if(partial!=lastPartial){lastPartial=partial;main.post{if(running&&generation==token&&modeEpoch==epoch&&!paused)listener.onPartialResult(partial)}}
                        // Finalize a stable exact wake after a short quiet pause; no partial action execution.
                        if(!commandMode){
                            val word=runCatching{org.json.JSONObject(partial).optString("partial")}.getOrDefault("")
                            if(WakePolicy.matches(word,options.wakePhrase)){
                                var energy=0.0;for(i in 0 until count){val x=data[i]/32768.0;energy+=x*x}
                                if(word!=wakeCandidate){wakeCandidate=word;wakeQuiet=0}
                                if(sqrt(energy/count)<.012)wakeQuiet+=count else wakeQuiet=0
                                if(wakeQuiet>=rate*5/10){
                                    val finalText=checkNotNull(recognizer).finalResult
                                    checkNotNull(recognizer).reset();lastPartial="";wakeQuiet=0;wakeCandidate=""
                                    main.post{if(running&&generation==token&&modeEpoch==epoch&&!paused)listener.onResult(finalText)}
                                }
                            }else{wakeCandidate="";wakeQuiet=0}
                        }
                    }
                }
            } catch(e:Exception){main.post{if(running&&generation==token)listener.onError(e)}}
            finally{recognizer?.close()}
        },"HydraOfflineAudio").also{it.start()}
        return true
    }
    fun stop(){
        running=false;generation++;commandMode=false;remoteMode=false
        val record=recorder; if(record!=null)runCatching{record.stop()}
        val worker=thread
        if(worker!=null&&worker!==Thread.currentThread()){try{worker.join()}catch(e:InterruptedException){Thread.currentThread().interrupt()}}
        thread=null;recorder=null;record?.release()
        State.flow.update{it.copy(micLevel=0f,bands=List(8){0f})}
    }
    fun cancel()=stop()
    fun shutdown()=stop()
}
