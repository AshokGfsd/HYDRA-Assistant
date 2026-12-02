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
        add("hey assistant")
        add("hey hydra")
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
        for (phrase in natural.keys + queries + NativePhrases.values.keys + listOf("stop listening", "stop hydra", "confirm action", "cancel action")) {
            add(phrase); add("hey assistant $phrase")
        }
        addAll(toList().filter { it.startsWith("hey assistant ") }.map { it.replaceFirst("hey assistant", "hey hydra") })
    }.distinct()
    fun isExactWake(input: String): Boolean = input.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ") in setOf("hey hydra", "hey assistant")
    fun wakePhrases(): List<String> = voicePhrases().filter { it == "[unk]" || it == "hey hydra" || it.startsWith("hey hydra ") || it == "hey assistant" || it.startsWith("hey assistant ") }
    private val natural = mapOf("lock my phone" to "activate code a", "lock screen" to "activate code a", "turn on mobile data" to "activate code b", "turn off mobile data" to "deactivate code b", "turn on hotspot" to "activate code c", "turn off hotspot" to "deactivate code c", "turn on mobile data and hotspot" to "activate code b and c")
    private val queries = listOf("what time is it", "what is the date", "battery level", "what can you do")
    fun parse(input: String, armed: Boolean = false): Heard {
        var text = input.lowercase(Locale.ROOT).trim().replace(Regex("[,.!?]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val prefix = listOf("hey hydra", "hey assistant").firstOrNull { text == it || text.startsWith("$it ") }
        val wake = prefix != null
        if (prefix != null) text = text.removePrefix(prefix).trim()
        if (!wake && !armed) return Heard.Ignore
        if (text.isEmpty()) return Heard.Wake
        if (text in setOf("stop hydra", "stop listening")) return Heard.Stop
        if (text in queries || text in setOf("confirm action", "cancel action")) return Heard.Query(text)
        NativePhrases.values[text]?.let { return Heard.Native(it) }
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
