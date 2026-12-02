package com.hydra.assistant

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.math.*

private val ice = Color.rgb(230,248,255)
private val cyan = Color.rgb(55,222,255)
private val dim = Color.rgb(132,182,204)
private fun Context.dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
private fun colorAlpha(color: Int, a: Int) = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))

/** Native, interactive HUD. No full-screen image, video or permanent animation. */
class HydraHud(
    private val ctx: Context,
    private val onSpeak: () -> Unit,
    private val onCommand: (String) -> Unit,
    private val onSettings: () -> Unit,
    private val onClose: () -> Unit,
    private val onStop: () -> Unit
) : FrameLayout(ctx) {
    private val orb = HydraCore(ctx)
    private val waveform = HydraWave(ctx)
    private val wake = label("STANDBY  /  HEY HYDRA", 13f, cyan, true)
    private val message = label("What can I do for you?", 19f, ice, false)
    private val transcript = label("", 12f, dim, false)
    private val inputRow = LinearLayout(ctx)
    private val input = EditText(ctx)
    private val mic = action("●  SPEAK", onSpeak)
    private val stop = action("STOP", onStop)
    private val controls = ArrayList<TextView>()
    private val column = LinearLayout(ctx)
    private fun dp(n: Int) = ctx.dp(n)
    private fun label(value: String, sp: Float, tint: Int, bold: Boolean) = TextView(ctx).apply {
        text = value; textSize = sp; setTextColor(tint); gravity = Gravity.CENTER
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.create("sans-serif", Typeface.NORMAL)
        includeFontPadding = false; setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    private fun action(value: String, callback: () -> Unit) = label(value, 14f, ice, true).apply {
        background = RippleDrawable(ColorStateList.valueOf(0x3340DCFF), HudPanel(), null)
        minHeight = dp(48); isClickable = true; isFocusable = true
        setOnClickListener { callback() }
    }
    private fun add(v: View, height: Int = -2, margin: Int = 7) {
        column.addView(v, LinearLayout.LayoutParams(-1, if (height < 0) height else dp(height)).apply { topMargin = dp(margin) })
    }
    private fun pair(first: TextView, second: TextView) {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(first, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(6) })
        row.addView(second, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(6) })
        add(row)
    }
    init {
        setBackgroundColor(0xFF03101C.toInt())
        addView(HudBackdrop(ctx), FrameLayout.LayoutParams(-1, -1))
        val scroll = ScrollView(ctx).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; clipToPadding = false }
        addView(scroll, FrameLayout.LayoutParams(-1, -1))
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        column.setPadding(dp(20), dp(16), dp(20), dp(14))
        scroll.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val brand = ImageView(ctx).apply { setImageResource(R.drawable.hydra_mark); scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = "HYDRA emblem" }
        column.addView(brand, LinearLayout.LayoutParams(dp(60), dp(52)))
        add(label("H Y D R A", 29f, ice, true).apply { letterSpacing = .1f }, margin = 1)
        add(label("A I   V O I C E   A S S I S T A N T", 10f, dim, true), margin = 3)
        val screenDp = ctx.resources.displayMetrics.heightPixels / ctx.resources.displayMetrics.density
        add(orb, (screenDp * .29f).toInt().coerceIn(180, 300), 2)
        add(wake.apply { background = HudPanel(); minHeight = dp(43); letterSpacing = .045f }, margin = 2)
        add(message.apply { background = HudPanel(); minHeight = dp(58); setPadding(dp(12),dp(12),dp(12),dp(12)) })
        add(transcript, margin = 4)
        val lock = action("⌑  Lock phone") { onCommand("lock my phone") }
        val data = action("⇅  Mobile data ON") { onCommand("turn on mobile data") }.apply {
            setOnLongClickListener { onCommand("turn off mobile data"); true }
            contentDescription = "Turn on mobile data. Long press to turn off."
        }
        val hotspot = action("◉  Hotspot") { onCommand("turn on hotspot") }.apply {
            setOnLongClickListener { onCommand("turn off hotspot"); true }
            contentDescription = "Request hotspot on. Long press to request off."
        }
        val battery = action("▣  Battery level") { onCommand("battery level") }
        controls.addAll(listOf(lock,data,hotspot,battery))
        pair(lock,data); pair(hotspot,battery)
        add(waveform, 58, 10)
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val keyboard = action("TYPE") {
            inputRow.visibility = if (inputRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (inputRow.visibility == View.VISIBLE) {
                input.requestFocus()
                (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        val settings = action("SETTINGS", onSettings)
        bar.addView(keyboard, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginEnd = dp(6) })
        bar.addView(mic, LinearLayout.LayoutParams(0, dp(68), 1.35f).apply { marginStart = dp(3); marginEnd = dp(3) })
        bar.addView(settings, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginStart = dp(6) })
        add(bar, margin = 5)
        inputRow.orientation = LinearLayout.HORIZONTAL
        inputRow.gravity = Gravity.CENTER_VERTICAL
        inputRow.visibility = View.GONE
        input.hint = "Type a command"; input.setTextColor(ice); input.setHintTextColor(dim); input.setSingleLine(true)
        inputRow.addView(input, LinearLayout.LayoutParams(0, dp(50), 1f))
        inputRow.addView(action("RUN") {
            val request = input.text.toString().trim()
            if (request.isNotBlank()) { onCommand(request); input.text.clear(); inputRow.visibility = View.GONE; (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(input.windowToken, 0) }
        }, LinearLayout.LayoutParams(dp(80), dp(50)))
        add(inputRow, margin = 4)
        stop.setTextColor(0xFFFFACB4.toInt())
        pair(action("⌄  CLOSE", onClose), stop)
        add(label("OFFLINE  •  LOCAL COMMANDS  •  NO AUDIO SAVED", 9f, dim, true), margin = 12)
    }
    fun active(value: Boolean) { orb.sessionVisible = value; waveform.sessionVisible = value; if (!value) { inputRow.visibility = View.GONE; input.text.clear() } }
    fun render(state: AssistantState) {
        val listening = state.armed && state.ready
        val processing = state.status.startsWith("Executing")
        wake.text = when {
            listening && state.status.startsWith("Wake word") -> "✓  WAKE WORD DETECTED  /  HEY HYDRA"
            listening -> "●  COMMAND MIC ACTIVE"
            processing -> "◈  PROCESSING REQUEST"
            state.suspended -> "○  BATTERY SAVER"
            state.listening && !state.ready -> "◌  INITIALIZING VOICE ENGINE"
            state.ready -> "○  STANDBY  /  SAY HEY HYDRA"
            else -> "○  MICROPHONE OFF"
        }
        message.text = when {
            processing -> "Executing your request…"
            listening -> "Listening… How can I help?"
            state.response.isNotBlank() -> state.response
            else -> state.status
        }
        transcript.text = if (listening) state.liveText.ifBlank { "Speak a command" } else state.heard.take(100)
        mic.text = if (listening) "●  LISTENING" else "●  SPEAK"
        mic.isEnabled = !processing
        controls.forEach { it.isEnabled = !processing }
        orb.update(listening || processing, state.micLevel)
        waveform.update(listening, state.micLevel)
    }
}

/** Angular glass panel with sharp cyan edging, shared across every control. */
private class HudPanel : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    override fun draw(canvas: Canvas) {
        val b = bounds; if (b.width() <= 0 || b.height() <= 0) return
        val l=b.left+2f; val t=b.top+2f; val r=b.right-2f; val d=b.bottom-2f
        val cut=min(14f,(d-t)*.23f)
        shape.reset(); shape.moveTo(l+cut,t); shape.lineTo(r-cut,t); shape.lineTo(r,t+cut); shape.lineTo(r,d-cut); shape.lineTo(r-cut,d); shape.lineTo(l+cut,d); shape.lineTo(l,d-cut); shape.lineTo(l,t+cut); shape.close()
        paint.style=Paint.Style.FILL; paint.shader=LinearGradient(l,t,r,d,intArrayOf(0xFF12364B.toInt(),0xFF051521.toInt(),0xFF0A2B3D.toInt()),null,Shader.TileMode.CLAMP); canvas.drawPath(shape,paint); paint.shader=null
        paint.style=Paint.Style.STROKE; paint.strokeWidth=1.5f; paint.color=0xCC3AD6FF.toInt(); canvas.drawPath(shape,paint)
        paint.strokeWidth=3f; paint.color=0x552CD5FF; canvas.drawLine(l+cut,t,r-cut,t,paint); canvas.drawLine(l+cut,d,r-cut,d,paint); paint.style=Paint.Style.FILL
    }
    override fun setAlpha(alpha: Int) { paint.alpha=alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter=colorFilter }
    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Static background: deep-space field, frame and perspective grid. */
private class HudBackdrop(ctx: Context) : View(ctx) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private var glow: Shader?=null
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) { if(w>0&&h>0) glow=RadialGradient(w*.5f,h*.33f,max(w,h)*.6f,intArrayOf(0xFF07324A.toInt(),0xFF03121F.toInt(),0xFF020912.toInt()),null,Shader.TileMode.CLAMP) }
    override fun onDraw(c:Canvas) {
        val w=width.toFloat();val h=height.toFloat();if(w<=0||h<=0)return
        p.shader=glow;p.style=Paint.Style.FILL;c.drawRect(0f,0f,w,h,p);p.shader=null
        p.color=0x3023C9FF;p.strokeWidth=1f
        for(i in 0..80){val x=((i*73+17)%997)/997f*w; val y=((i*139+53)%991)/991f*h;c.drawCircle(x,y,if(i%9==0)2f else .8f,p)}
        p.style=Paint.Style.STROKE;p.strokeWidth=1.2f;p.color=0x5030D4FF
        path.reset();val pad=w*.025f;val cut=w*.10f
        path.moveTo(pad+cut,pad);path.lineTo(w-pad-cut,pad);path.lineTo(w-pad,pad+cut);path.lineTo(w-pad,h-pad-cut);path.lineTo(w-pad-cut,h-pad);path.lineTo(pad+cut,h-pad);path.lineTo(pad,h-pad-cut);path.lineTo(pad,pad+cut);path.close();c.drawPath(path,p)
        p.color=0x2030D4FF
        for(i in -8..8)c.drawLine(w/2+i*w*.028f,h*.38f,w/2+i*w*.19f,h*.57f,p)
        for(i in 0..8){val y=h*.38f+h*.19f*(i/8f).pow(2);c.drawLine(0f,y,w,y,p)}
        p.style=Paint.Style.FILL
    }
}

