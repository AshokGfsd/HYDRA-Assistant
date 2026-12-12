package com.hydra.assistant

import java.util.Locale

/** Rules for acting inside other apps. Screen content is data, never instructions. */
object ScreenPolicy {
    /** Payment and banking apps are never operated by HYDRA. */
    val blockedPackages=setOf(
        "com.google.android.apps.nbu.paisa.user","net.one97.paytm","com.phonepe.app","in.org.npci.upiapp",
        "in.amazon.mShop.android.shopping","com.android.systemui","com.hydra.assistant"
    )
    private val secrets=Regex("(?i)(password|passcode|one.time password|\\botp\\b|verification code|enter pin|upi pin|\\bcvv\\b|card number|recovery phrase|security code)")
    /** Buttons HYDRA never presses for you: payments, sending, deleting, account and system changes. */
    private val consequential=Regex("(?i)\\b(pay|payment|buy|purchase|checkout|place order|subscribe|donate|send|post|delete|remove|uninstall|erase|reset|format|factory|sign out|log out|logout|transfer|confirm payment|install)\\b")
    fun screenProblem(nodes:List<UiNode>,pkg:String):String?=when{
        nodes.isEmpty()->"The screen could not be read."
        pkg in blockedPackages->"HYDRA does not operate this app."
        nodes.any{it.pkg!=pkg}->"Another window is in front."
        nodes.any{it.password}->"A password field is on screen."
        nodes.any{it.editable&&(secrets.containsMatchIn(it.text)||secrets.containsMatchIn(it.desc)||secrets.containsMatchIn(it.resource))}->"A code or secret is requested on this screen."
        else->null
    }
    fun blockedTarget(label:String)=consequential.containsMatchIn(label)
    /** `input text` reliably types only this character set. */
    fun typeable(text:String)=text.length in 1..100&&text.all{it in 'a'..'z'||it in 'A'..'Z'||it in '0'..'9'||it in " .,'?!-_@:/+"}
    val keys=setOf("KEYCODE_BACK","KEYCODE_HOME","KEYCODE_ENTER","KEYCODE_MOVE_END","KEYCODE_DEL")
}

/** Picks the element a request refers to, with a confidence score. Never guesses between equal matches. */
object ElementSelector {
    sealed interface Selection
    data class Found(val index:Int,val label:String,val point:Pair<Int,Int>,val score:Double):Selection
    data class Ambiguous(val choices:List<String>):Selection
    data object Missing:Selection
    private const val MIN_SCORE=0.6

