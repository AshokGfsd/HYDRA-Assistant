package com.hydra.assistant

import android.content.Context
import android.os.Binder
import android.os.Process
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs only in the explicitly authorized Shizuku shell process. No generic command endpoint. */
class ShizukuCalculatorService(private val ctx:Context):IHydraTouch.Stub(){
    private val uid=ctx.applicationInfo.uid
    @Volatile private var stop=false
    private fun authorized()=Binder.getCallingUid()==uid&&Process.myUid()==2000
    private fun runCommand(args:List<String>,timeout:Long=5):String?{
        val out=File.createTempFile("hydra-check-",".tmp",File("/data/local/tmp"))
        try{
            val p=ProcessBuilder(args).redirectErrorStream(true).redirectOutput(out).start()
            try{
                if(!p.waitFor(timeout,TimeUnit.SECONDS)){p.destroyForcibly();return null}
                if(p.exitValue()!=0||out.length()>1048576)return null
                return out.readText()
            }finally{if(p.isAlive)p.destroyForcibly()}
        }finally{out.delete()}
    }
    /** Fixed commands only: window focus, UI dump and a single tap at a verified key centre. */
    private val device=object:TouchDevice{
        override val cancelled:Boolean get()=stop
        override fun focusedPackage(allowed:Set<String>):String?=
            runCommand(listOf("/system/bin/dumpsys","window","windows"))?.let{ShizukuTouchPolicy.focus(it,allowed)}
        override fun readScreen(limits:DumpLimits):List<UiNode>?{
            repeat(2){attempt->
                val xml=File.createTempFile("hydra-ui-",".xml",File("/data/local/tmp"))
                try{
                    if(runCommand(listOf("/system/bin/uiautomator","dump",xml.absolutePath),8)!=null&&xml.length() in 1L..limits.bytes.toLong()){
                        TouchScreen.parse(xml.readText(),limits.nodes)?.let{return it}
                    }
                }finally{xml.delete()}
                if(attempt==0)sleep(300)
            }
            return null
        }
        override fun tapAt(x:Int,y:Int):Boolean=runCommand(listOf("/system/bin/input","tap",x.toString(),y.toString()),3)!=null
        override fun sleep(ms:Long){Thread.sleep(ms)}
        override fun foreground():String?=runCommand(listOf("/system/bin/dumpsys","window","windows"))?.let(ShizukuTouchPolicy::foregroundPackage)
        override fun swipe(x1:Int,y1:Int,x2:Int,y2:Int,ms:Int):Boolean{
            if(listOf(x1,y1,x2,y2).any{it !in 0..10000}||ms !in 50..2000)return false
            return runCommand(listOf("/system/bin/input","swipe",x1.toString(),y1.toString(),x2.toString(),y2.toString(),ms.toString()),4)!=null
        }
        override fun typeText(text:String):Boolean{
            if(!ScreenPolicy.typeable(text))return false
            return runCommand(listOf("/system/bin/input","text",text.replace(" ","%s")),5)!=null
        }
        override fun keys(codes:List<String>):Boolean{
            if(codes.isEmpty()||codes.size>130||codes.any{it !in ScreenPolicy.keys})return false
            return runCommand(listOf("/system/bin/input","keyevent")+codes,8)!=null
        }
    }
    private fun guarded(total:Int,block:()->TouchResult):Array<String>{
        if(!authorized())return TouchResult.failed("Unauthorized Shizuku session.",total).encode()
        stop=false
        return try{block().encode()}catch(_:Exception){TouchResult.failed("Shizuku touch stopped because of an error. Check the app before trying again.",total).encode()}
    }
    @Synchronized override fun pressCalculatorKeys(keys:Array<String>?):Array<String> =
        guarded(keys?.size?:0){TouchRunner.calculator(device,keys?.toList().orEmpty())}
    @Synchronized override fun tapYouTubeControl(label:String?):Array<String> =
        guarded(1){TouchRunner.youtube(device,label.orEmpty())}
    @Synchronized override fun inspect():String{
        if(!authorized())return "Unauthorized Shizuku session."
        stop=false
        return try{TouchRunner.inspect(device)}catch(_:Exception){"Touch check failed on this device."}
    }
    @Synchronized override fun screenAction(action:String?,target:String?,text:String?):Array<String> =
        guarded(1){
            val a=action.orEmpty();val t=target.orEmpty().take(120);val x=text.orEmpty().take(120)
            if(a !in ScreenAgent.actions)TouchResult.failed("Unsupported screen action.",1) else ScreenAgent.run(device,a,t,x)
        }
    override fun cancel(){if(Binder.getCallingUid()==uid)stop=true}
    override fun destroy(){System.exit(0)}
}
