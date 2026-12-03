package com.hydra.assistant
import kotlin.math.hypot
import kotlin.math.max
/** A spatial wipe, not a uniform color interpolation. Coordinates are view pixels. */
object ColorWave {
    const val DURATION_MS=780L
    fun radius(progress:Float,x:Float,y:Float,width:Float,height:Float):Float{
        val far=hypot(max(x,width-x),max(y,height-y))
        val t=progress.coerceIn(0f,1f)
        return far*(1f-(1f-t)*(1f-t))
    }
}
