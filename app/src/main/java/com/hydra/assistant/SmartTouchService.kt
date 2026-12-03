package com.hydra.assistant

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Explicit single node action; no gesture injection, event logging, capture, network or autonomous execution. */
class SmartTouchService:AccessibilityService(){
    companion object{
        private var instance:SmartTouchService?=null
        fun included(ctx:Context)=runCatching{
            ctx.packageManager.getServiceInfo(ComponentName(ctx,SmartTouchService::class.java),0)
            true
        }.getOrDefault(false)
        fun connected()=instance!=null
        fun enabled(ctx:Context)=ctx.getSharedPreferences("hydra_touch",0).getBoolean("enabled",false)
        fun approved(ctx:Context)=ctx.getSharedPreferences("hydra_touch",0).getStringSet("packages",emptySet()).orEmpty().toSet()
        fun configure(ctx:Context,enabled:Boolean,apps:Set<String>){
            ctx.getSharedPreferences("hydra_touch",0).edit().putBoolean("enabled",enabled).putStringSet("packages",apps.intersect(SmartTouchPolicy.supportedApps.keys)).apply()
        }
        suspend fun perform(ctx:Context,request:SmartTouchPolicy.Request):String=withContext(Dispatchers.Main.immediate){
            if(!included(ctx))return@withContext "Smart Touch is available only in the optional Smart Touch build."
            if(!enabled(ctx))return@withContext "Enable Smart Touch in HYDRA Agent settings first."
            val service=instance?:return@withContext "Enable HYDRA Smart Touch in Android Accessibility settings."
            service.oneAction(request)
        }
    }
    override fun onServiceConnected(){super.onServiceConnected();instance=this}
    override fun onAccessibilityEvent(event:AccessibilityEvent?){/* Never read or retain event content. */}
    override fun onInterrupt(){ }
    override fun onDestroy(){if(instance===this)instance=null;super.onDestroy()}
    private fun oneAction(request:SmartTouchPolicy.Request):String{
        if(!enabled(this)||instance!==this)return "Smart Touch is disabled."
        if(getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false||getSystemService(PowerManager::class.java)?.isInteractive!=true)return "Unlock the phone first."
        if(request.kind==SmartTouchPolicy.Kind.CLICK&&!SmartTouchPolicy.allowedLabel(request.target))return "That control is not supported. Say an exact label such as Search, Play or Pause."
        if(request.kind==SmartTouchPolicy.Kind.SEARCH_TEXT&&!SmartTouchPolicy.safeSearchText(request.target))return "Only non-sensitive search text is supported."
        val appWindows=windows.filter{it.type==AccessibilityWindowInfo.TYPE_APPLICATION}
        val roots=appWindows.mapNotNull{it.root}
        if(roots.size!=1||appWindows.size!=1)return "Open one supported app full screen, then try again."
        val root=roots.single()
        val pkg=root.packageName?.toString().orEmpty()
        if(pkg !in SmartTouchPolicy.supportedApps||pkg !in approved(this))return "This app is not approved for Smart Touch. Select a supported app in HYDRA settings."
        val nodes=mutableListOf<AccessibilityNodeInfo>()
        var visited=0
        fun walk(node:AccessibilityNodeInfo,depth:Int){
            if(depth>28||visited++>=400)return
            if(!node.isVisibleToUser)return
            nodes+=node
            for(i in 0 until node.childCount){if(visited>=400)break;node.getChild(i)?.let{walk(it,depth+1)}}
        }
        walk(root,0)
        if(visited>=400)return "Screen is too complex for a reliable single action."
        if(nodes.any{it.isPassword||SmartTouchPolicy.sensitiveLabel(it.contentDescription?.toString().orEmpty())||SmartTouchPolicy.sensitiveLabel(it.text?.toString().orEmpty())})return "Smart Touch is unavailable on sensitive screens."
        fun supports(n:AccessibilityNodeInfo,id:Int)=n.actionList.any{it.id==id}
        val id=when(request.kind){
            SmartTouchPolicy.Kind.CLICK->AccessibilityNodeInfo.ACTION_CLICK
            SmartTouchPolicy.Kind.SCROLL_FORWARD->AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            SmartTouchPolicy.Kind.SCROLL_BACKWARD->AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            SmartTouchPolicy.Kind.SEARCH_TEXT->AccessibilityNodeInfo.ACTION_SET_TEXT
        }
        val matches=nodes.filter{n->
            n.isEnabled&&n.isVisibleToUser&&supports(n,id)&&when(request.kind){
                SmartTouchPolicy.Kind.CLICK->listOf(n.contentDescription,n.text).any{SmartTouchPolicy.label(it?.toString().orEmpty())==request.target}&&!n.isEditable
                SmartTouchPolicy.Kind.SCROLL_FORWARD,SmartTouchPolicy.Kind.SCROLL_BACKWARD->n.isScrollable
                SmartTouchPolicy.Kind.SEARCH_TEXT->n.isEditable&&n.isFocused&&listOf(n.hintText,n.contentDescription).any{SmartTouchPolicy.key(it?.toString().orEmpty()).contains("search")}
            }
        }
        if(matches.size!=1)return if(matches.isEmpty())"No unique supported control was found. Make sure the target is visible and labeled." else "Multiple matching controls. I will not guess. Choose the control manually."
        val node=matches.single()
        if(!node.refresh()||node.packageName?.toString()!=pkg||!node.isVisibleToUser||!node.isEnabled||node.isPassword||!supports(node,id))return "The screen changed. Ask again."
        if(request.kind==SmartTouchPolicy.Kind.CLICK&&!listOf(node.contentDescription,node.text).any{SmartTouchPolicy.label(it?.toString().orEmpty())==request.target})return "The control changed. Ask again."
        if(request.kind==SmartTouchPolicy.Kind.SEARCH_TEXT&&(!node.isFocused||!node.isEditable||!listOf(node.hintText,node.contentDescription).any{SmartTouchPolicy.key(it?.toString().orEmpty()).contains("search")}))return "The search field changed. Ask again."
        if(getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false||!enabled(this)||pkg !in approved(this))return "Action cancelled."
        val success=if(request.kind==SmartTouchPolicy.Kind.SEARCH_TEXT)node.performAction(id,Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,request.target)})else node.performAction(id)
        return if(success)"Android accepted the requested action. Check the app to confirm the result." else "The app did not accept the action. No retry was attempted."
    }
}
