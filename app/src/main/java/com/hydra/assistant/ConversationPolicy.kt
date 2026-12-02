package com.hydra.assistant

/** Pure session policy, monotonic clock injected by the foreground voice service. */
enum class WakePhrase(val title:String,val variants:List<String>){
    BOTH("Hey Hydra or Hey Assistant",listOf("hey hydra","hey high draw","hey hydro","hey assistant")),
    HYDRA("Hey Hydra",listOf("hey hydra","hey high draw","hey hydro")),
    ASSISTANT("Hey Assistant",listOf("hey assistant"))
}
enum class WakeDecoder(val title:String,val description:String){
    FOCUSED("Focused wake","Small offline phrase grammar. Recommended first."),
    FLEXIBLE("Flexible wake","Full English Vosk decoder; more CPU, exact final wake phrase still required.")
}
object WakePolicy{
    fun matches(text:String,phrase:WakePhrase)=CommandParser.normalize(text) in phrase.variants
    fun accept(text:String,phrase:WakePhrase,confidence:Float?)=matches(text,phrase)&&(confidence==null||confidence>=.35f)
}
class ConversationWindow(private val maxTurns:Int=4,private val maxMs:Long=60000L){
    private var deadline=0L
    private var remaining=0
    fun start(now:Long){deadline=now+maxMs;remaining=maxTurns}
    fun end(){deadline=0L;remaining=0}
    fun active(now:Long)=remaining>0&&now<deadline
    fun consume(now:Long):Boolean{if(!active(now))return false;remaining--;return true}
    fun remaining(now:Long)=if(active(now))remaining else 0
    fun timeLeft(now:Long)=(deadline-now).coerceIn(0L,maxMs)
    fun canFollow(now:Long,enabled:Boolean,visible:Boolean,unlocked:Boolean,pending:Boolean)=enabled&&visible&&unlocked&&!pending&&active(now)
}