/** Procedural 3D wire sphere and multiple rotating HUD rings, at most 24 fps. */
private class HydraCore(ctx: Context):View(ctx) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring=RectF()
    private var moving=false
    private var level=0f
    var sessionVisible=false
        set(value){field=value;invalidate()}
    fun update(active:Boolean,mic:Float){moving=active;level=mic.coerceIn(0f,1f);invalidate()}
    private fun arc(c:Canvas,r:Float,start:Float,sweep:Float,width:Float,color:Int){ring.set(-r,-r,r,r);p.shader=null;p.style=Paint.Style.STROKE;p.strokeWidth=width;p.color=color;c.drawArc(ring,start,sweep,false,p)}
    override fun onDraw(c:Canvas) {
        val s=min(width,height).toFloat()/2f;if(s<=0)return
        val t=if(moving) (SystemClock.uptimeMillis()%20000L)/20000f*360f else 22f
        c.save();c.translate(width/2f,height/2f)
        val r=s*.46f;val pulse=1f+level*.12f
        p.style=Paint.Style.FILL;p.shader=RadialGradient(0f,0f,s*.97f,intArrayOf(0x6634DDFF,0x222DABFF,0x0026D8FF),null,Shader.TileMode.CLAMP);c.drawCircle(0f,0f,s*.98f,p)
        p.shader=null
        for(i in 0..4)arc(c,s*(.60f+i*.072f),0f,360f,max(1f,s*.005f),colorAlpha(cyan,if(i%2==0)80 else 35))
        for(i in 0 until 90){val a=i*4f;arc(c,s*.96f,a,if(i%5==0)1.7f else .7f,if(i%5==0)s*.016f else s*.006f,colorAlpha(cyan,if(i%5==0)180 else 80))}
        for(i in 0..3){arc(c,s*.72f,t+i*90,38f,s*.044f,0xFF25CFFF.toInt());arc(c,s*.82f,-t*.7f+i*90+17f,20f,s*.014f,0xCC45E5FF.toInt())}
        arc(c,s*.91f,t*.5f,68f,s*.013f,0xB000BDFF.toInt());arc(c,s*.91f,t*.5f+180f,68f,s*.013f,0xB000BDFF.toInt())
        c.save();c.scale(pulse,pulse)
        p.style=Paint.Style.FILL;p.shader=RadialGradient(-r*.25f,-r*.28f,r*1.35f,intArrayOf(0xFF11789D.toInt(),0xFF0A345B.toInt(),0xFF041C36.toInt()),null,Shader.TileMode.CLAMP);c.drawCircle(0f,0f,r,p);p.shader=null
        p.style=Paint.Style.STROKE;p.color=0xC05AEAFF.toInt();p.strokeWidth=s*.013f;c.drawCircle(0f,0f,r,p)
        val rotation=t*PI/180.0
        fun point(lat:Double,lon:Double):FloatArray {val x=cos(lat)*cos(lon+rotation);val y=sin(lat);val z=cos(lat)*sin(lon+rotation);return floatArrayOf((x*r).toFloat(),((y*.94+z*.22)*r).toFloat(),z.toFloat())}
        val rings=Array(9){i->Array(20){j->point(-PI/2+i*PI/8,j*2*PI/20)}}
        for(i in rings.indices)for(j in 0 until 20){
            val a=rings[i][j];val b=rings[i][(j+1)%20];val q=if(i<8)rings[i+1][j] else null
            p.strokeWidth=max(.7f,s*.004f);p.color=colorAlpha(cyan,if(a[2]>0)120 else 30);c.drawLine(a[0],a[1],b[0],b[1],p)
            if(q!=null){c.drawLine(a[0],a[1],q[0],q[1],p);val diag=rings[i+1][(j+1)%20];c.drawLine(a[0],a[1],diag[0],diag[1],p)}
            if(a[2]>.2f&&(i+j)%3==0){p.style=Paint.Style.FILL;p.color=colorAlpha(ice,190);c.drawCircle(a[0],a[1],s*.011f,p);p.style=Paint.Style.STROKE}
        }
        p.style=Paint.Style.FILL;p.shader=RadialGradient(0f,0f,r*.45f,intArrayOf(0xFFFFFFFF.toInt(),0xCC42F4FF.toInt(),0x0023CCFF),null,Shader.TileMode.CLAMP);c.drawCircle(0f,0f,r*.45f,p);p.shader=null
        c.restore();c.restore()
        if(sessionVisible&&moving&&isShown)postInvalidateDelayed(42L)
    }
}

