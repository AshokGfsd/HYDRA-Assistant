package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class AgentPolicyTest{
    @Test fun orderedPlan(){assertNull(AgentPolicy.validate(listOf(AgentStep("volume_up"),AgentStep("youtube_search","song"))))}
    @Test fun unknownTool(){assertNotNull(AgentPolicy.validate(listOf(AgentStep("shell","rm"))))}
    @Test fun missingMessage(){assertNotNull(AgentPolicy.validate(listOf(AgentStep("sms_draft","Sam"))))}
    @Test fun terminalLast(){assertNotNull(AgentPolicy.validate(listOf(AgentStep("open_app","YouTube"),AgentStep("volume_up"))))}
    @Test fun bounded(){assertNull(AgentPolicy.validate(List(6){AgentStep("volume_up")}));assertNotNull(AgentPolicy.validate(List(7){AgentStep("volume_up")}))}
    @Test fun unexpectedArgs(){assertNotNull(AgentPolicy.validate(listOf(AgentStep("volume_up","100"))))}
}
