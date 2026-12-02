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

/** A native translucent assistant session: no screen capture or simulated audio. */
class HydraGlassOverlay(
    private val ctx: Context,
    private val onSpeak: () -> Unit,
    private val onCommand: (String) -> Unit,
    private val onSettings: () -> Unit,
    private val onNetwork: (String) -> Unit,
    private val onClose: () -> Unit,
    private val onStop: () -> Unit
) : FrameLayout(ctx) {
    private val ice = 0xFFF0F9FF.toInt()
    private val aqua = 0xFF7DEBFF.toInt()
    private val muted = 0xFF9EBCCB.toInt()
    private val edge = AuroraEdge(ctx)
    private val panelGlow = PanelGlow()
    private val core = ResonanceView(ctx)
    private val panel = LinearLayout(ctx)
    private val label = text("HYDRA", 11f, aqua, true)
    private val headline = text("How can I help?", 22f, ice, false)
    private val detail = text("", 13f, muted, false)
    private val input = EditText(ctx)
    private val inputRow = LinearLayout(ctx)
    private val confirmRow = LinearLayout(ctx)
    private val network = button("Open Android settings", { onNetwork(networkKind) })
    private val mic = button("Speak", onSpeak, true)
    private var networkKind = ""
    private var lastPhase = HydraPhase.IDLE
    private var shown = false
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun shape(fill:Int,radius:Int,border:Int=0)=GradientDrawable().apply{
        setColor(fill);cornerRadius=dp(radius).toFloat();if(border!=0)setStroke(dp(1),border)
    }
    private fun text(value:String,sp:Float,color:Int,bold:Boolean)=TextView(ctx).apply{
        text=value;textSize=sp;setTextColor(color);gravity=Gravity.CENTER
        typeface=Typeface.create(if(bold)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
        includeFontPadding=false;setPadding(dp(6),dp(4),dp(6),dp(4))
    }
    private fun button(value:String,action:()->Unit,primary:Boolean=false)=text(value,13f,if(primary)0xFF08212B.toInt() else ice,true).apply{
        background=RippleDrawable(ColorStateList.valueOf(0x557DEBFF),shape(if(primary)aqua else 0x2637B7DE,25,if(primary)0 else 0x334B9DB5),null)
        minHeight=dp(48);isClickable=true;isFocusable=true;setOnClickListener{action()}
    }
    private fun line(view:View,height:Int=-2,top:Int=0){
        panel.addView(view,LinearLayout.LayoutParams(-1,if(height<0)height else dp(height)).apply{topMargin=dp(top)})
    }
    private fun rowButton(row:LinearLayout,view:View,weight:Float=1f){
        row.addView(view,LinearLayout.LayoutParams(0,dp(48),weight).apply{marginStart=dp(3);marginEnd=dp(3)})
    }
    init{
        setBackgroundColor(Color.TRANSPARENT);setOnClickListener{onClose()}
        addView(edge,FrameLayout.LayoutParams(-1,-1))
        val body=FrameLayout(ctx).apply{
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xE0132935.toInt(),0xE809141F.toInt(),0xEC102332.toInt())).apply{
                cornerRadius=dp(32).toFloat()
            }
            foreground=panelGlow
            elevation=dp(16).toFloat();isClickable=true
        }
        addView(body,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{setMargins(dp(14),dp(10),dp(14),dp(22))})
        val scroll=ScrollView(ctx).apply{isVerticalScrollBarEnabled=false;isFillViewport=false}
        body.addView(scroll,FrameLayout.LayoutParams(-1,-2))
        panel.orientation=LinearLayout.VERTICAL;panel.gravity=Gravity.CENTER_HORIZONTAL
        panel.setPadding(dp(14),dp(10),dp(14),dp(14))
        scroll.addView(panel,FrameLayout.LayoutParams(-1,-2))
        val header=LinearLayout(ctx).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        val logo=ImageView(ctx).apply{setImageResource(R.drawable.hydra_mark);contentDescription="HYDRA";scaleType=ImageView.ScaleType.FIT_CENTER}
        header.addView(logo,LinearLayout.LayoutParams(dp(30),dp(30)))
        label.letterSpacing=.17f;label.gravity=Gravity.START or Gravity.CENTER_VERTICAL
        header.addView(label,LinearLayout.LayoutParams(0,dp(38),1f))
        header.addView(button("×",onClose).apply{textSize=22f;contentDescription="Close assistant";setOnLongClickListener{onStop();true}},LinearLayout.LayoutParams(dp(48),dp(48)))
        line(header)
        line(core,112,0)
        line(headline,top=0);line(detail,top=5)
        detail.maxLines=5
        confirmRow.orientation=LinearLayout.HORIZONTAL
        rowButton(confirmRow,button("Cancel",{onCommand("cancel action")}))
        rowButton(confirmRow,button("Confirm",{onCommand("confirm action")},true))
        confirmRow.visibility=View.GONE;line(confirmRow,top=9)
        network.visibility=View.GONE;line(network,48,8)
        val controls=LinearLayout(ctx).apply{
            orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
            background=shape(0x99030B12.toInt(),30,0x225DDAF2);setPadding(dp(4),dp(4),dp(4),dp(4))
        }
        controls.addView(button("+",{
            inputRow.visibility=if(inputRow.visibility==View.VISIBLE)View.GONE else View.VISIBLE
            if(inputRow.visibility==View.VISIBLE){input.requestFocus();(ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT)}
        }).apply{textSize=22f;contentDescription="Type a request"},LinearLayout.LayoutParams(dp(48),dp(48)))
        controls.addView(text("Ask HYDRA",16f,ice,false).apply{gravity=Gravity.START or Gravity.CENTER_VERTICAL;setOnClickListener{onSpeak()}},LinearLayout.LayoutParams(0,dp(48),1f))
        mic.contentDescription="Speak to HYDRA"
        controls.addView(mic,LinearLayout.LayoutParams(dp(68),dp(48)))
        controls.addView(button("⚙",onSettings).apply{textSize=20f;contentDescription="Settings"},LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginStart=dp(4)})
        line(controls,top=12)
        inputRow.orientation=LinearLayout.HORIZONTAL;inputRow.gravity=Gravity.CENTER_VERTICAL;inputRow.visibility=View.GONE
        input.hint="Type a request";input.setTextColor(ice);input.setHintTextColor(muted);input.setSingleLine(true)
        inputRow.addView(input,LinearLayout.LayoutParams(0,dp(50),1f))
        inputRow.addView(button("Send",{
            val value=input.text.toString().trim()
            if(value.isNotBlank()){onCommand(value);input.text.clear();inputRow.visibility=View.GONE;(ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(input.windowToken,0)}
        },true),LinearLayout.LayoutParams(dp(68),dp(48)))
        line(inputRow,top=6)
    }
    fun active(value:Boolean){
        shown=value;edge.active=value;core.active=value;panelGlow.setActive(value)
        if(value){panel.alpha=0f;panel.translationY=dp(12).toFloat();panel.animate().alpha(1f).translationY(0f).setDuration(190).start()}
        else{panel.animate().cancel();inputRow.visibility=View.GONE;input.text.clear()}
    }
    fun render(state:AssistantState){
        val phase=state.phase
        label.text=(if(state.speechTest)"TEST · " else "")+when(phase){HydraPhase.IDLE->"HYDRA";HydraPhase.LISTENING->"HYDRA · LISTENING";HydraPhase.THINKING->"HYDRA · THINKING";HydraPhase.PROCESSING->"HYDRA · PROCESSING";HydraPhase.SPEAKING->"HYDRA · SPEAKING"}
        headline.text=when(phase){
            HydraPhase.LISTENING->"How can I help?"
            HydraPhase.THINKING->"Thinking…"
            HydraPhase.PROCESSING->"Working on it…"
            HydraPhase.SPEAKING->state.response.ifBlank{"Speaking…"}
            HydraPhase.IDLE->state.response.ifBlank{if(state.listening&&!state.ready)"Starting voice engine…" else "How can I help?"}
        }
        detail.text=when(phase){
            HydraPhase.LISTENING->state.liveText.ifBlank{if(state.speechEngine.isBlank())"Go ahead, I’m listening" else "Speak now · ${state.speechEngine}"}
            HydraPhase.THINKING,HydraPhase.PROCESSING->state.heard.take(160)
            else->state.speechError.ifBlank{state.sessionError.ifBlank{if(state.planSteps.isNotEmpty())state.planSteps.mapIndexed{i,s->"${i+1}. $s"}.joinToString("\n") else state.pendingAction.ifBlank{state.heard.takeIf{it.isNotBlank()}?.let{"Heard: $it"} ?: ""}}}
        }
        detail.maxLines=if(state.planSteps.isNotEmpty())Int.MAX_VALUE else 5
        detail.visibility=if(detail.text.isNullOrBlank())View.GONE else View.VISIBLE
        confirmRow.visibility=if(state.pendingAction.isNotBlank()&&phase==HydraPhase.IDLE)View.VISIBLE else View.GONE
        networkKind=state.settingsRequest
        network.visibility=if(networkKind.isNotBlank()&&phase==HydraPhase.IDLE)View.VISIBLE else View.GONE
        mic.text=if(phase==HydraPhase.LISTENING)"Live" else "Speak"
        mic.isEnabled=phase==HydraPhase.IDLE||phase==HydraPhase.LISTENING||phase==HydraPhase.SPEAKING
        mic.text=if(phase==HydraPhase.SPEAKING)"Interrupt" else mic.text
        if(lastPhase!=phase){lastPhase=phase;headline.animate().cancel();headline.alpha=.65f;headline.animate().alpha(1f).setDuration(150).start()}
        core.update(phase,state.micLevel,state.bands)
        edge.update(phase,state.micLevel)
        panelGlow.update(phase,state.micLevel)
    }
}
private fun tint(phase:HydraPhase):Int=when(phase){
    HydraPhase.IDLE->0xFF4DADC6.toInt()
    HydraPhase.LISTENING->0xFF6FE9FF.toInt()
    HydraPhase.THINKING->0xFF9C8CFF.toInt()
    HydraPhase.PROCESSING->0xFF62F5CE.toInt()
    HydraPhase.SPEAKING->0xFFA1D5FF.toInt()
}
private fun alpha(c:Int,a:Int)=Color.argb(a.coerceIn(0,255),Color.red(c),Color.green(c),Color.blue(c))

