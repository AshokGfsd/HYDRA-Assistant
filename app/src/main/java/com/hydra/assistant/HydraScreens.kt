package com.hydra.assistant

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Everything the screens may do to the phone. MainActivity implements it; screenshot tests use a fake. */
interface HydraUi {
    val versionName:String
    /** True in the app: the real microphone-reactive core view. False in tests: a still drawing. */
    val liveCore:Boolean
    /** 0 disables polling (tests). */
    val pollMs:Long
    val visionStatus:StateFlow<String>
    fun snapshot():DeviceSnapshot
    fun mediaVolume():Pair<Int,Int>
    fun smartTouch():Triple<Boolean,Boolean,Set<String>>
    fun smartTouchConnected():Boolean
    fun configureSmartTouch(enabled:Boolean,apps:Set<String>)
    fun startVoice();fun stopAll();fun openManual()
    suspend fun runCommand(text:String)
    fun fixCapability(id:String)
    fun selectAssistant();fun openTether();fun openNetwork();fun openTtsSettings();fun openAccessibilitySettings()
    fun captureScreen();fun openVisionReview();fun stopCapture();fun openChess()
    fun authorizeShizuku():String
    fun checkTouch(onResult:(String)->Unit)
    fun clearAgentContext();fun clearReport();fun setDiagnostics(on:Boolean)
    suspend fun testVoice(text:String)
    fun loadAi():AiConfig;fun saveAi(config:AiConfig):String;suspend fun testAi(config:AiConfig):String
    fun loadSpeech():SpeechOptions;fun saveSpeech(options:SpeechOptions):String;fun nativeSpeechAvailable(engine:SpeechEngine):Boolean
    fun loadVocabulary():List<String>;fun saveVocabulary(words:List<String>)
    fun screenInspection():Boolean;fun setScreenInspection(on:Boolean)
    fun screenOffVoice():Boolean;fun setScreenOffVoice(on:Boolean)
    /** "native" (Android TTS, default) or "neural" (gateway /v1/tts). Defaults keep test fakes compiling. */
    fun ttsEngine():String="native";fun setTtsEngine(value:String){}
    fun toggleAdmin()
    fun setAppearance(p:StudioPreferences);fun chooseInitialColor(p:CorePalette);fun resetColor();fun cycleColor()
}

enum class HydraTab(val title:String,val icon:Int){HOME("Home",R.drawable.nav_core),AGENT("Agent",R.drawable.nav_agent),VOICE("Voice",R.drawable.nav_voice),SETTINGS("Settings",R.drawable.nav_settings)}

