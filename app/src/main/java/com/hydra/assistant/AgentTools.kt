package com.hydra.assistant

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.ContactsContract
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ToolResult(val success:Boolean,val message:String)
object AgentTools {
    private fun dispatch(ctx:Context,intent:Intent):Boolean = HydraAssistantService.launchInstalled(ctx,intent)
    private fun phoneNumber(raw:String):String? {
        val cleaned=raw.replace(Regex("[ ()-]"),"")
        return cleaned.takeIf{it.matches(Regex("^\\+?[0-9]{3,15}$"))}
    }
    private suspend fun resolveNumber(ctx:Context,target:String):Pair<String?,String> {
        phoneNumber(target)?.let{return it to ""}
        if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED)
            return null to "Grant optional contact access in HYDRA, or provide a phone number."
        return withContext(Dispatchers.IO){
            val matches=linkedSetOf<String>()
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" = ? COLLATE NOCASE",arrayOf(target),null)?.use{cursor->
                while(cursor.moveToNext()&&matches.size<2)phoneNumber(cursor.getString(0).orEmpty())?.let{matches.add(it)}
            }
            when(matches.size){1->matches.first() to "";0->null to "No exact contact found for $target.";else->null to "Multiple numbers match $target. Provide the exact number."}
        }
    }
    suspend fun run(ctx:Context,s:AgentStep):ToolResult {
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return ToolResult(false,"Unlock your phone first.")
        return try {
            when(s.tool){
                "volume_up","volume_down"->{
                    val a=ctx.getSystemService(AudioManager::class.java)?:return ToolResult(false,"Volume unavailable.")
                    val before=a.getStreamVolume(AudioManager.STREAM_MUSIC)
                    a.adjustStreamVolume(AudioManager.STREAM_MUSIC,if(s.tool=="volume_up")AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,0)
                    val after=a.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val max=a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val ok=if(s.tool=="volume_up")after>before||before==max else after<before||before==0
                    ToolResult(ok,"Media volume checked: $before → $after of $max.")
                }
                "torch_on","torch_off"->{
                    val result=NativeActions.run(ctx,s.tool)
                    val accepted=result=="Flashlight enabled."||result=="Flashlight disabled."
                    ToolResult(accepted,if(accepted)"Flashlight change accepted by Android; physical light not verified." else result)
                }
                "battery","time","date"->{
                    val msg=LocalRequests.answer(ctx,when(s.tool){"battery"->"battery level";"time"->"what time is it";else->"what is the date"})
                    ToolResult(!msg.contains("unavailable",true),msg)
                }
                "open_app"->{
                    val msg=AppLauncher.open(ctx,s.target)
                    ToolResult(msg.startsWith("Opening "),if(msg.startsWith("Opening "))"$msg Launch request dispatched; foreground not independently verified." else msg)
                }
                "youtube_search"->{
                    val url=Uri.Builder().scheme("https").authority("www.youtube.com").path("results").appendQueryParameter("search_query",s.target).build()
                    val specific=Intent(Intent.ACTION_VIEW,url).setPackage("com.google.android.youtube")
                    val ok=dispatch(ctx,specific)||dispatch(ctx,Intent(Intent.ACTION_VIEW,url))
                    ToolResult(ok,if(ok)"YouTube search requested for ${s.target}. Choose the correct result to play." else "No app could open YouTube search.")
                }
                "web_search"->{
                    val url=Uri.Builder().scheme("https").authority("www.google.com").path("search").appendQueryParameter("q",s.target).build()
                    val ok=dispatch(ctx,Intent(Intent.ACTION_VIEW,url))
                    ToolResult(ok,if(ok)"Web search requested." else "No browser available.")
                }
                "sms_draft","dial"->{
                    val (number,error)=resolveNumber(ctx,s.target)
                    if(number==null)return ToolResult(false,error)
                    val intent=if(s.tool=="sms_draft")Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",number,null)).putExtra("sms_body",s.text)
                        else Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null))
                    val ok=dispatch(ctx,intent)
                    ToolResult(ok,if(!ok)"No compatible app." else if(s.tool=="sms_draft")"SMS draft requested. Verify the recipient and message, then tap Send yourself." else "Dialer requested. Verify the number and tap Call yourself.")
                }
                "media_next","media_pause","media_resume"->{
                    val a=ctx.getSystemService(AudioManager::class.java)?:return ToolResult(false,"Media controls unavailable.")
                    val code=when(s.tool){"media_next"->KeyEvent.KEYCODE_MEDIA_NEXT;"media_pause"->KeyEvent.KEYCODE_MEDIA_PAUSE;else->KeyEvent.KEYCODE_MEDIA_PLAY}
                    a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code));a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
                    ToolResult(true,"Media command dispatched. Player response is not verified.")
                }
                "internet_settings","hotspot_settings"->{
                    val kind=if(s.tool=="internet_settings")"internet" else "hotspot"
                    val ok=dispatch(ctx,DeviceControls.settingsIntent(kind)) || dispatch(ctx,Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS))
                    ToolResult(ok,if(ok)"Android settings requested. Change the switch manually." else "Settings unavailable.")
                }
                "lock"->{
                    val msg=DeviceControls.lock(ctx)
                    ToolResult(msg.contains("lock requested"),msg)
                }
                else->ToolResult(false,"Unsupported action.")
            }
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){ToolResult(false,"Android action failed: ${e.javaClass.simpleName}")}
    }
}
