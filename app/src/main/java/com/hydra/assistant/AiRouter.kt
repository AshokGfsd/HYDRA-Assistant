package com.hydra.assistant

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.update

object AiRouter {
    private var pending:AgentPlan?=null
    private var expires=0L
    private var recentContext=""
    private var contextTime=0L
    private var executing=false
    private var executionJob:Job?=null
    private val contextTargets=setOf("open_app","youtube_search","play_result","screen_tap","web_search","map_search","app_search")
    fun clear(){pending=null;expires=0;State.flow.update{it.copy(pendingAction="",planSteps=emptyList())}}
    fun clearContext(){recentContext="";contextTime=0}
    fun resetConversation(){executionJob?.cancel();clear();clearContext()}
    suspend fun query(context:Context,kind:String):String=when(kind){
        "cancel action"->{executionJob?.cancel();ShizukuTouch.cancel();clear();"Cancelled. Check the execution report for any action already dispatched."}
        "confirm action"->{
            val plan=pending?.takeIf{SystemClock.elapsedRealtime()<expires}
            clear()
            if(plan==null)"No pending plan. Ask again." else execute(context,plan)
        }
        "media_now"->MediaAccess.nowPlaying(context)
        "notification_summary"->"Notification reading is not available. HYDRA no longer requests notification access."
        "media_next","media_previous","media_pause","media_resume"->if(executing)"Another plan is running." else execute(context,AgentPlan("",listOf(AgentStep(kind))))
        "open chess practice","chess practice"->ChessPractice.open(context)
        "what is on my screen"->ScreenReader.read(context)
        "list screen controls","what buttons are on my screen"->ScreenReader.read(context,controlsOnly=true)
        "scan screen","analyze screen","capture screen"->VisionCapture.request(context)
        else->LocalRequests.answer(context,kind)
    }
    private suspend fun execute(ctx:Context,plan:AgentPlan):String {
        AgentPolicy.validate(plan.steps)?.let{return it}
        if(ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone first."
        if(executing)return "An approved plan is already running."
        executing=true
        executionJob=currentCoroutineContext()[Job]
        State.flow.update{it.copy(phase=HydraPhase.PROCESSING)}
        return try{
            ExecutionEngine.run(plan.steps,{AgentTools.preflight(ctx,it)},{AgentTools.run(ctx,it)},{report->
                // Store only tool names, statuses and attempt counts; no contact names, screen text or message bodies.
                State.flow.update{it.copy(execution=report.copy(summary=""),status=if(report.active)report.summary else "Execution report ready")}
                if(!report.active){
                    report.receipts.forEach{receipt->State.log("Step ${receipt.index}: ${receipt.tool} · ${receipt.outcome.title} · ${receipt.attempts} attempt(s)")}
                    report.receipts.lastOrNull{it.outcome in setOf(Outcome.VERIFIED,Outcome.DISPATCHED,Outcome.MANUAL)}?.let{
                        // Media/app names help follow-ups ("play the next one"); message bodies and contacts are never kept.
                        val step=plan.steps.getOrNull(it.index-1)
                        val target=if(step!=null&&step.tool in contextTargets)step.target.take(60) else ""
                        recentContext="Most recent tool: ${it.tool}${if(target.isNotBlank())" ($target)" else ""}; outcome: ${it.outcome.title}."
                        contextTime=SystemClock.elapsedRealtime()
                    }
                }
            })
        }finally{executionJob=null;executing=false}
    }
    suspend fun ask(context:Context,text:String):String{
        if(executing)return "An approved plan is running. Wait or stop HYDRA."
        clear()
        val touchPlan=ShizukuTouchPolicy.plan(text)
        val touchRequest=SmartTouchPolicy.parse(text)
        if(touchPlan!=null||touchRequest!=null){
            val smartTouch=SmartTouchService.included(context)
            return when{
                touchPlan!=null&&(ShizukuTouch.ready()||!smartTouch||touchRequest==null)->ShizukuTouch.request(context,touchPlan)
                touchRequest!=null&&smartTouch->SmartTouchService.perform(context,touchRequest)
                else->ShizukuTouchPolicy.UNSUPPORTED
            }
        }
        if(CommandParser.normalize(text) in setOf("scan screen","analyze screen","capture screen","scan my screen","screen scan pannu","screen analyze pannu","திரையை ஸ்கேன் செய்"))return VisionCapture.request(context)
        val find=ScreenReader.findTarget(text)
        if(find!=null)return ScreenReader.read(context,find=find)
        if(ScreenReader.isControlsRequest(text))return ScreenReader.read(context,controlsOnly=true)
        if(ScreenReader.isRequest(text))return ScreenReader.read(context)
        AppRequests.target(text)?.let{return NativeActions.run(context,"app:$it")}
        val config=AiConfig.load(context)
        if(!config.enabled||!config.valid())return "AI is not configured. Enable Instabox AI."
        if(text.isBlank()||text.contains("[unk]"))return "I did not catch that. Try again."
        if(context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone before sending a request to AI."
        State.flow.update{it.copy(phase=HydraPhase.THINKING)}
        return try{
            val contextHint=recentContext.takeIf{SystemClock.elapsedRealtime()-contextTime<300000}.orEmpty()
            State.status("Understanding your request…")
            val route=AiClient.route(config,text,contextHint)
            if(route.mode!="action")return route.reply.ifBlank{"Could you say that another way?"}
            State.status("Preparing device action plan…")
            val plan=AiClient.plan(config,text,contextHint,ShizukuTouch.ready())
            AgentPolicy.validate(plan.steps)?.let{return it}
            if(plan.steps.isEmpty())plan.reply.ifBlank{"Please clarify your request."}
            // Read-only and reversible plans run straight away; anything that acts inside apps or drafts a message is reviewed.
            else if(!ActionRegistry.needsReview(plan.steps))execute(context,plan)
            else{
                pending=plan;expires=SystemClock.elapsedRealtime()+60000
                val labels=plan.steps.map(AgentPolicy::label)
                State.flow.update{it.copy(pendingAction="Review ${labels.size} action(s)",planSteps=labels)}
                "Please review the ${labels.size} planned action(s). Tap Confirm or say confirm action."
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){
            "HYDRA could not process that request. Check the Instabox connection and update the gateway. No new action was taken."
        }
    }
}
