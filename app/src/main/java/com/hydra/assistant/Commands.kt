package com.hydra.assistant

import java.util.Locale

enum class Code { A, B, C }
data class Command(val codes: List<Code>, val enable: Boolean)
sealed interface Heard {
    data object Wake : Heard
    data object Ignore : Heard
    data object Invalid : Heard
    data class Query(val kind: String) : Heard
    data class Native(val action: String) : Heard
    data object Stop : Heard
    data class Execute(val command: Command) : Heard
}

/** Closed grammar: never execute arbitrary spoken text as a shell command. */
object CommandParser {
    /** Restrict decoding to supported command vocabulary. Unknown speech remains rejectable. */
    fun voicePhrases(): List<String> = buildList {
        add("[unk]")
        addAll(wakeWords)
        for (verb in listOf("activate", "active", "deactivate")) {
            val letters = if (verb == "deactivate") listOf("b", "c") else listOf("a", "b", "c")
            val combinations = buildList<List<String>> {
                for (a in letters) {
                    add(listOf(a))
                    for (b in letters.filter { it != a }) {
                        add(listOf(a, b))
                        for (c in letters.filter { it != a && it != b }) add(listOf(a, b, c))
                    }
                }
            }
            for (codes in combinations) {
                for (body in listOf(codes.joinToString(" and "), codes.joinToString(" and ") { "code $it" }.removePrefix("code ")).distinct()) {
                    val command = "$verb code $body"
                    add(command)
                    add("hey assistant $command")
                }
            }
        }
        // Common letter-name recognition variants; parser still enforces an exact closed grammar.
        for (verb in listOf("activate", "active", "deactivate")) {
            for (letter in listOf("ay", "bee", "be", "see", "sea")) {
                if (verb == "deactivate" && letter == "ay") continue
                add("$verb code $letter")
                add("hey assistant $verb code $letter")
            }
        }
        for (phrase in natural.keys + queries + mediaQueries.keys + NativePhrases.values.keys + AppRequests.englishPhrases + touchPhrases + listOf("stop listening", "stop hydra", "confirm action", "cancel action")) {
            add(phrase); add("hey assistant $phrase")
        }
        addAll(toList().filter { it.startsWith("hey assistant ") }.map { it.replaceFirst("hey assistant", "hey hydra") })
    }.distinct()
    /** Calculator keys and YouTube buttons the focused decoder must be able to hear; the touch policy still validates them. */
    private val touchPhrases: List<String> = listOf("click", "tap", "press").flatMap { verb -> ShizukuTouchPolicy.spokenKeys.keys.map { "$verb $it" } } +
        listOf("click", "tap").flatMap { verb -> ShizukuTouchPolicy.youtubeSpoken.map { "$verb $it" } }
    private val wakeWords = listOf("hey hydra", "hey assistant", "hey high draw", "hey hydro")
    fun shortWakePhrases(): List<String> = wakeWords + "[unk]"
    fun isExactWake(input: String): Boolean = normalize(input) in wakeWords
    fun normalize(input: String) = input.trim().lowercase(Locale.ROOT).replace(Regex("[,.!?]"), " ").replace(Regex("\\s+"), " ").trim()
    fun wakePhrases(): List<String> = voicePhrases().filter { phrase -> phrase == "[unk]" || wakeWords.any { phrase == it || phrase.startsWith("$it ") } }
    private val natural = mapOf("lock my phone" to "activate code a", "lock screen" to "activate code a", "turn on mobile data" to "activate code b", "turn off mobile data" to "deactivate code b", "turn on hotspot" to "activate code c", "turn off hotspot" to "deactivate code c", "turn on mobile data and hotspot" to "activate code b and c")
    private val queries = listOf("what time is it", "what is the date", "battery level", "what can you do", "what is on my screen", "open chess practice", "chess practice", "list screen controls", "what buttons are on my screen", "scan screen", "analyze screen", "capture screen", "end conversation", "that is all", "thats all", "goodbye hydra")
    private val mediaQueries=mapOf(
        "next video" to "media_next","play next video" to "media_next","previous video" to "media_previous","pause video" to "media_pause","resume video" to "media_resume","skip" to "media_next","adutha song podu" to "media_next","adutha video podu" to "media_next",
        "next song" to "media_next","play next song" to "media_next","play the next one" to "media_next","next track" to "media_next","next song pannu" to "media_next",
        "previous song" to "media_previous","previous track" to "media_previous",
        "pause music" to "media_pause","pause song" to "media_pause","pause playback" to "media_pause",
        "resume music" to "media_resume","resume playback" to "media_resume","resume song" to "media_resume",
        "what song is playing" to "media_now","now playing" to "media_now",
        "read notifications" to "notification_summary","notification summary" to "notification_summary","how many notifications" to "notification_summary"
    )
    fun parse(input: String, armed: Boolean = false): Heard {
        var text = input.lowercase(Locale.ROOT).trim().replace(Regex("[,.!?]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val prefix = wakeWords.firstOrNull { text == it || text.startsWith("$it ") }
        val wake = prefix != null
        if (prefix != null) text = text.removePrefix(prefix).trim()
        if (!wake && !armed) return Heard.Ignore
        if (text.isEmpty()) return Heard.Wake
        if (text in setOf("stop hydra", "stop listening")) return Heard.Stop
        if (text in queries || text in setOf("confirm action", "cancel action")) return Heard.Query(text)
        mediaQueries[text]?.let{return Heard.Query(it)}
        MediaIntent.match(text)?.let{return Heard.Query(it)}
        NativePhrases.values[text]?.let { return Heard.Native(it) }
        AppRequests.target(text)?.let { return Heard.Native("app:$it") }
        text = natural[text] ?: text
        val match = Regex("^(activate|active|deactivate) code (.+)$").matchEntire(text) ?: return Heard.Invalid
        val enabled = match.groupValues[1] != "deactivate"
        val parts = match.groupValues[2].split(" and ")
        if (parts.size !in 1..3) return Heard.Invalid
        val codes = parts.map { part ->
            when (part.removePrefix("code ")) {
                "a", "ay" -> Code.A
                "b", "bee", "be" -> Code.B
                "c", "see", "sea" -> Code.C
                else -> return Heard.Invalid
            }
        }.distinct()
        if (!enabled && Code.A in codes) return Heard.Invalid
        // Lock last so network actions complete before the screen locks.
        return Heard.Execute(Command(codes.sortedBy { if (it == Code.A) 3 else if (it == Code.B) 0 else 1 }, enabled))
    }
}

object NativePhrases {
    val values = mapOf("turn on flashlight" to "torch_on", "turn off flashlight" to "torch_off", "increase volume" to "volume_up", "decrease volume" to "volume_down", "open wifi settings" to "internet_settings", "open internet settings" to "internet_settings")
}

/** Only explicit open/launch requests; exact local labels are resolved on the device. */
object AppRequests {
    private val aliases = mapOf(
        "you tube" to "youtube", "you tube studio" to "youtube studio", "yt studio" to "youtube studio",
        "யூடியூப்" to "youtube", "யூ டியூப்" to "youtube", "யூடியூப் ஸ்டுடியோ" to "youtube studio",
        "வாட்ஸ்அப்" to "whatsapp", "வாட்ஸப்" to "whatsapp", "whats app" to "whatsapp",
        "இன்ஸ்டாகிராம்" to "instagram", "டெலிகிராம்" to "telegram",
        "கேமரா" to "camera", "கால்குலேட்டர்" to "calculator", "செட்டிங்ஸ்" to "settings"
    )
    private val common = listOf("youtube", "you tube", "youtube studio", "yt studio", "whatsapp", "instagram", "telegram", "chrome", "camera", "calculator", "settings", "clock", "gmail", "maps", "phone", "messages", "spotify", "vlc", "soundcloud", "google pay", "phonepe", "chatgpt")
    val englishPhrases = common.flatMap { listOf("open $it", "launch $it", "$it open", "$it open please") }
    fun key(input: String): String = CommandParser.normalize(input).replace(Regex("[\\p{P}\\s]+"), "")
    fun target(raw: String): String? {
        val text = CommandParser.normalize(raw).removePrefix("please ").removeSuffix(" please")
        if (text.startsWith("how ") || text.startsWith("can ") || text.startsWith("don't ") || text.startsWith("do not ") || text.contains("[unk]")) return null
        val result = when {
            text.startsWith("open ") -> text.removePrefix("open ")
            text.startsWith("launch ") -> text.removePrefix("launch ")
            text.endsWith(" open pannu") -> text.removeSuffix(" open pannu")
            text.endsWith(" open pannunga") -> text.removeSuffix(" open pannunga")
            text.endsWith(" open panra") -> text.removeSuffix(" open panra")
            text.endsWith(" open") -> text.removeSuffix(" open")
            text.endsWith(" ஓபன் பண்ணு") -> text.removeSuffix(" ஓபன் பண்ணு")
            text.endsWith(" ஓபன் பண்ணுங்க") -> text.removeSuffix(" ஓபன் பண்ணுங்க")
            text.endsWith(" ஓபன் செய்") -> text.removeSuffix(" ஓபன் செய்")
            text.endsWith(" திற") -> text.removeSuffix(" திற")
            text.endsWith(" திறக்கவும்") -> text.removeSuffix(" திறக்கவும்")
            else -> return null
        }.trim().removeSuffix(" app").trim()
        if(result.startsWith("settings for ") || result.startsWith("app settings for ") || result.isBlank() || result.length > 64 || result.contains(" and ") || result.contains(" then ") || result.contains(" search ") || result.contains(" play ") || result.contains("http") || result.contains("/") || result.contains(" not ")) return null
        return aliases[result] ?: result
    }
}

/** Media controls in many phrasings (English, Tanglish, Tamil), answered on the phone without the AI. */
object MediaIntent {
    private const val THING="(?: (?:the|this|a))?(?: (?:one|song|songs|video|videos|track|music|paatu|paattu|pattu|பாட்டு|பாடல்|வீடியோ|playback|it))?"
    private const val TAIL="(?: (?:please|now|podu|pannu|pannunga|play|போடு|பண்ணு|பண்ணுங்க))?"
    private val next=Regex("^(?:please )?(?:(?:play|go to|skip to|change to|put) )?(?:the )?(?:next|adutha|adhutha|அடுத்த)$THING$TAIL$|^(?:please )?skip$THING$TAIL$")
    private val previous=Regex("^(?:please )?(?:(?:play|go back to|go to|put) )?(?:the )?(?:previous|munnadi|munnaadi|முந்தைய)$THING$TAIL$")
    private val pause=Regex("^(?:please )?(?:pause|stop|niruthu|nirutthu|நிறுத்து)$THING$TAIL$")
    /** Tamil word order: object first, verb last ("song niruthu", "video pause pannu"). */
    private val pauseTamil=Regex("^(?:the )?(?:song|video|music|paatu|paattu|pattu|பாட்டு|பாட்டை|பாடல்|வீடியோ)(?: (?:pause|niruthu|nirutthu|stop))?(?: pannu| pannunga| பண்ணு)?(?: niruthu| nirutthu| நிறுத்து)?$")
    private val resume=Regex("^(?:please )?(?:resume|continue|unpause|continue playing)$THING$TAIL$")
    fun match(text:String):String?{
        val t=text.trim()
        // "stop" alone, "stop hydra" and "stop listening" stay with the assistant controls.
        if(t=="stop"||t.startsWith("stop hydra")||t.startsWith("stop listening"))return null
        return when{
            next.matches(t)->"media_next"
            previous.matches(t)->"media_previous"
            pause.matches(t)->"media_pause"
            pauseTamil.matches(t)&&Regex("pause|niruthu|nirutthu|நிறுத்து|stop").containsMatchIn(t)->"media_pause"
            resume.matches(t)->"media_resume"
            else->null
        }
    }
}

