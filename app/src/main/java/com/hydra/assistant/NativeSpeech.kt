package com.hydra.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class SpeechResult(val text: String = "", val confidence: Float = -1f, val error: String = "", val errorCode:Int=0)

/** One post-wake utterance; caller must stop the Vosk microphone first. Main thread only. */
object NativeSpeech {
    fun available(ctx: Context, engine: SpeechEngine): Boolean = runCatching {
        if(engine==SpeechEngine.ON_DEVICE) Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
        else SpeechRecognizer.isRecognitionAvailable(ctx)
    }.getOrDefault(false)
    suspend fun recognize(ctx: Context, options: SpeechOptions, partial: (String)->Unit, meter: (Float)->Unit, ready: ()->Unit, timeoutMs:Long=18000L): SpeechResult {
        if(!available(ctx,options.engine))return SpeechResult(error="Selected Android speech engine is unavailable. Try Whisper or Vosk.")
        var recognizer:SpeechRecognizer?=null
        try {
            val sr = if(options.engine==SpeechEngine.ON_DEVICE && Build.VERSION.SDK_INT>=31) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
            } else {
                // HYDRA's legacy role service cannot perform system dictation.
                val selected=Settings.Secure.getString(ctx.contentResolver,"voice_recognition_service")
                val component=selected?.let{ComponentName.unflattenFromString(it)}
                if(component?.packageName==ctx.packageName){
                    val google=ctx.packageManager.queryIntentServices(Intent("android.speech.RecognitionService"),0)
                        .firstOrNull{it.serviceInfo.packageName=="com.google.android.googlequicksearchbox" || it.serviceInfo.packageName=="com.google.android.tts"}
                        ?.serviceInfo
                    if(google==null)return SpeechResult(error="Choose a supported Android speech provider or use Whisper.")
                    SpeechRecognizer.createSpeechRecognizer(ctx,ComponentName(google.packageName,google.name))
                }else SpeechRecognizer.createSpeechRecognizer(ctx)
            }
            recognizer=sr
            val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE,options.language.tag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)
                if(Build.VERSION.SDK_INT>=33){val phrases=SpeechProfile.load(ctx);if(phrases.isNotEmpty())putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,ArrayList(phrases))}
                if(options.engine==SpeechEngine.ON_DEVICE)putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                if(Build.VERSION.SDK_INT>=34 && options.language==SpeechLanguage.AUTO){
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION,true)
                    putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,arrayListOf("en-IN","ta-IN"))
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                    putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,arrayListOf("en-IN","ta-IN"))
                }
            }
            return withTimeoutOrNull(timeoutMs.coerceIn(1000L,18000L)) {
                suspendCancellableCoroutine<SpeechResult>{ cont ->
                    fun finish(value:SpeechResult){if(cont.isActive)cont.resume(value)}
                    sr.setRecognitionListener(object:RecognitionListener{
                        override fun onReadyForSpeech(params:Bundle?){if(cont.isActive)ready()}
                        override fun onBeginningOfSpeech(){}
                        override fun onRmsChanged(rmsdB:Float){if(cont.isActive)meter(((rmsdB+2f)/12f).coerceIn(0f,1f))}
                        override fun onBufferReceived(buffer:ByteArray?){}
                        override fun onEndOfSpeech(){if(cont.isActive)meter(0f)}
                        override fun onError(error:Int){finish(SpeechResult(error=errorMessage(error),errorCode=error))}
                        override fun onResults(results:Bundle?){
                            val text=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                            val score=results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull() ?: -1f
                            finish(SpeechResult(text,score,if(text.isBlank())"No speech recognized. Try again." else ""))
                        }
                        override fun onPartialResults(partialResults:Bundle?){
                            if(cont.isActive)partial(partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                        }
                        override fun onEvent(eventType:Int,params:Bundle?){}
                    })
                    try{sr.startListening(intent)}catch(e:Exception){finish(SpeechResult(error="Android speech could not start: ${e.javaClass.simpleName}"))}
                }
            } ?: SpeechResult(error="Speech timed out. Wake HYDRA and try again.")
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){return SpeechResult(error="Android recognition failed: ${e.javaClass.simpleName}")}
        finally{recognizer?.let{runCatching{it.cancel()};runCatching{it.destroy()}};meter(0f)}
    }
    private fun errorMessage(code:Int):String=when(code){
        SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No clear speech detected. Try again."
        SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Android speech network unavailable. Try on-device or Vosk."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow microphone permission."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,SpeechRecognizer.ERROR_AUDIO -> "Microphone busy. Try again."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Speech language not installed or supported. Try English, or Whisper."
        else -> "Android speech error $code. Try a different engine."
    }
}