@Composable fun HydraApp(state:AssistantState,appearance:StudioPreferences,ui:HydraUi,start:HydraTab=HydraTab.HOME){
    var tab by rememberSaveable{mutableStateOf(start)}
    var snapshot by remember{mutableStateOf(ui.snapshot())}
    LaunchedEffect(ui.pollMs){if(ui.pollMs>0)while(true){delay(ui.pollMs);snapshot=ui.snapshot()}}
    HydraTheme(appearance){
        val c=LocalHydra.current
        Scaffold(
            containerColor=c.background,
            topBar={TopBar(state,ui)},
            bottomBar={
                NavigationBar(containerColor=c.background,tonalElevation=0.dp,modifier=Modifier.border(width=1.dp,color=c.line,shape=RoundedCornerShape(0.dp))){
                    HydraTab.entries.forEach{t->
                        NavigationBarItem(selected=tab==t,onClick={tab=t},
                            icon={Icon(painterResource(t.icon),contentDescription=null,modifier=Modifier.size(24.dp))},
                            label={Text(t.title,style=MaterialTheme.typography.labelLarge.copy(fontSize=12.sp,fontWeight=if(tab==t)FontWeight.SemiBold else FontWeight.Medium))},
                            colors=NavigationBarItemDefaults.colors(indicatorColor=c.accent.copy(alpha=.12f),selectedIconColor=c.accent,selectedTextColor=c.ink,unselectedIconColor=c.muted,unselectedTextColor=c.muted))
                    }
                }
            }
        ){insets->
            Box(Modifier.fillMaxSize().padding(insets).background(Brush.verticalGradient(listOf(c.deep.copy(alpha=.18f),c.background,c.background)))){
                key(tab){
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=Space.xs,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(Space.l)){
                        when(tab){
                            HydraTab.HOME->HomeScreen(state,appearance,snapshot,ui){tab=it}
                            HydraTab.AGENT->AgentScreen(state,snapshot,ui)
                            HydraTab.VOICE->VoiceScreen(state,appearance,ui)
                            HydraTab.SETTINGS->SettingsScreen(appearance,snapshot,ui)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun TopBar(state:AssistantState,ui:HydraUi){
    val c=LocalHydra.current
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=20.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
        Box(Modifier.size(38.dp).border(1.dp,c.accent.copy(alpha=.35f),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
            Image(painterResource(R.drawable.hydra_mark),contentDescription="HYDRA",modifier=Modifier.size(24.dp))
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)){
            Text("HYDRA",style=MaterialTheme.typography.titleMedium.copy(letterSpacing=4.sp))
            Text("v${ui.versionName}",style=MaterialTheme.typography.labelSmall.copy(letterSpacing=1.sp),color=c.muted)
        }
        StatusPill(AgentStatus.assistant(state))
        Spacer(Modifier.width(Space.s))
        TextButton(onClick=ui::stopAll,modifier=Modifier.heightIn(min=48.dp).semantics{contentDescription="Emergency stop: cancel everything and stop listening"}){
            Text("STOP",style=MaterialTheme.typography.labelSmall,color=c.danger)
        }
    }
}

/** The core: the real animated view in the app, a still drawing in tests. */
@Composable private fun Core(state:AssistantState,appearance:StudioPreferences,ui:HydraUi,height:Int=200){
    val c=LocalHydra.current
    if(ui.liveCore){
        AndroidView(factory={StudioCoreView(it).apply{setOnClickListener{ui.cycleColor()};contentDescription="HYDRA core. Tap to change colour."}},
            update={v->v.active(true);v.update(appearance,if(state.overlayVisible)AssistantState() else state)},
            modifier=Modifier.fillMaxWidth().height(height.dp))
    }else{
        Canvas(Modifier.fillMaxWidth().height(height.dp)){
            val r=size.minDimension*.30f
            drawCircle(Brush.radialGradient(listOf(c.core.copy(alpha=.55f),c.core.copy(alpha=.08f),Color.Transparent),center,r*1.9f),r*1.9f)
            drawCircle(c.core.copy(alpha=.85f),r*.62f)
            drawCircle(c.bright.copy(alpha=.35f),r,style=Stroke(1.5f))
            drawCircle(c.accent.copy(alpha=.18f),r*1.35f,style=Stroke(1f))
            drawLine(c.accent.copy(alpha=.25f),Offset(center.x-r*1.6f,center.y),Offset(center.x-r*1.15f,center.y),1f)
            drawLine(c.accent.copy(alpha=.25f),Offset(center.x+r*1.15f,center.y),Offset(center.x+r*1.6f,center.y),1f)
        }
    }
}

@Composable private fun HomeScreen(state:AssistantState,appearance:StudioPreferences,snapshot:DeviceSnapshot,ui:HydraUi,go:(HydraTab)->Unit){
    val c=LocalHydra.current
    val scope=rememberCoroutineScope()
    var entry by rememberSaveable{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val status=AgentStatus.assistant(state)
    val idle=state.phase==HydraPhase.IDLE&&!state.execution.active
    Panel(highlight=if(status.tone==Tone.ACTIVE)c.accent else null){
        Core(state,appearance,ui)
        Column(Modifier.fillMaxWidth().semantics{liveRegion=LiveRegionMode.Polite},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
            Overline(if(state.ready)"Microphone ready" else if(state.suspended)"Microphone paused" else if(state.listening)"Starting voice" else "Wake word off",
                color=c.tone(if(state.ready)Tone.SUCCESS else if(state.listening)Tone.ACTIVE else Tone.IDLE))
            Text(status.label,style=MaterialTheme.typography.headlineSmall,textAlign=TextAlign.Center)
            val detail=state.status.takeIf{it.isNotBlank()&&it!=status.label}?:status.detail
            if(detail.isNotBlank())Text(detail,style=MaterialTheme.typography.bodyMedium,color=c.muted,textAlign=TextAlign.Center,maxLines=3)
            if(state.sessionError.isNotBlank())Note(state.sessionError,c.danger)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
            PrimaryAction("Talk to HYDRA",ui::openManual,Modifier.weight(1f))
            SecondaryAction(if(state.listening)"Wake off" else "Wake on",{if(state.listening)ui.stopAll() else ui.startVoice()},Modifier.weight(.7f))
        }
    }
    // Typed commands use the same router and review as voice.
    Panel(overline="Command"){
        val canType=idle&&!state.listening&&!busy
        OutlinedTextField(value=entry,onValueChange={entry=it.take(300)},modifier=Modifier.fillMaxWidth(),
            placeholder={Text("Ask, or tell HYDRA what to do…")},enabled=canType,singleLine=false,maxLines=3,shape=RoundedCornerShape(14.dp),
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),
            keyboardActions=KeyboardActions(onSend={if(entry.isNotBlank()&&canType){busy=true;val t=entry.trim();scope.launch{try{ui.runCommand(t);entry=""}finally{busy=false}}}}),
            trailingIcon={TextButton(enabled=canType&&entry.isNotBlank(),onClick={busy=true;val t=entry.trim();scope.launch{try{ui.runCommand(t);entry=""}finally{busy=false}}}){Text(if(busy)"…" else "Send")}})
        if(state.listening)Note("Turn the wake word off to type, or just say it.")
    }
    TaskPanel(state,ui)
    if(state.response.isNotBlank())Panel(overline="HYDRA"){
        Text(state.response,style=MaterialTheme.typography.bodyLarge)
        if(state.voiceError.isNotBlank())Note(state.voiceError,c.danger)
    }
    val rows=Capabilities.rows(snapshot)
    val missing=rows.filter{it.essential&&!it.ready}
    Panel(overline="Readiness",onClick={go(HydraTab.AGENT)},highlight=if(missing.isEmpty())null else c.warning){
        Row(verticalAlignment=Alignment.CenterVertically){
            StatusDot(if(missing.isEmpty())Tone.SUCCESS else Tone.ATTENTION,10);Spacer(Modifier.width(Space.m))
            Text(Capabilities.summary(rows),style=MaterialTheme.typography.bodyLarge,modifier=Modifier.weight(1f))
            Text("›",style=MaterialTheme.typography.titleLarge,color=c.muted)
        }
    }
}

/** Current plan or last report, with real per-step outcomes and the only controls that apply now. */
@Composable private fun TaskPanel(state:AssistantState,ui:HydraUi){
    val c=LocalHydra.current
    val task=AgentStatus.task(state)?:return
    val scope=rememberCoroutineScope()
    Panel(overline="Task",highlight=c.tone(task.tone)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(task.label,style=MaterialTheme.typography.titleLarge)
                Note(task.detail)
            }
            StatusDot(task.tone,10)
        }
        if(state.planSteps.isNotEmpty()){
            state.planSteps.forEachIndexed{i,step->StepRow(i+1,step,null,Tone.ATTENTION)}
            if(state.listening)Note("Say “confirm action” or “cancel action”, or approve on the assistant panel.")
            else Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
                SecondaryAction("Cancel",{scope.launch{ui.runCommand("cancel action")}},Modifier.weight(1f),enabled=state.phase==HydraPhase.IDLE&&!state.execution.active)
                PrimaryAction("Approve",{scope.launch{ui.runCommand("confirm action")}},Modifier.weight(1f),enabled=state.phase==HydraPhase.IDLE&&!state.execution.active)
            }
        }else{
            val report=state.execution
            val done=report.receipts.count{it.outcome !in setOf(Outcome.READY,Outcome.RUNNING)}
            if(report.receipts.isNotEmpty())LinearProgressIndicator(progress={done.toFloat()/report.receipts.size},modifier=Modifier.fillMaxWidth(),color=c.tone(task.tone),trackColor=c.line)
            report.receipts.forEach{r->StepRow(r.index,ActionRegistry.title(r.tool),r.outcome.title+if(r.attempts>1)" · ${r.attempts} attempts" else "",AgentStatus.tone(r.outcome))}
            if(report.active)DangerAction("Stop task",ui::stopAll)
            else if(report.summary.isNotBlank())Note(report.summary)
        }
    }
}

@Composable private fun AgentScreen(state:AssistantState,snapshot:DeviceSnapshot,ui:HydraUi){
    val c=LocalHydra.current
    ScreenHeader("Agent","Capabilities","What HYDRA can do on this phone, and what it still needs.")
    Panel{
        Capabilities.rows(snapshot).forEachIndexed{i,row->
            if(i>0)Hairline()
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
                StatusDot(if(row.ready)Tone.SUCCESS else if(row.essential)Tone.ATTENTION else Tone.IDLE,9)
                Spacer(Modifier.width(Space.m))
                Column(Modifier.weight(1f)){
                    Text(row.title,style=MaterialTheme.typography.bodyLarge)
                    Note(row.detail)
                }
                if(!row.ready&&row.action!=null)TextButton(onClick={ui.fixCapability(row.id)},modifier=Modifier.heightIn(min=48.dp)){Text(row.action)}
            }
        }
    }
    ScreenControlPanel(snapshot,ui)
    val report=state.execution
    Panel(overline="Execution report"){
        if(report.receipts.isEmpty())Note("No task has run yet.")
        else{
            report.receipts.forEach{r->StepRow(r.index,ActionRegistry.title(r.tool),r.outcome.title,AgentStatus.tone(r.outcome))}
            SecondaryAction("Clear report",ui::clearReport,enabled=!report.active)
        }
    }
    Panel(overline="Activity"){
        if(state.history.isEmpty())Note("Results of your commands appear here.")
        else state.history.take(12).forEachIndexed{i,line->if(i>0)Hairline();Text(line,style=MaterialTheme.typography.bodyMedium)}
    }
    val vision by ui.visionStatus.collectAsState()
    Panel(title="Visual intelligence",overline="Tools"){
        Note(vision)
        Note("Say “scan screen” over the app you want read, approve screen sharing, then review before anything is analysed.")
        Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
            PrimaryAction("Capture",ui::captureScreen,Modifier.weight(1f))
            SecondaryAction("Review",ui::openVisionReview,Modifier.weight(1f))
        }
        SecondaryAction("Stop capture and discard",ui::stopCapture)
    }
    Panel(title="Chess practice",overline="Tools"){
        Note("Private board with engine analysis. Needs chess set up on your Instabox. No help in live games.")
        SecondaryAction("Open chess practice",ui::openChess)
    }
    Panel(overline="How HYDRA acts"){
        Note("Reading and reversible actions (volume, flashlight, opening apps, searches) run straight away. Anything inside another app, and any message, call or share, is shown to you first. Payments, purchases, deleting, installing, sending and sign-ins are never done for you.")
        Note("Messages and calls open as drafts; you press Send or Call. Media controls use Android's standard player controls.",c.muted)
        SecondaryAction("Clear conversation context",ui::clearAgentContext,enabled=!state.execution.active)
    }
}

