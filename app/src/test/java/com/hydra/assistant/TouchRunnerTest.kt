package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test

/** A pretend Calculator: taps on key bounds change the formula unless frozen. */
private class FakeCalculator(val pkg:String="com.google.android.calculator"):TouchDevice{
    var formula=""
    var focus:String?=pkg
    var frozen=false
    var cancelAfter=-1
    var loseFocusAfter=-1
    var unreadable=false
    var taps=0
    override var cancelled=false
    private val layout=linkedMapOf<String,String>().apply{
        ShizukuTouchPolicy.allKeys.forEachIndexed{i,k->put(k,"[${i*60},1000][${i*60+50},1100]")}
    }
    private fun id(k:String)=when(k){"+"->"op_add";"−"->"op_sub";"×"->"op_mul";"÷"->"op_div";"="->"eq";"."->"dec_point";"clear"->"clr";else->"digit_$k"}
    override fun focusedPackage(allowed:Set<String>)=focus?.takeIf{it in allowed}
    override fun readScreen(limits:DumpLimits):List<UiNode>?=if(unreadable)null else
        listOf(UiNode(pkg,text=formula,resource="$pkg:id/formula",className="android.widget.TextView"))+
        layout.map{(k,b)->UiNode(pkg,text=k,resource="$pkg:id/${id(k)}",className="android.widget.Button",bounds=b,clickable=true)}
    override fun tapAt(x:Int,y:Int):Boolean{
        val key=layout.entries.first{ShizukuTouchPolicy.center(it.value)==(x to y)}.key
        taps++
        if(!frozen)formula=if(key=="clear")"" else formula+key
        if(taps==cancelAfter)cancelled=true
        if(taps==loseFocusAfter)focus="com.android.systemui"
        return true
    }
    override fun sleep(ms:Long){}
}
private class FakeYouTube:TouchDevice{
    var playing=true
    var taps=0
    override val cancelled=false
    private val y="com.google.android.youtube"
    override fun focusedPackage(allowed:Set<String>)=y.takeIf{it in allowed}
    override fun readScreen(limits:DumpLimits)=listOf(
        UiNode(y,desc="Search",bounds="[900,50][1000,150]",clickable=true),
        UiNode(y,desc=if(playing)"Pause video" else "Play video",bounds="[490,500][590,600]",clickable=true))
    override fun tapAt(x:Int,y:Int):Boolean{taps++;if(x==540)playing=!playing;return true}
    override fun sleep(ms:Long){}
}

class TouchRunnerTest {
    @Test fun verifiedSequence(){
        val d=FakeCalculator()
        val r=TouchRunner.calculator(d,listOf("7","+","8","="))
        assertEquals(TouchOutcome.VERIFIED,r.outcome)
        assertEquals(4,r.done);assertEquals(4,d.taps)
        assertEquals("7+8=",r.display)
        assertTrue(r.message.contains("Calculator shows 7+8="))
    }
    @Test fun unchangedDisplayStopsTheRest(){
        val d=FakeCalculator().apply{frozen=true}
        val r=TouchRunner.calculator(d,listOf("7","+","8"))
        assertEquals(TouchOutcome.DISPATCHED,r.outcome)
        assertEquals(1,r.done);assertEquals(1,d.taps)
        assertTrue(r.message.contains("Stopped after 1 of 3 taps"))
    }
    @Test fun focusLossStops(){
        val d=FakeCalculator().apply{loseFocusAfter=2}
        val r=TouchRunner.calculator(d,listOf("1","2","3","4"))
        assertEquals(TouchOutcome.FAILED,r.outcome)
        assertTrue(r.message.contains("no longer in front"))
        assertEquals(2,r.done);assertEquals(2,d.taps)
    }
    @Test fun cancelStops(){
        val d=FakeCalculator().apply{cancelAfter=1}
        val r=TouchRunner.calculator(d,listOf("1","2","3"))
        assertEquals(TouchOutcome.STOPPED,r.outcome)
        assertEquals(1,r.done);assertEquals(1,d.taps)
    }
    @Test fun nothingSentWhenUnsafe(){
        assertEquals(0,FakeCalculator().apply{focus=null}.let{TouchRunner.calculator(it,listOf("7"));it.taps})
        assertEquals(0,FakeCalculator().apply{unreadable=true}.let{TouchRunner.calculator(it,listOf("7"));it.taps})
        val bad=FakeCalculator()
        assertEquals(TouchOutcome.FAILED,TouchRunner.calculator(bad,listOf("7; input tap 1 1")).outcome)
        assertEquals(TouchOutcome.FAILED,TouchRunner.calculator(bad,List(13){"1"}).outcome)
        assertEquals(0,bad.taps)
    }
    @Test fun youtubePauseIsVerified(){
        val d=FakeYouTube()
        val r=TouchRunner.youtube(d,"pause")
        assertEquals(TouchOutcome.VERIFIED,r.outcome);assertEquals(1,d.taps)
        assertEquals(TouchOutcome.FAILED,TouchRunner.youtube(d,"pause").outcome)
        assertEquals(1,d.taps)
    }
    @Test fun inspectNeverTaps(){
        val d=FakeCalculator()
        val report=TouchRunner.inspect(d)
        assertTrue(report,report.startsWith("Google Calculator: all 17 keys found; display found."))
        assertEquals(0,d.taps)
        assertTrue(TouchRunner.inspect(FakeYouTube()).contains("Search, Pause"))
    }
}
