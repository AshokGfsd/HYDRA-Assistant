package com.hydra.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

/** Local speech output. Preserve real PCM animation, fall back to native TTS before playback. */
class ResponseVoice(private val ctx: Context) {
    private var closed=false
    private var engine:TextToSpeech?=null
    private var operation:CompletableDeferred<Boolean>?=null
    private var player:MediaPlayer?=null
    private val init=CompletableDeferred<Boolean>()
    init { engine=TextToSpeech(ctx){code->init.complete(code==TextToSpeech.SUCCESS&&!closed)} }
    private fun status(message:String,failure:Boolean=false):Boolean{
        State.flow.update{it.copy(voiceStatus=message,voiceError=if(failure)message else "")}
        return !failure
    }
    private fun enabled()=StudioAppearance.flow.value.voice
    /** Neural voice is used only when chosen in settings and a valid gateway is saved. Default is Android TTS. */
    private fun neuralPreferred(ctx:Context):Boolean=ctx.getSharedPreferences("hydra",Context.MODE_PRIVATE).getString("tts_engine","native")=="neural" && AiConfig.load(ctx).valid()
    private fun listener(id:String,done:CompletableDeferred<Boolean>)=object:UtteranceProgressListener(){
        override fun onStart(utteranceId:String?){}
        override fun onDone(utteranceId:String?){if(utteranceId==id)done.complete(true)}
        @Deprecated("Deprecated in Android") override fun onError(utteranceId:String?){if(utteranceId==id)done.complete(false)}
        override fun onError(utteranceId:String?,errorCode:Int){if(utteranceId==id)done.complete(false)}
    }
    private suspend fun direct(tts:TextToSpeech,text:String):Boolean{
        val id=UUID.randomUUID().toString()
        val done=CompletableDeferred<Boolean>()
        operation=done
        tts.setOnUtteranceProgressListener(listener(id,done))
        State.flow.update{it.copy(phase=HydraPhase.SPEAKING,micLevel=0f,bands=List(8){0f})}
        status("Speaking · native TTS fallback")
        val params=Bundle().apply{putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,1f)}
        if(tts.speak(text,TextToSpeech.QUEUE_FLUSH,params,id)!=TextToSpeech.SUCCESS)return status("Android TTS could not start.",true)
        val ok=withTimeoutOrNull(90000){
            while(!done.isCompleted){if(!enabled()||closed)return@withTimeoutOrNull false;delay(50)}
            done.await()
        }==true
        return if(ok)status("Voice output completed · native TTS") else if(!enabled()){status("Voice responses muted");false}else status("Native TTS did not finish. Check the speech engine and media volume.",true)
    }
    suspend fun speak(text:String):Boolean{
        StudioAppearance.initialize(ctx)
        if(!enabled()){status("Voice responses muted");return false}
        if(text.isBlank())return false
        if(closed||withTimeoutOrNull(8000){init.await()}!=true)return status("Text-to-speech not ready. Install or enable an Android TTS engine.",true)
        val tts=engine?:return status("Text-to-speech unavailable.",true)
        val language=if(text.any{it in '\u0B80'..'\u0BFF'})"ta" else "en"
        val locale=Locale(language,"IN")
        val voice=runCatching{tts.voices?.filter{it.locale.language==language&&!it.isNetworkConnectionRequired&&!it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)}?.sortedByDescending{it.locale.country=="IN"}?.firstOrNull()}.getOrNull()
        val voiceReady=if(voice!=null)tts.setVoice(voice)==TextToSpeech.SUCCESS else {
            val result=tts.setLanguage(locale)
            result>=TextToSpeech.LANG_AVAILABLE && tts.voice?.let{it.locale.language==language&&!it.isNetworkConnectionRequired&&!it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)}==true
        }
        if(!voiceReady)return status("Install an offline ${if(language=="ta")"Tamil" else "English"} text-to-speech voice in Android settings.",true)
        val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        tts.setAudioAttributes(attributes)
        val audio=ctx.getSystemService(AudioManager::class.java)?:return status("Android audio service unavailable.",true)
        if(audio.getStreamVolume(AudioManager.STREAM_MUSIC)==0)return status("Media volume is zero. Increase media volume and test again.",true)
        val file=File(ctx.cacheDir,"hydra-response-${UUID.randomUUID()}.wav")
        val id=UUID.randomUUID().toString()
        val done=CompletableDeferred<Boolean>()
        operation=done
        val completion=CompletableDeferred<Boolean>()
        var focus:AudioFocusRequest?=null
        var mp:MediaPlayer?=null
        var started=false
        var focusLost=false
        try{
            val request=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener{change->if(change==AudioManager.AUDIOFOCUS_LOSS||change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT){focusLost=true;completion.complete(false);operation?.complete(false)}}.build()
            if(audio.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)return status("Audio focus denied. Bring HYDRA to the foreground and retry.",true)
            focus=request
            status("Preparing voice output")
            tts.setOnUtteranceProgressListener(listener(id,done))
            val content=text.take(1000)
            // Neural voice from the gateway when chosen in settings. Any failure falls through to Android TTS.
            val neural=if(neuralPreferred(ctx)) AiClient.speech(AiConfig.load(ctx),content,language)?.also{withContext(Dispatchers.IO){file.writeBytes(it)}} else null
            val synthesized=neural!=null || (tts.synthesizeToFile(content,Bundle(),file,id)==TextToSpeech.SUCCESS && withTimeoutOrNull(12000){done.await()}==true && file.length()>44)
            if(focusLost||closed||!enabled())return status("Voice output interrupted",true)
            if(!synthesized){tts.stop();return direct(tts,content)}
            val pcm=withContext(Dispatchers.IO){runCatching{WavData.read(file)}.getOrNull()}
            val meter=AudioSpectrum();val frame=ShortArray(1024)
            val prepared=CompletableDeferred<Boolean>()
            val media=MediaPlayer();mp=media;player=media
            val playable=try{
                media.setAudioAttributes(attributes);media.setDataSource(file.absolutePath)
                media.setOnCompletionListener{completion.complete(true)}
                media.setOnErrorListener{_,_,_->prepared.complete(false);completion.complete(false);true}
                media.setOnPreparedListener{prepared.complete(true)}
                media.prepareAsync()
                withTimeoutOrNull(4000){prepared.await()}==true&&!completion.isCompleted
            }catch(e:CancellationException){throw e}catch(_:Exception){false}
            if(!playable){
                runCatching{media.release()};mp=null;player=null
                if(focusLost||closed||!enabled())return status("Voice output interrupted",true)
                return direct(tts,content)
            }
            if(!enabled()||closed||focusLost)return false
            State.flow.update{it.copy(phase=HydraPhase.SPEAKING,micLevel=0f,bands=List(8){0f})}
            status("Speaking · media audio")
            media.setVolume(1f,1f);media.start();started=true
            val ok=withTimeoutOrNull(90000){
                while(!completion.isCompleted){
                    if(!enabled()||closed)return@withTimeoutOrNull false
                    if(pcm!=null&&State.flow.value.overlayVisible){
                        val n=pcm.frameAt(media.currentPosition,frame)
                        val spectrum=meter.analyze(frame,n,pcm.rate)
                        State.flow.update{if(it.phase==HydraPhase.SPEAKING&&it.overlayVisible)it.copy(micLevel=spectrum.level,bands=spectrum.bands)else it}
                    }
                    delay(40)
                }
                completion.await()
            }==true
            return if(ok)status("Voice output completed") else if(!enabled()){status("Voice responses muted");false}else status("Playback interrupted. Check media volume and audio output.",true)
        }catch(e:CancellationException){throw e}catch(e:Exception){
            return status(if(started)"Voice playback failed." else "Could not prepare speech: ${e.javaClass.simpleName}",true)
        }finally{
            runCatching{tts.stop()};operation=null;player=null
            mp?.let{runCatching{it.release()}}
            focus?.let{runCatching{audio.abandonAudioFocusRequest(it)}}
            file.delete()
            State.flow.update{it.copy(micLevel=0f,bands=List(8){0f})}
        }
    }
    fun close(){closed=true;init.complete(false);operation?.complete(false);runCatching{player?.release()};player=null;runCatching{engine?.stop()};runCatching{engine?.shutdown()};engine=null}
}
private data class WavData(val bytes:ByteArray,val offset:Int,val length:Int,val rate:Int,val channels:Int){
    fun frameAt(ms:Int,out:ShortArray):Int{
        val samples=length/(channels*2)
        val start=(ms.toLong()*rate/1000).toInt().coerceIn(0,samples)
        val n=minOf(out.size,samples-start)
        for(i in 0 until n){
            val at=offset+(start+i)*channels*2
            var sum=0
            for(c in 0 until channels){val k=at+c*2;sum+=((bytes[k].toInt() and 255) or (bytes[k+1].toInt() shl 8)).toShort().toInt()}
            out[i]=(sum/channels).toShort()
        }
        return n
    }
    companion object{
        fun read(file:File):WavData?{
            if(file.length() !in 44L..16777216L)return null
            val data=file.readBytes();val b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            fun tag(at:Int)=String(data,at,4,Charsets.US_ASCII)
            if(tag(0)!="RIFF"||tag(8)!="WAVE")return null
            var p=12;var rate=0;var channels=0;var bits=0;var format=0;var offset=-1;var length=0
            while(p+8<=data.size){
                val len=b.getInt(p+4)
                if(len<0||len>data.size-p-8)return null
                when(tag(p)){
                    "fmt "->if(len>=16){format=b.getShort(p+8).toInt();channels=b.getShort(p+10).toInt();rate=b.getInt(p+12);bits=b.getShort(p+22).toInt()}
                    "data"->{offset=p+8;length=len}
                };p+=8+len+(len and 1)
            }
            if(format!=1||bits!=16||channels !in 1..2||rate !in 8000..48000||offset<0)return null
            return WavData(data,offset,length,rate,channels)
        }
    }
}
