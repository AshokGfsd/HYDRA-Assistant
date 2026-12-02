package com.hydra.assistant

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Resolve only launcher activities installed on this Android profile. No broad package permission. */
object AppLauncher {
    private val known = mapOf(
        "youtube" to "com.google.android.youtube", "youtubestudio" to "com.google.android.apps.youtube.creator",
        "whatsapp" to "com.whatsapp", "instagram" to "com.instagram.android", "telegram" to "org.telegram.messenger",
        "chrome" to "com.android.chrome", "gmail" to "com.google.android.gm", "maps" to "com.google.android.apps.maps",
        "spotify" to "com.spotify.music", "vlc" to "org.videolan.vlc", "soundcloud" to "com.soundcloud.android",
        "googlepay" to "com.google.android.apps.nbu.paisa.user", "phonepe" to "com.phonepe.app", "chatgpt" to "com.openai.chatgpt"
    )
    data class Resolution(val intent:Intent?=null,val label:String="",val error:String?=null)
    fun resolve(context:Context,name:String):Resolution {
        if(context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return Resolution(error="Unlock your phone first.")
        val key=AppRequests.key(name)
        if(key.isBlank()) return Resolution(error="Say the name of an installed app.")
        val pm=context.packageManager
        val apps=pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
        val exact=apps.filter { AppRequests.key(it.loadLabel(pm).toString())==key || AppRequests.key(it.activityInfo.applicationInfo.loadLabel(pm).toString())==key }
        val preferred=known[key]?.let { pkg -> apps.filter { it.activityInfo.packageName==pkg } }.orEmpty()
        val candidates=(if(preferred.isNotEmpty())preferred else exact).distinctBy{it.activityInfo.packageName}
        if(candidates.isEmpty()) return Resolution(error="I could not find an installed app named $name. Try its exact launcher name.")
        if(candidates.size>1) return Resolution(error="More than one installed app matches $name. Open the app manually.")
        val item=candidates.first()
        val info=item.activityInfo
        if(info.packageName==context.packageName) return Resolution(error="HYDRA is already available here.")
        val intent=pm.getLaunchIntentForPackage(info.packageName)
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName(info.packageName,info.name))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val label=item.loadLabel(pm).toString()
        return Resolution(intent,label)
    }
    fun open(context:Context,name:String):String {
        val resolved=resolve(context,name)
        val intent=resolved.intent?:return resolved.error?:"No launch target."
        return if(HydraAssistantService.launchInstalled(context,intent)) "Opening ${resolved.label}." else "Android could not launch ${resolved.label}. Try opening it manually."
    }
}
