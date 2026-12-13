package com.hydra.assistant

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Hosts the redesigned UI. All device effects live here; the screens only describe them. */
class MainActivity : ComponentActivity(), HydraUi {
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true || hasMic()) startVoice()
        else State.status("Microphone permission is required")
    }
    private val contactsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> State.status(if (granted) "Contact lookup allowed" else "Contact lookup disabled") }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> State.status(if (granted) "Flashlight permission granted" else "Flashlight permission not granted") }
    private val roleResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val selected = HydraAssistantService.selected(this)
        if (selected) State.flow.update { it.copy(sessionError = "") }
        State.status(if (selected) "HYDRA is your default assistant" else "Default assistant not changed")
    }
    private val prefs by lazy { getSharedPreferences("hydra", 0) }
    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StudioAppearance.initialize(this)
        setContent {
            val appearance by StudioAppearance.flow.collectAsState()
            val state by State.flow.collectAsState()
            SideEffect { window.statusBarColor = appearance.theme.background; window.navigationBarColor = appearance.theme.background }
            HydraApp(state, appearance, this)
        }
    }
    override fun onResume() { super.onResume(); ShizukuTouch.warmUp(this) }

    // ---- HydraUi ----
    override val versionName: String get() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
    override val liveCore = true
    override val pollMs = 2500L
    override val visionStatus: StateFlow<String> get() = VisionStore.status
    override fun snapshot() = DeviceSnapshot(
        microphone = hasMic(), defaultAssistant = HydraAssistantService.selected(this), aiConfigured = AiConfig.load(this).let { it.enabled && it.valid() },
        contacts = granted(Manifest.permission.READ_CONTACTS), camera = granted(Manifest.permission.CAMERA), screenLockAdmin = DeviceControls.adminActive(this),
        shizuku = ShizukuTouch.status(), screenInspection = prefs.getBoolean("assist_screen", false), voiceOutput = StudioAppearance.flow.value.voice
    )
    override fun mediaVolume(): Pair<Int, Int> {
        val audio = getSystemService(android.media.AudioManager::class.java)
        return (audio?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) ?: 0) to (audio?.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) ?: 0)
    }
    override fun smartTouch() = Triple(SmartTouchService.included(this), SmartTouchService.enabled(this), SmartTouchService.approved(this))
    override fun smartTouchConnected() = SmartTouchService.connected()
    override fun configureSmartTouch(enabled: Boolean, apps: Set<String>) = SmartTouchService.configure(this, enabled, apps)

    override fun startVoice() {
        if (!hasMic()) { val list = mutableListOf(Manifest.permission.RECORD_AUDIO); if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS; permissions.launch(list.toTypedArray()); return }
        VoiceService.setWakeEnabled(this, true)
        runCatching { ContextCompat.startForegroundService(this, Intent(this, VoiceService::class.java)) }.onFailure { VoiceService.setWakeEnabled(this, false); State.status("Start failed: ${it.message}") }
    }
    override fun stopAll() = VoiceService.stopAll(this)
    override fun openManual() = HydraAssistantService.openManual()

    /** Typed commands use the same router and review as voice. No voice service is started. */
    override suspend fun runCommand(text: String) {
        if (State.flow.value.listening || State.flow.value.phase != HydraPhase.IDLE || State.flow.value.execution.active) return
        val request = CommandParser.parse(text, true)
        if (request == Heard.Stop) { VoiceService.stopAll(this); return }
        State.flow.update { it.copy(phase = HydraPhase.PROCESSING, response = "", heard = text, voiceError = "", status = "Working…") }
        try {
            val answer = when (request) {
                is Heard.Execute -> Executor.run(this, request.command)
                is Heard.Query -> AiRouter.query(this, request.kind)
                is Heard.Native -> NativeActions.run(this, request.action)
                else -> AiRouter.ask(this, text)
            }
            State.flow.update { it.copy(response = answer, status = answer) }
            if (StudioAppearance.flow.value.voice) { val voice = ResponseVoice(this); try { voice.speak(answer) } finally { voice.close() } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { State.flow.update { it.copy(voiceError = "Command or voice output failed: ${e.javaClass.simpleName}", voiceStatus = "Output failed", status = "Check the command result.") } }
        finally { State.flow.update { it.copy(phase = HydraPhase.IDLE, micLevel = 0f, bands = List(8) { 0f }) } }
    }

    override fun fixCapability(id: String) {
        when (id) {
            "mic" -> startVoice()
            "assistant" -> selectAssistant()
            "ai" -> State.status("Open Settings → Instabox AI to add your gateway.")
            "shizuku" -> State.status(ShizukuTouch.requestPermission())
            "screen" -> setScreenInspection(true)
            "contacts" -> contactsPermission.launch(Manifest.permission.READ_CONTACTS)
            "camera" -> cameraPermission.launch(Manifest.permission.CAMERA)
            "admin" -> toggleAdmin()
            "voice" -> StudioAppearance.set(this, StudioAppearance.flow.value.copy(voice = true))
        }
    }
    override fun selectAssistant() {
        val manager = getSystemService(RoleManager::class.java)
        if (manager?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) == true && !manager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
            runCatching { roleResult.launch(manager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) } }
        } else runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }.onFailure { State.status("Select HYDRA in Settings > Default apps > Digital assistant") } }
    }
    override fun openTether() { try { startActivity(Intent("android.settings.TETHER_SETTINGS")) } catch (e: ActivityNotFoundException) { runCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } } }
    override fun openNetwork() = DeviceControls.openNetwork(this, "internet")
    override fun openTtsSettings() { runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } } }
    override fun openAccessibilitySettings() { runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } }
    override fun captureScreen() { VisionCapture.request(this) }
    override fun openVisionReview() = startActivity(Intent(this, VisionReviewActivity::class.java))
    override fun stopCapture() { stopService(Intent(this, VisionCaptureService::class.java)); VisionStore.clear() }
    override fun openChess() { ChessPractice.open(this) }
    override fun authorizeShizuku() = ShizukuTouch.requestPermission()
    override fun checkTouch(onResult: (String) -> Unit) = ShizukuTouch.check(this, onResult)
    override fun clearAgentContext() { AiRouter.resetConversation(); State.status("Agent context cleared") }
    override fun clearReport() = State.flow.update { it.copy(execution = ExecutionReport()) }
    override fun setDiagnostics(on: Boolean) = State.flow.update { it.copy(diagnostics = on, preview = "") }
    override suspend fun testVoice(text: String) {
        val player = ResponseVoice(this)
        try { player.speak(text) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { State.flow.update { it.copy(voiceStatus = "Voice test failed", voiceError = e.javaClass.simpleName) } }
        finally { player.close(); State.flow.update { it.copy(phase = HydraPhase.IDLE, micLevel = 0f, bands = List(8) { 0f }) } }
    }
    override fun loadAi() = AiConfig.load(this)
    override fun saveAi(config: AiConfig) = runCatching { AiConfig.save(this, config) }.fold(
        { VoiceService.stopAll(this); State.status("AI settings saved. Turn on Hey Hydra again."); "Saved" }, { "Could not save secure settings" })
    override suspend fun testAi(config: AiConfig) = try { AiClient.health(config) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { "Connection failed: check URL, token and server" }
    override fun loadSpeech() = SpeechOptions.load(this)
    override fun saveSpeech(options: SpeechOptions): String {
        if (options.engine == SpeechEngine.ON_DEVICE && !NativeSpeech.available(this, options.engine)) return "On-device recognition is unavailable. Choose another engine."
        if (options.engine == SpeechEngine.SERVER && !AiConfig.load(this).valid()) return "Save a valid Instabox URL and token first."
        return runCatching { SpeechOptions.save(this, options) }.fold({ VoiceService.stopAll(this); "Saved. Turn on Hey Hydra again." }, { "Could not save settings." })
    }
    override fun nativeSpeechAvailable(engine: SpeechEngine) = NativeSpeech.available(this, engine)
    override fun loadVocabulary() = SpeechProfile.load(this)
    override fun saveVocabulary(words: List<String>) = SpeechProfile.save(this, words)
    override fun screenInspection() = prefs.getBoolean("assist_screen", false)
    override fun setScreenInspection(on: Boolean) { prefs.edit().putBoolean("assist_screen", on).apply(); if (!on) ScreenReader.cancel() }
    override fun ttsEngine() = prefs.getString("tts_engine", "native") ?: "native"
    override fun setTtsEngine(value: String) { prefs.edit().putString("tts_engine", if (value == "neural") "neural" else "native").apply() }
    override fun screenOffVoice() = prefs.getBoolean("screen_off_voice", false)
    override fun setScreenOffVoice(on: Boolean) { prefs.edit().putBoolean("screen_off_voice", on).apply(); VoiceService.stopAll(this); State.status("Listening stopped · turn on Hey Hydra to apply the power mode") }
    override fun toggleAdmin() {
        val admin = ComponentName(this, HydraDeviceAdmin::class.java)
        if (DeviceControls.adminActive(this)) runCatching { getSystemService(DevicePolicyManager::class.java)?.removeActiveAdmin(admin) }.onFailure { State.status("Could not disable screen lock admin") }
        else runCatching { startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin).putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "HYDRA requests only the ability to lock your screen for Code A.")) }.onFailure { State.status("Device admin unavailable") }
    }
    override fun setAppearance(p: StudioPreferences) = StudioAppearance.set(this, p)
    override fun chooseInitialColor(p: CorePalette) = StudioAppearance.chooseInitial(this, p)
    override fun resetColor() = StudioAppearance.resetColor(this)
    override fun cycleColor() = StudioAppearance.cycleColor(this)
}