@Composable private fun ScreenControlPanel(snapshot:DeviceSnapshot,ui:HydraUi){
    var message by remember{mutableStateOf("")}
    var check by remember{mutableStateOf("")}
    val ready=snapshot.shizuku==Capabilities.SHIZUKU_READY
    Panel(title="Screen control",overline="Shizuku",highlight=if(ready)LocalHydra.current.success else null){
        KeyValue("Status",snapshot.shizuku,if(ready)LocalHydra.current.success else LocalHydra.current.muted)
        Note("Start Shizuku with wireless debugging, then authorize HYDRA. HYDRA reads the screen, acts once, reads it again, and stops at the first step it can't confirm. Password, code and payment screens are refused.")
        Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
            SecondaryAction("Authorize",{message=ui.authorizeShizuku()},Modifier.weight(1f))
            SecondaryAction("Check setup",{check="Open Calculator or YouTube now. Checking for 10 seconds…";ui.checkTouch{check=it}},Modifier.weight(1f))
        }
        if(message.isNotBlank())Note(message)
        if(check.isNotBlank())Note(check,LocalHydra.current.accent)
        Note("Try: “open Settings and check battery usage”, “open YouTube and play Rathinamo”, “press 7 plus 8 equals”.")
        val (included,enabled,apps)=ui.smartTouch()
        if(included)SmartTouchSection(enabled,apps,ui)
    }
}
@Composable private fun SmartTouchSection(initialEnabled:Boolean,initialApps:Set<String>,ui:HydraUi){
    var enabled by remember{mutableStateOf(initialEnabled)}
    var apps by remember{mutableStateOf(initialApps)}
    Hairline()
    Overline("Smart Touch · accessibility build")
    SettingSwitch("Allow Smart Touch commands","Uses Android accessibility in the apps you approve",enabled,{enabled=it;ui.configureSmartTouch(enabled,apps)})
    SmartTouchPolicy.supportedApps.forEach{(pkg,label)->
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(selected=pkg in apps,enabled=enabled,role=Role.Checkbox){apps=if(pkg in apps)apps-pkg else apps+pkg;ui.configureSmartTouch(enabled,apps)},verticalAlignment=Alignment.CenterVertically){
            Checkbox(checked=pkg in apps,onCheckedChange=null,enabled=enabled);Spacer(Modifier.width(Space.m));Text(label)
        }
    }
    SecondaryAction("Open accessibility settings",ui::openAccessibilitySettings,enabled=enabled&&apps.isNotEmpty())
    Note(if(ui.smartTouchConnected()&&enabled)"Service connected · acts only when you ask" else "Service not active")
}

