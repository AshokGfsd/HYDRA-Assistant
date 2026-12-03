package com.hydra.assistant

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Native perspective particle core and sculpted metallic core. Audio deformation is measured, never randomized. */
class StudioCoreView(ctx:Context):View(ctx){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape=Path()
    private val bands=FloatArray(8)
    private val current=FloatArray(8)
    private val points=Array(320){i->
        val y=1.0-2.0*i/319.0
        val r=sqrt(max(0.0,1-y*y));val a=i*PI*(3-sqrt(5.0))
        floatArrayOf((r*cos(a)).toFloat(),y.toFloat(),(r*sin(a)).toFloat())
    }
    private var pref=StudioPreferences()
    private var phase=HydraPhase.IDLE
    private var level=0f
    private var smooth=0f
    private var enabled=false
    private var angleX=.3f
    private var angleY=.5f
    private var downX=0f
    private var downY=0f
    private var lastX=0f
    private var lastY=0f
    private var dragging=false
    private var moved=false
    private var colorChanged=0L
    private var colorFrom=CorePalette.TEAL.argb
    private var touchOrigin:Pair<Float,Float>?=null
    private var waveX=0f
    private var waveY=0f
    private val wavePath=Path()
    init{contentDescription="HYDRA core. Tap to change color, drag to rotate."}
    fun active(value:Boolean){if(enabled!=value){enabled=value;invalidate()}}
    fun update(prefs:StudioPreferences,state:AssistantState){
        if(pref.coreColor!=prefs.coreColor){
            val origin=touchOrigin
            touchOrigin=null
            colorFrom=pref.coreColor.argb
            colorChanged=if(origin!=null&&!prefs.reduceMotion)SystemClock.uptimeMillis() else 0L
            if(origin!=null){waveX=origin.first;waveY=origin.second}
        }
        pref=prefs;phase=state.phase
        val audio=phase==HydraPhase.LISTENING||phase==HydraPhase.SPEAKING
        level=if(audio)state.micLevel.coerceIn(0f,1f) else 0f
        for(i in bands.indices)bands[i]=if(audio)state.bands.getOrElse(i){0f}.coerceIn(0f,1f) else 0f
        invalidate()
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        if(!isClickable)return false
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{downX=e.x;downY=e.y;lastX=e.x;lastY=e.y;dragging=true;moved=false;parent?.requestDisallowInterceptTouchEvent(true);return true}
            MotionEvent.ACTION_MOVE->{if(hypot((e.x-downX).toDouble(),(e.y-downY).toDouble())>android.view.ViewConfiguration.get(context).scaledTouchSlop)moved=true
                if(!pref.reduceMotion){angleY+=(e.x-lastX)*.009f;angleX=(angleX+(e.y-lastY)*.009f).coerceIn(-1.3f,1.3f);invalidate()}
                lastX=e.x;lastY=e.y;return true}
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{dragging=false;parent?.requestDisallowInterceptTouchEvent(false);if(e.actionMasked==MotionEvent.ACTION_UP&&!moved){val r=min(width*.27f,height*.31f);if(hypot(downX-width*.5f,downY-height*.46f)<=r*1.4f){touchOrigin=downX to downY;performClick()}};return true}
        }
        return true
    }
    override fun performClick():Boolean{
        if(colorChanged!=0L&&SystemClock.uptimeMillis()-colorChanged<ColorWave.DURATION_MS){touchOrigin=null;return true}
        if(touchOrigin==null)touchOrigin=width*.5f to height*.46f
        super.performClick()
        return true
    }
    override fun onDraw(c:Canvas){
        if(!enabled||width<=0||height<=0)return
        val now=SystemClock.uptimeMillis()
        val progress=if(pref.reduceMotion||colorChanged==0L)1f else ((now-colorChanged).toFloat()/ColorWave.DURATION_MS).coerceIn(0f,1f)
        val x=width*.5f;val y=height*.46f;val r=min(width*.27f,height*.31f)
        val audio=phase==HydraPhase.LISTENING||phase==HydraPhase.SPEAKING
        smooth+=(level-smooth)*.28f
        for(i in bands.indices)current[i]+=(bands[i]-current[i])*.28f
        val time=if(pref.reduceMotion||phase==HydraPhase.IDLE)0f else (now%24000L)/1000f
        val accent=pref.coreColor.argb
        if(progress<1f){
            val radius=ColorWave.radius(progress,waveX,waveY,width.toFloat(),height.toFloat())
            wavePath.reset();wavePath.addCircle(waveX,waveY,radius,Path.Direction.CW)
            c.save();c.clipOutPath(wavePath);drawCore(c,x,y,r,colorFrom,time,audio);c.restore()
            c.save();c.clipPath(wavePath);drawCore(c,x,y,r,accent,time,audio);c.restore()
            // Bright front confined to the orb, so no rectangular or whole-panel flash.
            c.save();val sphere=Path();sphere.addCircle(x,y,r*1.45f,Path.Direction.CW);c.clipPath(sphere)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=max(1f,r*.025f)
            paint.color=studioAlpha(mixColor(accent,Color.WHITE,.25f),((1-progress)*140).toInt())
            c.drawCircle(waveX,waveY,radius,paint);paint.style=Paint.Style.FILL;c.restore()
        }else{
            colorChanged=0L;drawCore(c,x,y,r,accent,time,audio)
        }
        val available=current.any{it>.002f}
        paint.strokeCap=Paint.Cap.ROUND;paint.strokeWidth=max(1.5f,width*.0035f)
        val spacing=min(width*.025f,9f*resources.displayMetrics.density)
        val radius=ColorWave.radius(progress,waveX,waveY,width.toFloat(),height.toFloat())
        for(i in 0..24){
            val k=(i*7f/24).toInt().coerceAtMost(7)
            val value=if(audio){if(available)current[k] else smooth}else 0f
            val h=height*(.008f+.055f*value);val px=x+(i-12)*spacing
            val barColor=if(progress>=1f||hypot(px-waveX,height*.94f-waveY)<=radius)accent else colorFrom
            paint.color=studioAlpha(barColor,if(audio)(90+value*155).toInt()else 75)
            c.drawLine(px,height*.94f-h,px,height*.94f+h,paint)
        }
        if(enabled&&isShown&&!pref.reduceMotion&&(phase!=HydraPhase.IDLE||progress<1f))postInvalidateDelayed(32)
    }
    private fun drawCore(c:Canvas,x:Float,y:Float,r:Float,accent:Int,time:Float,audio:Boolean){
        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(x,y,r*1.9f,intArrayOf(studioAlpha(accent,(52+smooth*45).toInt()),studioAlpha(mixColor(accent,Color.BLACK,.6f),24),Color.TRANSPARENT),floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(x,y,r*1.9f,paint);paint.shader=null
        if(pref.theme==StudioTheme.NEURAL)neural(c,x,y,r,accent,time,audio) else metal(c,x,y,r,accent,time,audio)
    }
    private fun neural(c:Canvas,x:Float,y:Float,r:Float,accent:Int,t:Float,audio:Boolean){
        val rot=angleY+t*(if(phase==HydraPhase.THINKING).8f else .18f)
        val cy=cos(rot);val sy=sin(rot);val cx=cos(angleX);val sx=sin(angleX)
        val highlight=mixColor(accent,Color.WHITE,.48f)
        val shadow=mixColor(accent,Color.BLACK,.62f)
        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(x,y,r*.65f,intArrayOf(studioAlpha(highlight,220),studioAlpha(accent,115),Color.TRANSPARENT),floatArrayOf(0f,.23f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(x,y,r*.65f,paint);paint.shader=null
        for(i in points.indices){
            val a=points[i];val z=a[2];val b=current[i%8]
            val scale=1f+if(audio)smooth*.13f+b*.22f else 0f
            val xx=(a[0]*cy+z*sy)*scale;val zz=(-a[0]*sy+z*cy)*scale
            val yy=(a[1]*cx-zz*sx)*scale;val depth=a[1]*sx+zz*cx
            val perspective=4.8f/(4.8f-depth)
            val bright=((depth+1.2f)/2.4f).coerceIn(0f,1f)
            paint.color=studioAlpha(mixColor(shadow,highlight,bright),(75+bright*170).toInt())
            c.drawCircle(x+xx*r*perspective,y+yy*r*perspective,max(.8f,r*(.009f+bright*.008f)),paint)
        }
        paint.style=Paint.Style.STROKE;paint.strokeWidth=max(1f,r*.012f)
        c.save();c.rotate(-24f+t*7,x,y);paint.color=studioAlpha(accent,145)
        c.drawOval(x-r*1.52f,y-r*.60f,x+r*1.52f,y+r*.60f,paint);c.restore()
        c.save();c.rotate(49f-t*5,x,y);paint.color=studioAlpha(highlight,95)
        c.drawOval(x-r*1.44f,y-r*.46f,x+r*1.44f,y+r*.46f,paint);c.restore()
        val rr=r*(1.25f+smooth*.07f)
        for(i in 0..71){
            val a=i*PI*2/72;val b=current[i%8]
            val len=r*(if(i%6==0).10f else .04f)+if(audio)b*r*.12f else 0f
            paint.color=studioAlpha(accent,if(i%6==0)160 else 55)
            c.drawLine(x+(cos(a)*rr).toFloat(),y+(sin(a)*rr).toFloat(),x+(cos(a)*(rr+len)).toFloat(),y+(sin(a)*(rr+len)).toFloat(),paint)
        }
        paint.style=Paint.Style.FILL
    }
    private fun metal(c:Canvas,x:Float,y:Float,r:Float,accent:Int,t:Float,audio:Boolean){
        val highlight=mixColor(accent,Color.WHITE,.48f)
        val shadow=mixColor(accent,Color.BLACK,.62f)
        shape.reset()
        for(i in 0..160){
            val a=i*PI*2/160
            val b=i%160/20f;val k=b.toInt();val frac=b-k
            val amp=current[k]*(1-frac)+current[(k+1)%8]*frac
            val form=1f+.10f*sin(a*3+angleY+t*.55).toFloat()+.07f*cos(a*5-angleX-t*.4).toFloat()+.027f*sin(a*9+t*.7).toFloat()
            val radius=r*(form+if(audio)smooth*.13f+amp*.16f else 0f)
            val px=x+(cos(a)*radius).toFloat();val py=y+(sin(a)*radius).toFloat()
            if(i==0)shape.moveTo(px,py)else shape.lineTo(px,py)
        }
        shape.close()
        paint.style=Paint.Style.FILL
        paint.shader=LinearGradient(x-r,y-r,x+r,y+r,intArrayOf(highlight,mixColor(accent,Color.WHITE,.55f),shadow,0xFF070B12.toInt(),accent,highlight,shadow,0xFF090C14.toInt()),floatArrayOf(0f,.10f,.23f,.39f,.53f,.65f,.82f,1f),Shader.TileMode.CLAMP)
        c.drawPath(shape,paint);paint.shader=null
        c.save();c.clipPath(shape)
        paint.shader=RadialGradient(x-r*.39f,y-r*.49f,r*1.3f,intArrayOf(studioAlpha(Color.WHITE,235),studioAlpha(highlight,135),Color.TRANSPARENT,studioAlpha(shadow,110)),floatArrayOf(0f,.16f,.5f,1f),Shader.TileMode.CLAMP)
        c.drawRect(x-r*1.4f,y-r*1.4f,x+r*1.4f,y+r*1.4f,paint);paint.shader=null
        val reflect=Path()
        for(i in 0..2){
            val offset=r*(i*.42f-.35f)
            reflect.reset();reflect.moveTo(x-r*1.4f,y+offset)
            reflect.cubicTo(x-r*.4f,y+offset-r*.75f,x+r*.3f,y+offset+r*.62f,x+r*1.4f,y+offset-r*.15f)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=r*(.08f+i*.018f)
            paint.shader=LinearGradient(x-r,y+offset,x+r,y+offset,Color.TRANSPARENT,studioAlpha(highlight,165),Shader.TileMode.CLAMP)
            c.drawPath(reflect,paint);paint.shader=null
        }
        c.restore()
        paint.style=Paint.Style.STROKE;paint.strokeWidth=max(1f,r*.014f);paint.color=studioAlpha(highlight,155)
        c.drawPath(shape,paint)
        paint.color=studioAlpha(accent,100);c.drawOval(x-r*1.58f,y+r*.56f,x+r*1.58f,y+r*.90f,paint)
        paint.color=studioAlpha(accent,45);c.drawOval(x-r*1.75f,y+r*.50f,x+r*1.75f,y+r*.96f,paint)
        paint.style=Paint.Style.FILL
    }
}
