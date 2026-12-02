package com.hydra.assistant

import android.app.KeyguardManager
import android.app.assist.AssistStructure
import android.content.Context
import android.view.View
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Fresh on-demand UI tree. No persistent snapshot, network upload, or simulated taps. */
object ScreenReader {
    private data class Request(val result:CompletableDeferred<String>,val controlsOnly:Boolean,val find:String?)
    private var waiting:Request?=null
    fun isRequest(text:String):Boolean=CommandParser.normalize(text) in setOf("what is on my screen","what's on my screen","read my screen","explain my screen","screen la enna iruku","திரையில் என்ன இருக்கிறது")
    fun isControlsRequest(text:String):Boolean=CommandParser.normalize(text) in setOf("list screen controls","what buttons are on my screen","show screen controls")
    fun findTarget(text:String):String?{
        val match=Regex("(?i)^(?:find|locate) (.{1,80}) on (?:my |the )?screen[.!?]?$").matchEntire(text.trim())?:return null
        return match.groupValues[1].trim().takeIf{it.isNotBlank()&&!it.contains("[unk]")&&!it.any{c->c.isISOControl()}}
    }
    fun cancel(){waiting?.result?.cancel();waiting=null}
    fun requested()=waiting?.result?.isActive==true
    suspend fun read(ctx:Context,controlsOnly:Boolean=false,find:String?=null):String{
        if(!ctx.getSharedPreferences("hydra",0).getBoolean("assist_screen",false))return "Enable on-demand screen text inspection in HYDRA settings first."
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone first."
        cancel()
        val request=Request(CompletableDeferred(),controlsOnly,find);waiting=request
        try{
            if(!HydraAssistantService.requestScreen())return "Select HYDRA as default assistant first."
            return withTimeoutOrNull(3500){request.result.await()} ?: "Android did not provide a fresh screen structure. Try the system assistant gesture on a supported app."
        }finally{if(waiting===request)waiting=null;request.result.cancel()}
    }
    fun receive(ctx:Context,structure:AssistStructure?){
        val request=waiting?:return
        if(!request.result.isActive||!ctx.getSharedPreferences("hydra",0).getBoolean("assist_screen",false))return
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true){request.result.complete("Screen is locked.");return}
        val response=runCatching{
            if(structure==null||structure.windowNodeCount==0)return@runCatching "Android did not share screen text. Protected screens are not readable."
            val pkg=structure.activityComponent?.packageName.orEmpty()
            if(pkg==ctx.packageName||pkg.isBlank())return@runCatching "No other app screen was available."
            if(listOf("bank","wallet","authenticator","password","payment","phonepe","google.android.apps.nbu.paisa").any{pkg.contains(it,true)})return@runCatching "Screen inspection is disabled for this sensitive app."
            val elements=mutableListOf<ScreenElement>()
            var visited=0
            fun visit(n:AssistStructure.ViewNode,depth:Int){
                if(depth>24||visited++>=350||elements.size>=80||n.visibility!=View.VISIBLE||n.isAssistBlocked)return
                val type=n.className.orEmpty()
                if(type.contains("EditText",true)||n.inputType!=0)return
                val role=when{
                    n.isCheckable->"toggle"
                    type.contains("Button",true)->"button"
                    n.isClickable->"clickable"
                    type.contains("Image",true)->"image"
                    else->"text"
                }
                val label=listOf(n.contentDescription,n.text).firstNotNullOfOrNull{InteractionPolicy.safeLabel(it?.toString().orEmpty())}
                if(label!=null&&n.width>0&&n.height>0){
                    elements+=ScreenElement(label,role,n.isEnabled,if(n.isCheckable)n.isChecked else null,n.isClickable||n.isCheckable||role=="button")
                }
                for(i in 0 until n.childCount){if(elements.size>=80||visited>=350)break;visit(n.getChildAt(i),depth+1)}
            }
            for(i in 0 until minOf(structure.windowNodeCount,3))visit(structure.getWindowNodeAt(i).rootViewNode,0)
            val app=runCatching{ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg,0)).toString().take(80)}.getOrDefault(pkg)
            when{
                request.find!=null->{
                    val matches=InteractionPolicy.matching(elements,request.find)
                    when(matches.size){
                        0->"$app. No matching visible label in the supplied UI structure. It may not expose this control."
                        1->"$app. Found: ${InteractionPolicy.describe(matches.first())}. Tap it yourself if appropriate."
                        else->"$app. Found ${matches.size} matching nodes. ${matches.take(5).joinToString("; "){InteractionPolicy.describe(it)}}. Multiple matches; choose manually."
                    }
                }
                request.controlsOnly->{
                    val controls=elements.filter{it.clickable}.take(12)
                    if(controls.isEmpty())"$app. No labeled controls were exposed." else "$app. Reported controls: ${controls.joinToString("; "){InteractionPolicy.describe(it)}.take(800)}. Android UI structure only; not a live interaction."
                }
                else->if(elements.isEmpty())"Current app appears to be $app. No readable view labels were provided." else "$app. Android provided: ${elements.distinctBy{it.label}.take(10).joinToString("; "){InteractionPolicy.describe(it)}.take(700)}. This is not pixel-level screen analysis."
            }
        }.getOrDefault("Screen text is unavailable.")
        request.result.complete(response)
    }
}
