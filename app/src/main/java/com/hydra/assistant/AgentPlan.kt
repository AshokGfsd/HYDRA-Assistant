package com.hydra.assistant

data class AgentStep(val tool: String, val target: String = "", val text: String = "")
data class AgentPlan(val reply: String, val steps: List<AgentStep>)
object AgentPolicy {
    /** Validates an AI plan against the action registry. The model never gets a tool that is not registered. */
    fun validate(steps:List<AgentStep>): String? {
        if(steps.size>ActionRegistry.MAX_STEPS)return "A plan may contain at most ${ActionRegistry.MAX_STEPS} steps."
        for((i,s) in steps.withIndex()){
            val spec=ActionRegistry.spec(s.tool)?:return "Unsupported tool."
            if(s.target.length>120 || s.text.length>500 || s.target.any{it.isISOControl()} || s.text.any{it.isISOControl() && it!='\n'})return "Invalid action arguments."
            val next=steps.getOrNull(i+1)
            when(spec.position){
                Position.LAST->if(next!=null)return "Opening an app, media control, settings, drafts, dialing or locking must be the final step."
                Position.LAUNCH->if(next!=null&&next.tool !in ActionRegistry.screenTools)return "After opening an app, only on-screen steps may follow."
                Position.ANY->{}
            }
            if(s.tool in InteractionPolicy.tools){InteractionPolicy.validate(s)?.let{return it};continue}
            when(spec.args){
                Args.NONE->if(s.target.isNotEmpty()||s.text.isNotEmpty())return "Unexpected arguments."
                Args.TARGET->if(s.target.isBlank()||s.text.isNotEmpty())return "Missing or invalid target."
                Args.TARGET_AND_TEXT->if(s.target.isBlank()||s.text.isBlank())return "A recipient and exact message are required."
                Args.TEXT->if(s.target.isNotEmpty()||s.text.isBlank())return "Provide the exact text."
                Args.TARGET_OPTIONAL_TEXT->{}
            }
            when(s.tool){
                "screen_scroll"->if(s.target !in setOf("up","down","left","right"))return "Scroll direction must be up, down, left or right."
                "screen_type"->if(s.text.isBlank()||s.text.length>100)return "Provide the exact text to type (up to 100 characters)."
            }
        }
        return null
    }
    fun label(s:AgentStep):String=ActionRegistry.label(s)
}
