package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Short, bounded microphone capture for voice enrollment and manual test clips.
 * Only MFCC features and aggregate signal metrics leave this class; PCM buffers
 * are cleared before returning.
 */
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
        val voicedDurationMillis: Long
    )

    suspend fun capture(
        durationMillis: Long = 3_000L,
        onProgress: (Progress) -> Unit = {}
    ): Result = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw IllegalStateException("Microphone permission is not granted.")
        }
        if (durationMillis !in 1_500L..8_000L) {
            throw IllegalArgumentException("Capture duration must be between 1.5 and 8 seconds.")
        }

        val sampleRate = VoiceMfcc.SAMPLE_RATE
        val sampleCount = (sampleRate * durationMillis / 1_000L).toInt()
        val chunkSamples = 320 // 20 ms at 16 kHz
        val minBufferBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferBytes <= 0) {
            throw IllegalStateException("Android could not configure the microphone at 16 kHz mono PCM.")
        }

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBufferBytes, sampleRate * 2)
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Microphone recorder failed to initialize.")
        }

        val pcm = ShortArray(sampleCount)
        val chunk = ShortArray(chunkSamples)
        var started = false
        var trimmed: ShortArray? = null
        try {
            recorder.startRecording()
            started = true
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("Android did not enter microphone recording state.")
            }

            var offset = 0
            var activeWindows = 0
            var totalWindows = 0
            var firstActiveSample = -1
            var lastActiveSample = -1
            var peak = 0.0
            var peakWindowLevel = 0.0
            var activeClippedSamples = 0L
            var activeSumSquares = 0.0
            var activeMeasuredSamples = 0L
            var sumSquares = 0.0
            var measuredSamples = 0L
            while (offset < sampleCount) {
                val requested = minOf(chunkSamples, sampleCount - offset)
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
                    pcm[offset + i] = chunk[i]
                }

                val level = sqrt(chunkSquares / read) / 32768.0
                totalWindows++
                // This is an amplitude-activity indicator, not speech recognition.
                peakWindowLevel = maxOf(peakWindowLevel, level)
                if (level >= CAPTURE_ACTIVITY_RMS) {
                    activeWindows++
                    activeSumSquares += chunkSquares
                    activeMeasuredSamples += read
                    activeClippedSamples += chunkClippedSamples
                    if (firstActiveSample < 0) firstActiveSample = offset
                    lastActiveSample = offset + read
                }

                offset += read
                if (totalWindows % 4 == 0 || offset >= sampleCount) {
                    onProgress(
                        Progress(
                            fraction = (offset.toFloat() / sampleCount).coerceIn(0f, 1f),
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
                    "No clear microphone input was detected during the " + (durationMillis / 1_000L) + "-second capture. Speak the complete phrase and keep the phone at a steady distance."
                )
            }

            val margin = sampleRate / 10 // 100 ms pre-roll and post-roll
            val start = (firstActiveSample - margin).coerceAtLeast(0)
            val end = (lastActiveSample + margin).coerceAtMost(sampleCount)
            trimmed = pcm.copyOfRange(start, end)

            val clippedPercent = if (activeMeasuredSamples == 0L) 0.0 else activeClippedSamples * 100.0 / activeMeasuredSamples
            if (clippedPercent > 2.0) {
                val formatted = String.format(java.util.Locale.ROOT, "%.1f", clippedPercent)
                throw IllegalStateException("Recording is clipping (" + formatted + "%). Move the phone farther away and record again.")
            }

            val rms = sqrt(activeSumSquares / activeMeasuredSamples.coerceAtLeast(1L)) / 32768.0
            val overallRms = sqrt(sumSquares / measuredSamples.coerceAtLeast(1L)) / 32768.0
            val features = withContext(Dispatchers.Default) { VoiceMfcc.extract(trimmed!!) }
            val featureProblem = VoiceMfcc.validateFeatures(features, minimumFrames = 8)
            if (featureProblem != null) {
                throw IllegalStateException("Captured audio failed MFCC quality validation: " + featureProblem + " Move the phone to a quiet place and record the complete phrase again.")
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
                voicedDurationMillis = activeWindows * 20L
            )
        } finally {
            if (started) runCatching { recorder.stop() }
            recorder.release()
            pcm.fill(0)
            chunk.fill(0)
            trimmed?.fill(0)
        }
    }
}
