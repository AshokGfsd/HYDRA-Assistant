package com.hydra.assistant

import android.content.Context
import android.os.Binder
import android.os.Process
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.concurrent.TimeUnit

/** Runs only in the explicitly authorized Shizuku shell process. No generic command endpoint. */
class ShizukuCalculatorService(private val ctx:Context):IHydraTouch.Stub(){
    private val uid=ctx.applicationInfo.uid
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
    private fun focused()=runCommand(listOf("/system/bin/dumpsys","window","windows"))?.let(ShizukuTouchPolicy::focus)
    /** The assistant panel can take a moment to close; wait briefly for Calculator to regain focus. */
    private fun awaitCalculator():String?{
        repeat(8){attempt->
            focused()?.let{return it}
            if(attempt<7)Thread.sleep(250)
        }
        return null
    }
    @Synchronized override fun clickCalculator(key:String):String{
        if(Binder.getCallingUid()!=uid||Process.myUid()!=2000)return "Unauthorized Shizuku session."
        val desired=ShizukuTouchPolicy.key(key)?:return "Unsupported calculator key."
        val pkg=awaitCalculator()?:return "Open Calculator full screen first. No tap was sent."
        val xml=File.createTempFile("hydra-ui-",".xml",File("/data/local/tmp"))
        return try{
            if(runCommand(listOf("/system/bin/uiautomator","dump",xml.absolutePath),8)==null||xml.length() !in 1..262144||focused()!=pkg)return "Could not verify Calculator screen. No tap was sent."
            val points=mutableSetOf<Pair<Int,Int>>()
            var unsafe=false
            xml.inputStream().use{input->
                val parser=Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
                parser.setInput(input,"UTF-8")
                var count=0
                fun attr(name:String)=parser.getAttributeValue(null,name).orEmpty()
                while(parser.eventType!=XmlPullParser.END_DOCUMENT){
                    if(parser.eventType==XmlPullParser.START_TAG&&parser.name=="node"){
                        if(++count>400){unsafe=true;break}
                        val nodePkg=attr("package")
                        if(nodePkg!=pkg||attr("password")=="true"){unsafe=true;break}
                        val text=attr("text");val desc=attr("content-desc")
                        if(SmartTouchPolicy.sensitiveLabel(text)||SmartTouchPolicy.sensitiveLabel(desc)){unsafe=true;break}
                        if(attr("enabled")=="true"&&attr("clickable")=="true"&&ShizukuTouchPolicy.nodeKey(text,desc,attr("resource-id"))==desired){
                            ShizukuTouchPolicy.center(attr("bounds"))?.let{points.add(it)}
                        }
                    }
                    parser.next()
                }
            }
            if(unsafe||points.size!=1||focused()!=pkg)return "No unique safe calculator key was verified. No tap was sent."
            val (x,y)=points.single()
            if(runCommand(listOf("/system/bin/input","tap",x.toString(),y.toString()),3)==null)"Android rejected the tap." else "Tap dispatched to Calculator key $desired. Check the displayed result."
        }catch(_:Exception){"Shizuku touch unavailable on this device."}finally{xml.delete()}
    }
    override fun destroy(){System.exit(0)}
}
