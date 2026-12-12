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
class ShizukuPlanTest {
    private fun calc(text:String)=(ShizukuTouchPolicy.plan(text) as? ShizukuTouchPolicy.CalculatorPlan)?.keys
    @Test fun sequences(){
        assertEquals(listOf("7","+","8","="),calc("press 7 plus 8 equals"))
        assertEquals(listOf("1","2","+","3","0","="),calc("Press 12 + 30 ="))
        assertEquals(listOf("2","5","×","4"),calc("type twenty five times four in calculator"))
        assertEquals(listOf("1","0","5"),calc("click one hundred and five"))
        assertEquals(listOf("3",".","1","4"),calc("tap three point one four"))
        assertEquals(listOf("1","2","3","4","−","3","4"),calc("press 1,234 minus 34"))
        assertEquals(listOf("1","9","8","4"),calc("press nineteen eighty four"))
        assertEquals(listOf("2","5"),calc("click twenty-five"))
        assertEquals(listOf("8","−","3","="),calc("press 8-3="))
        assertEquals(listOf("7","×","8"),calc("press 7 x 8"))
        assertEquals(listOf("2","0","0","0"),calc("press two thousand"))
        assertEquals(listOf("7"),calc("click seven"))
        assertEquals(listOf("6","÷","3"),calc("calculate 6 divided by 3 on the calculator"))
    }
    @Test fun rejects(){
        for(t in listOf("press 7 and 8","press seven million","what is 7 plus 8","click send","click pay","press 1 2 3 4 5 6 7 8 9 0 1 2 3","press hundred hundred","type music in the search box"))
            assertNull(t,ShizukuTouchPolicy.plan(t))
    }
    @Test fun youtube(){
        assertEquals(ShizukuTouchPolicy.YouTubePlan("search"),ShizukuTouchPolicy.plan("click search"))
        assertEquals(ShizukuTouchPolicy.YouTubePlan("pause"),ShizukuTouchPolicy.plan("Tap pause."))
        assertEquals(ShizukuTouchPolicy.YouTubePlan("search"),ShizukuTouchPolicy.plan("Search icon ah click pannu"))
        assertEquals(ShizukuTouchPolicy.YouTubePlan("next video"),ShizukuTouchPolicy.plan("click next"))
    }
    @Test fun extrasAreRevalidated(){
        assertNotNull(ShizukuTouchPolicy.fromExtras("calculator",arrayOf("7","+"),null))
        assertNull(ShizukuTouchPolicy.fromExtras("calculator",arrayOf("7; input tap 1 1"),null))
        assertNull(ShizukuTouchPolicy.fromExtras("calculator",Array(13){"1"},null))
        assertNotNull(ShizukuTouchPolicy.fromExtras("youtube",null,"pause"))
        assertNull(ShizukuTouchPolicy.fromExtras("youtube",null,"pay"))
        assertNull(ShizukuTouchPolicy.fromExtras("settings",arrayOf("7"),null))
    }
    @Test fun resultRoundTrip(){
        val r=TouchResult(TouchOutcome.VERIFIED,4,4,"7+8 · 15","ok")
        assertEquals(r,TouchResult.decode(r.encode()))
        assertNull(TouchResult.decode(arrayOf("VERIFIED","5","4","","")))
        assertNull(TouchResult.decode(arrayOf("NOPE","1","1","","")))
        assertNull(TouchResult.decode(arrayOf("VERIFIED","1")))
    }
}
