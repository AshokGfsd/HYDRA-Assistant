package com.hydra.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

class HydraAssistantService : VoiceInteractionService() {
    companion object {
        private var active: HydraAssistantService? = null
        fun selected(context: Context): Boolean = runCatching {
            VoiceInteractionService.isActiveService(context, ComponentName(context, HydraAssistantService::class.java))
        }.getOrDefault(false)
        fun openOverlay() {
            val service = active ?: return
            if (!selected(service)) return
            runCatching { service.showSession(Bundle().apply { putBoolean("fromWake", true) }, 0) }
        }
    }
    override fun onReady() { super.onReady(); active = this }
    override fun onShutdown() { if (active === this) active = null; super.onShutdown() }
    override fun onDestroy() { if (active === this) active = null; super.onDestroy() }
}

class HydraSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = HydraSession(this)
}

class HydraSession(private val ctx: Context) : VoiceInteractionSession(ctx) {
    companion object {
        private var current: HydraSession? = null
        fun dismiss() { current?.hide() }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null
    private var status: TextView? = null
    private var last: TextView? = null
    private fun dp(n: Int) = (n * ctx.resources.displayMetrics.density).toInt()
    private fun startMic() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            State.status("Open HYDRA and grant microphone permission first"); return
        }
        runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, VoiceService::class.java).setAction("ARM")) }
            .onFailure { State.status("Open HYDRA to start microphone: ${it.javaClass.simpleName}") }
    }
    override fun onCreate() {
        super.onCreate()
        setDisabledShowContext(SHOW_WITH_ASSIST or SHOW_WITH_SCREENSHOT)
    }
    override fun onCreateContentView(): View {
        val root = FrameLayout(ctx)
        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(24))
            background = GradientDrawable().apply { setColor(Color.rgb(16, 25, 39)); cornerRadius = dp(28).toFloat(); setStroke(dp(1), Color.rgb(48, 91, 105)) }
        }
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(20)) })
        val icon = ImageView(ctx).apply { setImageResource(R.drawable.hydra_mark); contentDescription = "HYDRA"; scaleType = ImageView.ScaleType.FIT_CENTER }
        panel.addView(icon, LinearLayout.LayoutParams(dp(58), dp(58)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val heading = TextView(ctx).apply { text = "HYDRA"; textSize = 24f; gravity = Gravity.CENTER; setTextColor(Color.rgb(223, 255, 249)); typeface = Typeface.DEFAULT_BOLD }
        panel.addView(heading)
        status = TextView(ctx).apply { textSize = 16f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(0, dp(12), 0, dp(8)) }
        panel.addView(status)
        last = TextView(ctx).apply { textSize = 13f; gravity = Gravity.CENTER; setTextColor(Color.rgb(154, 191, 201)) }
        panel.addView(last)
        panel.addView(Button(ctx).apply { text = "Speak"; setOnClickListener { startMic() } })
        panel.addView(Button(ctx).apply { text = "Open HYDRA settings"; setOnClickListener { runCatching { startAssistantActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; hide() } })
        panel.addView(Button(ctx).apply { text = "Emergency stop"; setOnClickListener { ctx.stopService(Intent(ctx, VoiceService::class.java)); State.status("HYDRA stopped"); hide() } })
        panel.addView(Button(ctx).apply { text = "Close"; setOnClickListener { hide() } })
        return root
    }
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        current = this
        watcher?.cancel()
        watcher = scope.launch { State.flow.collect { state ->
            status?.text = state.status
            last?.text = state.response.ifBlank { if (state.heard.isBlank()) "What can I do for you?" else state.heard }
        } }
        if (args?.getBoolean("fromWake") != true) startMic()
    }
    override fun onHide() {
        watcher?.cancel()
        if (current === this) current = null
        if (State.flow.value.onDemand) ctx.stopService(Intent(ctx, VoiceService::class.java))
        super.onHide()
    }
    override fun onDestroy() { watcher?.cancel(); scope.cancel(); if (current === this) current = null; super.onDestroy() }
}

// Legacy Android 11 role compatibility; external dictation is deliberately unsupported.
class HydraRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    override fun onStopListening(listener: Callback?) {}
    override fun onCancel(listener: Callback?) {}
}

class StopTile : TileService() {
    override fun onStartListening() { super.onStartListening(); qsTile?.apply { state = if (State.flow.value.listening) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() } }
    override fun onClick() {
        super.onClick()
        stopService(Intent(this, VoiceService::class.java))
        HydraSession.dismiss()
        State.status("HYDRA stopped")
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }
}
