package com.hydra.assistant

data class AgentStep(val tool: String, val target: String = "", val text: String = "")
data class AgentPlan(val reply: String, val steps: List<AgentStep>)
object AgentPolicy {
    private val basic = setOf("volume_up","volume_down","torch_on","torch_off","battery","time","date")
    private val terminal = setOf("open_app","youtube_search","web_search","sms_draft","whatsapp_draft","dial","media_next","media_previous","media_pause","media_resume","internet_settings","hotspot_settings","lock")
    fun validate(steps:List<AgentStep>): String? {
        if(steps.size>4)return "A plan may contain at most four steps."
        for((i,s) in steps.withIndex()){
            if(s.tool !in basic && s.tool !in terminal && s.tool !in InteractionPolicy.tools)return "Unsupported tool."
            if(s.target.length>120 || s.text.length>500 || s.target.any{it.isISOControl()} || s.text.any{it.isISOControl() && it!='\n'})return "Invalid action arguments."
            if((s.tool in terminal || s.tool in InteractionPolicy.tools) && i!=steps.lastIndex)return "Opening an app, media control, settings, dialing or locking must be the final step in this version."
            if(s.tool in InteractionPolicy.tools){InteractionPolicy.validate(s)?.let{return it};continue}
            when(s.tool){
                "open_app","youtube_search","web_search","dial" -> if(s.target.isBlank() || s.text.isNotEmpty())return "Missing or invalid target."
                "sms_draft","whatsapp_draft" -> if(s.target.isBlank() || s.text.isBlank())return "A recipient and exact message are required."
                else -> if(s.target.isNotEmpty()||s.text.isNotEmpty())return "Unexpected arguments."
            }
        }
        return null
    }
    fun label(s:AgentStep):String=when(s.tool){
        "open_app"->"Open ${s.target}"
        "app_search"->"Search ${s.target} for ${s.text}"
        "map_search"->"Find ${s.target} on a map"
        "app_settings"->"Open settings for ${s.target} (manual changes)"
        "share_draft"->"Share draft: ${s.text} (choose destination manually)"
        "calendar_draft"->"Calendar draft: ${s.target} (set date/time and save manually)"
        "youtube_search"->"Search YouTube for ${s.target} (select/play manually)"
        "web_search"->"Search web for ${s.target}"
        "sms_draft"->"Draft SMS to ${s.target}: ${s.text}"
        "whatsapp_draft"->"Draft WhatsApp message to ${s.target}: ${s.text} (send manually)"
        "dial"->"Open dialer for ${s.target}"
        "media_next"->"Request next media track"
        "media_previous"->"Request previous media track"
        "media_pause"->"Request media pause"
        "media_resume"->"Request media resume"
        "internet_settings"->"Open Internet settings for manual change"
        "hotspot_settings"->"Open hotspot settings for manual change"
        "lock"->"Lock phone"
        "torch_on"->"Enable flashlight"
        "torch_off"->"Disable flashlight"
        "volume_up"->"Increase media volume"
        "volume_down"->"Decrease media volume"
        "battery"->"Read battery"
        "time"->"Read time"
        "date"->"Read date"
        else->"Unsupported action"
    }
}
