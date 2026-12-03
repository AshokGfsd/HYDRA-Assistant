package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class SpeechProfileTest{
    @Test fun clean(){assertEquals(listOf("YouTube","தமிழ்"),SpeechProfile.clean(listOf(" YouTube ","YouTube","","தமிழ்","x\ny","x".repeat(61))))}
    @Test fun bounded(){assertEquals(16,SpeechProfile.clean((1..30).map{it.toString()}).size)}
}
