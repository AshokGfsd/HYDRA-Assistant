package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class CommandParserTest {
    @Test fun voiceGrammarRejectsUnknown() {
        assertTrue(CommandParser.voicePhrases().contains("[unk]"))
        assertEquals(Heard.Invalid, CommandParser.parse("hey assistant activate code [unk]"))
        assertEquals(Heard.Ignore, CommandParser.parse("random conversation"))
    }
    @Test fun grammarSupportsValidCommands() {
        val phrases = CommandParser.voicePhrases()
        assertTrue(phrases.contains("hey assistant activate code a"))
        assertTrue(phrases.contains("activate code b and code c"))
        assertTrue(phrases.contains("hey assistant deactivate code b and c"))
        for (phrase in phrases.filter { it != "[unk]" && it != "hey assistant" }) {
            assertTrue(phrase, CommandParser.parse(phrase, true) is Heard.Execute)
        }
    }
    @Test fun wakeOnly() { assertEquals(Heard.Wake, CommandParser.parse("Hey Assistant")) }
    @Test fun lock() { assertEquals(Heard.Execute(Command(listOf(Code.A), true)), CommandParser.parse("Hey Assistant, activate Code A")) }
    @Test fun combined() { assertEquals(Heard.Execute(Command(listOf(Code.B, Code.C), true)), CommandParser.parse("Hey Assistant activate code B and code C")) }
    @Test fun off() { assertEquals(Heard.Execute(Command(listOf(Code.C), false)), CommandParser.parse("deactivate code see", true)) }
    @Test fun rejectNoWake() { assertEquals(Heard.Ignore, CommandParser.parse("activate code b")) }
    @Test fun rejectUnknown() { assertEquals(Heard.Invalid, CommandParser.parse("Hey Assistant activate code b and code d")) }
    @Test fun rejectUnlock() { assertEquals(Heard.Invalid, CommandParser.parse("Hey Assistant deactivate code a")) }
    @Test fun lockLast() { assertEquals(Heard.Execute(Command(listOf(Code.B, Code.C, Code.A), true)), CommandParser.parse("Hey Assistant activate code A and C and B")) }
}
