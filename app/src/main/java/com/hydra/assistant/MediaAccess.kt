package com.hydra.assistant

import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import kotlinx.coroutines.CancellationException

/** Standard media key dispatch. No notification access, session enumeration, or metadata. */
object MediaAccess {
    private fun locked(ctx:Context)=ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true
    private fun audio(ctx:Context)=ctx.getSystemService(AudioManager::class.java)
    fun nowPlaying(ctx:Context):String =
        if(locked(ctx))"Unlock your phone first."
        else "Current track information is unavailable. HYDRA no longer accesses notifications or other apps' media sessions."
    fun preflight(ctx:Context,tool:String):String? {
        if(locked(ctx))return "Unlock your phone first."
        if(tool !in setOf("media_next","media_previous","media_pause","media_resume"))return "Unsupported media control."
        val manager=audio(ctx)?:return "Android media controls unavailable."
        if(tool!="media_resume"&&!manager.isMusicActive)return "No active media playback detected. Start playback in the intended app first."
        return null
    }
    suspend fun control(ctx:Context,tool:String):ToolResult {
        preflight(ctx,tool)?.let{return ToolResult(Outcome.FAILED,it)}
        val manager=audio(ctx)?:return ToolResult(Outcome.FAILED,"Android media controls unavailable.")
        val key=when(tool){
            "media_next"->KeyEvent.KEYCODE_MEDIA_NEXT
            "media_previous"->KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "media_pause"->KeyEvent.KEYCODE_MEDIA_PAUSE
            "media_resume"->KeyEvent.KEYCODE_MEDIA_PLAY
            else->return ToolResult(Outcome.FAILED,"Unsupported media control.")
        }
        return try {
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,key))
            manager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP,key))
            ToolResult(Outcome.DISPATCHED,"Media command sent to Android's selected player. The player and playback result are not verified.")
        }catch(e:CancellationException){throw e}
        catch(e:Exception){ToolResult(Outcome.UNKNOWN,"Media command outcome uncertain. Check the player before repeating.")}
    }
}
