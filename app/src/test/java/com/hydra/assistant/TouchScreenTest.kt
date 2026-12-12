package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test

class TouchScreenTest {
    private val g="com.google.android.calculator"
    private fun node(pkg:String,id:String,text:String,bounds:String,clickable:Boolean=true,desc:String="",cls:String="android.widget.Button",extra:String="")=
        """<node index="0" text="$text" resource-id="$pkg:id/$id" class="$cls" package="$pkg" content-desc="$desc" checkable="false" checked="false" clickable="$clickable" enabled="true" focusable="true" focused="false" scrollable="false" long-clickable="false" password="false" selected="false" bounds="$bounds"$extra />"""
    private fun dump(vararg nodes:String)="""<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0"><node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="${nodes.first().substringAfter("package=\"").substringBefore('"')}" content-desc="" checkable="false" checked="false" clickable="false" enabled="true" focusable="false" focused="false" scrollable="false" long-clickable="false" password="false" selected="false" bounds="[0,0][1080,2400]">${nodes.joinToString("")}</node></hierarchy>"""
    private val google=dump(
        node(g,"formula","7+8","[0,300][1080,500]",clickable=false,cls="android.widget.TextView"),
        node(g,"result_preview","15","[0,500][1080,600]",clickable=false,cls="android.widget.TextView"),
        node(g,"digit_7","7","[0,1400][270,1600]"),node(g,"digit_8","8","[270,1400][540,1600]"),
        node(g,"op_add","+","[810,1800][1080,2000]",desc="plus"),node(g,"eq","=","[810,2000][1080,2200]",desc="equals"),
        node(g,"del","","[810,1000][1080,1200]",desc="delete"))

    @Test fun parsesGoogleCalculator(){
        val nodes=TouchScreen.parse(google,600)!!
        assertEquals(8,nodes.size)
        assertEquals(135 to 1500,TouchScreen.keyPoint(nodes,"7"))
        assertEquals(945 to 1900,TouchScreen.keyPoint(nodes,"+"))
        assertNull(TouchScreen.keyPoint(nodes,"9"))
        assertNull(TouchScreen.problem(nodes,g))
        assertTrue(TouchScreen.hasKnownDisplay(nodes))
        assertEquals("7+8 · 15",TouchScreen.display(nodes))
        assertFalse(TouchScreen.signature(nodes).contains("digit_7"))
    }
    @Test fun xiaomiIdsAndSamsungLabels(){
        val x="com.miui.calculator"
        val xn=TouchScreen.parse(dump(node(x,"btn_9_s","","[0,0][100,100]"),node(x,"btn_plus_s","","[100,0][200,100]"),node(x,"expression","9+","[0,200][500,300]",clickable=false,cls="android.widget.TextView")),600)!!
        assertEquals(50 to 50,TouchScreen.keyPoint(xn,"9"))
        assertEquals(150 to 50,TouchScreen.keyPoint(xn,"+"))
        assertEquals("9+",TouchScreen.display(xn))
        val s="com.sec.android.app.popupcalculator"
        val sn=TouchScreen.parse(dump(node(s,"key_a","7","[0,0][100,100]"),node(s,"key_b","","[100,0][200,100]",desc="Multiplication"),node(s,"key_c","C","[200,0][300,100]")),600)!!
        assertEquals(50 to 50,TouchScreen.keyPoint(sn,"7"))
        assertEquals(150 to 50,TouchScreen.keyPoint(sn,"×"))
        assertEquals(250 to 50,TouchScreen.keyPoint(sn,"clear"))
    }
    @Test fun refusesUnsafeOrAmbiguous(){
        assertNull(TouchScreen.parse("<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><hierarchy>&e;</hierarchy>",600))
        assertNull(TouchScreen.parse("<hierarchy><node",600))
        assertNull(TouchScreen.parse(google,3))
        val twoSevens=TouchScreen.parse(dump(node(g,"digit_7","7","[0,0][100,100]"),node(g,"x","7","[200,0][300,100]")),600)!!
        assertNull(TouchScreen.keyPoint(twoSevens,"7"))
        val pay=TouchScreen.parse(dump(node(g,"digit_7","7","[0,0][100,100]"),node(g,"p","Buy now","[0,200][100,300]")),600)!!
        assertNotNull(TouchScreen.problem(pay,g))
        val other=TouchScreen.parse(dump(node(g,"digit_7","7","[0,0][100,100]"),node("com.whatsapp","x","hi","[0,200][100,300]")),600)!!
        assertEquals("Another window is in front.",TouchScreen.problem(other,g))
        val pw=TouchScreen.parse(dump(node(g,"digit_7","7","[0,0][100,100]").replace("password=\"false\"","password=\"true\"")),600)!!
        assertEquals("A password field is on screen.",TouchScreen.problem(pw,g))
    }
    @Test fun youtubeControls(){
        val y="com.google.android.youtube"
        val playing=TouchScreen.parse(dump(node(y,"search","","[900,50][1000,150]",desc="Search"),node(y,"player_control_play_pause_replay_button","","[490,500][590,600]",desc="Pause video")),1500)!!
        val paused=TouchScreen.parse(dump(node(y,"search","","[900,50][1000,150]",desc="Search"),node(y,"player_control_play_pause_replay_button","","[490,500][590,600]",desc="Play video")),1500)!!
        assertEquals(540 to 550,TouchScreen.controlPoint(playing,ShizukuTouchPolicy.youtubeScreenLabels("pause")))
        assertNull(TouchScreen.controlPoint(playing,ShizukuTouchPolicy.youtubeScreenLabels("play")))
        assertTrue(TouchScreen.youtubeChanged("pause",playing,paused))
        assertFalse(TouchScreen.youtubeChanged("pause",playing,playing))
        assertFalse(TouchScreen.youtubeChanged("next video",playing,paused))
    }
}
