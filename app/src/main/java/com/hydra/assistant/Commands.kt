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
