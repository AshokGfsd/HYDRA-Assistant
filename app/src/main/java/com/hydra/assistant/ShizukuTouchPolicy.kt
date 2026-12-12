package com.hydra.assistant

/**
 * Explicit, user-confirmed touch requests only: calculator keys and a few labelled YouTube controls.
 * No arbitrary coordinates, shell commands, typing or AI-generated plans.
 */
object ShizukuTouchPolicy {
    const val MAX_KEYS=12
    const val UNSUPPORTED="Through Shizuku, HYDRA can tap Calculator keys (for example: press 7 plus 8 equals, up to 12 keys) and the YouTube Search, Play, Pause, Next video and Previous video buttons. Scrolling and typing are not supported yet."

    /** Calculator apps HYDRA may tap. Keys are matched by a known resource ID or an exact on-screen label. */
    val calculators=linkedMapOf(
        "com.google.android.calculator" to "Google Calculator",
        "com.android.calculator2" to "Calculator",
        "com.sec.android.app.popupcalculator" to "Samsung Calculator",
        "com.miui.calculator" to "Xiaomi Calculator",
        "com.coloros.calculator" to "Oppo/Realme Calculator",
        "com.oneplus.calculator" to "OnePlus Calculator",
        "com.android.bbkcalculator" to "vivo Calculator"
    )
    val packages:Set<String> =calculators.keys.toSet()
    val youtubePackages=setOf("com.google.android.youtube")
    fun appName(pkg:String)=calculators[pkg]?:if(pkg in youtubePackages)"YouTube" else pkg

    val allKeys=listOf("0","1","2","3","4","5","6","7","8","9","+","−","×","÷","=",".","clear")
    private val validKeys=allKeys.toSet()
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
    /** Labels some calculators show or announce, which people rarely say. */
    private val screenLabels=mapOf(
        "addition" to "+","subtraction" to "−","multiplication" to "×","division" to "÷",
        "equal sign" to "=","decimal" to ".","decimal separator" to "."
    )
    private val symbols=mapOf("-" to "−","–" to "−","*" to "×","x" to "×","/" to "÷","ac" to "clear","c" to "clear")

    fun key(raw:String):String? {
        val value=SmartTouchPolicy.key(raw).removePrefix("the ").removeSuffix(" key").removeSuffix(" button").trim()
        val normalized=spokenKeys[value]?:screenLabels[value]?:symbols[value]?:value
        return normalized.takeIf{it in validKeys}
    }
    fun keyName(key:String)=if(key=="clear")"Clear" else key