@Composable private fun VoiceScreen(state:AssistantState,appearance:StudioPreferences,ui:HydraUi){
    val c=LocalHydra.current
    ScreenHeader("Voice","Listening","Wake word, speech recognition and spoken replies.")
    Panel(highlight=if(state.ready)c.success else null){
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(if(state.ready)"Microphone ready" else if(state.listening)"Starting" else "Wake word off",style=MaterialTheme.typography.titleLarge)
                Note(state.status)
            }
            StatusDot(if(state.ready)Tone.SUCCESS else if(state.listening)Tone.ACTIVE else Tone.IDLE,10)
        }
        KeyValue("Wake detections","${state.wakeCount}")
        KeyValue("Wake",state.wakePhrase)
        KeyValue("Decoder",state.wakeDecoder)
        if(state.followUp)KeyValue("Follow-up","${state.turnsLeft} left",c.accent)
        if(state.sessionError.isNotBlank())Note(state.sessionError,c.danger)
        PrimaryAction(if(state.listening)"Turn off Hey Hydra" else "Turn on Hey Hydra",{if(state.listening)ui.stopAll() else ui.startVoice()})
        SettingSwitch("Live diagnostics","Shows what the recogniser hears, on screen only",state.diagnostics,ui::setDiagnostics)
        if(state.diagnostics)Note("Heard: ${state.preview.ifBlank{"waiting for speech…"}}",c.accent)
        if(state.heard.isNotBlank())KeyValue("Last command",state.heard.take(40))
    }
    VoiceOutputPanel(state,appearance,ui)
    SpeechPanel(state,ui)
    VocabularyPanel(state,ui)
    Note("Wake audio stays on the phone. Your chosen speech provider may process command audio, and AI requests send text to your own gateway. HYDRA does not save recordings.")
}

