package com.hydra.assistant

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

object ShizukuTouch {
    fun status():String=runCatching{
        when{
            !Shizuku.pingBinder()->"Shizuku not running"
            Shizuku.getVersion()<13->"Shizuku 13 or newer required"
            Shizuku.getUid()!=2000->"Start Shizuku using wireless debugging (non-root)"
            Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED->"Permission required"
            else->"Connected · ADB shell authorized"
        }
    }.getOrDefault("Shizuku not connected")
    fun ready()=status()=="Connected · ADB shell authorized"
    fun requestPermission():String=runCatching{
        if(!Shizuku.pingBinder()||Shizuku.getVersion()<13||Shizuku.getUid()!=2000)return "Start Shizuku with wireless debugging first."
        if(ready())return "Shizuku already authorized."
        if(Shizuku.shouldShowRequestPermissionRationale())return "Authorize HYDRA in Shizuku's Authorized applications screen."
        Shizuku.requestPermission(701); "Approve HYDRA in the Shizuku permission dialog."
    }.getOrDefault("Shizuku permission request failed.")
    fun request(ctx:Context,request:SmartTouchPolicy.Request):String{
        if(request.kind!=SmartTouchPolicy.Kind.CLICK)return "Shizuku pilot supports single calculator-key clicks only."
        val key=ShizukuTouchPolicy.key(request.target)?:return "Shizuku pilot supports calculator digits and arithmetic keys only."
        if(!ready())return "Open HYDRA Agent settings and authorize Shizuku first."
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false)return "Unlock your phone first."
        return if(HydraAssistantService.launchInstalled(ctx,Intent(ctx,ShizukuTouchActivity::class.java).putExtra("key",key)))"Review the calculator tap and confirm it on screen." else "Could not open the confirmation."
    }
    suspend fun click(ctx:Context,key:String):String=withContext(Dispatchers.Main.immediate){
        if(!ready()||ShizukuTouchPolicy.key(key)==null)return@withContext "Shizuku is not authorized."
        if(ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false||ctx.getSystemService(PowerManager::class.java)?.isInteractive!=true)return@withContext "Unlock the phone first."
        val args=Shizuku.UserServiceArgs(ComponentName(ctx,ShizukuCalculatorService::class.java)).daemon(false).processNameSuffix("hydra_touch").version(27)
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
            }?:return@withContext "Shizuku service did not connect."
            if(!ready()||ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked!=false||ctx.getSystemService(PowerManager::class.java)?.isInteractive!=true)return@withContext "Tap cancelled."
            withContext(Dispatchers.IO){IHydraTouch.Stub.asInterface(binder).clickCalculator(key)}
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){"Shizuku touch failed. Check the connection."}
        finally{connection?.let{runCatching{Shizuku.unbindUserService(args,it,true)}}}
    }
}
