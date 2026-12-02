package com.hydra.assistant

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update

object AiRouter {
    private var pending:AgentPlan?=null
    private var expires=0L
    private var recentContext=""
    private var contextTime=0L
    fun clear(){pending=null;expires=0;State.flow.update{it.copy(pendingAction="",planSteps=emptyList())}}
    fun clearContext(){recentContext="";contextTime=0}
    fun resetConversation(){clear();clearContext()}
    suspend fun query(context:Context,kind:String):String=when(kind){
        "cancel action"->{clear();"Cancelled."}
        "confirm action"->{
            val plan=pending?.takeIf{SystemClock.elapsedRealtime()<expires}
            clear()
            if(plan==null)"No pending plan. Ask again." else execute(context,plan)
        }
        "what is on my screen"->ScreenReader.read(context)
        "scan screen","analyze screen","capture screen"->VisionCapture.request(context)
        else->LocalRequests.answer(context,kind)
    }
    private suspend fun execute(ctx:Context,plan:AgentPlan):String {
        AgentPolicy.validate(plan.steps)?.let{return it}
        if(ctx.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone first."
        State.flow.update{it.copy(phase=HydraPhase.PROCESSING)}
        val results=mutableListOf<String>()
        for((index,step) in plan.steps.withIndex()){
            State.status("Step ${index+1}/${plan.steps.size}: ${step.tool}")
            val result=AgentTools.run(ctx,step)
            results+=result.message
            // Do not retain phone numbers, message text, screen contents or transcripts as agent context.
            State.log("Step ${index+1}: ${step.tool} · ${if(result.success)"accepted" else "failed"}")
            if(!result.success)break
            recentContext="Most recent completed tool request: ${step.tool}."
            contextTime=SystemClock.elapsedRealtime()
        }
        return results.joinToString(" ")
    }
    suspend fun ask(context:Context,text:String):String{
        clear()
        if(CommandParser.normalize(text) in setOf("scan screen","analyze screen","capture screen","scan my screen","screen scan pannu","screen analyze pannu","திரையை ஸ்கேன் செய்"))return VisionCapture.request(context)
        if(ScreenReader.isRequest(text))return ScreenReader.read(context)
        AppRequests.target(text)?.let{return NativeActions.run(context,"app:$it")}
        val config=AiConfig.load(context)
        if(!config.enabled||!config.valid())return "AI is not configured. Enable Instabox AI."
        if(text.isBlank()||text.contains("[unk]"))return "I did not catch that. Try again."
        if(context.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked==true)return "Unlock your phone before sending a request to AI."
        State.flow.update{it.copy(phase=HydraPhase.THINKING)}
        return try{
            val contextHint=recentContext.takeIf{SystemClock.elapsedRealtime()-contextTime<300000}.orEmpty()
            val plan=AiClient.plan(config,text,contextHint)
            AgentPolicy.validate(plan.steps)?.let{return it}
            if(plan.steps.isEmpty())plan.reply.ifBlank{"Please clarify your request."}
            else{
                pending=plan;expires=SystemClock.elapsedRealtime()+60000
                val labels=plan.steps.map(AgentPolicy::label)
                State.flow.update{it.copy(pendingAction="Review ${labels.size} action(s)",planSteps=labels)}
                "Please review the ${labels.size} planned action(s). Tap Confirm or say confirm action."
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){
            "Agent planning unavailable or the proposed plan was invalid. Update the Instabox gateway and try again."
        }
    }
}
