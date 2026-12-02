package com.hydra.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** Synthesize locally, then meter the actual PCM at the playback position. */
class ResponseVoice(private val ctx: Context) {
    private var ready=false
    private var closed=false
    private var engine:TextToSpeech?=null
    private var synthesis:CompletableDeferred<Boolean>?=null
    private var utterance=""
    private var player:MediaPlayer?=null
    private val init=CompletableDeferred<Boolean>()
    init {
        engine=TextToSpeech(ctx){ code ->
            ready=code==TextToSpeech.SUCCESS&&!closed
            init.complete(ready)
        }
    }
    suspend fun speak(text:String):Boolean {
        StudioAppearance.initialize(ctx)
        if(!StudioAppearance.flow.value.voice)return false
        if(closed||!withTimeoutOrNull(3000){init.await()}.orFalse())return false
        val tts=engine?:return false
        val tamil=text.any{it in '\u0B80'..'\u0BFF'}
        val language=if(tamil)"ta" else "en"
        val voice=tts.voices?.filter{it.locale.language==language&&!it.isNetworkConnectionRequired}
            ?.sortedByDescending{it.locale.country=="IN"}?.firstOrNull()?:return false
        if(tts.setVoice(voice)!=TextToSpeech.SUCCESS)return false
        val file=File(ctx.cacheDir,"hydra-response-${UUID.randomUUID()}.wav")
        val id=UUID.randomUUID().toString()
        utterance=id
        val done=CompletableDeferred<Boolean>()
        synthesis=done
        val attributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val audio=ctx.getSystemService(AudioManager::class.java)
        var focus:AudioFocusRequest?=null
        var mp:MediaPlayer?=null
        try {
            tts.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                override fun onStart(utteranceId:String?){}
                override fun onDone(utteranceId:String?){if(utteranceId==id)done.complete(true)}
                @Deprecated("Deprecated in Android") override fun onError(utteranceId:String?){if(utteranceId==id)done.complete(false)}
            })
            if(tts.synthesizeToFile(text.take(1000),android.os.Bundle(),file,id)!=TextToSpeech.SUCCESS)return false
            if(withTimeoutOrNull(12000){done.await()}!=true || !file.isFile)return false
            val pcm=withContext(Dispatchers.IO){runCatching{WavData.read(file)}.getOrNull()}
            val meter=AudioSpectrum()
            val frame=ShortArray(1024)
            val completion=CompletableDeferred<Boolean>()
            val request=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener{change->if(change==AudioManager.AUDIOFOCUS_LOSS||change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)completion.complete(false)}.build()
            if(audio?.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)return false
            focus=request
            val media=MediaPlayer();mp=media;player=media
            media.setAudioAttributes(attributes);media.setDataSource(file.absolutePath)
            media.setOnCompletionListener{completion.complete(true)}
            media.setOnErrorListener{_,_,_->completion.complete(false);true}
            val prepared=CompletableDeferred<Boolean>()
            media.setOnPreparedListener{prepared.complete(true)}
            media.prepareAsync()
            if(withTimeoutOrNull(4000){prepared.await()}!=true||completion.isCompleted)return false
            State.flow.update{it.copy(phase=HydraPhase.SPEAKING,micLevel=0f,bands=List(8){0f})}
            if(!StudioAppearance.flow.value.voice)return false
            media.start()
            return withTimeoutOrNull(90000){
                while(!completion.isCompleted){
                    if(!StudioAppearance.flow.value.voice)return@withTimeoutOrNull false
                    if(pcm!=null&&State.flow.value.overlayVisible){
                        val n=pcm.frameAt(media.currentPosition,frame)
                        val spectrum=meter.analyze(frame,n,pcm.rate)
                        State.flow.update{if(it.phase==HydraPhase.SPEAKING&&it.overlayVisible)it.copy(micLevel=spectrum.level,bands=spectrum.bands)else it}
                    }
                    delay(40)
                }
                completion.await()
            }?:false
        }finally{
            tts.stop();synthesis=null;player=null
            mp?.let{runCatching{it.release()}}
            focus?.let{audio?.abandonAudioFocusRequest(it)}
            file.delete()
            State.flow.update{it.copy(micLevel=0f,bands=List(8){0f})}
        }
    }
    fun close(){closed=true;init.complete(false);synthesis?.complete(false);runCatching{engine?.stop()};runCatching{engine?.shutdown()};engine=null;player=null}
    private fun Boolean?.orFalse()=this==true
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
