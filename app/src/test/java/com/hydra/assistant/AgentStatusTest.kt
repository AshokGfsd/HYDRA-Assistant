package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class AgentStatusTest {
    private fun report(active:Boolean,vararg o:Outcome)=ExecutionReport(o.mapIndexed{i,x->StepReceipt(i+1,"t",x,1)},active)
    @Test fun phases(){
        assertEquals("Standby",AgentStatus.assistant(AssistantState()).label)
        assertEquals("Ready",AgentStatus.assistant(AssistantState(listening=true,ready=true)).label)
        assertEquals("Listening",AgentStatus.assistant(AssistantState(phase=HydraPhase.LISTENING)).label)
        assertEquals("Planning",AgentStatus.assistant(AssistantState(phase=HydraPhase.THINKING,status="Preparing device action plan…")).label)
        assertEquals("Understanding",AgentStatus.assistant(AssistantState(phase=HydraPhase.THINKING)).label)
    }
    @Test fun tasks(){
        assertNull(AgentStatus.task(AssistantState()))
        assertEquals("Waiting for approval",AgentStatus.task(AssistantState(planSteps=listOf("Open YouTube")))!!.label)
        assertEquals("Step 2 of 3",AgentStatus.task(AssistantState(execution=report(true,Outcome.VERIFIED,Outcome.RUNNING,Outcome.READY)))!!.detail)
        assertEquals("Executing",AgentStatus.assistant(AssistantState(execution=report(true,Outcome.RUNNING))).label)
        assertEquals(Tone.SUCCESS,AgentStatus.task(AssistantState(execution=report(false,Outcome.VERIFIED,Outcome.VERIFIED)))!!.tone)
        assertEquals("Failed",AgentStatus.task(AssistantState(execution=report(false,Outcome.VERIFIED,Outcome.FAILED,Outcome.SKIPPED)))!!.label)
        assertEquals("Your turn",AgentStatus.task(AssistantState(execution=report(false,Outcome.MANUAL)))!!.label)
    }
    @Test fun overlayMatchesApp(){
        assertEquals("READY",AgentStatus.overline(AssistantState(listening=true,ready=true)))
        assertEquals("TEST · LISTENING",AgentStatus.overline(AssistantState(phase=HydraPhase.LISTENING,speechTest=true)))
        assertEquals("FOLLOW-UP · 2 LEFT",AgentStatus.overline(AssistantState(phase=HydraPhase.LISTENING,followUp=true,turnsLeft=2)))
        assertEquals("WAITING FOR APPROVAL",AgentStatus.overline(AssistantState(planSteps=listOf("x"))))
    }
    @Test fun capabilities(){
        val none=Capabilities.rows(DeviceSnapshot())
        assertTrue(Capabilities.summary(none).startsWith("Setup needed: microphone, default assistant, instabox ai"))
        val all=Capabilities.rows(DeviceSnapshot(true,true,true,true,true,true,Capabilities.SHIZUKU_READY,true,true))
        assertEquals("9 of 9 capabilities ready",Capabilities.summary(all))
        assertEquals(Capabilities.SHIZUKU_READY,"Connected · ADB shell authorized")
    }
}