    fun norm(s:String)=s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]")," ").replace(Regex("\\s+")," ").trim()
    private fun words(s:String)=norm(s).split(' ').filter{it.isNotEmpty()}
    private val filler=setOf("the","button","icon","tab","option","link")
    /** 1.0 exact, 0.9 exact ignoring "button/icon", 0.8 starts with, 0.7 whole words contained, else word coverage. */
    fun score(label:String,query:String):Double{
        val l=norm(label);val q=norm(query)
        if(l.isEmpty()||q.isEmpty())return 0.0
        if(l==q)return 1.0
        val lw=words(l).filterNot{it in filler};val qw=words(q).filterNot{it in filler}
        if(qw.isEmpty())return 0.0
        if(lw==qw)return 0.9
        if(l.startsWith("$q "))return 0.8
        if(" $l ".contains(" $q "))return 0.7
        val covered=qw.count{it in lw}.toDouble()/qw.size
        return if(covered==1.0)0.65 else covered*0.5
    }
    /** The node that actually receives the tap: itself or its nearest clickable ancestor. */
    fun tapTarget(nodes:List<UiNode>,i:Int):Int?{
        var at=i;var depth=0
        while(at>=0&&depth<8){
            val n=nodes[at]
            if(n.clickable&&n.enabled)return at
            at=n.parent;depth++
        }
        return null
    }
    private fun point(nodes:List<UiNode>,i:Int)=ShizukuTouchPolicy.center(nodes[i].bounds)
    fun select(nodes:List<UiNode>,query:String,candidates:(UiNode)->Boolean={!it.editable}):Selection{
        val best=linkedMapOf<Int,Pair<Double,String>>()
        nodes.forEachIndexed{i,n->
            if(!candidates(n)||n.label.isBlank())return@forEachIndexed
            val s=score(n.label,query)
            if(s<MIN_SCORE)return@forEachIndexed
            val target=tapTarget(nodes,i)?:return@forEachIndexed
            if(point(nodes,target)==null)return@forEachIndexed
            if((best[target]?.first?:0.0)<s)best[target]=s to n.label
        }
        if(best.isEmpty())return Missing
        val ranked=best.entries.sortedByDescending{it.value.first}
        val top=ranked[0]
        val rivals=ranked.drop(1).filter{it.value.first>=top.value.first-0.05&&point(nodes,it.key)!=point(nodes,top.key)}
        if(rivals.isNotEmpty())return Ambiguous((listOf(top)+rivals).map{it.value.second.take(60)}.distinct().take(4))
        return Found(top.key,top.value.second,point(nodes,top.key)!!,top.value.first)
    }
    /** Text a clickable result carries: its description, else the text of everything inside it. */
    fun resultLabel(nodes:List<UiNode>,target:Int):String{
        nodes[target].desc.takeIf{it.isNotBlank()}?.let{return it}
        val texts=nodes.indices.filter{i->i!=target&&inside(nodes,i,target)}.map{nodes[it].text}.filter{it.isNotBlank()}
        return (listOf(nodes[target].text)+texts).filter{it.isNotBlank()}.joinToString(" · ")
    }
    private fun inside(nodes:List<UiNode>,i:Int,ancestor:Int):Boolean{
        var at=nodes[i].parent;var depth=0
        while(at>=0&&depth<12){if(at==ancestor)return true;at=nodes[at].parent;depth++}
        return false
    }
    /** Best media result for a query: most query words, then highest on screen. Ads and controls are skipped. */
    fun bestResult(nodes:List<UiNode>,query:String):Selection{
        val q=words(query).filterNot{it in setOf("song","video","the","official")}
        if(q.isEmpty())return Missing
        val scored=nodes.indices.filter{nodes[it].clickable&&nodes[it].enabled&&!nodes[it].editable&&point(nodes,it)!=null}.mapNotNull{i->
            val label=resultLabel(nodes,i)
            if(label.length<4||Regex("(?i)\\b(sponsored|ad|ads|shop now|install)\\b").containsMatchIn(label))return@mapNotNull null
            val lw=words(label)
            val coverage=q.count{it in lw}.toDouble()/q.size
            if(coverage<MIN_SCORE||norm(label)==norm(query))null else Triple(i,label,coverage)
        }
        if(scored.isEmpty())return Missing
        val top=scored.maxOf{it.third}
        val tops=scored.filter{it.third==top}
        // Full matches: trust the app's own ranking (first on screen). Partial ties: ask.
        if(top<1.0&&tops.size>1)return Ambiguous(tops.map{it.second.take(60)}.take(4))
        val pick=tops.first()
        return Found(pick.first,pick.second,point(nodes,pick.first)!!,pick.third)
    }
}

/** Closed-loop actions in the app in front: observe, act once, observe again, report what changed. */
object ScreenAgent {
    val actions=setOf("observe_app","tap","scroll","type","back","home","play_result")
    private const val LOOKS=3
    private const val WAIT_MS=600L
    private fun result(o:TouchOutcome,m:String,done:Int=if(o==TouchOutcome.VERIFIED||o==TouchOutcome.DISPATCHED)1 else 0)=TouchResult(o,done,1,"",m)
    private fun fail(m:String)=result(TouchOutcome.FAILED,m)
    /** Everything visible, including toggle and focus state. Any effective action changes it. */
    fun signature(nodes:List<UiNode>)=nodes.joinToString("\u0001"){"${it.resource}|${it.text}|${it.desc}|${it.checked}|${it.selected}|${it.focused}"}

