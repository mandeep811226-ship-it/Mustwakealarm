package com.mustwake.alarm.spiritual.recognition

import kotlin.math.sqrt

/**
 * In-memory, mono PCM16 utterance segmenter for 16 kHz microphone capture.
 *
 * Call acceptFrame with exactly 20 ms (320 samples) per frame. It emits one
 * complete utterance after speech onset and trailing silence; partial frames
 * are never emitted for transcription. Audio is retained only in this object.
 */
class Pcm16UtteranceSegmenter(
    private val sampleRate: Int = SAMPLE_RATE,
    private val frameMillis: Int = FRAME_MILLIS,
    private val preRollMillis: Int = 300,
    private val trailingSilenceMillis: Int = 500,
    private val minimumSpeechMillis: Int = 60,
    private val maximumUtteranceMillis: Int = 30_000,
    private val rmsThreshold: Double = DEFAULT_RMS_THRESHOLD
) {
    init {
        require(sampleRate == SAMPLE_RATE) { "IndicConformer input must be 16 kHz mono PCM." }
        require(frameMillis == FRAME_MILLIS) { "Audio frames must be 20 ms." }
        require(preRollMillis >= 0 && trailingSilenceMillis > 0)
        require(minimumSpeechMillis > 0 && maximumUtteranceMillis > minimumSpeechMillis)
        require(rmsThreshold > 0.0)
    }

    private val frameSamples = sampleRate * frameMillis / 1_000
    private val preRollFrames = (preRollMillis + frameMillis - 1) / frameMillis
    private val silenceFramesRequired = (trailingSilenceMillis + frameMillis - 1) / frameMillis
    private val minimumSpeechFrames = (minimumSpeechMillis + frameMillis - 1) / frameMillis
    private val maximumFrames = maximumUtteranceMillis / frameMillis
    private val preRoll = ArrayDeque<ShortArray>()
    private val utterance = ArrayList<ShortArray>()
    private var speechFrames = 0
    private var silenceFrames = 0
    private var active = false
    // Adaptive idle noise estimate; the absolute floor prevents near-silence
    // from opening an utterances, while the multiplier tracks noisier rooms.
    private var noiseFloorRms = INITIAL_NOISE_FLOOR_RMS

    /** True after speech onset until the utterance is emitted or discarded. */
    val isCollectingSpeech: Boolean get() = active

    /** Current speech buffer length, including pre-roll and trailing silence. */
    val bufferedDurationMillis: Long
        get() = utterance.sumOf { it.size }.toLong() * 1_000L / sampleRate

    /** Latest adaptive noise estimate used by the voice-activity gate. */
    val currentNoiseFloorRms: Double get() = noiseFloorRms

    /** Returns a complete utterance, or null while collecting/ignoring audio. */
    fun acceptFrame(frame: ShortArray): ShortArray? {
        require(frame.size == frameSamples) { "Expected exactly $frameSamples PCM samples." }
        val copy = frame.copyOf()
        val frameRms = rms(copy)
        val effectiveThreshold = maxOf(rmsThreshold, noiseFloorRms * NOISE_MULTIPLIER)
        val voiced = frameRms >= effectiveThreshold

        if (!active) {
            if (!voiced) {
                noiseFloorRms = (noiseFloorRms * NOISE_FLOOR_SMOOTHING +
                    frameRms * (1.0 - NOISE_FLOOR_SMOOTHING))
                    .coerceIn(MIN_NOISE_FLOOR_RMS, MAX_NOISE_FLOOR_RMS)
                rememberPreRoll(copy)
                return null
            }
            active = true
            utterance.clear()
            preRoll.forEach { utterance += it }
            preRoll.clear()
            speechFrames = 0
            silenceFrames = 0
        }

        utterance += copy
        if (voiced) {
            speechFrames++
            silenceFrames = 0
        } else {
            silenceFrames++
        }

        if (utterance.size >= maximumFrames) return finish()
        if (silenceFrames >= silenceFramesRequired) {
            return if (speechFrames >= minimumSpeechFrames) finish() else {
                reset()
                null
            }
        }
        return null
    }

    /**
     * Flushes a valid in-progress utterance when capture is intentionally stopped.
     * Noise-only or too-short fragments are discarded. The returned array is an
     * independent copy; internal buffers are cleared immediately.
     */
    fun finishPending(): ShortArray? {
        if (!active || speechFrames < minimumSpeechFrames) {
            reset()
            return null
        }
        return finish()
    }

    fun reset() {
        preRoll.forEach { it.fill(0) }
        utterance.forEach { it.fill(0) }
        preRoll.clear()
        utterance.clear()
        speechFrames = 0
        silenceFrames = 0
        active = false
        noiseFloorRms = INITIAL_NOISE_FLOOR_RMS
    }

    private fun rememberPreRoll(frame: ShortArray) {
        if (preRollFrames == 0) return
        preRoll.addLast(frame)
        while (preRoll.size > preRollFrames) preRoll.removeFirst().fill(0)
    }

    private fun finish(): ShortArray {
        val result = ShortArray(utterance.sumOf { it.size })
        var offset = 0
        utterance.forEach { frame ->
            frame.copyInto(result, offset)
            offset += frame.size
        }
        reset()
        return result
    }

    private fun rms(samples: ShortArray): Double {
        var energy = 0.0
        for (sample in samples) {
            val normalized = sample.toDouble() / Short.MAX_VALUE.toDouble()
            energy += normalized * normalized
        }
        return sqrt(energy / samples.size)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_MILLIS = 20
        const val SAMPLES_PER_FRAME = SAMPLE_RATE * FRAME_MILLIS / 1_000
        const val DEFAULT_RMS_THRESHOLD = 0.0045
        private const val INITIAL_NOISE_FLOOR_RMS = 0.002
        private const val MIN_NOISE_FLOOR_RMS = 0.0005
        private const val MAX_NOISE_FLOOR_RMS = 0.02
        private const val NOISE_MULTIPLIER = 2.0
        private const val NOISE_FLOOR_SMOOTHING = 0.95
    }
}
