package com.mustwake.alarm.spiritual.recognition

import kotlin.math.ln
import kotlin.math.max

/** Adaptive RMS gate with moving room-noise estimation and hysteresis. */
data class VoiceActivityDecision(
    val active: Boolean,
    val noiseFloorRms: Double,
    val startThresholdRms: Double,
    val continueThresholdRms: Double,
    val snrDb: Double
)

class AdaptiveVoiceActivityDetector(
    initialNoiseFloorRms: Double = 0.00025,
    private val minimumStartRms: Double = 0.00055,
    private val maximumStartRms: Double = 0.0032
) {
    private var noiseFloor = initialNoiseFloorRms.coerceIn(0.00005, 0.0020)

    fun process(rmsLevel: Double, alreadyInUtterance: Boolean): VoiceActivityDecision {
        val rms = if (rmsLevel.isFinite()) rmsLevel.coerceAtLeast(0.0) else 0.0
        val startThreshold = max(minimumStartRms, noiseFloor * 2.6).coerceAtMost(maximumStartRms)
        val continueThreshold = max(0.00032, noiseFloor * 1.65).coerceAtMost(startThreshold * 0.88)
        val active = if (alreadyInUtterance) rms >= continueThreshold else rms >= startThreshold

        if (!active) {
            val alpha = if (rms < noiseFloor) 0.08 else 0.015
            noiseFloor += (rms.coerceAtMost(noiseFloor * 1.8) - noiseFloor) * alpha
        } else if (rms < noiseFloor * 5.0) {
            noiseFloor += (rms.coerceAtMost(noiseFloor * 1.2) - noiseFloor) * 0.001
        }
        noiseFloor = noiseFloor.coerceIn(0.00005, 0.0020)
        val snr = 20.0 * (ln((rms + 1e-8) / (noiseFloor + 1e-8)) / ln(10.0))
        return VoiceActivityDecision(
            active = active,
            noiseFloorRms = noiseFloor,
            startThresholdRms = startThreshold,
            continueThresholdRms = continueThreshold,
            snrDb = snr.coerceIn(-40.0, 80.0)
        )
    }

    fun currentNoiseFloorRms(): Double = noiseFloor
}

object VoiceActivityGate {
    const val START_RMS = 0.00055
    const val CONTINUE_RMS = 0.00032

    fun isActive(rmsLevel: Double, alreadyInUtterance: Boolean): Boolean {
        if (!rmsLevel.isFinite() || rmsLevel < 0.0) return false
        return rmsLevel >= if (alreadyInUtterance) CONTINUE_RMS else START_RMS
    }
}

/**
 * Tracks phrase silence independently from the feature buffer. A successfully
 * consumed phrase can leave that buffer empty while the VAD still needs to
 * return from continuation mode to fresh-utterance mode.
 */
class VoiceSilenceBoundaryTracker(private val requiredQuietFrames: Int = 48) {
    private var quietFrames = 0

    init { require(requiredQuietFrames > 0) }

    fun onSpeechFrame() {
        quietFrames = 0
    }

    fun onQuietFrame(hasActiveUtterance: Boolean): Boolean {
        if (!hasActiveUtterance) {
            quietFrames = 0
            return false
        }
        quietFrames++
        if (quietFrames >= requiredQuietFrames) {
            quietFrames = 0
            return true
        }
        return false
    }

    fun reset() {
        quietFrames = 0
    }
}