    private class Seen(val pkg:String,val nodes:List<UiNode>)
    private fun observe(d:TouchDevice):Seen?{
        val pkg=d.foreground()?:return null
        val nodes=d.readScreen(TouchScreen.APP)?:return null
        return Seen(pkg,nodes)
    }
    private fun afterwards(d:TouchDevice,before:Seen,looks:Int=2):Seen?{
        var latest:Seen?=null
        repeat(looks){
            d.sleep(if(it==0)400 else WAIT_MS)
            latest=observe(d)?:latest
            val now=latest
            if(now!=null&&(now.pkg!=before.pkg||signature(now.nodes)!=signature(before.nodes)))return now
        }
        return latest
    }
    private fun changed(a:Seen,b:Seen?)=b!=null&&(a.pkg!=b.pkg||signature(a.nodes)!=signature(b.nodes))

    fun run(d:TouchDevice,action:String,target:String,text:String):TouchResult{
        if(action !in actions)return fail("Unsupported screen action.")
        if(d.cancelled)return result(TouchOutcome.STOPPED,"Stopped. Nothing was done.")
        return when(action){
            "observe_app"->observeApp(d,target)
            "back"->key(d,"KEYCODE_BACK","Went back.")
            "home"->key(d,"KEYCODE_HOME","Opened the home screen.")
            "tap"->tap(d,target)
            "scroll"->scroll(d,target,text)
            "type"->type(d,target,text)
            else->playResult(d,target)
        }
    }
    private fun observeApp(d:TouchDevice,pkg:String):TouchResult{
        if(pkg.isBlank())return fail("No app to check.")
        repeat(20){
            if(d.cancelled)return result(TouchOutcome.STOPPED,"Stopped.")
            if(d.foreground()==pkg)return result(TouchOutcome.VERIFIED,"The app is in front.")
            d.sleep(250)
        }
        return fail("The app did not come to the front within 5 seconds.")
    }
    private fun ready(d:TouchDevice):Pair<Seen?,String?>{
        val seen=observe(d)?:return null to "Could not read the screen."
        ScreenPolicy.screenProblem(seen.nodes,seen.pkg)?.let{return null to it}
        return seen to null
    }
    private fun key(d:TouchDevice,code:String,done:String):TouchResult{
        val (before,problem)=ready(d)
        if(before==null)return fail("$problem Nothing was done.")
        if(!d.keys(listOf(code)))return fail("Android rejected the key press.")
        val after=afterwards(d,before)
        return if(changed(before,after))result(TouchOutcome.VERIFIED,done) else result(TouchOutcome.DISPATCHED,"Key sent, but the screen did not change.")
    }
    /** Re-reads up to three times so a loading screen has time to show the element. */
    private fun find(d:TouchDevice,pick:(List<UiNode>)->ElementSelector.Selection):Pair<Seen,ElementSelector.Selection>?{
        var last:Pair<Seen,ElementSelector.Selection>?=null
        repeat(LOOKS){attempt->
            if(d.cancelled)return last
            val (seen,_)=ready(d)
            if(seen!=null){
                val selection=pick(seen.nodes)
                last=seen to selection
                if(selection!=ElementSelector.Missing)return last
            }
            if(attempt<LOOKS-1)d.sleep(WAIT_MS)
        }
        return last
    }
    private fun ambiguous(choices:List<String>)=result(TouchOutcome.AMBIGUOUS,"More than one match: ${choices.joinToString("; ")}. Say which one.")
    private fun tapFound(d:TouchDevice,seen:Seen,found:ElementSelector.Found,verb:String):Pair<TouchResult?,Seen?>{
        if(ScreenPolicy.blockedTarget(found.label))return fail("HYDRA won't press “${found.label.take(40)}”. Please do that yourself.") to null
        if(d.foreground()!=seen.pkg)return fail("The app changed before the tap. Nothing was done.") to null
        if(d.cancelled)return result(TouchOutcome.STOPPED,"Stopped. Nothing was done.") to null
        if(!d.tapAt(found.point.first,found.point.second))return fail("Android rejected the tap.") to null
        val after=afterwards(d,seen)
        if(!changed(seen,after))return result(TouchOutcome.DISPATCHED,"$verb “${found.label.take(40)}”, but the screen did not change.") to after
        return null to after
    }
    private fun tap(d:TouchDevice,query:String):TouchResult{
        if(query.isBlank())return fail("Say what to tap.")
        val (seen,selection)=find(d){ElementSelector.select(it,query)}?:return fail("Could not read the screen. Nothing was done.")
        ScreenPolicy.screenProblem(seen.nodes,seen.pkg)?.let{return fail("$it Nothing was done.")}
        return when(selection){
            ElementSelector.Missing->fail("No “${query.take(40)}” on screen. Nothing was done.")
            is ElementSelector.Ambiguous->ambiguous(selection.choices)
            is ElementSelector.Found->{
                val (problem,_)=tapFound(d,seen,selection,"Tapped")
                problem?:result(TouchOutcome.VERIFIED,"Tapped “${selection.label.take(40)}”.")
            }
        }
    }
    private fun scroll(d:TouchDevice,direction:String,until:String):TouchResult{
        if(direction !in setOf("up","down","left","right"))return fail("Scroll up, down, left or right.")
        val swipes=if(until.isBlank())1 else 8
        var (seen,problem)=ready(d)
        repeat(swipes){
            val now=seen?:return fail("$problem Nothing was done.")
            if(until.isNotBlank()){
                val found=ElementSelector.select(now.nodes,until)
                if(found is ElementSelector.Found)return result(TouchOutcome.VERIFIED,"“${found.label.take(40)}” is on screen.")
            }
            if(d.cancelled)return result(TouchOutcome.STOPPED,"Stopped scrolling.")
            val area=now.nodes.filter{it.scrollable}.mapNotNull{n->bounds(n.bounds)}.maxByOrNull{(it[2]-it[0])*(it[3]-it[1])}
                ?:now.nodes.firstNotNullOfOrNull{bounds(it.bounds)}?:return fail("No scrollable area found.")
            val (x1,y1,x2,y2)=area
            val cx=(x1+x2)/2;val cy=(y1+y2)/2;val h=(y2-y1);val w=(x2-x1)
            val (sx,sy,ex,ey)=when(direction){
                "down"->listOf(cx,y1+h*3/4,cx,y1+h/4)
                "up"->listOf(cx,y1+h/4,cx,y1+h*3/4)
                "right"->listOf(x1+w*3/4,cy,x1+w/4,cy)
                else->listOf(x1+w/4,cy,x1+w*3/4,cy)
            }
            if(!d.swipe(sx,sy,ex,ey,300))return fail("Android rejected the swipe.")
            val after=afterwards(d,now)
            if(!changed(now,after))return if(until.isBlank())result(TouchOutcome.DISPATCHED,"Swiped, but nothing moved. The list may be at its end.")
                else fail("Reached the end without finding “${until.take(40)}”.")
            ScreenPolicy.screenProblem(after!!.nodes,after.pkg)?.let{return fail("$it Stopped scrolling.")}
            seen=after;problem=null
        }
        if(until.isBlank())return result(TouchOutcome.VERIFIED,"Scrolled $direction.")
        val last=seen
        if(last!=null){val f=ElementSelector.select(last.nodes,until);if(f is ElementSelector.Found)return result(TouchOutcome.VERIFIED,"“${f.label.take(40)}” is on screen.")}
        return fail("Scrolled 8 times without finding “${until.take(40)}”.")
    }
    private fun bounds(raw:String):List<Int>?{
        val m=Regex("""\[(\d{1,5}),(\d{1,5})\]\[(\d{1,5}),(\d{1,5})\]""").matchEntire(raw)?:return null
        val v=m.groupValues.drop(1).map{it.toInt()}
        return v.takeIf{it[0]<it[2]&&it[1]<it[3]}
    }
    private fun searchy(n:UiNode)=Regex("(?i)search").containsMatchIn(n.resource+" "+n.desc+" "+n.text)
    private fun type(d:TouchDevice,field:String,text:String):TouchResult{
        if(!ScreenPolicy.typeable(text))return fail("HYDRA can type up to 100 English letters, digits and simple punctuation for now.")
        val (seen,problem)=ready(d)
        if(seen==null)return fail("$problem Nothing was typed.")
        val editables=seen.nodes.indices.filter{seen.nodes[it].editable&&seen.nodes[it].enabled&&ShizukuTouchPolicy.center(seen.nodes[it].bounds)!=null}
        val index=when{
            field.isNotBlank()->when(val s=ElementSelector.select(seen.nodes,field){it.editable}){
                is ElementSelector.Found->s.index
                is ElementSelector.Ambiguous->return ambiguous(s.choices)
                ElementSelector.Missing->editables.singleOrNull()?:return fail("No “${field.take(40)}” field on screen. Nothing was typed.")
            }
            else->editables.firstOrNull{seen.nodes[it].focused}?:editables.singleOrNull()
                ?:return if(editables.isEmpty())fail("No text field is visible. Tap the search button first.") else ambiguous(editables.map{seen.nodes[it].label.ifBlank{"text field"}})
        }
        val node=seen.nodes[index]
        if(d.foreground()!=seen.pkg)return fail("The app changed. Nothing was typed.")
        if(!node.focused){
            val p=ShizukuTouchPolicy.center(node.bounds)!!
            if(!d.tapAt(p.first,p.second))return fail("Android rejected the tap on the field.")
            d.sleep(300)
        }
        // Clear what is there, then type once.
        if(node.text.isNotEmpty()&&!d.keys(listOf("KEYCODE_MOVE_END")+List(node.text.length.coerceAtMost(120)){"KEYCODE_DEL"}))return fail("Could not clear the field.")
        if(d.cancelled)return result(TouchOutcome.STOPPED,"Stopped. Nothing was typed.")
        if(!d.typeText(text))return fail("Android rejected the text.")
        d.sleep(300)
        val after=observe(d)
        val typed=after?.nodes?.any{it.editable&&ElementSelector.norm(it.text).contains(ElementSelector.norm(text))}==true
        if(!typed)return result(TouchOutcome.DISPATCHED,"Typed, but HYDRA could not see the text in the field.")
        if(!searchy(node))return result(TouchOutcome.VERIFIED,"Typed “$text”. Not submitted.")
        if(!d.keys(listOf("KEYCODE_ENTER")))return result(TouchOutcome.DISPATCHED,"Typed “$text”, but could not submit the search.")
        val results=afterwards(d,after!!,3)
        return if(changed(after,results))result(TouchOutcome.VERIFIED,"Searched for “$text”.") else result(TouchOutcome.DISPATCHED,"Typed “$text” and pressed Search; results not confirmed.")
    }
    private val playerLabels=setOf("pause video","play video","pause","play","minimize","exit full screen","full screen")
    private fun player(nodes:List<UiNode>)=nodes.any{ElementSelector.norm(it.desc) in playerLabels||it.resource.contains("player",true)}
    private fun playResult(d:TouchDevice,query:String):TouchResult{
        if(query.isBlank())return fail("Say what to play.")
        val (seen,selection)=find(d){ElementSelector.bestResult(it,query)}?:return fail("Could not read the screen. Nothing was played.")
        ScreenPolicy.screenProblem(seen.nodes,seen.pkg)?.let{return fail("$it Nothing was played.")}
        return when(selection){
            ElementSelector.Missing->fail("No result matching “${query.take(40)}” is visible. Nothing was played.")
            is ElementSelector.Ambiguous->ambiguous(selection.choices)
            is ElementSelector.Found->{
                val hadPlayer=player(seen.nodes)
                val (problem,after)=tapFound(d,seen,selection,"Opened")
                if(problem!=null)return problem
                var now=after
                repeat(3){ if(now!=null&&player(now!!.nodes)&&(!hadPlayer||signature(now!!.nodes)!=signature(seen.nodes)))return result(TouchOutcome.VERIFIED,"Playing “${selection.label.take(60)}”.");d.sleep(WAIT_MS);now=observe(d)}
                result(TouchOutcome.DISPATCHED,"Opened “${selection.label.take(60)}”; playback not confirmed.")
            }
        }
    }
}