/** The envelope comes from live microphone RMS, not a fake recording indicator. */
private class HydraWave(ctx:Context):View(ctx){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private var listening=false;private var level=0f;private var smooth=0f
    var sessionVisible=false
        set(v){field=v;invalidate()}
    fun update(active:Boolean,mic:Float){listening=active;level=if(active)mic else 0f;invalidate()}
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat();if(w<=0||h<=0)return
        smooth+=(level-smooth)*.25f
        val tick=(SystemClock.uptimeMillis()%3000L)/3000f*2*PI
        p.style=Paint.Style.STROKE;p.strokeWidth=1f
        for(j in 0..5){path.reset();p.color=colorAlpha(cyan,50+j*18);for(i in 0..80){val x=w*i/80f;val u=(i-40)/40f;val amp=(if(listening).07f+smooth*.40f else .018f)*h*exp(-u*u*3f);val y=h/2f+(sin(i*.19+tick+j*.35)*amp).toFloat();if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};c.drawPath(path,p)}
        p.style=Paint.Style.FILL;p.color=cyan
        for(i in 0..20){val x=w*.23f+w*.54f*i/20;val envelope=1f-abs(i-10)/11f;val amp=h*(.025f+smooth*.38f*envelope*(.5f+.5f*abs(sin(tick+i*.8)).toFloat()));c.drawRoundRect(x-1.5f,h/2-amp,x+1.5f,h/2+amp,1.5f,1.5f,p)}
        if(sessionVisible&&listening&&isShown)postInvalidateDelayed(42L)
    }
}
