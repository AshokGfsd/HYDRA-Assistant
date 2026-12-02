package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class LaunchDismissPolicyTest {
    @Test fun initialDelay(){assertFalse(LaunchDismissPolicy.shouldDismiss(HydraPhase.IDLE,349))}
    @Test fun idleAfterReply(){assertTrue(LaunchDismissPolicy.shouldDismiss(HydraPhase.IDLE,350))}
    @Test fun waitsForAudio(){assertFalse(LaunchDismissPolicy.shouldDismiss(HydraPhase.SPEAKING,1200))}
    @Test fun waitsForPlan(){assertFalse(LaunchDismissPolicy.shouldDismiss(HydraPhase.PROCESSING,1000))}
    @Test fun bounded(){assertTrue(LaunchDismissPolicy.shouldDismiss(HydraPhase.SPEAKING,15000))}
}
