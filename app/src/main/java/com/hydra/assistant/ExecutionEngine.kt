package com.hydra.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class Outcome(val title:String) {
    VERIFIED("Verified"), DISPATCHED("Dispatched · not verified"), MANUAL("Waiting for user"),
    FAILED("Failed"), UNKNOWN("Outcome uncertain"), SKIPPED("Not run"), RUNNING("Running"), READY("Ready")
}
data class ToolResult(val outcome:Outcome,val message:String){
    val continuePlan:Boolean get()=outcome==Outcome.VERIFIED
}
data class StepReceipt(val index:Int,val tool:String,val outcome:Outcome,val attempts:Int=0)
data class ExecutionReport(val receipts:List<StepReceipt> = emptyList(),val active:Boolean=false,val summary:String="")
/** A plan is already approved. Never replay a mutating action or an unknown result. */
object ExecutionEngine {
    private val retryableReads=setOf("battery","time","date")
    suspend fun run(
        steps:List<AgentStep>,
        preflight:suspend (AgentStep)->String?,
        perform:suspend (AgentStep)->ToolResult,
        publish:(ExecutionReport)->Unit,
        waitBeforeRetry:suspend ()->Unit={delay(250)}
    ):String{
        AgentPolicy.validate(steps)?.let{return it}
        if(steps.isEmpty())return "No actions."
        val rows=steps.mapIndexed{i,s->StepReceipt(i+1,s.tool,Outcome.READY)}.toMutableList()
        val messages=mutableListOf<String>()
        var current=-1
        fun emit(active:Boolean,summary:String=""){publish(ExecutionReport(rows.toList(),active,summary))}
        fun skipFrom(start:Int){for(i in start.coerceAtLeast(0) until rows.size)rows[i]=rows[i].copy(outcome=Outcome.SKIPPED)}
        emit(true,"Checking permissions and targets")
        try{
            for(i in steps.indices){
                currentCoroutineContext().ensureActive()
                val error=preflight(steps[i])
                if(error!=null){
                    skipFrom(0);rows[i]=rows[i].copy(outcome=Outcome.FAILED)
                    val summary="Preflight failed at step ${i+1}. No actions executed. $error"
                    emit(false,summary);return summary
                }
            }
            for(i in steps.indices){
                currentCoroutineContext().ensureActive()
                current=i;rows[i]=rows[i].copy(outcome=Outcome.RUNNING,attempts=1)
                emit(true,"Step ${i+1} of ${steps.size}")
                var result=perform(steps[i])
                if(result.outcome==Outcome.FAILED&&steps[i].tool in retryableReads&&(ActionRegistry.spec(steps[i].tool)?.retries?:0)>0){
                    waitBeforeRetry();currentCoroutineContext().ensureActive()
                    rows[i]=rows[i].copy(attempts=2);emit(true,"Retrying read-only step ${i+1}")
                    result=perform(steps[i])
                }
                rows[i]=rows[i].copy(outcome=result.outcome);messages+=result.message
                current=-1
                if(!result.continuePlan){
                    skipFrom(i+1)
                    val suffix=if(i<steps.lastIndex)" Remaining actions were not run." else ""
                    val summary=messages.joinToString(" ")+suffix
                    emit(false,summary);return summary
                }
                emit(true,"Step ${i+1} verified")
            }
            val summary=messages.joinToString(" ")
            emit(false,summary);return summary
        }catch(e:CancellationException){
            if(current>=0){rows[current]=rows[current].copy(outcome=Outcome.UNKNOWN);skipFrom(current+1)}
            else for(i in rows.indices)if(rows[i].outcome==Outcome.READY)rows[i]=rows[i].copy(outcome=Outcome.SKIPPED)
            emit(false,"Execution cancelled. An interrupted action may already have taken effect. Nothing was retried.")
            throw e
        }catch(e:Exception){
            if(current>=0){rows[current]=rows[current].copy(outcome=Outcome.UNKNOWN);skipFrom(current+1)}
            else for(i in rows.indices)if(rows[i].outcome==Outcome.READY)rows[i]=rows[i].copy(outcome=Outcome.SKIPPED)
            val summary="Execution interrupted: ${e.javaClass.simpleName}. Check the device before repeating any action."
            emit(false,summary);return summary
        }
    }
}
