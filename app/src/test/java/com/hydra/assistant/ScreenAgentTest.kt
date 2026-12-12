package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test

/** A pretend video app: home -> search field -> results -> player. Taps on bounds drive the state. */
private class FakeVideoApp:TouchDevice{
    val pkg="com.google.android.youtube"
    var page="home"
    var field=""
    var focused=false
    var taps=0
    var scrolled=0
    var typed=""
    var extraResult=false
    override var cancelled=false
    private fun n(text:String="",desc:String="",id:String="",cls:String="android.view.View",b:String,click:Boolean=true,parent:Int=0,edit:Boolean=false,scroll:Boolean=false,foc:Boolean=false)=
        UiNode(pkg,text,desc,if(id.isEmpty())"" else "$pkg:id/$id",if(edit)"android.widget.EditText" else cls,b,click,true,false,scroll,foc,parent=parent)
    private fun root()=UiNode(pkg,bounds="[0,0][1080,2400]",parent=-1)
    fun nodes():List<UiNode> = when(page){
        "home"->listOf(root(),n(desc="Search",id="menu_item_1",b="[900,50][1000,150]"),n(desc="Home",b="[0,2300][200,2400]"),n(desc="Send feedback",b="[200,2300][400,2400]"))
        "search"->listOf(root(),n(text=field.ifEmpty{"Search YouTube"},id="search_edit_text",b="[100,50][900,150]",edit=true,foc=focused),n(desc="Navigate up",b="[0,50][100,150]"))
        "results"->buildList{
            add(root());add(n(text="rathinamo",id="search_edit_text",b="[100,50][900,150]",edit=true))
            add(n(id="results",b="[0,200][1080,2300]",click=false,scroll=true))
            add(n(desc="Sponsored · Rathinamo merch · Shop now",b="[0,200][1080,500]",parent=2))
            add(n(b="[0,500][1080,900]",parent=2));add(n(text="Rathinamo - Official Lyric Video",b="[20,520][1000,600]",click=false,parent=4))
            add(n(desc="Rathinamo cover by fans · 2K views",b="[0,900][1080,1300]",parent=2))
            if(extraResult||scrolled>0)add(n(desc="Rathinamo live",b="[0,1300][1080,1700]",parent=2))
        }
        else->listOf(root(),n(desc="Pause video",id="player_control_play_pause_replay_button",b="[490,500][590,600]"),n(desc="Subscribe",b="[0,800][300,900]"))
    }
    override fun focusedPackage(allowed:Set<String>)=pkg.takeIf{it in allowed}
    override fun foreground()=pkg
    override fun readScreen(limits:DumpLimits)=nodes()
    override fun tapAt(x:Int,y:Int):Boolean{
        taps++
        when{
            page=="home"&&x==950->page="search"
            page=="search"&&y==100->focused=true
            page=="results"&&y==700->page="player"
        }
        return true
    }
    override fun typeText(text:String):Boolean{if(page!="search"||!focused)return false;field+=text;typed=text;return true}
    override fun keys(codes:List<String>):Boolean{
        if(codes==listOf("KEYCODE_ENTER")&&page=="search"&&field.isNotEmpty())page="results"
        if(codes==listOf("KEYCODE_BACK"))page="home"
        if(codes.first()=="KEYCODE_MOVE_END")field=""
        return true
    }
    override fun swipe(x1:Int,y1:Int,x2:Int,y2:Int,ms:Int):Boolean{scrolled++;return true}
    override fun sleep(ms:Long){}
}

