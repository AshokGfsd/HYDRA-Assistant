package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class ShizukuTouchPolicyTest {
    @Test fun supportedKeys(){assertEquals("7",ShizukuTouchPolicy.key("7"));assertEquals("+",ShizukuTouchPolicy.key("plus"));assertNull(ShizukuTouchPolicy.key("send"));assertNull(ShizukuTouchPolicy.key("7; input tap 20 30"))}
    @Test fun focus(){assertEquals("com.google.android.calculator",ShizukuTouchPolicy.focus("  mCurrentFocus=Window{aa u0 com.google.android.calculator/.Calculator}"));assertNull(ShizukuTouchPolicy.focus("mCurrentFocus=Window{aa u0 com.android.settings/.Settings}"))}
    @Test fun bounds(){assertEquals(20 to 30,ShizukuTouchPolicy.center("[10,20][30,40]"));assertNull(ShizukuTouchPolicy.center("[30,20][10,40]"))}
    @Test fun labels(){assertEquals("7",ShizukuTouchPolicy.nodeKey("","seven","com.google.android.calculator:id/digit_7"));assertEquals("=",ShizukuTouchPolicy.nodeKey("","equals",""));assertNull(ShizukuTouchPolicy.nodeKey("Pay","Payment","unknown"))}
}
class ShizukuSpokenKeyTest {
    @Test fun numberWords(){
        assertEquals("7",ShizukuTouchPolicy.key("seven"));assertEquals("0",ShizukuTouchPolicy.key("Zero"))
        assertEquals("×",ShizukuTouchPolicy.key("times"));assertEquals("×",ShizukuTouchPolicy.key("into"))
        assertEquals("=",ShizukuTouchPolicy.key("equal to"));assertEquals(".",ShizukuTouchPolicy.key("point"))
        assertEquals("÷",ShizukuTouchPolicy.key("divided by"));assertEquals("5",ShizukuTouchPolicy.key("the five key"))
        assertNull(ShizukuTouchPolicy.key("seventy"));assertNull(ShizukuTouchPolicy.key("search"))
    }
    @Test fun spokenRequestReachesKey(){
        val request=SmartTouchPolicy.parse("Click seven")!!
        assertEquals(SmartTouchPolicy.Kind.CLICK,request.kind)
        assertEquals("7",ShizukuTouchPolicy.key(request.target))
    }
    @Test fun grammarHearsTouchPhrases(){
        val phrases=CommandParser.voicePhrases()
        assertTrue(phrases.contains("click seven"));assertTrue(phrases.contains("hey hydra tap plus"))
        assertEquals(Heard.Invalid,CommandParser.parse("hey hydra click seven"))
    }
}
