package com.hydra.assistant

import android.Manifest
import android.app.role.RoleManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true || hasMic()) startVoice()
        else State.status("Microphone permission is required")
    }
    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun startVoice() {
        if (!hasMic()) { val list = mutableListOf(Manifest.permission.RECORD_AUDIO); if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS; permissions.launch(list.toTypedArray()); return }
        VoiceService.setWakeEnabled(this, true)
        runCatching { ContextCompat.startForegroundService(this, Intent(this, VoiceService::class.java)) }.onFailure { VoiceService.setWakeEnabled(this, false); State.status("Start failed: ${it.message}") }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StudioAppearance.initialize(this)
        setContent {
            val appearance by StudioAppearance.flow.collectAsState()
            val theme=appearance.theme
            SideEffect { window.statusBarColor=theme.background;window.navigationBarColor=theme.background }
            MaterialTheme(
                colorScheme=darkColorScheme(primary=Color(theme.accent),onPrimary=Color(theme.background),secondary=Color(theme.bright),
                    background=Color(theme.background),onBackground=Color(theme.ink),surface=Color(theme.surface),onSurface=Color(theme.ink),
                    surfaceVariant=Color(mixColor(theme.surface,theme.background,.35f)),onSurfaceVariant=Color(theme.muted),
                    outline=Color(theme.muted).copy(alpha=.55f),primaryContainer=Color(theme.deep),onPrimaryContainer=Color(theme.bright)),
                shapes=Shapes(small=RoundedCornerShape(12.dp),medium=RoundedCornerShape(18.dp),large=RoundedCornerShape(24.dp),extraLarge=RoundedCornerShape(30.dp))
            ){Dashboard(appearance)}
        }
    }
    private val contactsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> State.status(if(granted) "Contact lookup allowed" else "Contact lookup disabled") }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> State.status(if (granted) "Flashlight permission granted" else "Flashlight permission not granted") }
    private val roleResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val selected = HydraAssistantService.selected(this)
        if(selected) State.flow.update { it.copy(sessionError = "") }
        State.status(if (selected) "HYDRA is your default assistant" else "Default assistant not changed")
    }
    private fun selectAssistant() {
        val manager = getSystemService(RoleManager::class.java)
        if (manager?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) == true && !manager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
            runCatching { roleResult.launch(manager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) } }
        } else runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }.onFailure { State.status("Select HYDRA in Settings > Default apps > Digital assistant") } }
    }
    @Composable private fun AiSettingsCard() {
        val config = remember { AiConfig.load(this) }
        var url by remember { mutableStateOf(config.url) }
        var token by remember { mutableStateOf(config.token) }
        var enabled by remember { mutableStateOf(config.enabled) }
        val remoteSpeech = config.remoteSpeech
        var testing by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Instabox AI", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Enable AI conversation", modifier = Modifier.weight(1f)); Switch(checked = enabled, onCheckedChange = { enabled = it }) }
            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("HTTPS gateway URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Gateway access token") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Choose the recognition engine in the Voice tab. AI conversation is independent of speech recognition.", style = MaterialTheme.typography.bodySmall)
            Button(enabled = !testing, onClick = {
                val next = AiConfig(url.trim().trimEnd('/'), token.trim(), enabled, remoteSpeech && enabled)
                if (enabled && !next.valid()) { result = "Enter an HTTPS URL and access token"; return@Button }
                runCatching { AiConfig.save(this@MainActivity, next) }.onSuccess { result = "Saved"; VoiceService.stopAll(this@MainActivity); State.status("AI settings saved. Enable Hey Hydra again.") }.onFailure { result = "Could not save secure settings" }
            }, modifier = Modifier.fillMaxWidth()) { Text("Save AI settings") }
            OutlinedButton(enabled = !testing, onClick = {
                val next = AiConfig(url.trim().trimEnd('/'), token.trim(), true, remoteSpeech)
                if (!next.valid()) { result = "Enter an HTTPS URL and access token"; return@OutlinedButton }
                testing = true; scope.launch { try { result = AiClient.health(next) } catch (e: Exception) { result = "Connection failed: check URL, token and server" } finally { testing = false } }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (testing) "Checking…" else "Test connection") }
            if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodySmall)
        } }
    }
    @Composable private fun SpeechSettingsCard(){
        val initial=remember{SpeechOptions.load(this)}
        var engine by remember{mutableStateOf(initial.engine)}
        var language by remember{mutableStateOf(initial.language)}
        var test by remember{mutableStateOf(initial.testOnly)}
        var wakePhrase by remember{mutableStateOf(initial.wakePhrase)}
        var decoder by remember{mutableStateOf(initial.wakeDecoder)}
        var followUps by remember{mutableStateOf(initial.followUps)}
        var saved by remember{mutableStateOf("")}
        val state by State.flow.collectAsState()
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Speech recognition",style=MaterialTheme.typography.titleMedium)
                Text("Choose a command recognition engine. Wake detection stays offline.",style=MaterialTheme.typography.bodySmall)
                Text("Wake phrase",fontWeight=FontWeight.Medium)
                WakePhrase.entries.forEach{item->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=wakePhrase==item,onClick={wakePhrase=item;saved=""});Text(item.title)}}
                Text("Wake decoder",fontWeight=FontWeight.Medium)
                WakeDecoder.entries.forEach{item->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=decoder==item,onClick={decoder=item;saved=""});Column(Modifier.weight(1f)){Text(item.title);Text(item.description,style=MaterialTheme.typography.bodySmall)}}}
                HorizontalDivider()
                Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Follow-up conversation");Text("Up to four commands / 60 seconds while the unlocked assistant panel stays open. Stops on silence or closing the panel. Say end conversation to stop.",style=MaterialTheme.typography.bodySmall)};Switch(checked=followUps,onCheckedChange={followUps=it;saved=""})}
                HorizontalDivider()
                Text("Command speech engine",fontWeight=FontWeight.Medium)
                SpeechEngine.entries.forEach{item->
                    Row(verticalAlignment=Alignment.CenterVertically){
                        RadioButton(selected=engine==item,onClick={engine=item;saved=""})
                        Column(Modifier.weight(1f)){
                            Text(item.title,fontWeight=FontWeight.Medium)
                            Text(item.description,style=MaterialTheme.typography.bodySmall)
                            if(item==SpeechEngine.ON_DEVICE&&!NativeSpeech.available(this@MainActivity,item))Text("Not available on this device",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if(engine!=SpeechEngine.VOSK){
                    Text("Recognition language")
                    SpeechLanguage.entries.forEach{item->
                        Row(verticalAlignment=Alignment.CenterVertically){
                            RadioButton(selected=language==item,onClick={language=item;saved=""})
                            Text(item.title)
                        }
                    }
                    if(language==SpeechLanguage.AUTO)Text(if(engine==SpeechEngine.SERVER)"Whisper detects the utterance language automatically. Mixed-language accuracy varies." else "Automatic switching requires Android 14+ and provider support; otherwise English (India) is requested.",style=MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Speech test only (no command execution)",modifier=Modifier.weight(1f))
                    Switch(checked=test,onCheckedChange={test=it;saved=""})
                }
                Button(onClick={
                    if(engine==SpeechEngine.ON_DEVICE&&!NativeSpeech.available(this@MainActivity,engine)){saved="On-device recognition unavailable. Choose another engine.";return@Button}
                    if(engine==SpeechEngine.SERVER&&!AiConfig.load(this@MainActivity).valid()){saved="Save valid Instabox URL and token first.";return@Button}
                    runCatching{SpeechOptions.save(this@MainActivity,SpeechOptions(engine,language,test,wakePhrase,decoder,followUps))}.onSuccess{
                        VoiceService.stopAll(this@MainActivity)
                        saved="Saved. Enable Hey Hydra again."
                    }.onFailure{saved="Could not save settings."}
                },modifier=Modifier.fillMaxWidth()){Text("Save speech settings")}
                if(saved.isNotBlank())Text(saved,style=MaterialTheme.typography.bodySmall)
                Text("Wake: ${state.wakePhrase} · ${state.wakeDecoder}",style=MaterialTheme.typography.bodySmall)
                if(state.lastWakeText.isNotBlank())Text("Last wake transcript: ${state.lastWakeText}")
                if(state.wakeConfidence>=0f)Text("Wake confidence estimate: ${(state.wakeConfidence*100).toInt()}%")
                Text("Rejected low-confidence wake matches: ${state.wakeRejections}",style=MaterialTheme.typography.bodySmall)
                if(state.speechEngine.isNotBlank())Text("Last active engine: ${state.speechEngine}",style=MaterialTheme.typography.bodySmall)
                if(state.speechResult.isNotBlank())Text("Last transcript: ${state.speechResult}")
                if(state.speechConfidence>=0f)Text("Provider confidence: ${(state.speechConfidence*100).toInt()}% (estimate)",style=MaterialTheme.typography.bodySmall)
                if(state.speechError.isNotBlank())Text(state.speechError,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            }
        }
    }
    @Composable private fun SpeechProfileCard(){
        val state by State.flow.collectAsState()
        var phrases by remember{mutableStateOf(SpeechProfile.load(this))}
        var entry by remember{mutableStateOf("")}
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Personal voice calibration",style=MaterialTheme.typography.titleLarge)
                Text("Use Speech test only, speak a phrase, then compare the recognized text. Add the correct spelling of frequently missed names or words.",style=MaterialTheme.typography.bodyMedium)
                Text("Last heard: "+state.speechResult.ifBlank{"No speech sample yet."},style=MaterialTheme.typography.bodyMedium)
                OutlinedTextField(value=entry,onValueChange={entry=it.take(60)},label={Text("Correct word or phrase")},singleLine=true,modifier=Modifier.fillMaxWidth())
                Button(enabled=entry.isNotBlank()&&phrases.size<16,onClick={phrases=SpeechProfile.clean(phrases+entry);SpeechProfile.save(this@MainActivity,phrases);entry=""},modifier=Modifier.fillMaxWidth()){Text("Add vocabulary")}
                Text("${phrases.size}/16 saved phrases",style=MaterialTheme.typography.bodySmall)
                phrases.forEach{word->Row(verticalAlignment=Alignment.CenterVertically){Text(word,modifier=Modifier.weight(1f));TextButton(onClick={phrases=phrases-word;SpeechProfile.save(this@MainActivity,phrases)}){Text("Remove")}}}
                OutlinedButton(enabled=phrases.isNotEmpty(),onClick={phrases=emptyList();SpeechProfile.save(this@MainActivity,phrases)},modifier=Modifier.fillMaxWidth()){Text("Clear profile")}
                Text("Whisper sends this vocabulary with post-wake speech to your configured gateway. Android 13+ may pass it to the selected speech provider; support varies. Vosk does not use it. No audio recordings or model weights are saved. This is vocabulary adaptation, not voice-model training. Avoid passwords or private data.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    @Composable private fun MediaSettings(){
        Text("Media & communication",style=MaterialTheme.typography.titleMedium)
        Text("Notification access removed",color=MaterialTheme.colorScheme.primary)
        Text("Play, pause, next and previous use standard Android media controls. The active player and result cannot be verified. Current-track details and notification summaries are unavailable.",style=MaterialTheme.typography.bodySmall)
        Text("WhatsApp and SMS drafts require final Send in the messaging app. Use an international +country-code phone number for WhatsApp. Calls use the dialer.",style=MaterialTheme.typography.bodySmall)
    }
    /** Dashboard commands use the same router and explicit confirmation as the overlay.
     * No voice service is started for a typed request. */
    private suspend fun runDashboardCommand(text:String){
        if(State.flow.value.listening||State.flow.value.phase!=HydraPhase.IDLE||State.flow.value.execution.active)return
        val request=CommandParser.parse(text,true)
        if(request==Heard.Stop){VoiceService.stopAll(this);return}
        State.flow.update{it.copy(phase=HydraPhase.PROCESSING,response="",heard=text,voiceError="",status="Executing command…")}
        try{
            val answer=when(request){
                is Heard.Execute->Executor.run(this,request.command)
                is Heard.Query->AiRouter.query(this,request.kind)
                is Heard.Native->NativeActions.run(this,request.action)
                else->AiRouter.ask(this,text)
            }
            State.flow.update{it.copy(response=answer,status=answer)}
            if(StudioAppearance.flow.value.voice){
                val voice=ResponseVoice(this)
                try{voice.speak(answer)}finally{voice.close()}
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){State.flow.update{it.copy(voiceError="Command or voice output failed: ${e.javaClass.simpleName}",voiceStatus="Output failed",status="Check the command result.")}}
        finally{State.flow.update{it.copy(phase=HydraPhase.IDLE,micLevel=0f,bands=List(8){0f})}}
    }
    @Composable private fun SmartTouchSettings(){
        val included=remember{SmartTouchService.included(this@MainActivity)}
        var enabled by remember{mutableStateOf(SmartTouchService.enabled(this@MainActivity))}
        var apps by remember{mutableStateOf(SmartTouchService.approved(this@MainActivity))}
        var connected by remember{mutableStateOf(SmartTouchService.connected())}
        LaunchedEffect(included){if(included)lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){while(true){connected=SmartTouchService.connected();delay(1000)}}}
        var shizukuStatus by remember{mutableStateOf(ShizukuTouch.status())}
        var permissionMessage by remember{mutableStateOf("")}
        var checkMessage by remember{mutableStateOf("")}
        LaunchedEffect(Unit){lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){while(true){shizukuStatus=ShizukuTouch.status();delay(1000)}}}
        Text("Shizuku touch",style=MaterialTheme.typography.titleMedium)
        Text(shizukuStatus,style=MaterialTheme.typography.bodyMedium)
        Text("Install Shizuku and start it with wireless debugging. Authorize HYDRA here. HYDRA can tap Calculator keys (up to 12 per request, checking the display after every tap) and the YouTube Search, Play, Pause, Next video and Previous video buttons. Every request is confirmed on screen first. No arbitrary coordinates, typing, background gestures or shell commands.",style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={permissionMessage=ShizukuTouch.requestPermission()},modifier=Modifier.fillMaxWidth()){Text("Authorize Shizuku")}
        if(permissionMessage.isNotBlank())Text(permissionMessage,style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={checkMessage="Switch to Calculator or YouTube now. Checking for 10 seconds…";ShizukuTouch.check(this@MainActivity){checkMessage=it}},modifier=Modifier.fillMaxWidth()){Text("Check touch setup")}
        if(checkMessage.isNotBlank())Text(checkMessage,style=MaterialTheme.typography.bodySmall)
        Text("Try: open Calculator, invoke HYDRA, say \"press 7 plus 8 equals\" and confirm on screen. In YouTube: \"click Search\" or \"tap Pause\". Stop HYDRA or leaving the app stops a sequence.",style=MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Text("Smart Touch",style=MaterialTheme.typography.titleMedium)
        if(!included){
            Text("This standard APK has no accessibility service. Use the Shizuku pilot above if authorized.",style=MaterialTheme.typography.bodySmall)
        }else{
            Text("HYDRA reads visible accessibility labels in apps you approve only when you ask for one action. It can click supported labels, scroll once or fill a focused search field. It does not record or upload screen data, operate in the background, send messages, enter credentials, perform payments or run AI-generated touch plans.",style=MaterialTheme.typography.bodySmall)
            Row(verticalAlignment=Alignment.CenterVertically){Text("Allow explicit Smart Touch commands",modifier=Modifier.weight(1f));Switch(checked=enabled,onCheckedChange={enabled=it;SmartTouchService.configure(this@MainActivity,enabled,apps)})}
            SmartTouchPolicy.supportedApps.forEach{(pkg,label)->Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=pkg in apps,enabled=enabled,onCheckedChange={checked->apps=if(checked)apps+pkg else apps-pkg;SmartTouchService.configure(this@MainActivity,enabled,apps)});Text(label)}}
            OutlinedButton(enabled=enabled&&apps.isNotEmpty(),onClick={startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))},modifier=Modifier.fillMaxWidth()){Text("Open Android Accessibility settings")}
            Text(if(connected&&enabled)"Service connected · user-directed only" else "Service not active",style=MaterialTheme.typography.bodySmall)
            Text("Try: Click Search; Scroll down; Type music in the search box. Exact supported labels only. Unlabeled icons and raw coordinate taps are not supported. If Android blocks installation or permission, use the standard build or official Voice Access.",style=MaterialTheme.typography.bodySmall)
        }
    }
    @Composable private fun AgentSettingsCard(){
        val prefs=remember{getSharedPreferences("hydra",0)}
        var screen by remember{mutableStateOf(prefs.getBoolean("assist_screen",false))}
        val state by State.flow.collectAsState()
        val scope=rememberCoroutineScope()
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("HYDRA Agent",style=MaterialTheme.typography.titleMedium)
                Text("Review AI-generated action plans before execution. Messages and calls open a draft or dialer for your final approval.")
                OutlinedButton(onClick={contactsPermission.launch(Manifest.permission.READ_CONTACTS)},modifier=Modifier.fillMaxWidth()){Text("Allow optional contact lookup")}
                Text("Contacts are resolved locally, not uploaded. Your spoken request goes to your chosen AI gateway.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Allow on-demand screen text inspection",modifier=Modifier.weight(1f))
                    Switch(checked=screen,onCheckedChange={screen=it;prefs.edit().putBoolean("assist_screen",it).apply();if(!it)ScreenReader.cancel()})
                }
                Text("Native screen text inspection remains local. Vision captures one screenshot only with Android consent.",style=MaterialTheme.typography.bodySmall)
                HorizontalDivider()
                MediaSettings()
                HorizontalDivider()
                Text("Application interaction",style=MaterialTheme.typography.titleMedium)
                Text("Supported app search, map lookup, app settings, share and calendar drafts. All generated plans are reviewed before dispatch. Apps may not expose a search interface.",style=MaterialTheme.typography.bodySmall)
                Text("Try: ‘Search Maps for Chennai Central’ or ‘Open settings for YouTube’. Calendar drafts require you to set the date and time manually.",style=MaterialTheme.typography.bodySmall)
                Text("On-demand screen controls: say ‘list screen controls’ or ‘find Search on my screen’. The standard build reports labels only.",style=MaterialTheme.typography.bodySmall)
                SmartTouchSettings()
                HorizontalDivider()
                Text("Chess intelligence",style=MaterialTheme.typography.titleMedium)
                Text("Private practice board with Stockfish analysis, legal moves, undo and FEN import. Requires Instabox chess setup. No live-game assistance or external screen interaction.",style=MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick={ChessPractice.open(this@MainActivity)},modifier=Modifier.fillMaxWidth()){Text("Open chess practice")}
                HorizontalDivider()
                Text("Visual intelligence",style=MaterialTheme.typography.titleMedium)
                val captureStatus by VisionStore.status.collectAsState()
                Text(captureStatus,style=MaterialTheme.typography.bodySmall)
                Text("Say ‘scan screen’ over the target app, or capture from here and switch to that app. Approve screen sharing, then review the image before OCR or optional Instabox analysis. Wake listening stops during capture.",style=MaterialTheme.typography.bodySmall)
                Button(onClick={VisionCapture.request(this@MainActivity)},modifier=Modifier.fillMaxWidth()){Text("Capture screen")}
                OutlinedButton(onClick={startActivity(Intent(this@MainActivity,VisionReviewActivity::class.java))},modifier=Modifier.fillMaxWidth()){Text("Open Vision review")}
                OutlinedButton(onClick={stopService(Intent(this@MainActivity,VisionCaptureService::class.java));VisionStore.clear()},modifier=Modifier.fillMaxWidth()){Text("Stop capture / discard")}
                if(state.planSteps.isNotEmpty()){
                    Text("Pending plan")
                    state.planSteps.forEachIndexed{i,step->Text("${i+1}. $step")}
                    if(state.listening)Text("Confirm from the assistant overlay, or stop wake listening and create a new plan here.")
                    else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedButton(enabled=state.phase==HydraPhase.IDLE&&!state.execution.active,onClick={scope.launch{runDashboardCommand("cancel action")}},modifier=Modifier.weight(1f).heightIn(min=48.dp)){Text("Cancel")}
                        Button(enabled=state.phase==HydraPhase.IDLE&&!state.execution.active,onClick={scope.launch{runDashboardCommand("confirm action")}},modifier=Modifier.weight(1f).heightIn(min=48.dp)){Text("Confirm")}
                    }
                }
                OutlinedButton(enabled=!state.execution.active,onClick={AiRouter.resetConversation();State.status("Agent context cleared")},modifier=Modifier.fillMaxWidth()){Text("Clear agent context")}
            }
        }
    }
    @Composable private fun AppearanceCard(appearance:StudioPreferences){
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Appearance",style=MaterialTheme.typography.titleLarge)
                Text("Choose your core",color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    StudioTheme.entries.forEach{item->
                        val selected=appearance.theme==item
                        val shape=RoundedCornerShape(18.dp)
                        Column(Modifier.weight(1f).background(Color(item.background),shape)
                            .border(if(selected)2.dp else 1.dp,Color(item.accent).copy(alpha=if(selected)1f else .24f),shape)
                            .clickable{StudioAppearance.set(this@MainActivity,appearance.copy(theme=item))}.padding(8.dp),
                            horizontalAlignment=Alignment.CenterHorizontally){
                            AndroidView(factory={StudioCoreView(it)},update={view->view.active(true);view.update(appearance.copy(theme=item,reduceMotion=true),AssistantState())},modifier=Modifier.fillMaxWidth().height(76.dp))
                            Text(item.title,color=Color(item.ink),fontWeight=FontWeight.SemiBold,fontSize=12.sp)
                            Text(if(selected)"Selected" else "Apply",color=Color(item.accent),fontSize=10.sp)
                        }
                    }
                }
                Text(appearance.theme.description,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.18f))
                Text("Initial core color",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                Text("Saved for app startup. Tap the core to cycle colors without changing the saved default.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                CorePalette.entries.chunked(3).forEach{row->
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        row.forEach{palette->
                            val selected=appearance.initialColor==palette
                            val shape=RoundedCornerShape(14.dp)
                            Column(Modifier.weight(1f).background(MaterialTheme.colorScheme.background,shape).border(if(selected)2.dp else 1.dp,Color(palette.argb).copy(alpha=if(selected)1f else .25f),shape).selectable(selected=selected,role=Role.RadioButton,onClick={StudioAppearance.chooseInitial(this@MainActivity,palette)}).padding(vertical=12.dp,horizontal=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)){
                                Box(Modifier.size(30.dp).background(Color(palette.argb),CircleShape))
                                Text(palette.label,fontSize=12.sp,fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Normal)
                                Text(if(selected)"Default" else "Select",fontSize=10.sp,color=if(selected)Color(palette.argb)else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(12.dp).background(Color(appearance.coreColor.argb),CircleShape))
                    Spacer(Modifier.width(8.dp));Text("Active · ${appearance.coreColor.label}",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    TextButton(onClick={StudioAppearance.resetColor(this@MainActivity)}){Text("Reset")}
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.18f))
                Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Voice responses");Text("Speak assistant replies",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Switch(checked=appearance.voice,onCheckedChange={StudioAppearance.set(this@MainActivity,appearance.copy(voice=it))})}
                Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Reduced motion");Text("Keep the core mostly still",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Switch(checked=appearance.reduceMotion,onCheckedChange={StudioAppearance.set(this@MainActivity,appearance.copy(reduceMotion=it))})}
                Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Screen edge glow");Text("Illuminate the screen around the assistant",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Switch(checked=appearance.glow,onCheckedChange={StudioAppearance.set(this@MainActivity,appearance.copy(glow=it))})}
            }
        }
    }
    @Composable private fun VoiceOutputCard(appearance:StudioPreferences){
        val state by State.flow.collectAsState()
        val scope=rememberCoroutineScope()
        var testing by remember{mutableStateOf(false)}
        val audio=getSystemService(android.media.AudioManager::class.java)
        var volume by remember{mutableIntStateOf(audio?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)?:0)}
        LaunchedEffect(Unit){while(true){volume=audio?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)?:0;delay(1500)}}
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Voice output",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){Text("Spoken replies");Text("Uses your phone's media audio",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Switch(checked=appearance.voice,onCheckedChange={StudioAppearance.set(this@MainActivity,appearance.copy(voice=it))})
                }
                Text("Media volume · $volume / ${audio?.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)?:0}",style=MaterialTheme.typography.bodySmall)
                Text(state.voiceStatus,style=MaterialTheme.typography.bodySmall,color=if(state.voiceError.isNotBlank())MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if(state.listening)Text("Stop Hey Hydra before testing output to avoid microphone feedback.",style=MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    listOf("English" to "Hello. HYDRA voice output is ready.","Tamil" to "வணக்கம். ஹைட்ரா குரல் சோதனை.").forEach{(label,text)->
                        OutlinedButton(enabled=!testing&&!state.listening&&appearance.voice&&!state.execution.active&&state.phase==HydraPhase.IDLE,onClick={
                            testing=true
                            scope.launch{
                                val player=ResponseVoice(this@MainActivity)
                                try{player.speak(text)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){State.flow.update{it.copy(voiceStatus="Voice test failed",voiceError=e.javaClass.simpleName)}}finally{player.close();testing=false;State.flow.update{it.copy(phase=HydraPhase.IDLE)}}
                            }
                        },modifier=Modifier.weight(1f).heightIn(min=48.dp)){Text(if(testing)"Testing…" else "Test $label")}
                    }
                }
                OutlinedButton(onClick={runCatching{startActivity(Intent("com.android.settings.TTS_SETTINGS"))}.onFailure{runCatching{startActivity(Intent(Settings.ACTION_SETTINGS))}}},modifier=Modifier.fillMaxWidth()){Text("Android text-to-speech settings")}
            }
        }
    }
    @Composable private fun Dashboard(appearance:StudioPreferences) {
        val state by State.flow.collectAsState()
        val scope=rememberCoroutineScope()
        var tab by rememberSaveable{mutableStateOf(0)}
        var adminActive by remember{mutableStateOf(false)}
        var entry by rememberSaveable{mutableStateOf("")}
        var manualBusy by remember{mutableStateOf(false)}
        val prefs=remember{getSharedPreferences("hydra",0)}
        var screenOffVoice by remember{mutableStateOf(prefs.getBoolean("screen_off_voice",false))}
        var defaultAssistant by remember{mutableStateOf(HydraAssistantService.selected(this))}
        val theme=appearance.theme
        LaunchedEffect(Unit){lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){while(true){adminActive=DeviceControls.adminActive(this@MainActivity);defaultAssistant=HydraAssistantService.selected(this@MainActivity);delay(3000)}}}
        Scaffold(
            containerColor=Color(theme.background),
            bottomBar={
                NavigationBar(containerColor=Color(theme.background),tonalElevation=0.dp){
                    listOf("Core","Voice","Agent","Settings").forEachIndexed{i,name->
                        NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Icon(painterResource(listOf(R.drawable.nav_core,R.drawable.nav_voice,R.drawable.nav_agent,R.drawable.nav_settings)[i]),contentDescription=null,modifier=Modifier.size(28.dp))},
                            label={Text(name,fontSize=12.sp,fontWeight=if(tab==i)FontWeight.SemiBold else FontWeight.Medium)},colors=NavigationBarItemDefaults.colors(indicatorColor=Color(theme.accent).copy(alpha=.09f),selectedIconColor=Color(theme.accent),selectedTextColor=Color(theme.ink),unselectedIconColor=Color(theme.muted),unselectedTextColor=Color(theme.muted)))
                    }
                }
            }
        ){insets->
            Column(Modifier.fillMaxSize().padding(insets).background(Brush.verticalGradient(listOf(Color(mixColor(theme.background,theme.deep,.16f)),Color(theme.background))))) {
                Row(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=16.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(42.dp).background(Color(theme.surface),RoundedCornerShape(14.dp)).border(1.dp,Color(theme.accent).copy(alpha=.3f),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){
                        Image(painterResource(R.drawable.hydra_mark),"HYDRA logo",Modifier.size(27.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)){Text("H Y D R A",fontWeight=FontWeight.SemiBold,fontSize=15.sp);Text("${theme.title.uppercase()} / ${theme.edition}",fontSize=10.sp,color=Color(theme.muted),letterSpacing=1.4.sp)}
                    TextButton(onClick={VoiceService.stopAll(this@MainActivity)}){Text("Stop",color=MaterialTheme.colorScheme.error)}
                }
                key(tab){
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start=20.dp,end=20.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                        when(tab){
                            0->{
                                Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
                                    Text("HYDRA / WORKSPACE",fontSize=10.sp,letterSpacing=2.sp,color=Color(theme.muted))
                                    Text("Command center",fontSize=30.sp,lineHeight=34.sp,fontWeight=FontWeight.Medium,letterSpacing=(-1).sp)
                                    Text("Personal intelligence / Device operations",style=MaterialTheme.typography.bodyMedium,color=Color(theme.muted))
                                }
                                Surface(shape=RoundedCornerShape(22.dp),color=Color(theme.surface),border=androidx.compose.foundation.BorderStroke(1.dp,Color(theme.muted).copy(alpha=.18f))){
                                    Column(Modifier.fillMaxWidth().background(Brush.radialGradient(listOf(Color(appearance.coreColor.argb).copy(alpha=.06f),Color(theme.surface)))).padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(9.dp)){
                                        Text(if(state.ready)"● MICROPHONE READY" else if(state.suspended)"○ MIC PAUSED" else if(state.listening)"○ STARTING VOICE ENGINE" else "○ WAKE SERVICE OFF",color=Color(theme.accent),fontSize=10.sp,letterSpacing=1.25.sp)
                                        AndroidView(factory={StudioCoreView(it).apply{setOnClickListener{StudioAppearance.cycleColor(this@MainActivity)}}},update={v->v.active(true);v.update(appearance,if(state.overlayVisible)AssistantState() else state)},modifier=Modifier.fillMaxWidth().height(184.dp))
                                        Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(9.dp).background(Color(appearance.coreColor.argb),CircleShape));Spacer(Modifier.width(7.dp));Text("${appearance.coreColor.label} · Tap core to change",fontSize=12.sp,color=Color(theme.muted))}
                                        Text(if(state.phase==HydraPhase.IDLE)"What's on your mind?" else state.phase.name.lowercase().replaceFirstChar{it.uppercase()}+"…",style=MaterialTheme.typography.headlineSmall,textAlign=TextAlign.Center)
                                        Text(state.status,style=MaterialTheme.typography.bodyMedium,color=Color(theme.muted),textAlign=TextAlign.Center)
                                        if(state.sessionError.isNotBlank())Text(state.sessionError,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                                        Button(onClick={HydraAssistantService.openManual()},shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){Icon(painterResource(R.drawable.nav_voice),null,Modifier.size(22.dp));Spacer(Modifier.width(10.dp));Text("Ask HYDRA",fontWeight=FontWeight.SemiBold)}
                                        OutlinedButton(onClick={if(state.listening)VoiceService.stopAll(this@MainActivity)else startVoice()},shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text(if(state.listening)"Disable Hey Hydra" else "Enable Hey Hydra")}
                                        Text("Wake detections · ${state.wakeCount}",style=MaterialTheme.typography.bodySmall,color=Color(theme.muted))
                                    }
                                }
                                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                    listOf("Voice engine" to 1,"Agent tools" to 2).forEach{(name,destination)->
                                        Card(Modifier.weight(1f).clickable{tab=destination},shape=RoundedCornerShape(18.dp),colors=CardDefaults.cardColors(containerColor=Color(theme.surface)),border=androidx.compose.foundation.BorderStroke(1.dp,Color(theme.muted).copy(alpha=.15f))){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){Icon(painterResource(if(destination==1)R.drawable.nav_voice else R.drawable.nav_agent),null,tint=Color(theme.accent),modifier=Modifier.size(28.dp));Text(name,fontWeight=FontWeight.SemiBold,fontSize=15.sp);Text("Manage settings",color=Color(theme.muted),style=MaterialTheme.typography.bodySmall)}}
                                    }
                                }
                                if(!defaultAssistant)OutlinedButton(onClick={selectAssistant()},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Set HYDRA as default assistant")}
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    listOf("ASSISTANT" to if(defaultAssistant)"Selected" else "Setup needed","VOICE OUTPUT" to if(appearance.voice)"Enabled" else "Muted").forEach{(label,value)->
                                        Surface(modifier=Modifier.weight(1f),shape=RoundedCornerShape(18.dp),color=Color(theme.surface)){
                                            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){Text(label,fontSize=10.sp,letterSpacing=1.sp,color=Color(theme.muted));Text(value,fontWeight=FontWeight.SemiBold,fontSize=14.sp)}
                                        }
                                    }
                                }
                                VoiceOutputCard(appearance)
                            }
                            1->{
                                Text("Voice & listening",style=MaterialTheme.typography.headlineLarge)
                                Text("Speech engines, wake detection and microphone diagnostics.",color=Color(theme.muted))
                                Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                    Text(if(state.ready)"● MICROPHONE READY" else state.status,color=Color(theme.accent),fontWeight=FontWeight.Medium)
                                    Text("Wake detections: ${state.wakeCount}")
                                    if(state.followUp)Text("Follow-up · ${state.turnsLeft} commands remaining",color=Color(theme.accent))
                                    if(state.sessionError.isNotBlank())Text(state.sessionError,color=MaterialTheme.colorScheme.error)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Live voice diagnostics", modifier = Modifier.weight(1f))
                            Switch(checked = state.diagnostics, onCheckedChange = { enabled -> State.flow.update { it.copy(diagnostics = enabled, preview = "") } })
                        }
                        if (state.diagnostics) {
                            Text("Recognized: ${state.preview.ifBlank { "Waiting for speech…" }}", style = MaterialTheme.typography.bodyMedium)
                            Text("Temporary on-screen text only. Turn off to clear.", style = MaterialTheme.typography.bodySmall)
                        }
                        if (state.heard.isNotEmpty()) Text("Last command: ${state.heard}", style = MaterialTheme.typography.bodySmall)

                                    Button(onClick={if(state.listening)VoiceService.stopAll(this@MainActivity)else startVoice()},modifier=Modifier.fillMaxWidth()){Text(if(state.listening)"Disable Hey Hydra" else "Enable Hey Hydra")}
                                }}
                                VoiceOutputCard(appearance)
                                SpeechSettingsCard()
                                SpeechProfileCard()
                            }
                            2->{
                                Text("Agent workspace",style=MaterialTheme.typography.headlineLarge)
                                Text("Plan, review and run supported actions.",color=Color(theme.muted))
                                AgentSettingsCard()
                Text("02  /  Command library", style = MaterialTheme.typography.titleMedium)
                listOf("A" to "Lock screen", "B" to "Mobile data · manual confirmation", "C" to "Hotspot · manual confirmation").forEach { (code, desc) ->
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Text("CODE $code", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold); Spacer(Modifier.width(16.dp)); Text(desc) } }
                }
                Text("03  /  Manual test", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = entry, onValueChange = { entry = it }, label = { Text("Enter a command") }, modifier = Modifier.fillMaxWidth())
                Button(enabled = !manualBusy && !state.listening && !state.execution.active && state.phase==HydraPhase.IDLE && entry.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min=48.dp), onClick = {
                    manualBusy=true
                    scope.launch{try{runDashboardCommand(entry.trim())}finally{manualBusy=false}}
                }) { Text(if (manualBusy) "Executing…" else "Run command (stop listening first)") }
                if(state.response.isNotBlank())Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text("Command response",style=MaterialTheme.typography.titleMedium)
                        Text(state.response)
                        if(state.voiceError.isNotBlank())Text(state.voiceError,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
                    }
                }


                                Text("Execution report",style=MaterialTheme.typography.titleMedium)
                                Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                                    val report=state.execution
                                    if(report.receipts.isEmpty())Text("No approved plan executed yet.",color=Color(theme.muted))
                                    else {
                                        val completed=report.receipts.count{it.outcome !in setOf(Outcome.READY,Outcome.RUNNING)}
                                        LinearProgressIndicator(progress={completed.toFloat()/report.receipts.size},modifier=Modifier.fillMaxWidth())
                                        Text(if(report.active)"Plan running" else "Last plan · $completed/${report.receipts.size} accounted for")
                                        report.receipts.forEach{receipt->
                                            Row(verticalAlignment=Alignment.CenterVertically){
                                                Column(Modifier.weight(1f)){
                                                    Text("${receipt.index}. ${receipt.tool.replace('_',' ')}",fontWeight=FontWeight.Medium)
                                                    Text("Attempts: ${receipt.attempts}",style=MaterialTheme.typography.bodySmall,color=Color(theme.muted))
                                                }
                                                Text(receipt.outcome.title,color=if(receipt.outcome==Outcome.VERIFIED)Color(0xFF8EE1AA) else if(receipt.outcome in setOf(Outcome.FAILED,Outcome.UNKNOWN))MaterialTheme.colorScheme.error else Color(theme.muted),style=MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        OutlinedButton(enabled=!report.active,onClick={State.flow.update{it.copy(execution=ExecutionReport())}},modifier=Modifier.fillMaxWidth()){Text("Clear execution report")}
                                    }
                                }}
                                Text("Session activity",style=MaterialTheme.typography.titleMedium)
                                Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                    if(state.history.isEmpty())Text("No command results yet.",color=Color(theme.muted))else state.history.forEach{Text(it,style=MaterialTheme.typography.bodyMedium);HorizontalDivider()}
                                }}
                            }
                            else->{
                                Text("Settings",style=MaterialTheme.typography.headlineLarge)
                                Text("Personalize your assistant and manage access.",color=Color(theme.muted))
                                AppearanceCard(appearance)
                                AiSettingsCard()
                Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Default assistant · ${if (defaultAssistant) "HYDRA selected" else "Not selected"}")
                    OutlinedButton(onClick = { selectAssistant() }, modifier = Modifier.fillMaxWidth()) { Text("Set HYDRA as default assistant") }
                    Text("Default assistant selection and Hey Hydra listening are separate. Enable Hey Hydra above and wait for MICROPHONE READY. Test on the home screen.")
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("Listen with screen off (uses more power)", modifier = Modifier.weight(1f)); Switch(checked = screenOffVoice, onCheckedChange = { screenOffVoice = it; prefs.edit().putBoolean("screen_off_voice", it).apply(); VoiceService.stopAll(this@MainActivity); State.status("Listening stopped · enable Hey Hydra to apply power mode") }) }
                    Text("Default: screen-off microphone pause; no permanent CPU wake lock.")
                    OutlinedButton(onClick = { VoiceService.stopAll(this@MainActivity) }, modifier = Modifier.fillMaxWidth()) { Text("Emergency stop") }
                } }
                Text("01  /  Permissions", style = MaterialTheme.typography.titleMedium)
                Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),shape=RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Screen lock admin · ${if (adminActive) "Enabled" else "Not enabled"}")
                    OutlinedButton(onClick = {
                        if (adminActive) {
                            runCatching { getSystemService(DevicePolicyManager::class.java)?.removeActiveAdmin(ComponentName(this@MainActivity, HydraDeviceAdmin::class.java)) }.onFailure { State.status("Could not disable screen lock admin") }
                        } else {
                            runCatching { startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this@MainActivity, HydraDeviceAdmin::class.java)).putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "HYDRA requests only the ability to lock your screen for Code A.")) }.onFailure { State.status("Device admin unavailable") }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (adminActive) "Disable screen lock admin" else "Enable screen lock admin") }
                    Text("Only screen lock policy is requested. Disable admin here before uninstalling.")
                    OutlinedButton(onClick = {
                        try { startActivity(Intent("android.settings.TETHER_SETTINGS")) }
                        catch (e: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Open hotspot settings") }
                    Text("Code C requests a manual hotspot change; HYDRA cannot toggle it directly.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { DeviceControls.openNetwork(this@MainActivity, "internet") }, modifier = Modifier.fillMaxWidth()) { Text("Open mobile data / Wi-Fi settings") }
                    OutlinedButton(onClick = { cameraPermission.launch(Manifest.permission.CAMERA) }, modifier = Modifier.fillMaxWidth()) { Text("Allow flashlight control") }
                    Text("Network toggles require Android confirmation. No privileged debugging service required.", style = MaterialTheme.typography.bodySmall)
                } }

                                Text("Wake audio stays on device. Selected speech providers may process command audio. AI sends request text to your configured server. HYDRA does not save microphone recordings.",style=MaterialTheme.typography.bodySmall,color=Color(theme.muted))
                            }
                        }
                    }
                }
            }
        }
    }
}