@Composable private fun VoiceOutputPanel(state:AssistantState,appearance:StudioPreferences,ui:HydraUi){
    val scope=rememberCoroutineScope()
    var testing by remember{mutableStateOf(false)}
    val (volume,max)=ui.mediaVolume()
    Panel(title="Spoken replies",overline="Output"){
        SettingSwitch("Speak replies","Uses your phone's media volume",appearance.voice,{ui.setAppearance(appearance.copy(voice=it))})
        KeyValue("Media volume","$volume / $max")
        var engine by remember{mutableStateOf(ui.ttsEngine())}
        ChoiceRow("Android voice",null,engine=="native",{engine="native";ui.setTtsEngine("native")})
        ChoiceRow("Neural voice (your gateway)",null,engine=="neural",{engine="neural";ui.setTtsEngine("neural")})
        Note(if(engine=="neural")"Neural speech comes from your Instabox gateway. HYDRA falls back to Android voice when it is offline, busy or slow." else "Android's built-in voice works offline.")
        Note(state.voiceStatus,if(state.voiceError.isNotBlank())LocalHydra.current.danger else LocalHydra.current.muted)
        if(state.listening)Note("Turn off the wake word before testing to avoid feedback.")
        Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
            listOf("English" to "Hello. HYDRA voice output is ready.","Tamil" to "வணக்கம். ஹைட்ரா குரல் சோதனை.").forEach{(label,text)->
                SecondaryAction(if(testing)"Testing…" else "Test $label",{testing=true;scope.launch{try{ui.testVoice(text)}finally{testing=false}}},Modifier.weight(1f),
                    enabled=!testing&&!state.listening&&appearance.voice&&!state.execution.active&&state.phase==HydraPhase.IDLE)
            }
        }
        SecondaryAction("Text-to-speech settings",ui::openTtsSettings)
    }
}

