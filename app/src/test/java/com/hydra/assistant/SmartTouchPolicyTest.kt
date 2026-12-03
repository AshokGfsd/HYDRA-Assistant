package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class SmartTouchPolicyTest{
    @Test fun explicitCommands(){
        assertEquals(SmartTouchPolicy.Request(SmartTouchPolicy.Kind.CLICK,"search"),SmartTouchPolicy.parse("Click Search icon"))
        assertEquals(SmartTouchPolicy.Request(SmartTouchPolicy.Kind.CLICK,"search"),SmartTouchPolicy.parse("Search icon ah click pannu"))
        assertEquals(SmartTouchPolicy.Kind.SCROLL_FORWARD,SmartTouchPolicy.parse("keela scroll pannu")?.kind)
        assertEquals("music",SmartTouchPolicy.parse("Type music in the search box")?.target)
    }
    @Test fun ordinaryQuestions(){
        for(t in listOf("How do I click Search?","What is JavaScript?","Can you click it?","Tell me about scrolling"))assertNull(SmartTouchPolicy.parse(t))
    }
    @Test fun scope(){
        assertTrue(SmartTouchPolicy.allowedLabel("Search icon"))
        for(t in listOf("Send","Pay","Install","Allow","Delete account","Confirm","Transfer"))assertFalse(SmartTouchPolicy.allowedLabel(t))
        assertFalse(SmartTouchPolicy.safeSearchText("OTP 123456"))
        assertTrue(SmartTouchPolicy.safeSearchText("Tamil songs"))
        assertTrue(SmartTouchPolicy.sensitiveLabel("Enter password"))
    }
}
