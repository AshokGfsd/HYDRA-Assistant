package com.hydra.assistant

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.PowerManager
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

object ShizukuTouch {
    private const val CONNECTED=Capabilities.SHIZUKU_READY
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var job:Job?=null
    @Volatile private var service:IHydraTouch?=null

    fun status():String=runCatching{
        when{
            !Shizuku.pingBinder()->"Shizuku not running"
            Shizuku.getVersion()<13->"Shizuku 13 or newer required"
            Shizuku.getUid()!=2000->"Start Shizuku using wireless debugging (non-root)"
            Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED->"Permission required"
            else->CONNECTED
        }
    }.getOrDefault("Shizuku not connected")
    fun ready()=status()==CONNECTED
    fun running()=job?.isActive==true
    fun requestPermission():String=runCatching{
        if(!Shizuku.pingBinder()||Shizuku.getVersion()<13||Shizuku.getUid()!=2000)return "Start Shizuku with wireless debugging first."
        if(ready())return "Shizuku already authorized."
        if(Shizuku.shouldShowRequestPermissionRationale())return "Authorize HYDRA in Shizuku's Authorized applications screen."
        Shizuku.requestPermission(701); "Approve HYDRA in the Shizuku permission dialog."
    }.getOrDefault("Shizuku permission request failed.")
    private fun locked(ctx:Context)=ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false||
        ctx.getSystemService(PowerManager::class.java)?.isInteractive!=true

    /** Opens the on-screen confirmation for a parsed request. Nothing is tapped here. */
    fun request(ctx:Context,plan:ShizukuTouchPolicy.Plan):String{
        if(!ready())return "Open HYDRA Agent settings and authorize Shizuku first."
        if(running())return "A touch request is already running. Use Stop HYDRA to stop it."
        if(locked(ctx))return "Unlock your phone first."
        val intent=Intent(ctx,ShizukuTouchActivity::class.java)
        when(plan){
            is ShizukuTouchPolicy.CalculatorPlan->intent.putExtra("app","calculator").putExtra("keys",plan.keys.toTypedArray())
            is ShizukuTouchPolicy.YouTubePlan->intent.putExtra("app","youtube").putExtra("label",plan.label)
        }
        return if(HydraAssistantService.launchInstalled(ctx,intent))"Confirm on screen: ${ShizukuTouchPolicy.describe(plan)}." else "Could not open the confirmation."
    }

    /** Runs a plan the person confirmed on the confirmation screen. */
    fun start(ctx:Context,plan:ShizukuTouchPolicy.Plan){
        if(running())return
        val app=ctx.applicationContext
        job=scope.launch{
            delay(300)
            val result=execute(app,plan)
            State.status(result.message)
            // Counts only; no display contents in the history.
            State.log("Touch · ${result.outcome.title} · ${result.done}/${result.total}")
            Toast.makeText(app,result.message,Toast.LENGTH_LONG).show()
            speak(app,result.message)
        }
    }
    /** Setup check from settings: reports what HYDRA can find in Calculator or YouTube. Never taps. */
    fun check(ctx:Context,onResult:(String)->Unit){
        if(running()){onResult("A touch request is already running.");return}
        if(!ready()){onResult("Authorize Shizuku first.");return}
        val app=ctx.applicationContext
        job=scope.launch{
            val message=bound(app,{it}){touch->
                val call=async(Dispatchers.IO){touch.inspect()}
                try{call.await().orEmpty().take(400)}
                catch(e:CancellationException){withContext(NonCancellable+Dispatchers.IO){runCatching{touch.cancel()}};throw e}
            }
            State.status(message)
            onResult(message)
            Toast.makeText(app,message,Toast.LENGTH_LONG).show()
        }
    }
    /** One closed-loop screen action for an approved plan step. The confirmation is the plan review. */
    suspend fun screen(ctx:Context,action:String,target:String,text:String):TouchResult{
        if(!ready())return TouchResult.failed("Screen control needs Shizuku. Open Agent and authorize it.",1)
        if(locked(ctx))return TouchResult.failed("Unlock the phone first.",1)
        return bound(ctx,{TouchResult.failed(it,1)}){touch->
            val call=async(Dispatchers.IO){touch.screenAction(action,target,text)}
            val raw=try{call.await()}
            catch(e:CancellationException){withContext(NonCancellable+Dispatchers.IO){runCatching{touch.cancel()}};throw e}
            runCatching{TouchResult.decode(raw)}.getOrNull()?:TouchResult.failed("HYDRA could not read the screen result.",1)
        }
    }
    /** Emergency stop: the service stops before its next tap. */
    fun cancel(){
        val touch=service
        if(touch!=null)scope.launch(Dispatchers.IO){runCatching{touch.cancel()}}
        if(job?.isActive==true){job?.cancel();State.status("Touch request stopped.")}
    }

