package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

data class VoiceMicrophoneStats(
    val rmsLevel: Double,
    val totalSamplesCaptured: Long,
    val audioActivityWindows: Long,
    val featureFramesCaptured: Long,
    val utterancesEvaluated: Long
)

/** Dedicated microphone owner for trained-template detection. */
class VoiceTemplateMicrophonePipeline(private val context: Context) {
    suspend fun listen(
        profile: VoiceTemplateStore.Profile,
        onMatch: (StreamingVoiceTemplateDetector.Detection) -> Unit,
        onLevel: (Double) -> Unit = {},
        onStats: (VoiceMicrophoneStats) -> Unit = {},
        onUtteranceEvaluated: (VoiceUtteranceEvaluation) -> Unit = {},
        onStarted: () -> Unit = {},
        onStopped: () -> Unit = {}
    ): Nothing = withContext(Dispatchers.IO) {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is required."
        }
        val rate = VoiceMfcc.SAMPLE_RATE
        val minBytes = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBytes > 0) { "Microphone configuration is unavailable at 16 kHz mono." }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            rate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes, rate * 2)
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Microphone initialization failed.")
        }

        val detector = StreamingVoiceTemplateDetector(profile)
        val echoCanceler = if (AcousticEchoCanceler.isAvailable()) {
            runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
        } else null
        val noiseSuppressor = if (NoiseSuppressor.isAvailable()) {
            runCatching { NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
        } else null
        val readBuffer = ShortArray(320)
        val ring = ShortArray(400)
        var writeIndex = 0
        var samplesSeen = 0L
        var samplesSinceFeature = 0
        val orderedFrame = ShortArray(400)
        val utteranceFeatures = ArrayList<FloatArray>(256)
        var silenceFrames = 0
        var insideUtterance = false
        var activityWindows = 0L
        var featureFrames = 0L
        var evaluatedSegments = 0L
        var lastStatsAt = 0L

        try {
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "Android did not enter microphone recording state."
            }
            onStarted()
            while (currentCoroutineContext().isActive) {
                val read = recorder.read(readBuffer, 0, readBuffer.size, AudioRecord.READ_BLOCKING)
                if (read == 0) continue
                check(read > 0) { "Microphone read failed with AudioRecord error " + read + "." }
                var energy = 0.0
                for (i in 0 until read) {
                    val sample = readBuffer[i]
                    energy += sample.toDouble() * sample
                    ring[writeIndex] = sample
                    writeIndex = (writeIndex + 1) % ring.size
                    samplesSeen++
                    samplesSinceFeature++
                    if (samplesSeen >= ring.size && samplesSinceFeature >= 160) {
                        samplesSinceFeature = 0
                        for (j in ring.indices) orderedFrame[j] = ring[(writeIndex + j) % ring.size]
                        var frameEnergy = 0.0
                        for (sample in orderedFrame) {
                            val value = sample.toDouble()
                            frameEnergy += value * value
                        }
                        val frameRms = sqrt(frameEnergy / orderedFrame.size) / 32768.0
                        val activeFrame = VoiceActivityGate.isActive(frameRms, insideUtterance)
                        if (activeFrame) {
                            val feature = VoiceMfcc.extract(orderedFrame).lastOrNull()
                            if (feature != null) {
                                utteranceFeatures += feature
                                featureFrames++
                                silenceFrames = 0
                                insideUtterance = true
                            }
                            if (utteranceFeatures.size >= MAX_UTTERANCE_FEATURE_FRAMES) {
                                val evaluation = detector.evaluateUtterance(utteranceFeatures)
                                evaluatedSegments++
                                onUtteranceEvaluated(evaluation)
                                if (evaluation.accepted) {
                                    onMatch(StreamingVoiceTemplateDetector.Detection(
                                        evaluation.positiveScore, evaluation.negativeScore, evaluation.templateIndex, featureFrames
                                    ))
                                }
                                utteranceFeatures.clear()
                                silenceFrames = 0
                                insideUtterance = false
                            }
                        } else if (utteranceFeatures.isNotEmpty()) {
                            silenceFrames++
                            if (silenceFrames >= UTTERANCE_SILENCE_HOPS) {
                                val evaluation = detector.evaluateUtterance(utteranceFeatures)
                                evaluatedSegments++
                                onUtteranceEvaluated(evaluation)
                                if (evaluation.accepted) {
                                    onMatch(StreamingVoiceTemplateDetector.Detection(
                                        evaluation.positiveScore, evaluation.negativeScore, evaluation.templateIndex, featureFrames
                                    ))
                                }
                                utteranceFeatures.clear()
                                silenceFrames = 0
                                insideUtterance = false
                            }
                        }
                    }
                }
                val level = sqrt(energy / read) / 32768.0
                if (level >= VoiceActivityGate.START_RMS) activityWindows++
                onLevel(level)
                val now = System.nanoTime()
                if (now - lastStatsAt >= 150_000_000L) {
                    lastStatsAt = now
                    onStats(
                        VoiceMicrophoneStats(
                            rmsLevel = level,
                            totalSamplesCaptured = samplesSeen,
                            audioActivityWindows = activityWindows,
                            featureFramesCaptured = featureFrames,
                            utterancesEvaluated = evaluatedSegments
                        )
                    )
                }
            }
            error("Microphone capture stopped unexpectedly.")
        } finally {
            runCatching { recorder.stop() }
            runCatching { echoCanceler?.release() }
            runCatching { noiseSuppressor?.release() }
            runCatching { recorder.release() }
            detector.reset()
            ring.fill(0)
            orderedFrame.fill(0)
            utteranceFeatures.forEach { it.fill(0f) }
            utteranceFeatures.clear()
            readBuffer.fill(0)
            onStopped()
        }
    }

    companion object {
        // MFCC hop is 10 ms at 16 kHz. A 240 ms quiet boundary tolerates
        // short intra-phrase pauses without forcing a 6-second truncation.
        const val UTTERANCE_SILENCE_HOPS = 24
        const val MAX_UTTERANCE_FEATURE_FRAMES = 900 // 9 seconds of feature frames
    }
}
