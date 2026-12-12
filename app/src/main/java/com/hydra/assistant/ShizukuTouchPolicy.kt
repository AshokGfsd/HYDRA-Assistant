package com.hydra.assistant

/** Only explicit calculator keys. No arbitrary coordinates, shell commands or generated plans. */
object ShizukuTouchPolicy {
    val packages=setOf("com.google.android.calculator","com.android.calculator2")
    private val keys=setOf("0","1","2","3","4","5","6","7","8","9","+","−","×","÷","=",".","clear")
    /** Spoken forms. Vosk and many speech providers return number words, not digits. */
    val spokenKeys=linkedMapOf(
        "zero" to "0","one" to "1","two" to "2","three" to "3","four" to "4",
        "five" to "5","six" to "6","seven" to "7","eight" to "8","nine" to "9",
        "plus" to "+","add" to "+","minus" to "−","subtract" to "−",
        "times" to "×","into" to "×","multiply" to "×","multiplied by" to "×",
        "divide" to "÷","divided by" to "÷",
        "equals" to "=","equal" to "=","equal to" to "=",
        "point" to ".","dot" to ".","decimal point" to ".",
        "clear" to "clear","all clear" to "clear"
    )
    fun key(raw:String):String? {
        val value=SmartTouchPolicy.key(raw).removePrefix("the ").removeSuffix(" key").removeSuffix(" button").trim()
        val normalized=spokenKeys[value]?:when(value){"-"->"−";"*","x"->"×";"/"->"÷";"ac","c"->"clear";else->value}
        return normalized.takeIf{it in keys}
    }
    fun focus(raw:String):String? {
        val line=raw.lineSequence().firstOrNull{it.trimStart().startsWith("mCurrentFocus=")}?:return null
        return Regex("""\bu\d+\s+([a-zA-Z0-9_.]+)/""").find(line)?.groupValues?.get(1)?.takeIf{it in packages}
    }
    fun nodeKey(text:String,description:String,resource:String):String? {
        val suffix=resource.substringAfterLast('/')
        val id=when{
            Regex("digit_[0-9]").matches(suffix)->suffix.last().toString()
            suffix=="op_add"->"+"
            suffix=="op_sub"->"−"
            suffix=="op_mul"->"×"
            suffix=="op_div"->"÷"
            suffix=="eq"->"="
            suffix=="dec_point"->"."
            suffix=="clr"->"clear"
            else->null
        }
        return id?:key(description)?:key(text)
    }
    fun center(bounds:String):Pair<Int,Int>?{
        val match=Regex("""\[(\d{1,5}),(\d{1,5})\]\[(\d{1,5}),(\d{1,5})\]""").matchEntire(bounds)?:return null
        val (l,t,r,b)=match.groupValues.drop(1).map{it.toInt()}
        if(l>=r||t>=b||r>10000||b>10000)return null
        return (l+(r-l)/2) to (t+(b-t)/2)
    }
}
