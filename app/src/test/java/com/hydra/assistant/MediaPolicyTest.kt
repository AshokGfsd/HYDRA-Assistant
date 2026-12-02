package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class MediaPolicyTest{
    @Test fun uniquePlayer(){assertEquals("a",MediaPolicy.choose(listOf(PlayerChoice("a",false))))}
    @Test fun singlePlaying(){assertEquals("b",MediaPolicy.choose(listOf(PlayerChoice("a",false),PlayerChoice("b",true))))}
    @Test fun ambiguous(){assertNull(MediaPolicy.choose(listOf(PlayerChoice("a",true),PlayerChoice("b",true))))}
    @Test fun noMetadataIsNotProof(){assertFalse(MediaPolicy.trackChanged(TrackIdentity(),TrackIdentity(title="song")))}
    @Test fun changedTitle(){assertTrue(MediaPolicy.trackChanged(TrackIdentity(title="one"),TrackIdentity(title="two")))}
    @Test fun sameTitle(){assertFalse(MediaPolicy.trackChanged(TrackIdentity(title="one"),TrackIdentity(title="one")))}
    @Test fun countryCodeRequired(){assertNull(MediaPolicy.internationalNumber("9876543210"));assertEquals("919876543210",MediaPolicy.internationalNumber("+91 98765 43210"))}
    @Test fun whatsAppDraft(){assertNull(AgentPolicy.validate(listOf(AgentStep("whatsapp_draft","Sam","Hello"))));assertNotNull(AgentPolicy.validate(listOf(AgentStep("whatsapp_draft","Sam"))))}
    @Test fun mediaWakeGuard(){assertEquals(Heard.Ignore,CommandParser.parse("next song"));assertEquals(Heard.Query("media_next"),CommandParser.parse("next song",true))}
}
