package com.hydra.assistant

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/** One node of a `uiautomator dump`, limited to what HYDRA needs. Nothing is stored or uploaded. */
data class UiNode(
    val pkg:String,val text:String="",val desc:String="",val resource:String="",val className:String="",
    val bounds:String="",val clickable:Boolean=false,val enabled:Boolean=true,val password:Boolean=false,
    val scrollable:Boolean=false,val focused:Boolean=false,val checked:Boolean=false,val selected:Boolean=false,
    /** Index of the parent node in the dump, or -1 for the root. */
    val parent:Int=-1
){
    val editable:Boolean get()=className.contains("EditText")
    val label:String get()=desc.ifBlank{text}.trim()
}
data class DumpLimits(val nodes:Int,val bytes:Int)
enum class TouchOutcome(val title:String){VERIFIED("Verified"),DISPATCHED("Dispatched · not verified"),FAILED("Failed"),STOPPED("Stopped"),AMBIGUOUS("Needs your choice")}

/** Result passed back over the Shizuku binder as five strings. */
data class TouchResult(val outcome:TouchOutcome,val done:Int,val total:Int,val display:String,val message:String){
    fun encode():Array<String> =arrayOf(outcome.name,done.toString(),total.toString(),display,message)
    companion object{
        fun failed(message:String,total:Int=0)=TouchResult(TouchOutcome.FAILED,0,total.coerceIn(0,ShizukuTouchPolicy.MAX_KEYS),"",message)
        fun decode(raw:Array<String>?):TouchResult?{
            if(raw==null||raw.size!=5)return null
            val outcome=TouchOutcome.entries.firstOrNull{it.name==raw[0]}?:return null
            val done=raw[1].toIntOrNull()?:return null
            val total=raw[2].toIntOrNull()?:return null
            if(done<0||total<0||done>total||total>ShizukuTouchPolicy.MAX_KEYS)return null
            return TouchResult(outcome,done,total,raw[3].take(64),raw[4].take(400))
        }
    }
}

object TouchScreen {
    val CALCULATOR=DumpLimits(600,262144)
    val YOUTUBE=DumpLimits(1500,1048576)
    /** Any other app: larger trees such as Settings or long lists. */
    val APP=DumpLimits(2500,2097152)

    /** Parses uiautomator XML. Rejects DOCTYPE/entities, malformed input and oversized trees. */
    fun parse(xml:String,maxNodes:Int):List<UiNode>?{
        if(xml.isBlank()||xml.contains("<!DOCTYPE",true)||xml.contains("<!ENTITY",true))return null
        val nodes=ArrayList<UiNode>()
        val stack=ArrayDeque<Int>()
        return try{
            val factory=SAXParserFactory.newInstance().apply{isNamespaceAware=false;isValidating=false}
            factory.newSAXParser().parse(InputSource(StringReader(xml)),object:DefaultHandler(){
                override fun startElement(uri:String?,localName:String?,qName:String?,attributes:Attributes){
                    val name=qName?.ifEmpty{null}?:localName.orEmpty()
                    if(name!="node")return
                    if(nodes.size>=maxNodes)throw SAXException("node limit")
                    fun a(key:String)=value(attributes,key)
                    nodes+=UiNode(a("package"),a("text"),a("content-desc"),a("resource-id"),a("class"),a("bounds"),
                        a("clickable")=="true",a("enabled")=="true",a("password")=="true",
                        a("scrollable")=="true",a("focused")=="true",a("checked")=="true",a("selected")=="true",
                        stack.lastOrNull()?:-1)
                    stack.addLast(nodes.lastIndex)
                }
                override fun endElement(uri:String?,localName:String?,qName:String?){
                    val name=qName?.ifEmpty{null}?:localName.orEmpty()
                    if(name=="node")stack.removeLastOrNull()
                }
            })
            nodes
        }catch(_:Exception){null}
    }
    private fun value(attributes:Attributes,name:String):String{
        attributes.getValue(name)?.let{return it}
        for(i in 0 until attributes.length){
            if(attributes.getQName(i)==name||attributes.getLocalName(i)==name)return attributes.getValue(i).orEmpty()
        }
        return ""
    }

    /** Why this screen must not be touched, or null when it is safe. */
    fun problem(nodes:List<UiNode>,pkg:String):String?=when{
        nodes.isEmpty()->"The screen could not be read."
        nodes.any{it.pkg!=pkg}->"Another window is in front."
        nodes.any{it.password}->"A password field is on screen."
        nodes.any{SmartTouchPolicy.sensitiveLabel(it.text)||SmartTouchPolicy.sensitiveLabel(it.desc)}->"Sign-in or payment text is on screen."
        else->null
    }
    private fun unique(nodes:List<UiNode>):Pair<Int,Int>? =
        nodes.mapNotNull{ShizukuTouchPolicy.center(it.bounds)}.toSet().singleOrNull()
    fun keyPoint(nodes:List<UiNode>,key:String)=
        unique(nodes.filter{it.enabled&&it.clickable&&ShizukuTouchPolicy.nodeKey(it.text,it.desc,it.resource)==key})
    fun controlPoint(nodes:List<UiNode>,labels:Set<String>)=
        unique(nodes.filter{n->n.enabled&&n.clickable&&!n.className.contains("EditText")&&
            (SmartTouchPolicy.label(n.desc) in labels||SmartTouchPolicy.label(n.text) in labels)})

    private val formulaIds=listOf("formula","calc_edt_formula","expression","input")
    private val resultIds=listOf("result_final","result_preview","result","calc_tv_result")
    private fun suffix(n:UiNode)=n.resource.substringAfterLast('/')
    private fun isKey(n:UiNode)=n.clickable&&ShizukuTouchPolicy.nodeKey(n.text,n.desc,n.resource)!=null
    /** Everything on screen except the keypad. A tap that worked changes it. */
    fun signature(nodes:List<UiNode>)=nodes.filterNot(::isKey).joinToString("\u0001"){"${suffix(it)}|${it.text}|${it.desc}"}
    fun hasKnownDisplay(nodes:List<UiNode>)=nodes.any{suffix(it) in formulaIds||suffix(it) in resultIds}
    /** Short readable display text: known formula/result views, else the last two non-key texts with digits. */
    fun display(nodes:List<UiNode>):String{
        val known=(formulaIds+resultIds).mapNotNull{id->
            nodes.firstOrNull{suffix(it)==id}?.let{n->n.text.ifBlank{n.desc}.trim().takeIf{t->t.isNotBlank()}}
        }.distinct()
        val parts=known.ifEmpty{nodes.filterNot(::isKey).map{it.text.trim()}.filter{t->t.any(Char::isDigit)}.takeLast(2)}
        return parts.joinToString(" · ").filter{!it.isISOControl()}.take(64)
    }
    /** Evidence that a YouTube tap did what was asked. Next/previous cannot be confirmed this way. */
    fun youtubeChanged(label:String,before:List<UiNode>,after:List<UiNode>):Boolean{
        fun visible(nodes:List<UiNode>,l:String)=controlPoint(nodes,ShizukuTouchPolicy.youtubeScreenLabels(l))!=null
        fun editing(nodes:List<UiNode>)=nodes.any{it.className.contains("EditText")}
        return when(label){
            "play"->visible(after,"pause")&&!visible(after,"play")
            "pause"->visible(after,"play")&&!visible(after,"pause")
            "search"->editing(after)&&!editing(before)
            else->false
        }
    }
}