    private suspend fun execute(ctx:Context,plan:ShizukuTouchPolicy.Plan):TouchResult{
        val total=(plan as? ShizukuTouchPolicy.CalculatorPlan)?.keys?.size?:1
        if(!ready())return TouchResult.failed("Shizuku is not authorized. No tap was sent.",total)
        if(locked(ctx))return TouchResult.failed("Unlock the phone first. No tap was sent.",total)
        return bound(ctx,{TouchResult.failed(it,total)}){touch->
            if(!ready()||locked(ctx))TouchResult.failed("Touch cancelled. No tap was sent.",total)
            else{
                val call=async(Dispatchers.IO){
                    when(plan){
                        is ShizukuTouchPolicy.CalculatorPlan->touch.pressCalculatorKeys(plan.keys.toTypedArray())
                        is ShizukuTouchPolicy.YouTubePlan->touch.tapYouTubeControl(plan.label)
                    }
                }
                val raw=try{call.await()}
                catch(e:CancellationException){withContext(NonCancellable+Dispatchers.IO){runCatching{touch.cancel()}};throw e}
                runCatching{TouchResult.decode(raw)}.getOrNull()?:TouchResult.failed("HYDRA could not read the touch result. Check the app.",total)
            }
        }
    }
    private suspend fun <T> bound(ctx:Context,unavailable:(String)->T,block:suspend CoroutineScope.(IHydraTouch)->T):T{
        val args=Shizuku.UserServiceArgs(ComponentName(ctx,ShizukuCalculatorService::class.java)).daemon(false).processNameSuffix("hydra_touch").version(29)
        var connection:ServiceConnection?=null
        try{
            val binder=withTimeoutOrNull(6000){
                suspendCancellableCoroutine<IBinder?>{cont->
                    val c=object:ServiceConnection{
                        override fun onServiceConnected(name:ComponentName?,service:IBinder?){if(cont.isActive)cont.resume(service)}
                        override fun onServiceDisconnected(name:ComponentName?){if(cont.isActive)cont.resume(null)}
                    }
                    connection=c
                    runCatching{Shizuku.bindUserService(args,c)}.onFailure{if(cont.isActive)cont.resume(null)}
                }
            }?:return unavailable("Shizuku service did not connect. No tap was sent.")
            val touch=IHydraTouch.Stub.asInterface(binder)
            service=touch
            return coroutineScope{block(touch)}
        }catch(e:CancellationException){throw e}
        catch(_:Exception){return unavailable("Shizuku touch failed. Check the connection.")}
        finally{
            service=null
            connection?.let{runCatching{Shizuku.unbindUserService(args,it,true)}}
        }
    }
    private suspend fun speak(ctx:Context,text:String){
        val voice=ResponseVoice(ctx)
        try{voice.speak(text)}
        catch(e:CancellationException){throw e}
        catch(_:Exception){}
        finally{
            voice.close()
            State.flow.update{it.copy(phase=HydraPhase.IDLE,micLevel=0f,bands=List(8){0f})}
        }
    }
}
