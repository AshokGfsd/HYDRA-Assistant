package com.hydra.assistant

import java.util.Locale

data class ScreenElement(val label:String,val role:String,val enabled:Boolean,val checked:Boolean?=null,val clickable:Boolean=false)
object InteractionPolicy {
    val tools=setOf("app_search","map_search","app_settings","share_draft","calendar_draft")
    fun validate(step:AgentStep):String?=when(step.tool){
        "app_search"->if(step.target.isBlank()||step.text.isBlank()||step.target.length>64)"Provide an exact app name and search terms." else null
        "map_search","app_settings","calendar_draft"->if(step.target.isBlank()||step.text.isNotEmpty())"Provide one target only." else null
        "share_draft"->if(step.target.isNotEmpty()||step.text.isBlank())"Provide the exact text to share." else null
        else->"Unsupported interaction."
    }
    fun safeLabel(raw:String):String?{
        val value=raw.trim().replace(Regex("\\s+")," ")
        if(value.isBlank()||value.length>100||raw.any{it.isISOControl()&&it!='\n'&&it!='\t'})return null
        // Conservative filtering; not a guarantee of anonymization.
        if(Regex("\\b[0-9]{4,}\\b|[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}|(?i:password|passcode|one.time.password|otp|pin code|verification code|recovery phrase)").containsMatchIn(value))return null
        return value
    }
    private fun key(s:String)=s.lowercase(Locale.ROOT).trim().replace(Regex("\\s+")," ")
    fun matching(elements:List<ScreenElement>,query:String):List<ScreenElement>{
        val q=key(query)
        if(q.isBlank()||q.length>80)return emptyList()
        val exact=elements.filter{key(it.label)==q}
        if(exact.isNotEmpty())return exact
        return elements.filter{key(it.label).contains(q)}
    }
    fun describe(e:ScreenElement):String = buildString{
        append(e.label);append(" (");append(e.role)
        if(!e.enabled)append(", disabled")
        if(e.checked!=null)append(if(e.checked)", checked" else ", unchecked")
        append(")")
    }
}
