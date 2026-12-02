package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class InteractionPolicyTest {
    @Test fun validAppSearch(){assertNull(AgentPolicy.validate(listOf(AgentStep("app_search","Example","search terms"))))}
    @Test fun missingQuery(){assertNotNull(AgentPolicy.validate(listOf(AgentStep("app_search","Example"))))}
    @Test fun terminalOrder(){assertNotNull(AgentPolicy.validate(listOf(AgentStep("map_search","Station"),AgentStep("volume_up"))))}
    @Test fun shareExactText(){assertNull(AgentPolicy.validate(listOf(AgentStep("share_draft","","Hello"))));assertNotNull(AgentPolicy.validate(listOf(AgentStep("share_draft","Example","Hello"))))}
    @Test fun calendarNoInventedDate(){assertNotNull(AgentPolicy.validate(listOf(AgentStep("calendar_draft","Meeting","tomorrow"))))}
    @Test fun exactMatchPreferred(){val a=ScreenElement("Search","button",true);val b=ScreenElement("Search history","text",true);assertEquals(listOf(a),InteractionPolicy.matching(listOf(a,b),"search"))}
    @Test fun duplicateMatch(){val a=ScreenElement("Search","button",true);assertEquals(2,InteractionPolicy.matching(listOf(a,a),"search").size)}
    @Test fun privateLabels(){assertNull(InteractionPolicy.safeLabel("OTP"));assertNull(InteractionPolicy.safeLabel("123456"));assertNull(InteractionPolicy.safeLabel("abc@example.com"));assertEquals("Search",InteractionPolicy.safeLabel(" Search "))}
    @Test fun roles(){assertEquals("Wi-Fi (toggle, disabled, checked)",InteractionPolicy.describe(ScreenElement("Wi-Fi","toggle",false,true)))}
}
