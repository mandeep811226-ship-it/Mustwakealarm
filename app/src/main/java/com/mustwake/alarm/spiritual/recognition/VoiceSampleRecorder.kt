package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** Bounded on-device capture for voice enrollment and test clips. */
class VoiceSampleRecorder(private val context: Context) {
    companion object { const val CAPTURE_ACTIVITY_RMS = VoiceActivityGate.START_RMS }

    data class Progress(
        val fraction: Float,
        val level: Double,
        val peakWindowLevel: Double,
        val activeWindows: Int,
        val totalWindows: Int
    )

    data class Result(
        val features: List<FloatArray>,
        val durationMillis: Long,
        val rmsLevel: Double,
        val overallRmsLevel: Double,
        val peakLevel: Double,
        val clippedPercent: Double,
        val activeWindows: Int,
        val totalWindows: Int,
        val voicedDurationMillis: Long,
        val inputSampleRateHz: Int,
        val agcEnabled: Boolean,
        val activeMicrophones: String
    )

    suspend fun capture(
        durationMillis: Long = 3_000L,
        onProgress: (Progress) -> Unit = {}
    ): Result = withContext(Dispatchers.IO) {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is not granted."
        }
        require(durationMillis in 1_500L..8_000L) {
            "Capture duration must be between 1.5 and 8 seconds."
        }

        val recorder = VoiceAudioInput.createRecorder(context)
        val inputRate = recorder.sampleRate
        val rawSampleCount = (inputRate * durationMillis / 1_000L).toInt()
        val chunkSamples = (inputRate / 50).coerceAtLeast(1) // 20 ms input windows
        val rawPcm = ShortArray(rawSampleCount)
        val chunk = ShortArray(chunkSamples)
        var effects: VoiceAudioEffectsSession? = null
        var started = false
        var resampled: ShortArray? = null
        var trimmed: ShortArray? = null

        try {
            effects = VoiceAudioEffectsSession.attach(recorder.audioSessionId)
            recorder.startRecording()
            started = true
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "Android did not enter microphone recording state."
            }

            val vad = AdaptiveVoiceActivityDetector()
            var offset = 0
            var activeWindows = 0
            var totalWindows = 0
            var firstActiveSample = -1
            var lastActiveSample = -1
            var inSpeech = false
            var peak = 0.0
            var peakWindowLevel = 0.0
            var activeClippedSamples = 0L
            var activeSumSquares = 0.0
            var activeMeasuredSamples = 0L
            var sumSquares = 0.0
            var measuredSamples = 0L

            while (offset < rawSampleCount) {
                val requested = minOf(chunkSamples, rawSampleCount - offset)
                val read = recorder.read(chunk, 0, requested, AudioRecord.READ_BLOCKING)
                if (read < 0) {
                    throw IllegalStateException("Microphone read failed with AudioRecord error " + read + ".")
                }
                if (read == 0) continue

                var chunkSquares = 0.0
                var chunkClippedSamples = 0L
                for (i in 0 until read) {
                    val value = chunk[i].toDouble()
                    val normalized = kotlin.math.abs(value) / 32768.0
                    peak = maxOf(peak, normalized)
                    if (kotlin.math.abs(value) >= 32_500.0) chunkClippedSamples++
                    chunkSquares += value * value
                    sumSquares += value * value
                    measuredSamples++
                    rawPcm[offset + i] = chunk[i]
                }

                val level = sqrt(chunkSquares / read) / 32768.0
                totalWindows++
                peakWindowLevel = maxOf(peakWindowLevel, level)
                val decision = vad.process(level, inSpeech)
                if (decision.active) {
                    activeWindows++
                    activeSumSquares += chunkSquares
                    activeMeasuredSamples += read
                    activeClippedSamples += chunkClippedSamples
                    if (firstActiveSample < 0) firstActiveSample = offset
                    lastActiveSample = offset + read
                    inSpeech = true
                } else {
                    inSpeech = false
                }

                offset += read
                if (totalWindows % 4 == 0 || offset >= rawSampleCount) {
                    onProgress(
                        Progress(
                            fraction = (offset.toFloat() / rawSampleCount).coerceIn(0f, 1f),
                            level = level,
                            peakWindowLevel = peakWindowLevel,
                            activeWindows = activeWindows,
                            totalWindows = totalWindows
                        )
                    )
                }
            }

            if (activeWindows < 8 || firstActiveSample < 0 || lastActiveSample <= firstActiveSample) {
                throw IllegalStateException(
                    "No clear microphone input was detected during the " + (durationMillis / 1_000L) +
                        "-second capture. Speak the complete phrase at normal phone-use distance."
                )
            }

            val clippedPercent = if (activeMeasuredSamples == 0L) 0.0
                else activeClippedSamples * 100.0 / activeMeasuredSamples
            if (clippedPercent > 2.0) {
                val formatted = String.format(java.util.Locale.ROOT, "%.1f", clippedPercent)
                throw IllegalStateException("Recording is clipping (" + formatted + "%). Move the phone farther away and record again.")
            }

            val rms = sqrt(activeSumSquares / activeMeasuredSamples.coerceAtLeast(1L)) / 32768.0
            val overallRms = sqrt(sumSquares / measuredSamples.coerceAtLeast(1L)) / 32768.0

            val converted = VoicePcm16kResampler(inputRate).process(rawPcm)
            resampled = converted
            val inputToTarget = VoiceAudioInput.TARGET_SAMPLE_RATE_HZ.toDouble() / inputRate
            val margin = (VoiceAudioInput.TARGET_SAMPLE_RATE_HZ / 10)
            val start = ((firstActiveSample * inputToTarget).toInt() - margin).coerceAtLeast(0)
            val end = ((lastActiveSample * inputToTarget).toInt() + margin).coerceAtMost(converted.size)
            check(end - start >= 400) { "Captured audio was too short after sample-rate conversion." }
            trimmed = converted.copyOfRange(start, end)

            val features = withContext(Dispatchers.Default) { VoiceMfcc.extract(trimmed!!) }
            val featureProblem = VoiceMfcc.validateFeatures(features, minimumFrames = 8)
            if (featureProblem != null) {
                throw IllegalStateException(
                    "Captured audio failed MFCC quality validation: " + featureProblem +
                        " Move the phone to a quiet place and record the complete phrase again."
                )
            }

            Result(
                features = features,
                durationMillis = durationMillis,
                rmsLevel = rms,
                overallRmsLevel = overallRms,
                peakLevel = peak,
                clippedPercent = clippedPercent,
                activeWindows = activeWindows,
                totalWindows = totalWindows,
                voicedDurationMillis = activeWindows * 20L,
                inputSampleRateHz = inputRate,
                agcEnabled = effects.agcEnabled,
                activeMicrophones = VoiceAudioInput.describeActiveMicrophones(recorder)
            )
        } finally {
            if (started) runCatching { recorder.stop() }
            effects?.close()
            runCatching { recorder.release() }
            rawPcm.fill(0)
            chunk.fill(0)
            resampled?.fill(0)
            trimmed?.fill(0)
        }
    }
}
