package com.hydra.assistant

enum class Tone{IDLE,ACTIVE,ATTENTION,SUCCESS,ERROR}
data class TaskStatus(val label:String,val detail:String,val tone:Tone)

/** Plain-language state for the app and overlay, derived only from real assistant state. No simulated progress. */
object AgentStatus {
    /** What the assistant is doing right now (top bar, core caption, overlay). */
    fun assistant(s:AssistantState):TaskStatus{
        task(s)?.takeIf{s.execution.active||s.planSteps.isNotEmpty()}?.let{return it}
        return when(s.phase){
            HydraPhase.LISTENING->TaskStatus("Listening",s.liveText.ifBlank{"Speak now"},Tone.ACTIVE)
            HydraPhase.THINKING->if(s.status.contains("plan",true))TaskStatus("Planning","Preparing the steps",Tone.ACTIVE) else TaskStatus("Understanding","Working out what you asked",Tone.ACTIVE)
            HydraPhase.PROCESSING->TaskStatus("Working",s.status,Tone.ACTIVE)
            HydraPhase.SPEAKING->TaskStatus("Speaking","",Tone.ACTIVE)
            HydraPhase.IDLE->when{
                s.suspended->TaskStatus("Microphone paused","Resumes when the screen is on",Tone.IDLE)
                s.listening&&s.ready->TaskStatus("Ready","Say “Hey Hydra”",Tone.SUCCESS)
                s.listening->TaskStatus("Starting","Preparing the microphone",Tone.ACTIVE)
                else->TaskStatus("Standby","Wake word is off",Tone.IDLE)
            }
        }
    }
    /** The current or last task, or null when there is none. */
    fun task(s:AssistantState):TaskStatus?{
        val r=s.execution
        val total=r.receipts.size
        if(r.active){
            val running=r.receipts.firstOrNull{it.outcome==Outcome.RUNNING}
            val done=r.receipts.count{it.outcome !in setOf(Outcome.READY,Outcome.RUNNING)}
            return if(running!=null)TaskStatus("Executing","Step ${running.index} of $total",Tone.ACTIVE)
            else TaskStatus("Verifying","$done of $total steps checked",Tone.ACTIVE)
        }
        if(s.planSteps.isNotEmpty())return TaskStatus("Waiting for approval","${s.planSteps.size} step${if(s.planSteps.size==1)"" else "s"} to review",Tone.ATTENTION)
        if(total==0)return null
        val outcomes=r.receipts.map{it.outcome}
        return when{
            outcomes.any{it==Outcome.FAILED||it==Outcome.UNKNOWN}->TaskStatus("Failed","Stopped at step ${r.receipts.first{it.outcome==Outcome.FAILED||it.outcome==Outcome.UNKNOWN}.index} of $total",Tone.ERROR)
            outcomes.any{it==Outcome.MANUAL}->TaskStatus("Your turn","Finish the last step in the app",Tone.ATTENTION)
            outcomes.all{it==Outcome.VERIFIED}->TaskStatus("Completed","All $total steps verified",Tone.SUCCESS)
            outcomes.any{it==Outcome.SKIPPED}->TaskStatus("Stopped","${outcomes.count{it==Outcome.VERIFIED||it==Outcome.DISPATCHED}} of $total steps ran",Tone.ATTENTION)
            else->TaskStatus("Completed","Sent; not every step could be verified",Tone.ATTENTION)
        }
    }
    /** Status line shared by the app and both assistant overlays. */
    fun overline(s:AssistantState):String=(if(s.speechTest)"TEST · " else "")+
        if(s.phase==HydraPhase.LISTENING&&s.followUp)"FOLLOW-UP · ${s.turnsLeft} LEFT" else assistant(s).label.uppercase()
    fun tone(o:Outcome)=when(o){
        Outcome.VERIFIED->Tone.SUCCESS
        Outcome.FAILED,Outcome.UNKNOWN->Tone.ERROR
        Outcome.RUNNING->Tone.ACTIVE
        Outcome.MANUAL,Outcome.DISPATCHED->Tone.ATTENTION
        else->Tone.IDLE
    }
}
