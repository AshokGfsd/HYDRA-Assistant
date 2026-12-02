package com.hydra.assistant

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Android binds this service only after the user explicitly grants notification access.
 * No notification callbacks are collected, no content stored, no background scanning.
 */
class HydraNotificationAccess:NotificationListenerService(){
    companion object{
        private var current:HydraNotificationAccess?=null
        fun connected()=current!=null
        fun counts(ctx:Context):String{
            if(!MediaAccess.allowed(ctx))return "Enable optional notification access in HYDRA Agent settings."
            if(MediaAccess.locked(ctx))return "Unlock your phone first."
            val service=current?:return "Notification access is not connected yet."
            if(!ctx.getSharedPreferences("hydra_media",0).getBoolean("summary",false))return "Enable notification summaries in HYDRA Agent settings."
            return runCatching{
                // Deliberately do not inspect notification extras, bodies, titles or actions.
                val groups=service.activeNotifications.orEmpty()
                    .filter{it.packageName!=ctx.packageName && !it.isOngoing && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY)==0}
                    .groupingBy{it.packageName}.eachCount()
                val total=groups.values.sum()
                if(total==0)"No active non-ongoing notifications."
                else "$total active notifications. "+groups.entries.sortedByDescending{it.value}.take(8).joinToString("; "){(pkg,count)->"${MediaAccess.label(ctx,pkg)}: $count"}+"."
            }.getOrDefault("Android did not provide notification counts.")
        }
    }
    override fun onListenerConnected(){super.onListenerConnected();current=this}
    override fun onListenerDisconnected(){if(current===this)current=null;super.onListenerDisconnected()}
    override fun onDestroy(){if(current===this)current=null;super.onDestroy()}
}

object MediaAccess{
    private fun component(ctx:Context)=ComponentName(ctx,HydraNotificationAccess::class.java)
    fun allowed(ctx:Context)=runCatching{ctx.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component(ctx))==true}.getOrDefault(false)
    fun locked(ctx:Context)=ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true
    fun label(ctx:Context,pkg:String)=runCatching{ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg,0)).toString().take(60)}.getOrDefault(pkg.take(60))
    private fun sessions(ctx:Context):List<MediaController>{
        if(!allowed(ctx)||!HydraNotificationAccess.connected()||locked(ctx))return emptyList()
        return ctx.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(component(ctx)).orEmpty()
            .filter{it.packageName!=ctx.packageName&&it.playbackState!=null}
    }
    private fun player(ctx:Context):Pair<MediaController?,String>{
        if(locked(ctx))return null to "Unlock your phone first."
        if(!allowed(ctx))return null to "Enable optional notification access in Agent settings for verified media controls."
        if(!HydraNotificationAccess.connected())return null to "Notification access is not connected yet."
        return try{
            val list=sessions(ctx)
            val choice=MediaPolicy.choose(list.mapIndexed{i,c->PlayerChoice(i.toString(),c.playbackState?.state==PlaybackState.STATE_PLAYING)})
            if(choice==null)null to if(list.isEmpty())"No compatible active player. Start a song in your media app first." else "Several media sessions are active. Leave only the intended player playing or close other players."
            else list[choice.toInt()] to ""
        }catch(_:Exception){null to "Android media sessions unavailable."}
    }
    private fun identity(c:MediaController):TrackIdentity{
        val m=c.metadata
        return TrackIdentity(m?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty(),c.playbackState?.activeQueueItemId?:-1L,
            m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),m?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty())
    }
    private fun action(tool:String):Long=when(tool){
        "media_next"->PlaybackState.ACTION_SKIP_TO_NEXT
        "media_previous"->PlaybackState.ACTION_SKIP_TO_PREVIOUS
        "media_pause"->PlaybackState.ACTION_PAUSE
        "media_resume"->PlaybackState.ACTION_PLAY
        else->0L
    }
    private fun supports(c:MediaController,tool:String):Boolean{
        val actions=c.playbackState?.actions?:0L
        val needed=action(tool)
        return needed!=0L&&(actions and needed)!=0L
    }
    fun nowPlaying(ctx:Context):String{
        val (c,error)=player(ctx);if(c==null)return error
        return runCatching{
            val t=identity(c)
            val state=when(c.playbackState?.state){PlaybackState.STATE_PLAYING->"Playing";PlaybackState.STATE_PAUSED->"Paused";PlaybackState.STATE_BUFFERING->"Buffering";else->"Playback state not confirmed"}
            // Titles stay in the local response and are not included in server plans or receipts.
            "$state · ${label(ctx,c.packageName)}. "+if(t.title.isBlank())"Track title unavailable." else t.title.take(140)+if(t.artist.isBlank())"" else " by "+t.artist.take(100)
        }.getOrDefault("Current playback information unavailable.")
    }
    fun preflight(ctx:Context,tool:String):String?{
        val (c,error)=player(ctx);if(c==null)return error
        val state=c.playbackState?.state
        if((tool=="media_pause"&&state==PlaybackState.STATE_PAUSED)||(tool=="media_resume"&&state==PlaybackState.STATE_PLAYING))return null
        return if(supports(c,tool))null else "The active player does not advertise this control."
    }
    suspend fun control(ctx:Context,tool:String):ToolResult{
        val (c,error)=player(ctx);if(c==null)return ToolResult(Outcome.FAILED,error)
        val before=c.playbackState?.state
        if(tool=="media_pause"&&before==PlaybackState.STATE_PAUSED)return ToolResult(Outcome.VERIFIED,"Player already reports paused.")
        if(tool=="media_resume"&&before==PlaybackState.STATE_PLAYING)return ToolResult(Outcome.VERIFIED,"Player already reports playing.")
        if(!supports(c,tool))return ToolResult(Outcome.FAILED,"Active player does not advertise this control.")
        val previous=identity(c)
        when(tool){
            "media_next"->c.transportControls.skipToNext()
            "media_previous"->c.transportControls.skipToPrevious()
            "media_pause"->c.transportControls.pause()
            "media_resume"->c.transportControls.play()
            else->return ToolResult(Outcome.FAILED,"Unsupported media control.")
        }
        // Poll only the same session; never repeat or route a second command to another app.
        val end=SystemClock.elapsedRealtime()+3000
        while(SystemClock.elapsedRealtime()<end){
            currentCoroutineContext().ensureActive()
            if(!allowed(ctx)||locked(ctx)||!HydraNotificationAccess.connected())break
            val state=c.playbackState?.state
            val verified=when(tool){
                "media_pause"->state==PlaybackState.STATE_PAUSED
                "media_resume"->state==PlaybackState.STATE_PLAYING
                else->MediaPolicy.trackChanged(previous,identity(c))
            }
            if(verified)return ToolResult(Outcome.VERIFIED,when(tool){
                "media_pause"->"Player reports paused."
                "media_resume"->"Player reports playing."
                else->"Player reports a different track."
            })
            delay(180)
        }
        return ToolResult(Outcome.UNKNOWN,"Media request dispatched, but expected playback change was not confirmed. No repeat.")
    }
}
