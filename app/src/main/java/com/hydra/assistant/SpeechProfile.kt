package com.hydra.assistant
import android.content.Context
import org.json.JSONArray

/** Explicit user-entered vocabulary, not speaker identification or acoustic training. */
object SpeechProfile{
    fun clean(raw:List<String>):List<String> = raw.map{it.trim()}.filter{it.length in 1..60&&!it.any{c->c.isISOControl()}}.distinct().take(16)
    fun load(ctx:Context):List<String>{
        val p=ctx.getSharedPreferences("hydra_speech_profile",0)
        return runCatching{val a=JSONArray(p.getString("phrases","[]"));clean((0 until a.length()).map{a.getString(it)})}.getOrDefault(emptyList())
    }
    fun save(ctx:Context,phrases:List<String>){ctx.getSharedPreferences("hydra_speech_profile",0).edit().putString("phrases",JSONArray(clean(phrases)).toString()).apply()}
}
