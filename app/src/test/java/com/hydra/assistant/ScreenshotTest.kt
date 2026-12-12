package com.hydra.assistant

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Stand-in for the activity: no device effects, fixed facts. */
private class FakeUi(private val snap:DeviceSnapshot=DeviceSnapshot()):HydraUi{
    override val versionName="0.29.0"
    override val liveCore=false
    override val pollMs=0L
    override val visionStatus=MutableStateFlow("No screen captured.")
    override fun snapshot()=snap
    override fun mediaVolume()=9 to 15
    override fun smartTouch()=Triple(false,false,emptySet<String>())
    override fun smartTouchConnected()=false
    override fun configureSmartTouch(enabled:Boolean,apps:Set<String>){}
    override fun startVoice(){};override fun stopAll(){};override fun openManual(){}
    override suspend fun runCommand(text:String){}
    override fun fixCapability(id:String){}
    override fun selectAssistant(){};override fun openTether(){};override fun openNetwork(){};override fun openTtsSettings(){};override fun openAccessibilitySettings(){}
    override fun captureScreen(){};override fun openVisionReview(){};override fun stopCapture(){};override fun openChess(){}
    override fun authorizeShizuku()=""
    override fun checkTouch(onResult:(String)->Unit){}
    override fun clearAgentContext(){};override fun clearReport(){};override fun setDiagnostics(on:Boolean){}
    override suspend fun testVoice(text:String){}
    override fun loadAi()=AiConfig("https://instabox.example","",true,false)
    override fun saveAi(config:AiConfig)="Saved"
    override suspend fun testAi(config:AiConfig)="OK"
    override fun loadSpeech()=SpeechOptions(SpeechEngine.VOSK,SpeechLanguage.AUTO,false)
    override fun saveSpeech(options:SpeechOptions)="Saved"
    override fun nativeSpeechAvailable(engine:SpeechEngine)=true
    override fun loadVocabulary()=listOf("Rathinamo","Arun")
    override fun saveVocabulary(words:List<String>){}
    override fun screenInspection()=true;override fun setScreenInspection(on:Boolean){}
    override fun screenOffVoice()=false;override fun setScreenOffVoice(on:Boolean){}
    override fun toggleAdmin(){}
    override fun setAppearance(p:StudioPreferences){};override fun chooseInitialColor(p:CorePalette){};override fun resetColor(){};override fun cycleColor(){}
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],qualifiers="w411dp-h1600dp-xhdpi")
class ScreenshotTest {
    @get:Rule val compose=createComposeRule()
    private val ready=DeviceSnapshot(true,true,true,true,true,false,Capabilities.SHIZUKU_READY,true,true)
    private fun shot(name:String,state:AssistantState,tab:HydraTab,appearance:StudioPreferences=StudioPreferences(),snap:DeviceSnapshot=ready){
        compose.setContent{HydraApp(state,appearance,FakeUi(snap),tab)}
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }
    private val receipts=ExecutionReport(listOf(StepReceipt(1,"youtube_search",Outcome.VERIFIED,1),StepReceipt(2,"play_result",Outcome.RUNNING,1)),true)

    @Test fun homeReady()=shot("01-home-ready",AssistantState(listening=true,ready=true,status="Say “Hey Hydra”",response="Media volume checked: 6 → 8 of 15.",history=listOf("Step 1: volume_up · Verified · 1 attempt(s)")),HydraTab.HOME)
    @Test fun homeApproval()=shot("02-home-approval",AssistantState(planSteps=listOf("Open Settings","Tap “Battery” on screen"),pendingAction="Review 2 action(s)",status="Please review the 2 planned action(s)."),HydraTab.HOME)
    @Test fun homeRunning()=shot("03-home-running",AssistantState(phase=HydraPhase.PROCESSING,execution=receipts,status="Step 2 of 2"),HydraTab.HOME)
    @Test fun homeSetup()=shot("04-home-setup",AssistantState(),HydraTab.HOME,snap=DeviceSnapshot())
    @Test fun agent()=shot("05-agent",AssistantState(execution=ExecutionReport(listOf(StepReceipt(1,"open_app",Outcome.VERIFIED,1),StepReceipt(2,"screen_tap",Outcome.FAILED,1)),false),history=listOf("Step 2: screen_tap · Failed · 1 attempt(s)","Step 1: open_app · Verified · 1 attempt(s)")),HydraTab.AGENT)
    @Test fun voice()=shot("06-voice",AssistantState(listening=true,ready=true,wakeCount=12,speechResult="open youtube",speechEngine="Vosk"),HydraTab.VOICE)
    @Test fun settings()=shot("07-settings",AssistantState(),HydraTab.SETTINGS)
    @Test fun azure()=shot("08-home-azure",AssistantState(listening=true,ready=true),HydraTab.HOME,StudioPreferences(theme=StudioTheme.AZURE,initialColor=CorePalette.BLUE))
    @Test fun crimson()=shot("09-home-crimson",AssistantState(phase=HydraPhase.LISTENING,liveText="open youtube and play"),HydraTab.HOME,StudioPreferences(theme=StudioTheme.CRIMSON,initialColor=CorePalette.ROSE))
}
