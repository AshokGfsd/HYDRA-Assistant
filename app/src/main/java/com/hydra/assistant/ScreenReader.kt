package com.hydra.assistant

import android.app.KeyguardManager
import android.app.assist.AssistStructure
import android.content.Context
import android.view.View
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Explicit user-requested local assistant structure. Never transmit or retain raw screen data. */
object ScreenReader {
    private var waiting:CompletableDeferred<String>?=null
    fun isRequest(text:String):Boolean=CommandParser.normalize(text) in setOf("what is on my screen","what's on my screen","read my screen","explain my screen","screen la enna iruku","திரையில் என்ன இருக்கிறது")
    fun cancel(){waiting?.cancel();waiting=null}
    fun requested()=waiting?.isActive==true
    suspend fun read(ctx:Context):String{
        if(!ctx.getSharedPreferences("hydra",0).getBoolean("assist_screen",false))return "Enable on-demand screen text inspection in HYDRA settings first."
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone first."
        cancel()
        val request=CompletableDeferred<String>();waiting=request
        try{
            if(!HydraAssistantService.requestScreen())return "Select HYDRA as default assistant first."
            return withTimeoutOrNull(3500){request.await()} ?: "Android did not provide a fresh screen structure. Try the system assistant gesture on a supported app."
        }finally{if(waiting===request)waiting=null;request.cancel()}
    }
    fun receive(ctx:Context,structure:AssistStructure?){
        val request=waiting?:return
        if(!request.isActive||!ctx.getSharedPreferences("hydra",0).getBoolean("assist_screen",false))return
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==true){request.complete("Screen is locked.");return}
        val response=runCatching{
            if(structure==null||structure.windowNodeCount==0)return@runCatching "Android did not share screen text. Protected screens are not readable."
            val pkg=structure.activityComponent?.packageName.orEmpty()
            if(pkg==ctx.packageName||pkg.isBlank())return@runCatching "No other app screen was available."
            if(listOf("bank","wallet","authenticator","password","payment","phonepe","google.android.apps.nbu.paisa").any{pkg.contains(it,true)})return@runCatching "Screen inspection is disabled for this sensitive app."
            // Only explicitly selected, non-editable view labels. Ignore passwords and input fields.
            val labels=linkedSetOf<String>()
            var visited=0
            fun visit(n:AssistStructure.ViewNode,depth:Int){
                if(depth>24||visited++>=350||labels.size>=10||n.visibility!=View.VISIBLE)return
                val type=n.className.orEmpty()
                val input=n.inputType
                if(type.contains("EditText",true)||input!=0||n.isAssistBlocked)return
                for(value in listOf(n.text,n.contentDescription)){
                    val text=value?.toString()?.trim().orEmpty()
                    if(text.isNotBlank()&&text.length<=120&&!text.any{it.isISOControl()}&&!Regex("\\b[0-9]{4,}\\b").containsMatchIn(text))labels.add(text)
                    if(labels.size>=10)break
                }
                for(i in 0 until n.childCount){if(labels.size>=10||visited>=350)break;visit(n.getChildAt(i),depth+1)}
            }
            for(i in 0 until minOf(structure.windowNodeCount,3))visit(structure.getWindowNodeAt(i).rootViewNode,0)
            val app=runCatching{ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg,0)).toString()}.getOrDefault(pkg)
            if(labels.isEmpty())"Current app appears to be $app. No readable view labels were provided." else "$app. Android provided these view labels: ${labels.joinToString("; ").take(700)}. This is not a pixel-level screen analysis."
        }.getOrDefault("Screen text is unavailable.")
        request.complete(response)
    }
}
