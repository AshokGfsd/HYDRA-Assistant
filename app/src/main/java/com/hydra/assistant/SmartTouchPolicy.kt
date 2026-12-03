package com.hydra.assistant

import java.util.Locale

/** Only direct user instructions, never generated plans, untrusted screen text or background events. */
object SmartTouchPolicy {
    enum class Kind { CLICK, SCROLL_FORWARD, SCROLL_BACKWARD, SEARCH_TEXT }
    data class Request(val kind:Kind,val target:String="")
    val supportedApps=linkedMapOf("com.google.android.youtube" to "YouTube","com.google.android.calculator" to "Google Calculator","com.android.calculator2" to "Calculator")
    private val clickLabels=setOf("search","search icon","play","pause","next","previous","next video","previous video","back","close","clear","delete last digit","equals","plus","minus","multiply","divide","decimal point","0","1","2","3","4","5","6","7","8","9","=","+","−","×","÷",".")
    fun key(raw:String)=raw.trim().lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
    fun label(raw:String):String=when(val s=key(raw)){
        "search icon","search button","தேடல்","தேடு"->"search"
        "play icon","play button","இயக்கு"->"play"
        "pause icon","pause button"->"pause"
        "back button"->"back"
        else->s
    }
    fun allowedLabel(raw:String)=label(raw) in clickLabels
    fun parse(raw:String):Request?{
        val text=raw.trim().removeSuffix("?").removeSuffix(".").trim()
        if(text.isBlank()||text.length>240||text.any{it.isISOControl()}||text.contains("[unk]",true))return null
        val k=key(text)
        if(k in setOf("scroll down","scroll down pannu","keela scroll pannu","swipe up","swipe up pannu","கீழே ஸ்க்ரோல் பண்ணு"))return Request(Kind.SCROLL_FORWARD)
        if(k in setOf("scroll up","scroll up pannu","mela scroll pannu","swipe down","swipe down pannu","மேலே ஸ்க்ரோல் பண்ணு"))return Request(Kind.SCROLL_BACKWARD)
        val typing=Regex("(?i)^(?:type|enter) (.{1,120}) (?:in|into) (?:the )?search (?:box|field)$").matchEntire(text)
        if(typing!=null)return Request(Kind.SEARCH_TEXT,typing.groupValues[1].trim())
        val click=Regex("(?i)^(?:click|tap|press) (?:the )?(.{1,80})$").matchEntire(text)
            ?:Regex("(?i)^(.{1,80}?)\\s+(?:icon\\s+)?(?:ah\\s+|a\\s+)?(?:click|tap)\\s+(?:pannu|pannunga)$").matchEntire(text)
            ?:Regex("^(.{1,80}?)\\s+(?:கிளிக்|டேப்)\\s+பண்ணு$").matchEntire(text)
        if(click!=null)return Request(Kind.CLICK,label(click.groupValues[1].trim().removeSuffix("-ah").removeSuffix("-a").trim()))
        return null
    }
    fun safeSearchText(raw:String)=raw.isNotBlank()&&raw.length<=120&&!raw.any{it.isISOControl()}&&
        !Regex("(?i)(password|passcode|otp|pin code|recovery phrase|verification code|\\b[0-9]{4,}\\b|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,})").containsMatchIn(raw)
    fun sensitiveLabel(raw:String)=Regex("(?i)(password|passcode|otp|verification code|payment|credit card|security code|sign in|log in|login|checkout|purchase|buy now|recovery phrase|enter pin)").containsMatchIn(raw)
}