/** Transparent edge illumination. No full-screen opaque layer. */
private class AuroraEdge(ctx:Context):View(ctx){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG);private val rect=RectF()
    private var phase=HydraPhase.IDLE;private var level=0f
    var active=false;set(v){field=v;invalidate()}
    fun update(next:HydraPhase,mic:Float){if(phase!=next||abs(level-mic)>.025f){phase=next;level=mic;invalidate()}}
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat();if(!active||w<=0||h<=0)return
        val audio=phase==HydraPhase.LISTENING||phase==HydraPhase.SPEAKING
        val color=tint(phase);val opacity=if(audio)(150+100*level).toInt()else if(phase==HydraPhase.IDLE)95 else 180
        val a=alpha(color,opacity);val z=Color.TRANSPARENT;val band=max(18f,w*.095f)
        p.style=Paint.Style.FILL
        p.shader=LinearGradient(0f,0f,band,0f,a,z,Shader.TileMode.CLAMP);c.drawRect(0f,0f,band,h,p)
        p.shader=LinearGradient(w,0f,w-band,0f,a,z,Shader.TileMode.CLAMP);c.drawRect(w-band,0f,w,h,p)
        p.shader=LinearGradient(0f,0f,0f,band,a,z,Shader.TileMode.CLAMP);c.drawRect(0f,0f,w,band,p)
        p.shader=LinearGradient(0f,h,0f,h-band*1.6f,a,z,Shader.TileMode.CLAMP);c.drawRect(0f,h-band*1.6f,w,h,p)
        p.shader=null;p.style=Paint.Style.STROKE
        val widthBase=max(2f,w*.005f)
        rect.set(widthBase,widthBase,w-widthBase,h-widthBase)
        val radius=w*.04f
        for(i in 4 downTo 1){p.strokeWidth=widthBase*(i+1);p.color=alpha(color,if(i==1)115 else 18);c.drawRoundRect(rect,radius,radius,p)}
        p.strokeWidth=widthBase;p.color=alpha(color,opacity+35);c.drawRoundRect(rect,radius,radius,p)
        if(active&&phase!=HydraPhase.IDLE&&isShown)postInvalidateDelayed(50L)
    }
}