@Composable private fun SpeechPanel(state:AssistantState,ui:HydraUi){
    val initial=remember{ui.loadSpeech()}
    var engine by remember{mutableStateOf(initial.engine)}
    var language by remember{mutableStateOf(initial.language)}
    var test by remember{mutableStateOf(initial.testOnly)}
    var wake by remember{mutableStateOf(initial.wakePhrase)}
    var decoder by remember{mutableStateOf(initial.wakeDecoder)}
    var followUps by remember{mutableStateOf(initial.followUps)}
    var saved by remember{mutableStateOf("")}
    val c=LocalHydra.current
    Panel(title="Speech recognition",overline="Input"){
        Overline("Wake phrase")
        WakePhrase.entries.forEach{item->ChoiceRow(item.title,null,wake==item,{wake=item;saved=""})}
        Hairline();Overline("Wake decoder")
        WakeDecoder.entries.forEach{item->ChoiceRow(item.title,item.description,decoder==item,{decoder=item;saved=""})}
        Hairline()
        SettingSwitch("Follow-up conversation","Up to four more commands within 60 seconds while the panel stays open. Say “end conversation” to stop.",followUps,{followUps=it;saved=""})
        Hairline();Overline("Command engine")
        SpeechEngine.entries.forEach{item->
            val available=item!=SpeechEngine.ON_DEVICE||ui.nativeSpeechAvailable(item)
            ChoiceRow(item.title,if(available)item.description else "Not available on this phone",engine==item,{engine=item;saved=""},enabled=available)
        }
        if(engine!=SpeechEngine.VOSK){
            Overline("Language")
            SpeechLanguage.entries.forEach{item->ChoiceRow(item.title,null,language==item,{language=item;saved=""})}
            if(language==SpeechLanguage.AUTO)Note(if(engine==SpeechEngine.SERVER)"Whisper detects the language of each request. Mixed-language accuracy varies." else "Automatic switching needs Android 14 and provider support; otherwise English (India) is used.")
        }
        SettingSwitch("Speech test only","Shows what was heard without running it",test,{test=it;saved=""})
        PrimaryAction("Save speech settings",{saved=ui.saveSpeech(SpeechOptions(engine,language,test,wake,decoder,followUps))})
        if(saved.isNotBlank())Note(saved,c.accent)
        if(state.lastWakeText.isNotBlank())KeyValue("Last wake",state.lastWakeText.take(30))
        if(state.wakeConfidence>=0f)KeyValue("Wake confidence","${(state.wakeConfidence*100).toInt()}%")
        KeyValue("Rejected wakes","${state.wakeRejections}")
        if(state.speechEngine.isNotBlank())KeyValue("Engine",state.speechEngine)
        if(state.speechResult.isNotBlank())KeyValue("Heard",state.speechResult.take(40))
        if(state.speechConfidence>=0f)KeyValue("Confidence","${(state.speechConfidence*100).toInt()}%")
        if(state.speechError.isNotBlank())Note(state.speechError,c.danger)
    }
}

