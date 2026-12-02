package com.hydra.assistant

import android.content.Context
import android.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow

enum class StudioTheme(val title:String,val edition:String,val description:String,val accent:Int,val bright:Int,val deep:Int,val background:Int,val surface:Int,val ink:Int,val muted:Int){
    NEURAL("Neural","01","Holographic intelligence",0xFF55F5DC.toInt(),0xFFD7FFF9.toInt(),0xFF187D91.toInt(),0xFF071016.toInt(),0xFF122A35.toInt(),0xFFEAFBFF.toInt(),0xFF91B5BE.toInt()),
    AZURE("Azure","02","Blue liquid metal",0xFF78B9FF.toInt(),0xFFE2EFFF.toInt(),0xFF2859A1.toInt(),0xFF090E15.toInt(),0xFF192635.toInt(),0xFFF3F7FF.toInt(),0xFFA3B6CB.toInt()),
    CRIMSON("Crimson","03","Red liquid metal",0xFFFF5275.toInt(),0xFFFFE5E1.toInt(),0xFFAA243D.toInt(),0xFF16090F.toInt(),0xFF30202B.toInt(),0xFFFFF1F3.toInt(),0xFFC1A4B0.toInt());
    fun tint(phase:HydraPhase):Int=when(phase){
        HydraPhase.IDLE->mixColor(accent,muted,.25f)
        HydraPhase.LISTENING->accent
        HydraPhase.THINKING->mixColor(accent,0xFFC1A0FF.toInt(),.38f)
        HydraPhase.PROCESSING->mixColor(accent,bright,.32f)
        HydraPhase.SPEAKING->bright
    }
}
data class StudioPreferences(val theme:StudioTheme=StudioTheme.NEURAL,val reduceMotion:Boolean=false,val voice:Boolean=true,val glow:Boolean=true,val initialColor:CorePalette=CorePalette.TEAL,val coreColor:CorePalette=initialColor)
object StudioAppearance{
    private var initialized=false
    val flow=MutableStateFlow(StudioPreferences())
    fun initialize(ctx:Context){
        if(initialized)return
        val p=ctx.getSharedPreferences("hydra_appearance",Context.MODE_PRIVATE)
        val theme=runCatching{StudioTheme.valueOf(p.getString("theme","NEURAL").orEmpty())}.getOrDefault(StudioTheme.NEURAL)
        val fallback=when(theme){StudioTheme.NEURAL->CorePalette.TEAL;StudioTheme.AZURE->CorePalette.BLUE;StudioTheme.CRIMSON->CorePalette.ROSE}
        val color=CorePalette.fromSaved(p.getString("initial_core_color",null),fallback)
        flow.value=StudioPreferences(theme,p.getBoolean("reduce_motion",false),p.getBoolean("voice",true),p.getBoolean("glow",true),color,color)
        initialized=true
    }
    fun set(ctx:Context,value:StudioPreferences){
        initialize(ctx)
        ctx.getSharedPreferences("hydra_appearance",Context.MODE_PRIVATE).edit().putString("theme",value.theme.name)
            .putBoolean("reduce_motion",value.reduceMotion).putBoolean("voice",value.voice).putBoolean("glow",value.glow)
            .putString("initial_core_color",value.initialColor.name).apply()
        flow.value=value
    }
    fun chooseInitial(ctx:Context,color:CorePalette){initialize(ctx);set(ctx,flow.value.copy(initialColor=color,coreColor=color))}
    fun cycleColor(ctx:Context){initialize(ctx);val old=flow.value;flow.value=old.copy(coreColor=old.coreColor.next())}
    fun resetColor(ctx:Context){initialize(ctx);flow.value=flow.value.copy(coreColor=flow.value.initialColor)}
}
fun studioAlpha(color:Int,alpha:Int)=Color.argb(alpha.coerceIn(0,255),Color.red(color),Color.green(color),Color.blue(color))
fun mixColor(a:Int,b:Int,f:Float):Int{
    val t=f.coerceIn(0f,1f)
    fun mix(x:Int,y:Int)=(x+(y-x)*t).toInt()
    return Color.rgb(mix(Color.red(a),Color.red(b)),mix(Color.green(a),Color.green(b)),mix(Color.blue(a),Color.blue(b)))
}
