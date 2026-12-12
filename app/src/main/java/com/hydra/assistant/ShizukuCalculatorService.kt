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
    override fun cancel(){if(Binder.getCallingUid()==uid)stop=true}
    override fun destroy(){System.exit(0)}
}