    fun focus(raw:String,allowed:Set<String> =packages):String? =foregroundPackage(raw)?.takeIf{it in allowed}
    /** Package of the focused window from `dumpsys window windows`, unfiltered. */
    fun foregroundPackage(raw:String):String? {
        val line=raw.lineSequence().firstOrNull{it.trimStart().startsWith("mCurrentFocus=")}?:return null
        return Regex("""\bu\d+\s+([a-zA-Z0-9_.]+)/""").find(line)?.groupValues?.get(1)
    }
    /** Google/AOSP and Xiaomi resource IDs first, then exact labels (Samsung and others expose text or descriptions). */
    fun nodeKey(text:String,description:String,resource:String):String? {
        val suffix=resource.substringAfterLast('/')
        val id=when{
            Regex("digit_[0-9]").matches(suffix)->suffix.last().toString()
            Regex("btn_[0-9]_s").matches(suffix)->suffix[4].toString()
            suffix=="op_add"||suffix=="btn_plus_s"->"+"
            suffix=="op_sub"||suffix=="btn_minus_s"->"−"
            suffix=="op_mul"||suffix=="btn_mul_s"->"×"
            suffix=="op_div"||suffix=="btn_div_s"->"÷"
            suffix=="eq"||suffix=="btn_equal_s"->"="
            suffix=="dec_point"||suffix=="btn_dot_s"->"."
            suffix=="clr"||suffix=="btn_c_s"->"clear"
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

    // ---- What the person asked for ----
    sealed interface Plan
    data class CalculatorPlan(val keys:List<String>):Plan
    data class YouTubePlan(val label:String):Plan
    data class Confirmation(val title:String,val body:String,val button:String)

    private val calculatorEntry=Regex("(?i)^(?:type|enter|calculate|compute|press|tap|click) (.{1,160}?) (?:in|on|using) (?:the )?calculator$")
    /** Parses an explicit touch request. Questions such as "what is 7 plus 8" are not touch requests. */
    fun plan(raw:String):Plan?{
        val text=raw.trim().removeSuffix("?").removeSuffix("!").removeSuffix(".").trim()
        if(text.isBlank()||text.length>240||text.any{it.isISOControl()}||text.contains("[unk]",true))return null
        calculatorEntry.matchEntire(text)?.let{match->return parseKeys(match.groupValues[1])?.let(::CalculatorPlan)}
        val request=SmartTouchPolicy.parse(text)?:return null
        if(request.kind!=SmartTouchPolicy.Kind.CLICK)return null
        youtubeLabel(request.target)?.let{return YouTubePlan(it)}
        return parseKeys(request.target)?.let(::CalculatorPlan)
    }
    /** Rebuilds a plan from the confirmation screen's extras, validating everything again. */
    fun fromExtras(app:String?,keys:Array<String>?,label:String?):Plan?=when(app){
        "calculator"->keys?.toList()?.takeIf{list->list.size in 1..MAX_KEYS&&list.all{it in validKeys}}?.let(::CalculatorPlan)
        "youtube"->label?.takeIf{it in youtube}?.let(::YouTubePlan)
        else->null
    }
    fun describe(plan:Plan):String=when(plan){
        is CalculatorPlan->if(plan.keys.size==1)"calculator tap on ${keyName(plan.keys[0])}" else "${plan.keys.size} calculator taps: ${plan.keys.joinToString(" "){keyName(it)}}"
        is YouTubePlan->"YouTube tap on ${youtubeTitle(plan.label)}"
    }
    fun confirmation(plan:Plan):Confirmation=when(plan){
        is CalculatorPlan->if(plan.keys.size==1)Confirmation(
            "Confirm calculator tap",
            "Tap ${keyName(plan.keys[0])} once in the Calculator app that is already open. HYDRA checks the display after the tap and sends nothing if the app or key can't be verified.",
            "Confirm tap"
        ) else Confirmation(
            "Confirm calculator taps",
            "Tap these ${plan.keys.size} keys in order in the Calculator app that is already open:\n\n${plan.keys.joinToString("   "){keyName(it)}}\n\nHYDRA checks the display after every tap and stops at the first key it can't verify. It takes about 2 seconds per key. To stop early, leave Calculator or use Stop HYDRA.",
            "Confirm ${plan.keys.size} taps"
        )
        is YouTubePlan->Confirmation(
            "Confirm YouTube tap",
            "Tap ${youtubeTitle(plan.label)} once in the YouTube app that is already open. HYDRA sends nothing unless it finds exactly one ${youtubeTitle(plan.label)} button.",
            "Confirm tap"
        )
    }

    // ---- Calculator key sequences ----
    private val units=mapOf("one" to 1,"two" to 2,"three" to 3,"four" to 4,"five" to 5,"six" to 6,"seven" to 7,"eight" to 8,"nine" to 9)
    private val teens=mapOf("ten" to 10,"eleven" to 11,"twelve" to 12,"thirteen" to 13,"fourteen" to 14,"fifteen" to 15,"sixteen" to 16,"seventeen" to 17,"eighteen" to 18,"nineteen" to 19)
    private val tens=mapOf("twenty" to 20,"thirty" to 30,"forty" to 40,"fifty" to 50,"sixty" to 60,"seventy" to 70,"eighty" to 80,"ninety" to 90)
    private val pairs=mapOf("multiplied by" to "×","divided by" to "÷","equal to" to "=","decimal point" to ".","all clear" to "clear")
    private val fillers=setOf("the","key","keys","button","buttons","then")

    /** "12 plus twenty five equals" -> 1 2 + 2 5 =. Any word HYDRA doesn't know rejects the whole request. */
    fun parseKeys(raw:String):List<String>?{
        val text=SmartTouchPolicy.key(raw)
            .replace(Regex("(?<=\\d),(?=\\d{3}(\\D|$))"),"")
            .replace(Regex("(?<=[a-z])-(?=[a-z])")," ")
            .replace(Regex("(?<=\\d)\\s*x\\s*(?=\\d)")," × ")
            .replace(Regex("[,;:!?]")," ")
            .replace(Regex("[+\\-−–*×/÷=.]")){" ${it.value} "}
        val tokens=text.split(Regex("\\s+")).filter{it.isNotEmpty()}
        if(tokens.isEmpty())return null
        val out=mutableListOf<String>()
        val number=SpokenNumber(out)
        var i=0
        while(i<tokens.size){
            val token=tokens[i]
            val pair=tokens.getOrNull(i+1)?.let{pairs["$token $it"]}
            when{
                pair!=null->{number.flush();out+=pair;i++}
                token.all(Char::isDigit)->{number.flush();token.forEach{out+=it.toString()}}
                token=="zero"->{number.flush();out+="0"}
                token in units->number.unit(units.getValue(token))
                token in teens->number.teen(teens.getValue(token))
                token in tens->number.tens(tens.getValue(token))
                token=="hundred"->if(!number.hundred())return null
                token=="thousand"->if(!number.thousand())return null
                token=="and"->if(!number.joiner())return null
                token in fillers->number.flush()
                else->{val k=key(token)?:return null;number.flush();out+=k}
            }
            if(out.size>MAX_KEYS)return null
            i++
        }
        number.flush()
        return out.takeIf{list->list.size in 1..MAX_KEYS&&list.all{it in validKeys}}
    }

    /** English number words up to 999,999. Adjacent numbers are typed one after another, as spoken. */
    private class SpokenNumber(private val out:MutableList<String>){
        private var total=0
        private var current=0
        private var last=NONE
        fun flush(){
            if(last!=NONE)(total+current).toString().forEach{out+=it.toString()}
            total=0;current=0;last=NONE
        }
        private fun begin(value:Int,kind:Int){flush();current=value;last=kind}
        private fun open()=last==HUNDRED||last==THOUSAND
        fun unit(value:Int){if(last==TENS||open()){current+=value;last=UNIT}else begin(value,UNIT)}
        fun teen(value:Int){if(open()){current+=value;last=TEEN}else begin(value,TEEN)}
        fun tens(value:Int){if(open()){current+=value;last=TENS}else begin(value,TENS)}
        fun hundred():Boolean=when{
            last==NONE->{current=100;last=HUNDRED;true}
            last in UNIT..TENS&&current in 1..99->{current*=100;last=HUNDRED;true}
            else->false
        }
        fun thousand():Boolean=when{
            last==NONE->{total=1000;current=0;last=THOUSAND;true}
            last!=THOUSAND&&total==0&&current in 1..999->{total=current*1000;current=0;last=THOUSAND;true}
            else->false
        }
        /** "and" only inside a number: "one hundred and five". */
        fun joiner()=open()
        companion object{const val NONE=0;const val UNIT=1;const val TEEN=2;const val TENS=3;const val HUNDRED=4;const val THOUSAND=5}
    }

    // ---- YouTube controls ----
    private data class Control(val title:String,val screen:Set<String>,val opposite:String?=null)
    private val youtube=linkedMapOf(
        "search" to Control("Search",setOf("search")),
        "play" to Control("Play",setOf("play","play video"),"pause"),
        "pause" to Control("Pause",setOf("pause","pause video"),"play"),
        "next video" to Control("Next video",setOf("next video")),
        "previous video" to Control("Previous video",setOf("previous video"))
    )
    private val youtubeAliases=mapOf("next" to "next video","previous" to "previous video","play video" to "play","pause video" to "pause")
    val youtubeControls:List<String> get()=youtube.keys.toList()
    /** Phrases the offline decoder should hear for YouTube. */
    val youtubeSpoken=listOf("search","play","pause","next video","previous video")
    fun youtubeLabel(raw:String):String?{
        val label=SmartTouchPolicy.label(raw)
        return (youtubeAliases[label]?:label).takeIf{it in youtube}
    }
    fun youtubeTitle(label:String)=youtube[label]?.title.orEmpty()
    fun youtubeScreenLabels(label:String)=youtube[label]?.screen.orEmpty()
    fun youtubeOpposite(label:String)=youtube[label]?.opposite
}
