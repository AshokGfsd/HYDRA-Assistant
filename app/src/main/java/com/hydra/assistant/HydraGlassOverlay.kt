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

/** Native floating Core Studio sheet, themed without restarting the assistant. */
class HydraGlassOverlay(
    private val ctx:Context,
    private val onSpeak:()->Unit,
    private val onCommand:(String)->Unit,
    private val onSettings:()->Unit,
    private val onNetwork:(String)->Unit,
    private val onClose:()->Unit,
    private val onStop:()->Unit
):FrameLayout(ctx){
    init{StudioAppearance.initialize(ctx)}
    private var appearance=StudioAppearance.flow.value
    private var lastState=AssistantState()
    private var shown=false
    private var lastPhase=HydraPhase.IDLE
    private var networkKind=""
    private val edge=AuroraEdge(ctx)
    private val panelGlow=PanelGlow()
    private val core=StudioCoreView(ctx)
    private val panel=LinearLayout(ctx)
    private val body=FrameLayout(ctx)
    private val edition=TextView(ctx)
    private val brand=TextView(ctx)
    private val status=TextView(ctx)
    private val headline=TextView(ctx)
    private val detail=TextView(ctx)
    private val footer=TextView(ctx)
    private val input=EditText(ctx)
    private val inputRow=LinearLayout(ctx)
    private val confirmRow=LinearLayout(ctx)
    private val chips=LinearLayout(ctx)
    private val themeRow=LinearLayout(ctx)
    private val buttons=mutableListOf<Pair<TextView,Boolean>>()
    private val themeButtons=mutableMapOf<StudioTheme,TextView>()
    private val network=button("Open Android settings",{onNetwork(networkKind)})
    private val mic=button("Speak",onSpeak,true)
    private val sound=button("Voice",{
        StudioAppearance.set(ctx,appearance.copy(voice=!appearance.voice))
        applyAppearance(StudioAppearance.flow.value)
        render(lastState)
    })
    private val grab=View(ctx)
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun shape(fill:Int,radius:Int,border:Int=0)=GradientDrawable().apply{
        setColor(fill);cornerRadius=dp(radius).toFloat();if(border!=0)setStroke(dp(1),border)
    }
    private fun styleText(view:TextView,sp:Float,color:Int,bold:Boolean=false){
        view.textSize=sp;view.setTextColor(color);view.gravity=Gravity.CENTER
        view.typeface=Typeface.create(if(bold)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
        view.includeFontPadding=false;view.setPadding(dp(5),dp(4),dp(5),dp(4))
    }
    private fun button(value:String,action:()->Unit,primary:Boolean=false):TextView=TextView(ctx).apply{
        text=value;styleText(this,13f,appearance.theme.ink,true)
        minHeight=dp(48);isClickable=true;isFocusable=true;setOnClickListener{action()}
        buttons.add(this to primary)
        paintButton(this,primary)
    }
    private fun paintButton(v:TextView,primary:Boolean){
        val t=appearance.theme
        v.setTextColor(if(primary)t.background else t.ink)
        val bg=if(primary)GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(t.bright,t.accent,t.deep)).apply{cornerRadius=dp(100).toFloat()}
        else shape(studioAlpha(t.accent,12),100,studioAlpha(t.accent,45))
        v.background=RippleDrawable(ColorStateList.valueOf(studioAlpha(t.accent,70)),bg,null)
    }
    private fun line(view:View,height:Int=-2,top:Int=0){
        panel.addView(view,LinearLayout.LayoutParams(-1,if(height<0)height else dp(height)).apply{topMargin=dp(top)})
    }
    private fun weighted(row:LinearLayout,view:View,height:Int=48){
        row.addView(view,LinearLayout.LayoutParams(0,dp(height),1f).apply{marginStart=dp(3);marginEnd=dp(3)})
    }
    private fun horizontal()=LinearLayout(ctx).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    init{
        setBackgroundColor(Color.TRANSPARENT);setOnClickListener{onClose()}
        addView(edge,FrameLayout.LayoutParams(-1,-1))
        body.foreground=panelGlow;body.elevation=dp(18).toFloat();body.isClickable=true
        addView(body,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM).apply{setMargins(dp(10),dp(8),dp(10),dp(18))})
        val scroll=ScrollView(ctx).apply{isVerticalScrollBarEnabled=false;isFillViewport=false}
        body.addView(scroll,FrameLayout.LayoutParams(-1,-2))
        panel.orientation=LinearLayout.VERTICAL;panel.gravity=Gravity.CENTER_HORIZONTAL
        panel.setPadding(dp(18),dp(10),dp(18),dp(18))
        scroll.addView(panel,FrameLayout.LayoutParams(-1,-2))
        panel.addView(grab,LinearLayout.LayoutParams(dp(34),dp(4)).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(10)})
        val header=horizontal()
        val logo=ImageView(ctx).apply{setImageResource(R.drawable.hydra_mark);contentDescription="HYDRA";scaleType=ImageView.ScaleType.FIT_CENTER}
        header.addView(logo,LinearLayout.LayoutParams(dp(34),dp(34)).apply{marginEnd=dp(8)})
        val mark=LinearLayout(ctx).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL}
        brand.text="H Y D R A";brand.letterSpacing=.13f
        edition.letterSpacing=.14f
        mark.addView(brand,LinearLayout.LayoutParams(-1,-2));mark.addView(edition,LinearLayout.LayoutParams(-1,-2))
        header.addView(mark,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("⚙",onSettings).apply{textSize=20f;contentDescription="Assistant settings"},LinearLayout.LayoutParams(dp(48),dp(48)))
        header.addView(button("×",onClose).apply{textSize=24f;contentDescription="Close assistant";setOnLongClickListener{onStop();true}},LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginStart=dp(5)})
        line(header)
        themeRow.orientation=LinearLayout.HORIZONTAL;themeRow.gravity=Gravity.CENTER
        themeRow.setPadding(dp(3),dp(3),dp(3),dp(3))
        StudioTheme.entries.forEach{t->
            val choice=TextView(ctx).apply{
                text=t.title;styleText(this,12f,t.ink,true);isClickable=true;isFocusable=true
                setOnClickListener{
                    StudioAppearance.set(ctx,appearance.copy(theme=t))
                    applyAppearance(StudioAppearance.flow.value);render(lastState)
                }
            }
            themeButtons[t]=choice;weighted(themeRow,choice,44)
        }
        line(themeRow,top=8)
        status.letterSpacing=.12f;line(status,top=12)
        core.setOnClickListener{if(lastState.phase==HydraPhase.IDLE||lastState.phase==HydraPhase.SPEAKING||lastState.phase==HydraPhase.LISTENING)onSpeak()}
        line(core,if(resources.configuration.screenHeightDp<680)166 else 208,0)
        line(headline,top=0);line(detail,top=7)
        confirmRow.orientation=LinearLayout.HORIZONTAL
        weighted(confirmRow,button("Cancel",{onCommand("cancel action")}))
        weighted(confirmRow,button("Confirm",{onCommand("confirm action")},true))
        confirmRow.visibility=View.GONE;line(confirmRow,top=10)
        network.visibility=View.GONE;line(network,48,8)
        chips.orientation=LinearLayout.HORIZONTAL
        weighted(chips,button("YouTube",{onCommand("open YouTube")}))
        weighted(chips,button("Scan screen",{onCommand("scan screen")}))
        line(chips,top=10)
        val controls=horizontal().apply{gravity=Gravity.CENTER}
        val keyboard=button("⌨",{
            inputRow.visibility=if(inputRow.visibility==View.VISIBLE)View.GONE else View.VISIBLE
            if(inputRow.visibility==View.VISIBLE){input.requestFocus();(ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT)}
        }).apply{textSize=22f;contentDescription="Type a request"}
        controls.addView(keyboard,LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginEnd=dp(18)})
        mic.contentDescription="Speak to HYDRA"
        controls.addView(mic,LinearLayout.LayoutParams(dp(72),dp(72)))
        controls.addView(sound,LinearLayout.LayoutParams(dp(58),dp(48)).apply{marginStart=dp(18)})
        line(controls,top=12)
        line(footer,top=6)
        inputRow.orientation=LinearLayout.HORIZONTAL;inputRow.gravity=Gravity.CENTER_VERTICAL;inputRow.visibility=View.GONE
        input.hint="Ask HYDRA anything…";input.setSingleLine(true)
        inputRow.addView(input,LinearLayout.LayoutParams(0,dp(52),1f))
        inputRow.addView(button("Send",{
            val value=input.text.toString().trim()
            if(value.isNotBlank()){
                onCommand(value);input.text.clear();inputRow.visibility=View.GONE
                (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(input.windowToken,0)
            }
        },true),LinearLayout.LayoutParams(dp(66),dp(48)))
        line(inputRow,top=8)
        applyAppearance(appearance)
    }
    private fun applyAppearance(value:StudioPreferences){
        appearance=value
        val t=value.theme
        body.background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(studioAlpha(t.surface,242),studioAlpha(t.background,235),studioAlpha(t.surface,239))).apply{cornerRadius=dp(32).toFloat()}
        grab.background=shape(studioAlpha(t.muted,95),100)
        themeRow.background=shape(studioAlpha(t.background,140),16,studioAlpha(t.accent,35))
        styleText(brand,13f,t.ink,true);brand.gravity=Gravity.START
        styleText(edition,10f,t.muted);edition.gravity=Gravity.START
        edition.text="${t.title.uppercase()} / ${t.edition}"
        styleText(status,10f,t.accent,true)
        styleText(headline,25f,t.ink)
        styleText(detail,13f,t.muted)
        styleText(footer,10f,t.muted)
        input.setTextColor(t.ink);input.setHintTextColor(t.muted);input.backgroundTintList=ColorStateList.valueOf(t.accent)
        buttons.forEach{(v,primary)->paintButton(v,primary)}
        themeButtons.forEach{(theme,v)->
            val selected=theme==t
            v.setTextColor(if(selected)t.bright else t.muted)
            v.background=shape(if(selected)studioAlpha(t.accent,30)else Color.TRANSPARENT,12,if(selected)studioAlpha(t.accent,100)else 0)
            v.contentDescription="${theme.title} theme${if(selected)", selected" else ""}"
        }
        sound.text=if(value.voice)"Voice" else "Muted"
        sound.contentDescription=if(value.voice)"Mute voice responses" else "Enable voice responses"
        edge.active=shown&&value.glow;edge.invalidate()
        panelGlow.update(lastState.phase,lastState.micLevel)
        core.update(value,lastState)
    }
    fun active(value:Boolean){
        shown=value
        if(appearance!=StudioAppearance.flow.value)applyAppearance(StudioAppearance.flow.value)
        edge.active=value&&appearance.glow;core.active(value);panelGlow.setActive(value)
        if(value&&!appearance.reduceMotion){panel.alpha=0f;panel.translationY=dp(12).toFloat();panel.animate().alpha(1f).translationY(0f).setDuration(190).start()}
        else{panel.animate().cancel();panel.alpha=1f;panel.translationY=0f}
        if(!value){inputRow.visibility=View.GONE;input.text.clear()}
    }
    fun render(state:AssistantState){
        lastState=state
        if(appearance!=StudioAppearance.flow.value)applyAppearance(StudioAppearance.flow.value)
        val phase=state.phase
        status.text=(if(state.speechTest)"TEST · " else "")+when(phase){
            HydraPhase.IDLE->if(state.ready)"● CORE ONLINE · STANDBY" else "○ CORE · STANDBY"
            HydraPhase.LISTENING->if(state.followUp)"● FOLLOW-UP · ${state.turnsLeft} LEFT" else "● VOICE INPUT ACTIVE"
            HydraPhase.THINKING->"◉ UNDERSTANDING REQUEST"
            HydraPhase.PROCESSING->"◉ EXECUTING PLAN"
            HydraPhase.SPEAKING->"● VOICE RESPONSE"
        }
        status.setTextColor(appearance.theme.tint(phase))
        headline.text=when(phase){
            HydraPhase.LISTENING->"I'm listening…"
            HydraPhase.THINKING->"One moment…"
            HydraPhase.PROCESSING->"Working on it…"
            HydraPhase.SPEAKING->state.response.ifBlank{"Here's what I can do."}
            HydraPhase.IDLE->state.response.ifBlank{if(state.listening&&!state.ready)"Starting voice engine…" else "What's on your mind?"}
        }
        headline.textSize=if(headline.text.length>110)19f else 25f
        detail.text=when(phase){
            HydraPhase.LISTENING->state.liveText.ifBlank{if(state.speechEngine.isBlank())"Go ahead. Tell me what you need." else "Speak now · ${state.speechEngine}"}
            HydraPhase.THINKING->state.heard.take(160)
            HydraPhase.PROCESSING->if(state.execution.active)state.execution.receipts.joinToString("\n"){"${it.index}. ${it.tool.replace('_',' ')} · ${it.outcome.title}"} else state.heard.take(160)
            else->if(state.planSteps.isNotEmpty())state.planSteps.mapIndexed{i,s->"${i+1}. $s"}.joinToString("\n") else state.voiceError.ifBlank{state.speechError.ifBlank{state.sessionError.ifBlank{state.pendingAction.ifBlank{state.heard.takeIf{it.isNotBlank()}?.let{"Heard: $it"} ?: "Anything you need, just say the word."}}}}
        }
        detail.maxLines=if(state.planSteps.isNotEmpty()||state.execution.active)Int.MAX_VALUE else 5
        confirmRow.visibility=if(state.pendingAction.isNotBlank()&&phase==HydraPhase.IDLE)View.VISIBLE else View.GONE
        networkKind=state.settingsRequest
        network.visibility=if(networkKind.isNotBlank()&&phase==HydraPhase.IDLE)View.VISIBLE else View.GONE
        chips.visibility=if(phase==HydraPhase.IDLE&&state.pendingAction.isBlank())View.VISIBLE else View.GONE
        mic.text=when(phase){HydraPhase.LISTENING->"End";HydraPhase.SPEAKING->"Interrupt";else->"Speak"}
        mic.isEnabled=phase==HydraPhase.IDLE||phase==HydraPhase.LISTENING||phase==HydraPhase.SPEAKING
        footer.text=when(phase){HydraPhase.IDLE->"TAP TO SPEAK";HydraPhase.LISTENING->"TAP TO END LISTENING";HydraPhase.SPEAKING->"TAP TO INTERRUPT";else->"PLEASE REVIEW RESPONSE"}
        if(lastPhase!=phase){lastPhase=phase;headline.animate().cancel();if(!appearance.reduceMotion){headline.alpha=.75f;headline.animate().alpha(1f).setDuration(160).start()}else headline.alpha=1f}
        core.update(appearance,state)
        edge.update(phase,state.micLevel)
        panelGlow.update(phase,state.micLevel)
    }
}
private fun tint(phase:HydraPhase):Int=StudioAppearance.flow.value.theme.tint(phase)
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
        if(active&&phase!=HydraPhase.IDLE&&isShown&&!StudioAppearance.flow.value.reduceMotion)postInvalidateDelayed(50L)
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
        val color2=StudioAppearance.flow.value.theme.bright
        val shader=SweepGradient(rect.centerX(),rect.centerY(),intArrayOf(alpha(base,210),alpha(color2,255),alpha(base,115),alpha(color2,245),alpha(base,210)),null)
        val rotation=if(phase==HydraPhase.IDLE||StudioAppearance.flow.value.reduceMotion)0f else (SystemClock.uptimeMillis()%3400L)/3400f*360f
        shader.setLocalMatrix(Matrix().apply{setRotate(rotation,rect.centerX(),rect.centerY())})
        p.shader=shader;p.strokeWidth=thick;c.drawRoundRect(rect,radius,radius,p);p.shader=null
        unscheduleSelf(frame)
        if(active&&phase!=HydraPhase.IDLE&&!StudioAppearance.flow.value.reduceMotion)scheduleSelf(frame,SystemClock.uptimeMillis()+42L)
    }
    override fun setAlpha(alpha:Int){p.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){p.colorFilter=filter}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