@Composable private fun VocabularyPanel(state:AssistantState,ui:HydraUi){
    var words by remember{mutableStateOf(ui.loadVocabulary())}
    var entry by remember{mutableStateOf("")}
    Panel(title="Personal vocabulary",overline="Calibration"){
        Note("Turn on Speech test only, say a phrase, compare what was heard, then add the correct spelling of names or words HYDRA misses.")
        KeyValue("Last heard",state.speechResult.ifBlank{"—"}.take(40))
        OutlinedTextField(value=entry,onValueChange={entry=it.take(60)},label={Text("Word or phrase")},singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp))
        PrimaryAction("Add",{words=SpeechProfile.clean(words+entry);ui.saveVocabulary(words);entry=""},enabled=entry.isNotBlank()&&words.size<16)
        Overline("${words.size} of 16 saved")
        words.forEach{w->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(w,modifier=Modifier.weight(1f));TextButton(onClick={words=words-w;ui.saveVocabulary(words)},modifier=Modifier.heightIn(min=48.dp)){Text("Remove")}}}
        if(words.isNotEmpty())SecondaryAction("Clear vocabulary",{words=emptyList();ui.saveVocabulary(words)})
        Note("Whisper and some Android providers receive this list with your command. Vosk does not use it. This adapts vocabulary; it does not train a voice model. Don't add passwords or private data.")
    }
}

@Composable private fun SettingsScreen(appearance:StudioPreferences,snapshot:DeviceSnapshot,ui:HydraUi){
    ScreenHeader("Settings","Preferences","Appearance, your AI gateway and device access.")
    AppearancePanel(appearance,ui)
    AiPanel(ui)
    var screenOff by remember{mutableStateOf(ui.screenOffVoice())}
    var inspect by remember{mutableStateOf(ui.screenInspection())}
    Panel(title="Assistant",overline="System"){
        KeyValue("Default assistant",if(snapshot.defaultAssistant)"HYDRA" else "Not selected",if(snapshot.defaultAssistant)LocalHydra.current.success else LocalHydra.current.warning)
        if(!snapshot.defaultAssistant)PrimaryAction("Set HYDRA as default assistant",ui::selectAssistant)
        SettingSwitch("Listen with the screen off","Uses more power. Off by default; the microphone pauses when the screen turns off.",screenOff,{screenOff=it;ui.setScreenOffVoice(it)})
        SettingSwitch("Read the screen on request","Screen text is read on the phone only when you ask",inspect,{inspect=it;ui.setScreenInspection(it)})
        DangerAction("Emergency stop",ui::stopAll)
    }
    Panel(title="Device access",overline="Permissions"){
        KeyValue("Screen lock",if(snapshot.screenLockAdmin)"Enabled" else "Off")
        SecondaryAction(if(snapshot.screenLockAdmin)"Disable screen lock admin" else "Enable screen lock admin",ui::toggleAdmin)
        Note("Only the lock-screen policy is requested. Disable it here before uninstalling.")
        SecondaryAction("Allow flashlight control",{ui.fixCapability("camera")},enabled=!snapshot.camera)
        SecondaryAction("Allow contact lookup",{ui.fixCapability("contacts")},enabled=!snapshot.contacts)
        Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
            SecondaryAction("Hotspot",ui::openTether,Modifier.weight(1f))
            SecondaryAction("Mobile data",ui::openNetwork,Modifier.weight(1f))
        }
        Note("Android only lets you change network switches yourself; HYDRA opens the right screen.")
    }
    Panel(overline="About"){
        KeyValue("Version",ui.versionName)
        Note("HYDRA reads the screen only when you ask, never stores recordings, and does not operate payment, password or sign-in screens.")
    }
}

