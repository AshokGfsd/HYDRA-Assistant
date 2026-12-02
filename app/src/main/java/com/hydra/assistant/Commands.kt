package com.hydra.assistant

import java.util.Locale

enum class Code { A, B, C }
data class Command(val codes: List<Code>, val enable: Boolean)
sealed interface Heard {
    data object Wake : Heard
    data object Ignore : Heard
    data object Invalid : Heard
    data class Execute(val command: Command) : Heard
}

/** Closed grammar: never execute arbitrary spoken text as a shell command. */
object CommandParser {
    /** Restrict decoding to supported command vocabulary. Unknown speech remains rejectable. */
    fun voicePhrases(): List<String> = buildList {
        add("[unk]")
        add("hey assistant")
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
    }.distinct()
    fun parse(input: String, armed: Boolean = false): Heard {
        var text = input.lowercase(Locale.ROOT).trim().replace(Regex("[,.!?]"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val wake = text == "hey assistant" || text.startsWith("hey assistant ")
        if (wake) text = text.removePrefix("hey assistant").trim()
        if (!wake && !armed) return Heard.Ignore
        if (text.isEmpty()) return Heard.Wake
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
