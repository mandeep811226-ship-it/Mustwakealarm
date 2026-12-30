package com.mustwake.alarm.spiritual.recognition

/**
 * Shared signal-activity gate for enrollment and live capture.
 * Activity is not speech recognition; DTW decides phrase matches.
 */
object VoiceActivityGate {
    const val START_RMS = 0.0015
    const val CONTINUE_RMS = 0.0010
    fun isActive(rmsLevel: Double, alreadyInUtterance: Boolean): Boolean {
        if (!rmsLevel.isFinite() || rmsLevel < 0.0) return false
        return rmsLevel >= if (alreadyInUtterance) CONTINUE_RMS else START_RMS
    }
}
