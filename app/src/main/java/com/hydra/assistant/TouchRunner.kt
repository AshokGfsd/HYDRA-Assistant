package com.hydra.assistant

/** What the runner needs from the phone. The Shizuku service implements it with shell commands; tests use a fake. */
interface TouchDevice{
    val cancelled:Boolean
    fun focusedPackage(allowed:Set<String>):String?
    fun readScreen(limits:DumpLimits):List<UiNode>?
    fun tapAt(x:Int,y:Int):Boolean
    fun sleep(ms:Long)
    /** Package of the focused window, whatever it is. */
    fun foreground():String?=null
    fun swipe(x1:Int,y1:Int,x2:Int,y2:Int,ms:Int):Boolean=false
    /** Types text through `input text`; callers check [ScreenPolicy.typeable] first. */
    fun typeText(text:String):Boolean=false
    /** Key events from [ScreenPolicy.keys] only. */
    fun keys(codes:List<String>):Boolean=false
}

/** One confirmed request at a time: read the screen, tap, read it again, and stop at the first doubt. */
object TouchRunner{
    private const val FOCUS_TRIES=8
    private const val CHECK_TRIES=40
    private const val FOCUS_WAIT_MS=250L
    private const val SETTLE_MS=250L
    private const val RECHECK_MS=400L

    fun awaitFocus(d:TouchDevice,allowed:Set<String>,tries:Int=FOCUS_TRIES):String?{
        repeat(tries){attempt->
            if(d.cancelled)return null
            d.focusedPackage(allowed)?.let{return it}
            if(attempt<tries-1)d.sleep(FOCUS_WAIT_MS)
        }
        return null
    }
    private fun taps(n:Int)=if(n==1)"1 tap" else "$n taps"
    private fun notSent(done:Int)=if(done==0)"No tap was sent." else "Stopped after ${taps(done)}."
    private fun left(done:Int,total:Int)=if(done<total)" Stopped after $done of $total taps." else ""
    private fun stopped(done:Int,total:Int,nodes:List<UiNode>)=
        TouchResult(TouchOutcome.STOPPED,done,total,TouchScreen.display(nodes),if(done==0)"Stopped. No tap was sent." else "Stopped after $done of $total taps.")
    private fun failed(done:Int,total:Int,message:String)=TouchResult(TouchOutcome.FAILED,done,total,"",message)

    fun calculator(d:TouchDevice,keys:List<String>):TouchResult{
        val total=keys.size
        if(total !in 1..ShizukuTouchPolicy.MAX_KEYS||keys.any{ShizukuTouchPolicy.key(it)!=it})
            return TouchResult.failed("Unsupported calculator keys. No tap was sent.",total)
        val pkg=awaitFocus(d,ShizukuTouchPolicy.packages)
            ?:return if(d.cancelled)stopped(0,total,emptyList()) else failed(0,total,"Open a supported Calculator app full screen first. No tap was sent.")
        var nodes=d.readScreen(TouchScreen.CALCULATOR)?:return failed(0,total,"Could not read the Calculator screen. No tap was sent.")
        var done=0
        for(key in keys){
            val name=ShizukuTouchPolicy.keyName(key)
            if(d.cancelled)return stopped(done,total,nodes)
            TouchScreen.problem(nodes,pkg)?.let{return failed(done,total,"$it ${notSent(done)}")}
            val point=TouchScreen.keyPoint(nodes,key)?:return failed(done,total,"Could not find exactly one $name key on screen. ${notSent(done)}")
            if(d.focusedPackage(setOf(pkg))!=pkg)return failed(done,total,"Calculator is no longer in front. ${notSent(done)}")
            if(d.cancelled)return stopped(done,total,nodes)
            val before=TouchScreen.signature(nodes)
            if(!d.tapAt(point.first,point.second))return failed(done,total,"Android rejected the tap on $name. ${notSent(done)}")
            done++
            val after=recheck(d,before)
                ?:return TouchResult(TouchOutcome.DISPATCHED,done,total,"","Tapped $name but could not read the display again.${left(done,total)}")
            if(TouchScreen.problem(after,pkg)!=null)
                return TouchResult(TouchOutcome.DISPATCHED,done,total,"","Tapped $name, then the screen changed.${left(done,total)}")
            if(TouchScreen.signature(after)==before)
                return TouchResult(TouchOutcome.DISPATCHED,done,total,TouchScreen.display(after),"Tapped $name but the display did not change.${left(done,total)}")
            nodes=after
        }
        val shown=TouchScreen.display(nodes)
        val what=if(total==1)"Tapped ${ShizukuTouchPolicy.keyName(keys[0])}" else "Tapped all $total keys"
        return TouchResult(TouchOutcome.VERIFIED,done,total,shown,"$what and checked the display.${if(shown.isNotBlank())" Calculator shows $shown." else ""}")
    }
    /** Reads the screen after a tap, waiting once more if nothing has changed yet. */
    private fun recheck(d:TouchDevice,before:String):List<UiNode>?{
        d.sleep(SETTLE_MS)
        val first=d.readScreen(TouchScreen.CALCULATOR)
        if(first!=null&&TouchScreen.signature(first)!=before)return first
        d.sleep(RECHECK_MS)
        return d.readScreen(TouchScreen.CALCULATOR)?:first
    }

