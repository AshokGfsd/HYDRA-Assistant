package com.hydra.assistant

import android.content.Context

enum class SpeechEngine(val title: String, val description: String) {
    SYSTEM("Android system", "Uses the phone's installed speech provider. Provider may send audio online."),
    ON_DEVICE("Android on-device", "Strictly local Android recognition, if supported and language packs installed (Android 12+)."),
    SERVER("Instabox Whisper", "Sends only the post-wake utterance to your configured HTTPS gateway."),
    VOSK("Offline Vosk", "Local English recognition. No speech upload.")
}
enum class SpeechLanguage(val title: String, val tag: String) {
    ENGLISH("English (India)", "en-IN"),
    TAMIL("Tamil (India)", "ta-IN"),
    AUTO("Tamil + English (auto)", "en-IN")
}
data class SpeechOptions(val engine: SpeechEngine, val language: SpeechLanguage, val testOnly: Boolean, val wakePhrase:WakePhrase=WakePhrase.BOTH, val wakeDecoder:WakeDecoder=WakeDecoder.FOCUSED, val followUps:Boolean=false) {
    companion object {
        fun load(ctx: Context): SpeechOptions {
            val p = ctx.getSharedPreferences("hydra_speech", Context.MODE_PRIVATE)
            val oldServer = ctx.getSharedPreferences("hydra_ai", Context.MODE_PRIVATE).getBoolean("speech", false)
            val default = if (oldServer) SpeechEngine.SERVER else SpeechEngine.VOSK
            val engine = runCatching { SpeechEngine.valueOf(p.getString("engine", default.name).orEmpty()) }.getOrDefault(default)
            val language = runCatching { SpeechLanguage.valueOf(p.getString("language", SpeechLanguage.ENGLISH.name).orEmpty()) }.getOrDefault(SpeechLanguage.ENGLISH)
            val phrase=runCatching{WakePhrase.valueOf(p.getString("wake_phrase",WakePhrase.BOTH.name).orEmpty())}.getOrDefault(WakePhrase.BOTH)
            val decoder=runCatching{WakeDecoder.valueOf(p.getString("wake_decoder",WakeDecoder.FOCUSED.name).orEmpty())}.getOrDefault(WakeDecoder.FOCUSED)
            return SpeechOptions(engine, language, p.getBoolean("test_only", false),phrase,decoder,p.getBoolean("follow_ups",false))
        }
        fun save(ctx: Context, settings: SpeechOptions) {
            check(ctx.getSharedPreferences("hydra_speech", Context.MODE_PRIVATE).edit().putString("engine",settings.engine.name)
                .putString("language",settings.language.name).putBoolean("test_only",settings.testOnly)
                .putString("wake_phrase",settings.wakePhrase.name).putString("wake_decoder",settings.wakeDecoder.name).putBoolean("follow_ups",settings.followUps).commit())
        }
    }
}
