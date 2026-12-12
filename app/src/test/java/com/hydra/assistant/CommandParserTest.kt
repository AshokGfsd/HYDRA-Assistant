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
        for (phrase in phrases.filter { it != "[unk]" && !CommandParser.isExactWake(it) }) {
            assertTrue(phrase, CommandParser.parse(phrase, true).let { it is Heard.Execute || it is Heard.Query || it is Heard.Stop || it is Heard.Native } || isCalculatorTouch(phrase))
        }
    }
    @Test fun newWakeAndNaturalLanguage() {
        assertEquals(Heard.Wake, CommandParser.parse("Hey Hydra"))
        assertEquals(Heard.Execute(Command(listOf(Code.A), true)), CommandParser.parse("Hey Hydra lock my phone"))
        assertEquals(Heard.Stop, CommandParser.parse("Hey Hydra stop listening"))
        assertEquals(Heard.Query("battery level"), CommandParser.parse("Hey Hydra battery level"))
        assertEquals(Heard.Ignore, CommandParser.parse("lock my phone"))
    }
    @Test fun interimWakeDoesNotAcceptCommands() {
        assertTrue(CommandParser.isExactWake("Hey Hydra"))
        assertFalse(CommandParser.isExactWake("hey hydra lock my phone"))
        assertFalse(CommandParser.isExactWake("hydra"))
        assertEquals(Heard.Ignore, CommandParser.parse("lock my phone"))
    }
    @Test fun idleGrammarRequiresWakePrefix() {
        val phrases = CommandParser.wakePhrases()
        assertTrue(phrases.contains("hey hydra"))
        assertTrue(phrases.contains("hey hydra lock my phone"))
        assertTrue(phrases.contains("[unk]"))
        assertFalse(phrases.contains("lock my phone"))
        assertFalse(phrases.contains("activate code b"))
    }
    @Test fun appLaunchParsing(){
        assertEquals(Heard.Native("app:youtube"),CommandParser.parse("Hey Hydra open YouTube"))
        assertEquals(Heard.Native("app:youtube"),CommandParser.parse("youtube open pannu",true))
        assertEquals(Heard.Native("app:youtube"),CommandParser.parse("யூடியூப் ஓபன் பண்ணு",true))
        assertEquals(Heard.Native("app:youtube studio"),CommandParser.parse("open YouTube Studio",true))
        assertEquals(Heard.Ignore,CommandParser.parse("open YouTube"))
        assertNull(AppRequests.target("how do I open YouTube"))
        assertNull(AppRequests.target("do not open YouTube"))
        assertEquals(Heard.Wake,CommandParser.parse("hey high draw"))
    }
    @Test fun wakeOnly() { assertEquals(Heard.Wake, CommandParser.parse("Hey Assistant")) }
    @Test fun lock() { assertEquals(Heard.Execute(Command(listOf(Code.A), true)), CommandParser.parse("Hey Assistant, activate Code A")) }
    @Test fun combined() { assertEquals(Heard.Execute(Command(listOf(Code.B, Code.C), true)), CommandParser.parse("Hey Assistant activate code B and code C")) }
    @Test fun off() { assertEquals(Heard.Execute(Command(listOf(Code.C), false)), CommandParser.parse("deactivate code see", true)) }
    @Test fun rejectNoWake() { assertEquals(Heard.Ignore, CommandParser.parse("activate code b")) }
    @Test fun rejectUnknown() { assertEquals(Heard.Invalid, CommandParser.parse("Hey Assistant activate code b and code d")) }
    @Test fun rejectUnlock() { assertEquals(Heard.Invalid, CommandParser.parse("Hey Assistant deactivate code a")) }
    @Test fun lockLast() { assertEquals(Heard.Execute(Command(listOf(Code.B, Code.C, Code.A), true)), CommandParser.parse("Hey Assistant activate code A and C and B")) }
    /** Touch phrases are routed to AiRouter, which hands them to the Shizuku touch policy. */
    private fun isCalculatorTouch(phrase: String): Boolean {
        val body = listOf("hey hydra ", "hey assistant ").fold(phrase) { t, w -> t.removePrefix(w) }
        return ShizukuTouchPolicy.plan(body) != null
    }
    @Test fun flexibleMediaCommands(){
        for(t in listOf("play next video","hey hydra play the next video","next video please","skip this song","adutha video podu","அடுத்த பாட்டு போடு","Next one."))
            assertEquals(t,Heard.Query("media_next"),CommandParser.parse(t,true))
        assertEquals(Heard.Query("media_previous"),CommandParser.parse("play the previous video",true))
        assertEquals(Heard.Query("media_pause"),CommandParser.parse("pause the video",true))
        for(t in listOf("song niruthu","video pause pannu","பாட்டை நிறுத்து"))assertEquals(t,Heard.Query("media_pause"),CommandParser.parse(t,true))
        assertNull(MediaIntent.match("song"))
        assertEquals(Heard.Query("media_resume"),CommandParser.parse("resume the song",true))
        assertEquals(Heard.Stop,CommandParser.parse("stop hydra",true))
        assertNull(MediaIntent.match("play rathinamo song"))
        assertNull(MediaIntent.match("what is the next step"))
    }
}