@Composable private fun AppearancePanel(appearance:StudioPreferences,ui:HydraUi){
    val c=LocalHydra.current
    Panel(title="Appearance",overline="Identity"){
        Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
            StudioTheme.entries.forEach{item->
                val selected=appearance.theme==item
                val shape=RoundedCornerShape(16.dp)
                Column(Modifier.weight(1f).heightIn(min=96.dp).background(Color(item.background),shape)
                    .border(if(selected)2.dp else 1.dp,Color(item.accent).copy(alpha=if(selected)1f else .25f),shape)
                    .selectable(selected=selected,role=Role.RadioButton){ui.setAppearance(appearance.copy(theme=item))}.padding(12.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Box(Modifier.size(22.dp).background(Brush.radialGradient(listOf(Color(item.bright),Color(item.accent),Color(item.deep))),CircleShape))
                    Text(item.title,color=Color(item.ink),style=MaterialTheme.typography.labelLarge)
                    Text(if(selected)"Active" else item.description,color=Color(item.muted),style=MaterialTheme.typography.bodySmall,maxLines=2)
                }
            }
        }
        Hairline();Overline("Core colour at start")
        CorePalette.entries.chunked(3).forEach{row->
            Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
                row.forEach{palette->
                    val selected=appearance.initialColor==palette
                    val color=Color(0xFF000000.toInt() or palette.rgb)
                    Row(Modifier.weight(1f).heightIn(min=48.dp).border(if(selected)2.dp else 1.dp,color.copy(alpha=if(selected)1f else .25f),RoundedCornerShape(14.dp))
                        .selectable(selected=selected,role=Role.RadioButton){ui.chooseInitialColor(palette)}.padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
                        Box(Modifier.size(16.dp).background(color,CircleShape));Spacer(Modifier.width(8.dp))
                        Text(palette.label,style=MaterialTheme.typography.bodySmall,fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.weight(1f)){Note("Tap the core on Home to try colours without saving.",c.muted)}
            TextButton(onClick=ui::resetColor,modifier=Modifier.heightIn(min=48.dp)){Text("Reset")}
        }
        Hairline()
        SettingSwitch("Reduced motion","Keeps the core mostly still",appearance.reduceMotion,{ui.setAppearance(appearance.copy(reduceMotion=it))})
        SettingSwitch("Screen edge glow","Lights the screen edge while the assistant is open",appearance.glow,{ui.setAppearance(appearance.copy(glow=it))})
    }
}

@Composable private fun AiPanel(ui:HydraUi){
    val config=remember{ui.loadAi()}
    var url by remember{mutableStateOf(config.url)}
    var token by remember{mutableStateOf(config.token)}
    var enabled by remember{mutableStateOf(config.enabled)}
    var testing by remember{mutableStateOf(false)}
    var result by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    Panel(title="Instabox AI",overline="Gateway"){
        SettingSwitch("AI understanding","Natural requests, plans and conversation",enabled,{enabled=it})
        OutlinedTextField(value=url,onValueChange={url=it},label={Text("HTTPS gateway URL")},singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp))
        OutlinedTextField(value=token,onValueChange={token=it},label={Text("Access token")},visualTransformation=PasswordVisualTransformation(),singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(Space.s)){
            SecondaryAction(if(testing)"Checking…" else "Test",{
                val next=AiConfig(url.trim().trimEnd('/'),token.trim(),true,config.remoteSpeech)
                if(!next.valid())result="Enter an HTTPS URL and access token"
                else{testing=true;scope.launch{try{result=ui.testAi(next)}finally{testing=false}}}
            },Modifier.weight(1f),enabled=!testing)
            PrimaryAction("Save",{
                val next=AiConfig(url.trim().trimEnd('/'),token.trim(),enabled,config.remoteSpeech&&enabled)
                result=if(enabled&&!next.valid())"Enter an HTTPS URL and access token" else ui.saveAi(next)
            },Modifier.weight(1f),enabled=!testing)
        }
        if(result.isNotBlank())Note(result,LocalHydra.current.accent)
        Note("The speech engine is chosen on the Voice tab. The token is stored encrypted on this phone.")
    }
}