    fun youtube(d:TouchDevice,label:String):TouchResult{
        val labels=ShizukuTouchPolicy.youtubeScreenLabels(label)
        val title=ShizukuTouchPolicy.youtubeTitle(label)
        if(labels.isEmpty())return TouchResult.failed("Unsupported YouTube control. No tap was sent.",1)
        val pkg=awaitFocus(d,ShizukuTouchPolicy.youtubePackages)
            ?:return if(d.cancelled)stopped(0,1,emptyList()) else failed(0,1,"Open YouTube full screen first. No tap was sent.")
        val nodes=d.readScreen(TouchScreen.YOUTUBE)?:return failed(0,1,"Could not read the YouTube screen. No tap was sent.")
        TouchScreen.problem(nodes,pkg)?.let{return failed(0,1,"$it No tap was sent.")}
        val point=TouchScreen.controlPoint(nodes,labels)?:return failed(0,1,
            if(ShizukuTouchPolicy.youtubeOpposite(label)!=null)"No single $title button is visible. Tap the video once to show its controls, then ask again. No tap was sent."
            else "No single $title button is visible. No tap was sent.")
        if(d.focusedPackage(setOf(pkg))!=pkg)return failed(0,1,"YouTube is no longer in front. No tap was sent.")
        if(d.cancelled)return stopped(0,1,emptyList())
        if(!d.tapAt(point.first,point.second))return failed(0,1,"Android rejected the tap.")
        d.sleep(RECHECK_MS)
        val after=d.readScreen(TouchScreen.YOUTUBE)
        val verified=after!=null&&TouchScreen.problem(after,pkg)==null&&TouchScreen.youtubeChanged(label,nodes,after)
        return if(verified)TouchResult(TouchOutcome.VERIFIED,1,1,"","Tapped $title in YouTube and confirmed the change.")
        else TouchResult(TouchOutcome.DISPATCHED,1,1,"","Tapped $title in YouTube. Check the app to confirm the result.")
    }

    /** Setup check: waits up to 10 seconds for Calculator or YouTube and reports what HYDRA can find. Never taps. */
    fun inspect(d:TouchDevice):String{
        val pkg=awaitFocus(d,ShizukuTouchPolicy.packages+ShizukuTouchPolicy.youtubePackages,CHECK_TRIES)
            ?:return if(d.cancelled)"Touch check stopped." else "No supported app came to the front within 10 seconds. Open Calculator or YouTube full screen, then run the check again."
        val youtube=pkg in ShizukuTouchPolicy.youtubePackages
        val app=ShizukuTouchPolicy.appName(pkg)
        val nodes=d.readScreen(if(youtube)TouchScreen.YOUTUBE else TouchScreen.CALCULATOR)?:return "$app is in front, but its screen could not be read."
        val problem=TouchScreen.problem(nodes,pkg)?.let{" Right now: $it"}.orEmpty()
        if(youtube){
            val visible=ShizukuTouchPolicy.youtubeControls.filter{TouchScreen.controlPoint(nodes,ShizukuTouchPolicy.youtubeScreenLabels(it))!=null}.map(ShizukuTouchPolicy::youtubeTitle)
            return "YouTube: ${if(visible.isEmpty())"no supported buttons visible right now" else "visible now: ${visible.joinToString(", ")}"}. No tap was sent.$problem"
        }
        val all=ShizukuTouchPolicy.allKeys
        val missing=all.filter{TouchScreen.keyPoint(nodes,it)==null}.map(ShizukuTouchPolicy::keyName)
        val keys=if(missing.isEmpty())"all ${all.size} keys found" else "${all.size-missing.size} of ${all.size} keys found, missing ${missing.joinToString(" ")}"
        val display=if(TouchScreen.hasKnownDisplay(nodes))"display found" else "display not recognised, so HYDRA checks for any change on screen"
        return "$app: $keys; $display. No tap was sent.$problem"
    }
}
