package com.hydra.assistant

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** Original launcher core renderer with a narrow, local-only bridge. Native agent remains authoritative. */
class LauncherAgentOverlay(
    private val ctx:Context,
    private val onSpeak:()->Unit,
    private val onCommand:(String)->Unit,
    private val onSettings:()->Unit,
    private val onNetwork:(String)->Unit,
    private val onClose:()->Unit,
    private val onStop:()->Unit
):FrameLayout(ctx){
    private val handler=Handler(Looper.getMainLooper())
    private val asset="file:///android_asset/launcher-agent.html"
    private var web:WebView?=null
    private var fallback:HydraGlassOverlay?=null
    private var shown=false
    private var ready=false
    private var disposed=false
    private var current=AssistantState()
    private var aiConfigured=false
    private var lastRender=0L
    private var pendingRender=false
    private val renderTask=Runnable{pendingRender=false;sendState()}
    private val timeout=Runnable{if(shown&&!ready&&!disposed)useFallback()}
    init{
        StudioAppearance.initialize(ctx)
        setBackgroundColor(Color.TRANSPARENT)
        try{
            val view=WebView(ctx)
            web=view
            view.setBackgroundColor(Color.TRANSPARENT)
            view.isVerticalScrollBarEnabled=false
            view.isHorizontalScrollBarEnabled=false
            view.settings.apply{
                javaScriptEnabled=true
                domStorageEnabled=false
                allowFileAccess=false
                allowContentAccess=false
                allowFileAccessFromFileURLs=false
                allowUniversalAccessFromFileURLs=false
                blockNetworkLoads=true
                javaScriptCanOpenWindowsAutomatically=false
                setSupportMultipleWindows(false)
                mediaPlaybackRequiresUserGesture=true
            }
            view.webViewClient=object:WebViewClient(){
                override fun shouldOverrideUrlLoading(v:WebView,r:WebResourceRequest)=r.url.toString()!=asset
                override fun shouldInterceptRequest(v:WebView,r:WebResourceRequest):WebResourceResponse?=
                    if(r.url.toString()==asset)null else WebResourceResponse("text/plain","UTF-8",ByteArrayInputStream(ByteArray(0)))
                override fun onRenderProcessGone(v:WebView,detail:RenderProcessGoneDetail):Boolean{useFallback();return true}
            }
            view.addJavascriptInterface(Bridge(),"HydraOverlay")
            addView(view,LayoutParams(-1,-1))
            view.loadUrl(asset)
        }catch(_:Exception){useFallback()}
    }
    private fun eval(code:String){if(ready&&!disposed)runCatching{web?.evaluateJavascript(code,null)}}
    private fun useFallback(){
        if(disposed||fallback!=null)return
        ready=false;handler.removeCallbacks(timeout)
        web?.let{removeView(it);runCatching{it.removeJavascriptInterface("HydraOverlay");it.destroy()}}
        web=null
        fallback=HydraGlassOverlay(ctx,onSpeak,onCommand,onSettings,onNetwork,onClose,onStop).also{
            addView(it,LayoutParams(-1,-1));it.render(current);it.active(shown)
        }
    }
    private inner class Bridge {
        @JavascriptInterface fun action(action:String,value:String){
            if(value.length>1200)return
            handler.post {
                if(disposed||web==null)return@post
                if(action=="ready"){ready=true;handler.removeCallbacks(timeout);if(shown){eval("window.hydraVisible(true)");sendState()};return@post}
                if(!shown||!ready)return@post
                val state=State.flow.value
                val prefs=StudioAppearance.flow.value
                when(action){
                    "theme"->{val t=when(value){"neural"->StudioTheme.NEURAL;"blue"->StudioTheme.AZURE;"red"->StudioTheme.CRIMSON;else->return@post};StudioAppearance.set(ctx,prefs.copy(theme=t));sendState()}
                    "coreColorNext"->{StudioAppearance.cycleColor(ctx);sendState()}
                    "voice"->{StudioAppearance.set(ctx,prefs.copy(voice=value=="true"));sendState()}
                    "motion"->{StudioAppearance.set(ctx,prefs.copy(reduceMotion=value=="true"));sendState()}
                    "speak"->if(state.phase in setOf(HydraPhase.IDLE,HydraPhase.LISTENING,HydraPhase.SPEAKING))onSpeak()
                    "command"->if(state.phase==HydraPhase.IDLE&&state.pendingAction.isBlank()&&value.isNotBlank())onCommand(value.trim())
                    "confirm"->if(state.phase==HydraPhase.IDLE&&state.pendingAction.isNotBlank())onCommand("confirm action")
                    "cancel"->if(state.phase==HydraPhase.IDLE&&state.pendingAction.isNotBlank())onCommand("cancel action")
                    "network"->if(state.phase==HydraPhase.IDLE&&state.settingsRequest.isNotBlank())onNetwork(state.settingsRequest)
                    "settings"->onSettings()
                    "close"->onClose()
                    "stop"->onStop()
                }
            }
        }
    }
    fun active(value:Boolean){
        shown=value
        fallback?.active(value)
        if(value){
            aiConfigured=AiConfig.load(ctx).let{it.enabled&&it.valid()}
            web?.onResume()
            eval("window.hydraVisible(true)")
            if(!ready&&web!=null){handler.removeCallbacks(timeout);handler.postDelayed(timeout,6000)}
            sendState()
        }else{
            handler.removeCallbacks(timeout);handler.removeCallbacks(renderTask);pendingRender=false
            eval("window.hydraVisible(false)")
            web?.onPause()
            current=AssistantState()
        }
    }
    fun render(state:AssistantState){
        current=state
        fallback?.render(state)
        if(!shown||!ready||disposed)return
        if(!pendingRender){
            val remaining=(33L-(SystemClock.elapsedRealtime()-lastRender)).coerceAtLeast(0)
            pendingRender=true;handler.postDelayed(renderTask,remaining)
        }
    }
    private fun sendState(){
        if(!shown||!ready||disposed)return
        lastRender=SystemClock.elapsedRealtime()
        val s=current;val p=StudioAppearance.flow.value;val phase=s.phase
        val status=(if(s.speechTest)"TEST · " else "")+when(phase){
            HydraPhase.IDLE->if(s.ready)"CORE ONLINE · STANDBY" else "CORE · STANDBY"
            HydraPhase.LISTENING->if(s.followUp)"FOLLOW-UP · ${s.turnsLeft} LEFT" else "VOICE INPUT ACTIVE"
            HydraPhase.THINKING->"UNDERSTANDING REQUEST"
            HydraPhase.PROCESSING->"EXECUTING PLAN"
            HydraPhase.SPEAKING->"VOICE RESPONSE"
        }
        val headline=when(phase){
            HydraPhase.IDLE->s.response.ifBlank{if(s.listening&&!s.ready)"Starting voice engine…" else "What’s on your mind?"}
            HydraPhase.LISTENING->"I'm listening…"
            HydraPhase.THINKING->"One moment…"
            HydraPhase.PROCESSING->"Working on it…"
            HydraPhase.SPEAKING->s.response.ifBlank{"Here’s what I can do."}
        }
        val detail=when(phase){
            HydraPhase.LISTENING->s.liveText.ifBlank{s.status}
            HydraPhase.THINKING->s.heard.take(160)
            HydraPhase.PROCESSING->if(s.execution.active)s.execution.receipts.joinToString("\n"){"${it.index}. ${it.tool.replace('_',' ')} · ${it.outcome.title}"}else s.heard.take(160)
            else->s.voiceError.ifBlank{s.speechError.ifBlank{s.sessionError.ifBlank{if(s.pendingAction.isNotBlank())"Review the complete plan before confirming." else s.heard.takeIf{it.isNotBlank()}?.let{"Heard: $it"}?:"Anything you need, just say the word."}}}
        }
        val footer=when(phase){HydraPhase.IDLE->"TAP TO SPEAK";HydraPhase.LISTENING->"TAP TO END LISTENING";HydraPhase.SPEAKING->"TAP TO INTERRUPT";else->"PLEASE REVIEW RESPONSE"}
        val pending=s.pendingAction.isNotBlank()&&phase==HydraPhase.IDLE
        val plan=if(s.planSteps.isEmpty())s.pendingAction else s.planSteps.mapIndexed{i,v->"${i+1}. $v"}.joinToString("\n")
        val data=JSONObject().put("phase",phase.name.lowercase(java.util.Locale.ROOT)).put("status",status).put("headline",headline)
            .put("detail",detail).put("footer",footer).put("mic",footer).put("busy",phase==HydraPhase.THINKING||phase==HydraPhase.PROCESSING)
            .put("pending",pending).put("plan",if(pending)plan else "").put("network",phase==HydraPhase.IDLE&&s.settingsRequest.isNotBlank())
            .put("theme",when(p.theme){StudioTheme.NEURAL->"neural";StudioTheme.AZURE->"blue";StudioTheme.CRIMSON->"red"})
            .put("motion",p.reduceMotion).put("voice",p.voice).put("glow",p.glow)
            .put("coreColor",p.coreColor.name).put("coreRgb",p.coreColor.rgb).put("coreHue",p.coreColor.hue)
            .put("level",s.micLevel.coerceIn(0f,1f).toDouble()).put("bands",JSONArray(s.bands.map{it.coerceIn(0f,1f).toDouble()}))
            .put("ready",s.ready).put("ai",aiConfigured)
        eval("window.hydraRender(${data})")
    }
    fun dispose(){
        disposed=true;shown=false;handler.removeCallbacksAndMessages(null)
        fallback?.active(false)
        web?.let{removeView(it);runCatching{it.removeJavascriptInterface("HydraOverlay");it.destroy()}}
        web=null;fallback=null
    }
}
