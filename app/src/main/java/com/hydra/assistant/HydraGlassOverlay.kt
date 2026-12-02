package com.hydra.assistant

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.math.*

/** Transparent native assistant surface: previous app stays visible, no captured screenshot. */
class HydraGlassOverlay(
    private val ctx: Context,
    private val onSpeak: () -> Unit,
    private val onCommand: (String) -> Unit,
    private val onSettings: () -> Unit,
    private val onClose: () -> Unit,
    private val onStop: () -> Unit
) : FrameLayout(ctx) {
    private val ice = 0xFFF2FCFF.toInt()
    private val aqua = 0xFF73F3FF.toInt()
    private val soft = 0xFFC1DCE5.toInt()
    private val edge = GlassEdge(ctx)
    private val wave = GlassVoiceWave(ctx)
    private val panel = LinearLayout(ctx)
    private val title = label("HYDRA", 12f, aqua, true)
    private val status = label("How can I help?", 20f, ice, false)
    private val detail = label("", 12f, soft, false)
    private val input = EditText(ctx)
    private val inputRow = LinearLayout(ctx)
    private val mic = button("●", onSpeak, true)
    private var shown = false
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun rounded(fill: Int, radius: Int, border: Int = 0): GradientDrawable =
        GradientDrawable().apply { setColor(fill); cornerRadius = dp(radius).toFloat(); if(border != 0) setStroke(dp(1), border) }
    private fun label(value: String, sp: Float, tint: Int, bold: Boolean) = TextView(ctx).apply {
        text = value; textSize = sp; setTextColor(tint); gravity = Gravity.CENTER
        typeface = Typeface.create(if(bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        includeFontPadding = false; setPadding(dp(5), dp(4), dp(5), dp(4))
    }
    private fun button(value: String, callback: () -> Unit, primary: Boolean = false) = label(value, if(primary) 22f else 13f, if(primary) 0xFF031B24.toInt() else ice, true).apply {
        val bg = rounded(if(primary) aqua else 0x332D94B3, 25, if(primary) 0 else 0x4840DDFE)
        background = RippleDrawable(ColorStateList.valueOf(0x6653E7FF), bg, null)
        minHeight = dp(48); isClickable = true; isFocusable = true
        setOnClickListener { callback() }
    }
    private fun line(view: View, height: Int = -2, top: Int = 0) {
        panel.addView(view, LinearLayout.LayoutParams(-1, if(height < 0) height else dp(height)).apply { topMargin = dp(top) })
    }
    init {
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { onClose() }
        addView(edge, FrameLayout.LayoutParams(-1, -1))
        val body = FrameLayout(ctx).apply {
            background = rounded(0xE010252D.toInt(), 34, 0x6654E8FF)
            elevation = dp(10).toFloat()
            isClickable = true
        }
        addView(body, FrameLayout.LayoutParams(-1,-2, Gravity.BOTTOM).apply { setMargins(dp(14), dp(10), dp(14), dp(24)) })
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; isFillViewport = false }
        body.addView(scroll, FrameLayout.LayoutParams(-1,-2))
        panel.orientation = LinearLayout.VERTICAL
        panel.gravity = Gravity.CENTER_HORIZONTAL
        panel.setPadding(dp(15), dp(12), dp(15), dp(14))
        scroll.addView(panel, FrameLayout.LayoutParams(-1,-2))
        val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = ImageView(ctx).apply { setImageResource(R.drawable.hydra_mark); contentDescription = "HYDRA"; scaleType = ImageView.ScaleType.FIT_CENTER }
        top.addView(logo, LinearLayout.LayoutParams(dp(32),dp(32)))
        title.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        title.letterSpacing = .15f
        top.addView(title, LinearLayout.LayoutParams(0,dp(32),1f))
        top.addView(button("Stop", onStop), LinearLayout.LayoutParams(dp(60),dp(42)))
        top.addView(button("×", onClose).apply { contentDescription = "Close assistant"; textSize=24f }, LinearLayout.LayoutParams(dp(42),dp(42)).apply { marginStart=dp(6) })
        line(top)
        line(status,top=6)
        line(detail,top=4)
        line(wave,44,4)
        val quick = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for ((name,cmd) in listOf("Lock" to "lock my phone","Data" to "turn on mobile data","Battery" to "battery level")) {
            val chip = button(name,{onCommand(cmd)})
            if(name=="Data") {
                chip.contentDescription = "Mobile data on; long press for off"
                chip.setOnLongClickListener { onCommand("turn off mobile data"); true }
            }
            quick.addView(chip,LinearLayout.LayoutParams(0,dp(43),1f).apply{setMargins(dp(3),0,dp(3),0)})
        }
        line(quick,top=3)
        val controls = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(0x99030B12.toInt(),32)
            setPadding(dp(5),dp(5),dp(5),dp(5))
        }
        controls.addView(button("+", {
            inputRow.visibility = if(inputRow.visibility==View.VISIBLE) View.GONE else View.VISIBLE
            if(inputRow.visibility==View.VISIBLE){input.requestFocus(); (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT)}
        }).apply{ textSize=24f;contentDescription="Type a command" },LinearLayout.LayoutParams(dp(46),dp(52)))
        controls.addView(label("Ask HYDRA",18f,ice,false).apply{gravity=Gravity.START or Gravity.CENTER_VERTICAL;setOnClickListener{onSpeak()}},LinearLayout.LayoutParams(0,dp(52),1f))
        mic.contentDescription="Speak to HYDRA"
        controls.addView(mic,LinearLayout.LayoutParams(dp(52),dp(52)))
        controls.addView(button("⚙",onSettings).apply{ textSize=22f;contentDescription="HYDRA settings" },LinearLayout.LayoutParams(dp(46),dp(52)).apply{marginStart=dp(5)})
        line(controls,top=8)
        inputRow.orientation=LinearLayout.HORIZONTAL; inputRow.gravity=Gravity.CENTER_VERTICAL;inputRow.visibility=View.GONE
        input.hint="Type a command";input.setHintTextColor(soft);input.setTextColor(ice);input.setSingleLine(true)
        inputRow.addView(input,LinearLayout.LayoutParams(0,dp(48),1f))
        inputRow.addView(button("Send",{
            val request=input.text.toString().trim()
            if(request.isNotBlank()){onCommand(request);input.text.clear();inputRow.visibility=View.GONE;(ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(input.windowToken,0)}
        }),LinearLayout.LayoutParams(dp(65),dp(48)))
        line(inputRow,top=6)
    }
    fun active(value:Boolean){
        shown=value;edge.active=value;wave.active=value
        if(!value){inputRow.visibility=View.GONE;input.text.clear()}
    }
    fun render(state:AssistantState){
        val listening=state.armed&&state.ready
        val processing=state.status.startsWith("Executing")
        title.text=when{listening&&state.status.startsWith("Wake word")->"HYDRA · WAKE DETECTED";listening->"HYDRA · LISTENING";processing->"HYDRA · PROCESSING";state.listening&&!state.ready->"HYDRA · STARTING";else->"HYDRA"}
        status.text=when{processing->"Working on it…";listening->"How can I help?";state.response.isNotBlank()->state.response;else->state.status}
        detail.text=when{listening->state.liveText.ifBlank{"Say a command"};else->state.sessionError.ifBlank{state.heard.take(100)}}
        detail.visibility=if(detail.text.isNullOrBlank()) View.GONE else View.VISIBLE
        mic.text=if(listening)"◉" else "●"
        mic.isEnabled=!processing
        edge.update(listening||processing,state.micLevel)
        wave.update(listening,state.micLevel)
    }
}

/** Low-cost edge illumination: only the visible edges are drawn, center stays transparent. */
private class GlassEdge(ctx:Context):View(ctx){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect=RectF()
    private var listening=false;private var level=0f
    var active=false
        set(v){field=v;invalidate()}
    fun update(on:Boolean,mic:Float){listening=on;level=mic;invalidate()}
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat();if(w<=0||h<=0||!active)return
        val strength=(if(listening) .72f+level*.28f else .45f).coerceIn(0f,1f)
        val glow=(130*strength).toInt()
        val a=Color.argb(glow,53,226,255);val z=Color.TRANSPARENT;val band=(w*.095f).coerceAtLeast(12f)
        paint.style=Paint.Style.FILL
        paint.shader=LinearGradient(0f,0f,band,0f,a,z,Shader.TileMode.CLAMP);c.drawRect(0f,0f,band,h,paint)
        paint.shader=LinearGradient(w,0f,w-band,0f,a,z,Shader.TileMode.CLAMP);c.drawRect(w-band,0f,w,h,paint)
        paint.shader=LinearGradient(0f,0f,0f,band,a,z,Shader.TileMode.CLAMP);c.drawRect(0f,0f,w,band,paint)
        paint.shader=LinearGradient(0f,h,0f,h-band*2f,Color.argb(glow,36,141,235),z,Shader.TileMode.CLAMP);c.drawRect(0f,h-band*2,w,h,paint)
        paint.shader=null;paint.style=Paint.Style.STROKE;paint.strokeWidth=max(1f,w*.003f);paint.color=Color.argb((190*strength).toInt(),120,242,255)
        rect.set(paint.strokeWidth,paint.strokeWidth,w-paint.strokeWidth,h-paint.strokeWidth);c.drawRoundRect(rect,w*.035f,w*.035f,paint)
    }
}
private class GlassVoiceWave(ctx:Context):View(ctx){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG);private var listening=false;private var level=0f;private var smooth=0f
    var active=false
        set(v){field=v;invalidate()}
    fun update(on:Boolean,mic:Float){listening=on;level=if(on)mic else 0f;invalidate()}
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat();if(w<=0||h<=0||!active)return
        smooth+=(level-smooth)*.28f
        val t=(SystemClock.uptimeMillis()%2200L)/2200f*2*PI
        val aqua=0xFF73F3FF.toInt();p.style=Paint.Style.FILL
        for(i in 0..34){val x=w*.12f+w*.76f*i/34;val env=1f-abs(i-17)/18f;val amp=h*(.055f+if(listening) smooth*.40f*env*(.5f+.5f*abs(sin(t+i*.55)).toFloat()) else .01f)
            p.color=Color.argb((80+env*160).toInt(),Color.red(aqua),Color.green(aqua),Color.blue(aqua));val bw=max(1.4f,w*.005f);c.drawRoundRect(x-bw,h/2-amp,x+bw,h/2+amp,bw,bw,p)}
        if(active&&listening&&isShown)postInvalidateDelayed(50L)
    }
}