class ScreenAgentTest {
    @Test fun searchTypePlayClosedLoop(){
        val d=FakeVideoApp()
        val tap=ScreenAgent.run(d,"tap","search","")
        assertEquals(tap.message,TouchOutcome.VERIFIED,tap.outcome)
        val type=ScreenAgent.run(d,"type","","rathinamo")
        assertEquals(type.message,TouchOutcome.VERIFIED,type.outcome)
        assertEquals("results",d.page)
        val play=ScreenAgent.run(d,"play_result","Rathinamo song","")
        assertEquals(play.message,TouchOutcome.VERIFIED,play.outcome)
        assertTrue(play.message.contains("Official Lyric Video"))
        assertEquals("player",d.page)
    }
    @Test fun refusesConsequentialButtons(){
        val d=FakeVideoApp().apply{page="player"}
        val r=ScreenAgent.run(d,"tap","subscribe","")
        assertEquals(TouchOutcome.FAILED,r.outcome);assertEquals(0,d.taps)
        assertEquals(TouchOutcome.FAILED,ScreenAgent.run(FakeVideoApp(),"tap","send feedback","").outcome)
    }
    @Test fun missingAndUnsupported(){
        val d=FakeVideoApp()
        assertEquals(TouchOutcome.FAILED,ScreenAgent.run(d,"tap","settings","").outcome)
        assertEquals(TouchOutcome.FAILED,ScreenAgent.run(d,"shell","rm","").outcome)
        assertEquals(TouchOutcome.FAILED,ScreenAgent.run(d,"type","","வணக்கம்").outcome)
        assertEquals(0,d.taps)
    }
    @Test fun ambiguousResultsAsk(){
        val d=FakeVideoApp().apply{page="results";extraResult=true}
        val r=ScreenAgent.run(d,"play_result","rathinamo cover live","")
        assertEquals(r.message,TouchOutcome.AMBIGUOUS,r.outcome);assertEquals(0,d.taps)
    }
    @Test fun scrollUntilFound(){
        val d=FakeVideoApp().apply{page="results"}
        val r=ScreenAgent.run(d,"scroll","down","Rathinamo live")
        assertEquals(r.message,TouchOutcome.VERIFIED,r.outcome);assertEquals(1,d.scrolled)
    }
    @Test fun backIsVerified(){
        val d=FakeVideoApp().apply{page="results"}
        assertEquals(TouchOutcome.VERIFIED,ScreenAgent.run(d,"back","","").outcome)
    }
    @Test fun passwordScreenRefused(){
        val nodes=listOf(UiNode("com.example",className="android.widget.EditText",password=true,bounds="[0,0][10,10]"))
        assertNotNull(ScreenPolicy.screenProblem(nodes,"com.example"))
        assertNotNull(ScreenPolicy.screenProblem(listOf(UiNode("com.phonepe.app",bounds="[0,0][1,1]")),"com.phonepe.app"))
        assertNull(ScreenPolicy.screenProblem(listOf(UiNode("com.android.settings",text="Passwords & accounts",bounds="[0,0][1,1]")),"com.android.settings"))
    }
    @Test fun selectorScores(){
        assertEquals(1.0,ElementSelector.score("Search","search"),0.0)
        assertEquals(0.9,ElementSelector.score("Search button","search"),0.0)
        assertTrue(ElementSelector.score("Battery usage","battery")>=0.6)
        assertTrue(ElementSelector.score("Bluetooth","battery")<0.6)
    }
    @Test fun registryAndPolicy(){
        assertNull(AgentPolicy.validate(listOf(AgentStep("open_app","YouTube"),AgentStep("screen_tap","Search"),AgentStep("screen_type","","rathinamo"),AgentStep("play_result","rathinamo"))))
        assertNotNull(AgentPolicy.validate(listOf(AgentStep("open_app","YouTube"),AgentStep("volume_up"))))
        assertNotNull(AgentPolicy.validate(listOf(AgentStep("screen_scroll","sideways"))))
        assertNotNull(AgentPolicy.validate(listOf(AgentStep("dial","Arun"),AgentStep("screen_back"))))
        assertFalse(ActionRegistry.needsReview(listOf(AgentStep("volume_up"),AgentStep("open_app","YouTube"))))
        assertTrue(ActionRegistry.needsReview(listOf(AgentStep("open_app","YouTube"),AgentStep("screen_tap","Search"))))
        assertEquals("YouTube search",ActionRegistry.title("youtube_search"))
        for(tool in ActionRegistry.tools)assertNotEquals("Unsupported action",ActionRegistry.label(AgentStep(tool,"x","y")))
    }
}