/** Layered, state-aware animated neon border drawn inside the glass panel. */
private class PanelGlow: android.graphics.drawable.Drawable(){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect=RectF()
    private var phase=HydraPhase.IDLE
    private var level=0f
    private var active=false
    private val frame=Runnable{invalidateSelf()}
    fun setActive(value:Boolean){active=value;unscheduleSelf(frame);invalidateSelf()}
    fun update(next:HydraPhase,mic:Float){
        phase=next;level=mic.coerceIn(0f,1f);invalidateSelf()
    }
    override fun draw(c:Canvas){
        if(!active||bounds.width()<=0||bounds.height()<=0)return
        val w=bounds.width().toFloat();val h=bounds.height().toFloat()
        val base=tint(phase)
        val intensity=if(phase==HydraPhase.LISTENING||phase==HydraPhase.SPEAKING) .5f+level*.5f else .72f
        val thick=max(1.5f,w*.0045f)
        val radius=min(w,h)*.10f
        rect.set(bounds.left+thick*2,bounds.top+thick*2,bounds.right-thick*2,bounds.bottom-thick*2)
        p.style=Paint.Style.STROKE;p.shader=null
        for(i in 5 downTo 1){p.strokeWidth=thick*(i*1.6f);p.color=alpha(base,(intensity*(10+12*(6-i))).toInt());c.drawRoundRect(rect,radius,radius,p)}
        val color2=0xFF83F7FF.toInt()
        val shader=SweepGradient(rect.centerX(),rect.centerY(),intArrayOf(alpha(base,210),alpha(color2,255),alpha(base,115),alpha(color2,245),alpha(base,210)),null)
        val rotation=if(phase==HydraPhase.IDLE)0f else (SystemClock.uptimeMillis()%3400L)/3400f*360f
        shader.setLocalMatrix(Matrix().apply{setRotate(rotation,rect.centerX(),rect.centerY())})
        p.shader=shader;p.strokeWidth=thick;c.drawRoundRect(rect,radius,radius,p);p.shader=null
        unscheduleSelf(frame)
        if(active&&phase!=HydraPhase.IDLE)scheduleSelf(frame,SystemClock.uptimeMillis()+42L)
    }
    override fun setAlpha(alpha:Int){p.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){p.colorFilter=filter}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

/** Listening/speaking geometry is driven by RMS + eight measured FFT bands.
 * Thinking and processing use state animations, not simulated speech.
 */
private class ResonanceView(ctx:Context):View(ctx){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path();private val rect=RectF()
    private var phase=HydraPhase.IDLE;private var level=0f;private var smooth=0f
    private val target=FloatArray(8);private val current=FloatArray(8)
    var active=false
        set(v){field=v;invalidate()}
    fun update(next:HydraPhase,mic:Float,bands:List<Float>){
        val changed=phase!=next
        phase=next;level=mic.coerceIn(0f,1f)
        for(i in target.indices)target[i]=bands.getOrElse(i){0f}.coerceIn(0f,1f)
        if(changed||next!=HydraPhase.IDLE)invalidate()
    }
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat();if(!active||w<=0||h<=0)return
        val color=tint(phase);val x=w*.5f;val y=h*.5f;val r=h*.29f
        val audio=phase==HydraPhase.LISTENING||phase==HydraPhase.SPEAKING
        smooth+=(if(audio)level-smooth else -smooth)*.32f
        for(i in current.indices)current[i]+=((if(audio)target[i]else 0f)-current[i])*.32f
        val t=(SystemClock.uptimeMillis()%6000L)/6000f*360f
        p.style=Paint.Style.FILL
        p.shader=RadialGradient(x,y,r*(1.9f+smooth*.25f),intArrayOf(alpha(color,if(audio)(55+smooth*100).toInt()else 55),alpha(color,16),Color.TRANSPARENT),floatArrayOf(0f,.52f,1f),Shader.TileMode.CLAMP)
        c.drawCircle(x,y,r*2.1f,p);p.shader=null
        p.style=Paint.Style.STROKE;p.strokeWidth=max(1f,h*.009f);p.color=alpha(color,70)
        c.drawCircle(x,y,r*1.47f,p)
        when{
            audio->{
                // Each sector uses a measured frequency band's energy; no synthetic volume.
                for(layer in 0..2){
                    path.reset()
                    for(i in 0..128){
                        val angle=i*2*PI/128
                        val b=(i%128)/16f;val k=b.toInt()%8;val mix=b-k
                        val amp=current[k]*(1-mix)+current[(k+1)%8]*mix
                        val radius=r*(.82f+layer*.20f+smooth*.24f+amp*.48f)
                        val px=x+(cos(angle)*radius).toFloat();val py=y+(sin(angle)*radius).toFloat()
                        if(i==0)path.moveTo(px,py)else path.lineTo(px,py)
                    }
                    path.close();p.strokeWidth=max(1.2f,h*(.012f+layer*.003f));p.color=alpha(color,105+layer*48);c.drawPath(path,p)
                }
                p.style=Paint.Style.FILL
                for(i in 0 until 8){
                    val a=(i*2*PI/8-PI/2)
                    val rr=r*(1.55f+current[i]*.40f)
                    p.color=alpha(color,(45+current[i]*205).toInt())
                    c.drawCircle(x+(cos(a)*rr).toFloat(),y+(sin(a)*rr).toFloat(),max(1.2f,h*(.012f+current[i]*.018f)),p)
                }
            }
            phase==HydraPhase.THINKING||phase==HydraPhase.PROCESSING->{
                for(i in 0..2){
                    val rr=r*(.8f+i*.27f);rect.set(x-rr,y-rr,x+rr,y+rr)
                    p.strokeWidth=h*.018f;p.strokeCap=Paint.Cap.ROUND;p.color=alpha(color,110+i*48)
                    c.drawArc(rect,t*(if(i%2==0)1.8f else -1.2f)+i*120,if(phase==HydraPhase.THINKING)95f else 145f,false,p)
                };p.strokeCap=Paint.Cap.BUTT
            }
            else->{p.color=alpha(color,150);p.strokeWidth=h*.015f;c.drawCircle(x,y,r,p)}
        }
        p.style=Paint.Style.FILL;p.color=alpha(color,if(audio)(125+smooth*130).toInt()else 160)
        c.drawCircle(x,y,h*.043f,p)
        // Animate only while visible and active; 30 fps for audio, 24 for work states, idle is static.
        if(active&&isShown&&phase!=HydraPhase.IDLE)postInvalidateDelayed(if(audio)33L else 42L)
    }
}
