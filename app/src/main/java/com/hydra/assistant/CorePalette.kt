package com.hydra.assistant

enum class CorePalette(val label:String,val rgb:Int,val hue:Int){
    TEAL("Aqua",0x55F5DC,170), BLUE("Sapphire",0x78B9FF,212),
    VIOLET("Amethyst",0xB49AFF,255), ROSE("Crimson",0xFF5275,348),
    GOLD("Amber",0xFFC26C,35), EMERALD("Jade",0x71E6A4,145);
    val argb:Int get()=rgb or 0xFF000000.toInt()
    fun next()=entries[(ordinal+1)%entries.size]
    companion object{
        fun fromSaved(raw:String?,fallback:CorePalette=TEAL)=entries.firstOrNull{it.name==raw}?:fallback
    }
}
