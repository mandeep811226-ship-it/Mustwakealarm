package com.mustwake.alarm.spiritual.recognition

/**
 * Simple hysteresis gate for 16 kHz microphone windows.
 * It measures signal activity only; it does not claim that a window contains speech.
 */
object VoiceActivityGate {
    const val START_RMS = 0.0040
    const val CONTINUE_RMS = 0.0025

    fun isActive(rmsLevel: Double, alreadyInUtterance: Boolean): Boolean {
        if (!rmsLevel.isFinite() || rmsLevel < 0.0) return false
        return rmsLevel >= if (alreadyInUtterance) CONTINUE_RMS else START_RMS
    }
}
