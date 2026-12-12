package com.hydra.assistant

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraCharacteristics
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    private fun fail(message:String)=ToolResult(Outcome.FAILED,message)
    private fun dispatchResult(ok:Boolean,message:String,error:String,manual:Boolean=false)=
        if(ok)ToolResult(if(manual)Outcome.MANUAL else Outcome.DISPATCHED,message)else fail(error)
    private fun whatsappPackages(ctx:Context):List<String> = listOf("com.whatsapp","com.whatsapp.w4b").filter{pkg->runCatching{ctx.packageManager.getApplicationInfo(pkg,0)}.isSuccess}
    private fun cameraId(manager:CameraManager):String?=manager.cameraIdList.firstOrNull{manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE)==true}
    suspend fun preflight(ctx:Context,s:AgentStep):String?{
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone first."
        return try{
            if(s.tool in InteractionPolicy.tools)return AppInteraction.preflight(ctx,s)
            if(s.tool in ActionRegistry.screenTools)return if(ShizukuTouch.ready())null else "On-screen steps need Shizuku. Open Agent and authorize it, then ask again."
            when(s.tool){
                "volume_up","volume_down"->if(ctx.getSystemService(AudioManager::class.java)==null)"Audio controls unavailable." else null
                "torch_on","torch_off"->{
                    val camera=ctx.getSystemService(CameraManager::class.java)
                    if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)"Grant flashlight permission first."
                    else if(camera==null||cameraId(camera)==null)"No available flashlight."
                    else null
                }
                "open_app"->AppLauncher.resolve(ctx,s.target).error
                "media_next","media_previous","media_pause","media_resume"->MediaAccess.preflight(ctx,s.tool)
                "sms_draft","whatsapp_draft","dial"->{val (number,error)=resolveNumber(ctx,s.target);if(number==null)error else if(s.tool=="whatsapp_draft"&&MediaPolicy.internationalNumber(number)==null)"Use the full international phone number, including + and country code." else if(s.tool=="whatsapp_draft"&&whatsappPackages(ctx).isEmpty())"WhatsApp is not installed." else if(s.tool=="whatsapp_draft"&&whatsappPackages(ctx).size>1)"Both WhatsApp editions are installed. Choose the correct app manually." else null}
                "lock"->if(!DeviceControls.adminActive(ctx))"Enable screen lock admin first." else null
                else->null
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){"Preflight failed: ${e.javaClass.simpleName}"}
    }
    private suspend fun torch(ctx:Context,on:Boolean):ToolResult {
        val camera=ctx.getSystemService(CameraManager::class.java)?:return fail("Flashlight unavailable.")
        val id=cameraId(camera)?:return fail("No flashlight found.")
        if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return fail("Grant flashlight permission first.")
        val observed=CompletableDeferred<Boolean>()
        val callback=object:CameraManager.TorchCallback(){
            override fun onTorchModeChanged(cameraId:String,enabled:Boolean){if(cameraId==id&&enabled==on)observed.complete(true)}
            override fun onTorchModeUnavailable(cameraId:String){ /* Do not claim state if hardware is busy. */ }
        }
        // Issue the mutation only once; register afterwards to read the current reported state.
        camera.setTorchMode(id,on)
        return try{
            camera.registerTorchCallback(callback,Handler(Looper.getMainLooper()))
            if(withTimeoutOrNull(1800){observed.await()}==true)ToolResult(Outcome.VERIFIED,"Android reports flashlight ${if(on)"on" else "off"}.")
            else ToolResult(Outcome.UNKNOWN,"Flashlight request sent, but Android did not confirm its state. Check manually.")
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){
            ToolResult(Outcome.UNKNOWN,"Flashlight request sent; state observation failed. Check manually.")
        }finally{runCatching{camera.unregisterTorchCallback(callback)}}
    }
    private fun toolResult(r:TouchResult)=ToolResult(when(r.outcome){
        TouchOutcome.VERIFIED->Outcome.VERIFIED;TouchOutcome.DISPATCHED->Outcome.DISPATCHED;TouchOutcome.FAILED->Outcome.FAILED
        TouchOutcome.STOPPED->Outcome.SKIPPED;TouchOutcome.AMBIGUOUS->Outcome.MANUAL
    },r.message)
    private val screenActions=mapOf("screen_tap" to "tap","screen_scroll" to "scroll","screen_type" to "type","screen_back" to "back","screen_home" to "home","play_result" to "play_result")
    /** With Shizuku, a launch is verified by checking the app actually came to the front. */
    private suspend fun verifyLaunch(ctx:Context,pkg:String?,dispatched:ToolResult):ToolResult{
        if(pkg.isNullOrBlank()||!ShizukuTouch.ready())return dispatched
        val r=ShizukuTouch.screen(ctx,"observe_app",pkg,"")
        return if(r.outcome==TouchOutcome.VERIFIED)ToolResult(Outcome.VERIFIED,dispatched.message.substringBefore(" Foreground")+" It is in front.") else ToolResult(Outcome.UNKNOWN,"Launch requested, but the app was not seen in front. No further steps run.")
    }
    suspend fun run(ctx:Context,s:AgentStep):ToolResult {
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return fail("Unlock your phone first.")
        return try {
            if(s.tool in InteractionPolicy.tools)return AppInteraction.run(ctx,s)
            screenActions[s.tool]?.let{action->return toolResult(ShizukuTouch.screen(ctx,action,s.target,s.text))}
            when(s.tool){
                "volume_up","volume_down"->{
                    val a=ctx.getSystemService(AudioManager::class.java)?:return fail("Volume unavailable.")
                    val before=a.getStreamVolume(AudioManager.STREAM_MUSIC)
                    a.adjustStreamVolume(AudioManager.STREAM_MUSIC,if(s.tool=="volume_up")AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,0)
                    val max=a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    var after=a.getStreamVolume(AudioManager.STREAM_MUSIC)
                    fun verified()=if(s.tool=="volume_up")after>before||(before==max&&after==max) else after<before||(before==0&&after==0)
                    repeat(4){if(!verified()){delay(100);after=a.getStreamVolume(AudioManager.STREAM_MUSIC)}}
                    if(verified())ToolResult(Outcome.VERIFIED,"Media volume checked: $before → $after of $max.")
                    else ToolResult(Outcome.UNKNOWN,"Volume request sent, but expected change not observed. Current level $after of $max. No repeat.")
                }
                "torch_on","torch_off"->torch(ctx,s.tool=="torch_on")
                "battery","time","date"->{
                    val msg=LocalRequests.answer(ctx,when(s.tool){"battery"->"battery level";"time"->"what time is it";else->"what is the date"})
                    ToolResult(if(msg.contains("unavailable",true))Outcome.FAILED else Outcome.VERIFIED,msg)
                }
                "open_app"->{
                    val resolved=AppLauncher.resolve(ctx,s.target)
                    val msg=AppLauncher.open(ctx,s.target)
                    if(msg.startsWith("Opening "))verifyLaunch(ctx,resolved.intent?.`package`?:resolved.intent?.component?.packageName,ToolResult(Outcome.DISPATCHED,"$msg Foreground not independently verified.")) else fail(msg)
                }
                "youtube_search"->{
                    val url=Uri.Builder().scheme("https").authority("www.youtube.com").path("results").appendQueryParameter("search_query",s.target).build()
                    val specific=Intent(Intent.ACTION_VIEW,url).setPackage("com.google.android.youtube")
                    val app=dispatch(ctx,specific)
                    val ok=app||dispatch(ctx,Intent(Intent.ACTION_VIEW,url))
                    val sent=dispatchResult(ok,"YouTube search requested. Choose the correct result to play.","No app could open YouTube search.",true)
                    if(app&&ShizukuTouch.ready())verifyLaunch(ctx,"com.google.android.youtube",ToolResult(Outcome.DISPATCHED,"YouTube search for “${s.target}” opened.")) else sent
                }
                "web_search"->{
                    val url=Uri.Builder().scheme("https").authority("www.google.com").path("search").appendQueryParameter("q",s.target).build()
                    val ok=dispatch(ctx,Intent(Intent.ACTION_VIEW,url))
                    dispatchResult(ok,"Web search requested; page not verified.","No browser available.")
                }
                "whatsapp_draft"->{
                    val (number,error)=resolveNumber(ctx,s.target)
                    if(number==null)return fail(error)
                    val international=MediaPolicy.internationalNumber(number)?:return fail("Use full international phone number including + and country code.")
                    val pkg=whatsappPackages(ctx).singleOrNull()?:return fail("Choose one installed WhatsApp edition manually.")
                    val url=Uri.Builder().scheme("https").authority("wa.me").appendPath(international).appendQueryParameter("text",s.text).build()
                    val ok=dispatch(ctx,Intent(Intent.ACTION_VIEW,url).setPackage(pkg))
                    dispatchResult(ok,"WhatsApp chat requested. Verify recipient and draft, then tap Send yourself.","WhatsApp did not accept the chat link.",true)
                }
                "sms_draft","dial"->{
                    val (number,error)=resolveNumber(ctx,s.target)
                    if(number==null)return fail(error)
                    val intent=if(s.tool=="sms_draft")Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",number,null)).putExtra("sms_body",s.text)
                        else Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null))
                    val ok=dispatch(ctx,intent)
                    dispatchResult(ok,if(s.tool=="sms_draft")"SMS draft requested. Verify the recipient and message, then tap Send yourself." else "Dialer requested. Verify the number and tap Call yourself.","No compatible app.",true)
                }
                "media_next","media_previous","media_pause","media_resume"->MediaAccess.control(ctx,s.tool)
                "internet_settings","hotspot_settings"->{
                    val kind=if(s.tool=="internet_settings")"internet" else "hotspot"
                    val ok=dispatch(ctx,DeviceControls.settingsIntent(kind)) || dispatch(ctx,Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS))
                    dispatchResult(ok,"Android settings requested. Change the switch manually.","Settings unavailable.",true)
                }
                "lock"->{
                    val msg=DeviceControls.lock(ctx)
                    if(!msg.contains("lock requested"))fail(msg) else {
                        val keyguard=ctx.getSystemService(KeyguardManager::class.java)
                        var locked=keyguard?.isKeyguardLocked==true
                        repeat(4){if(!locked){delay(100);locked=keyguard?.isKeyguardLocked==true}}
                        if(locked)ToolResult(Outcome.VERIFIED,"Android reports the screen locked.") else ToolResult(Outcome.DISPATCHED,"Lock requested; locked state not observed.")
                    }
                }
                else->fail("Unsupported action.")
            }
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){ToolResult(if(s.tool in setOf("battery","time","date"))Outcome.FAILED else Outcome.UNKNOWN,"Android action interrupted: ${e.javaClass.simpleName}. Check device before retrying.")}
    }
}
