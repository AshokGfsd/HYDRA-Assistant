package com.hydra.assistant

/** Only the automatic, post-launch overlay dismissal waits for speech.
 * User close/stop and system hide still cancel the session immediately. */
object LaunchDismissPolicy {
    const val MIN_DELAY_MS=350L
    const val MAX_DELAY_MS=15000L
    fun shouldDismiss(phase:HydraPhase,elapsed:Long):Boolean {
        if(elapsed<MIN_DELAY_MS)return false
        if(elapsed>=MAX_DELAY_MS)return true
        return phase==HydraPhase.IDLE
    }
}
