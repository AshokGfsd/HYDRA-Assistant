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
import kotlinx.coroutines.Deferred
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
    // One helper process, kept connected while HYDRA runs (non-daemon: it exits with HYDRA).
    // Starting it means Shizuku launching HYDRA's APK as a shell process, which can take many
    // seconds on a large APK, so it starts once and is reused instead of per request.
    private var binder:IBinder?=null
    private var connection:ServiceConnection?=null
    private var connecting:kotlinx.coroutines.Deferred<String?>?=null
    private const val START_TIMEOUT_MS=25000L
    private fun args(ctx:Context)=Shizuku.UserServiceArgs(ComponentName(ctx,ShizukuCalculatorService::class.java)).daemon(false).processNameSuffix("hydra_touch").version(29)
    private fun alive()=binder?.let{runCatching{it.pingBinder()}.getOrDefault(false)}==true
    /** Starts the helper in the background so the first request doesn't wait. Safe to call often. */
    fun warmUp(ctx:Context){if(ready()&&!alive()&&connecting==null)scope.launch{connect(ctx.applicationContext)}}
    /** Returns null when connected, else the reason it failed. */
    private suspend fun connect(ctx:Context):String?{
        if(alive())return null
        connecting?.let{return it.await()}
        val job=scope.async{
            val c=object:ServiceConnection{
                override fun onServiceConnected(name:ComponentName?,service:IBinder?){binder=service}
                override fun onServiceDisconnected(name:ComponentName?){binder=null}
            }
            binder=null;connection=c
            try{Shizuku.bindUserService(args(ctx),c)}catch(e:Exception){return@async "Shizuku refused to start the helper (${e.javaClass.simpleName}: ${e.message?.take(80)})."}
            val start=android.os.SystemClock.elapsedRealtime()
            while(android.os.SystemClock.elapsedRealtime()-start<START_TIMEOUT_MS){
                if(alive())return@async null
                if(android.os.SystemClock.elapsedRealtime()-start>3000)State.status("Starting HYDRA's Shizuku helper… the first start can take up to 20 seconds.")
                delay(250)
            }
            runCatching{Shizuku.unbindUserService(args(ctx),c,true)}
            connection=null
            "HYDRA's Shizuku helper did not start within 25 seconds. In Shizuku tap Stop, then Start again, reopen HYDRA and retry."
        }
        connecting=job
        return try{job.await()}finally{if(connecting===job)connecting=null}
    }
    private suspend fun <T> bound(ctx:Context,unavailable:(String)->T,block:suspend CoroutineScope.(IHydraTouch)->T):T{
        try{
            connect(ctx)?.let{return unavailable("$it No tap was sent.")}
            val touch=IHydraTouch.Stub.asInterface(binder?:return unavailable("Shizuku helper disconnected. No tap was sent."))
            service=touch
            return coroutineScope{block(touch)}
        }catch(e:CancellationException){throw e}
        catch(e:android.os.RemoteException){binder=null;return unavailable("Shizuku helper stopped (${e.javaClass.simpleName}). Try again.")}
        catch(e:Exception){return unavailable("Shizuku touch failed: ${e.javaClass.simpleName}.")}
        finally{service=null}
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
