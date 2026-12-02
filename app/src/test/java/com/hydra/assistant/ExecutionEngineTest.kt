package com.hydra.assistant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test
class ExecutionEngineTest{
    @Test fun preflightBlocksAll()=runBlocking{
        val calls=mutableListOf<String>();var report=ExecutionReport()
        ExecutionEngine.run(listOf(AgentStep("volume_up"),AgentStep("open_app","Missing")),{if(it.tool=="open_app")"not installed" else null},{calls+=it.tool;ToolResult(Outcome.VERIFIED,"ok")},{report=it})
        assertTrue(calls.isEmpty());assertEquals(listOf(Outcome.SKIPPED,Outcome.FAILED),report.receipts.map{it.outcome})
    }
    @Test fun orderedAndVerified()=runBlocking{
        val calls=mutableListOf<String>();var report=ExecutionReport()
        ExecutionEngine.run(listOf(AgentStep("volume_up"),AgentStep("battery")),{null},{calls+=it.tool;ToolResult(Outcome.VERIFIED,"ok")},{report=it})
        assertEquals(listOf("volume_up","battery"),calls);assertFalse(report.active);assertTrue(report.receipts.all{it.outcome==Outcome.VERIFIED})
    }
    @Test fun noRepeatMutation()=runBlocking{
        var count=0;var report=ExecutionReport()
        ExecutionEngine.run(listOf(AgentStep("volume_up"),AgentStep("battery")),{null},{count++;ToolResult(Outcome.UNKNOWN,"not verified")},{report=it},{})
        assertEquals(1,count);assertEquals(listOf(Outcome.UNKNOWN,Outcome.SKIPPED),report.receipts.map{it.outcome})
    }
    @Test fun readRetryOnce()=runBlocking{
        var count=0;var report=ExecutionReport()
        ExecutionEngine.run(listOf(AgentStep("battery")),{null},{count++;ToolResult(if(count==1)Outcome.FAILED else Outcome.VERIFIED,"result")},{report=it},{})
        assertEquals(2,count);assertEquals(2,report.receipts.first().attempts);assertEquals(Outcome.VERIFIED,report.receipts.first().outcome)
    }
    @Test fun manualIsNotVerified()=runBlocking{
        var report=ExecutionReport()
        ExecutionEngine.run(listOf(AgentStep("dial","12345678")),{null},{ToolResult(Outcome.MANUAL,"dialer")},{report=it})
        assertEquals(Outcome.MANUAL,report.receipts.first().outcome)
    }
    @Test fun cancellationMarksUnknown()=runBlocking{
        var report=ExecutionReport()
        try{ExecutionEngine.run(listOf(AgentStep("volume_up"),AgentStep("battery")),{null},{throw CancellationException("test")},{report=it});fail("expected cancellation")}catch(_:CancellationException){}
        assertEquals(listOf(Outcome.UNKNOWN,Outcome.SKIPPED),report.receipts.map{it.outcome});assertFalse(report.active)
    }
}
