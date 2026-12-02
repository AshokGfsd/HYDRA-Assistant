package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class ConversationPolicyTest{
    @Test fun finalWake(){assertTrue(WakePolicy.accept("Hey Hydra",WakePhrase.BOTH,.8f));assertFalse(WakePolicy.accept("hey hydra open youtube",WakePhrase.BOTH,.9f));assertFalse(WakePolicy.accept("hey hydra",WakePhrase.BOTH,.1f));assertTrue(WakePolicy.accept("hey assistant",WakePhrase.ASSISTANT,null));assertFalse(WakePolicy.accept("hey assistant",WakePhrase.HYDRA,.9f))}
    @Test fun turnLimit(){val w=ConversationWindow();w.start(10);repeat(4){assertTrue(w.consume(20))};assertFalse(w.active(21));assertFalse(w.consume(21))}
    @Test fun expiry(){val w=ConversationWindow();w.start(100);assertTrue(w.active(60099));assertFalse(w.active(60100))}
    @Test fun followGuards(){val w=ConversationWindow();w.start(1);assertTrue(w.canFollow(2,true,true,true,false));assertFalse(w.canFollow(2,true,false,true,false));assertFalse(w.canFollow(2,true,true,false,false));assertFalse(w.canFollow(2,true,true,true,true));assertFalse(w.canFollow(2,false,true,true,false));w.end();assertFalse(w.canFollow(2,true,true,true,false))}
}
