package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

data class VoiceMicrophoneStats(
    val rmsLevel: Double,
    val totalSamplesCaptured: Long,
    val audioActivityWindows: Long,
    val featureFramesCaptured: Long,
    val utterancesEvaluated: Long,
    val noiseFloorRms: Double = 0.0,
    val startThresholdRms: Double = VoiceActivityGate.START_RMS,
    val signalToNoiseDb: Double = 0.0,
    val inputSampleRateHz: Int = VoiceAudioInput.TARGET_SAMPLE_RATE_HZ,
    val agcEnabled: Boolean = false,
    val activeMicrophones: String = "not reported"
)

/**
 * Continuous offline phrase scanner. It searches for full templates while speech
 * is flowing, consumes matched frame ranges, and only uses 50% partial matching
 * when a speech burst naturally ends. This supports quick repeated Jaap without
 * waiting for a long silence after every repetition.
 */
class VoiceTemplateMicrophonePipeline(private val context: Context) {
    suspend fun listen(
        profile: VoiceTemplateStore.Profile,
        onMatch: (StreamingVoiceTemplateDetector.Detection) -> Unit,
        onLevel: (Double) -> Unit = {},
        onStats: (VoiceMicrophoneStats) -> Unit = {},
        onUtteranceEvaluated: (VoiceUtteranceEvaluation) -> Unit = {},
        onStarted: () -> Unit = {},
        onStopped: () -> Unit = {}
    ): Unit = withContext(Dispatchers.IO) {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is required."
        }

        val recorder = VoiceAudioInput.createRecorder(context)
        val inputRate = recorder.sampleRate
        val effects = VoiceAudioEffectsSession.attach(recorder.audioSessionId)
        val resampler = VoicePcm16kResampler(inputRate)
        val readBuffer = ShortArray((inputRate / 50).coerceAtLeast(1))
        val ring = ShortArray(400)
        val orderedFrame = ShortArray(400)
        val detector = StreamingVoiceTemplateDetector(profile)
        val vad = AdaptiveVoiceActivityDetector()
        val featureBuffer = ArrayList<FloatArray>(1024)

        var writeIndex = 0
        var previousFramePreEmphasisSample: Short = 0
        var inputSamplesCaptured = 0L
        var outputSamplesCaptured = 0L
        var samplesSinceFeature = 0
        var featureFramesCaptured = 0L
        var utterancesEvaluated = 0L
        var audioActivityWindows = 0L
        var lastStatsAt = 0L
        var lastSpeechLevel = 0.0
        var noiseFloorRms = vad.currentNoiseFloorRms()
        var startThresholdRms = VoiceActivityGate.START_RMS
        var signalToNoiseDb = 0.0
        val fullScanIntervalFrames = 12
        val speechBoundarySilenceFrames = 48 // 480 ms; short intra-phrase pauses do not split fast Jaap
        var inSpeech = false
        val silenceBoundaryTracker = VoiceSilenceBoundaryTracker(speechBoundarySilenceFrames)
        var framesSinceFullScan = 0
        var bufferStartFrame = 0L
        val maximumBufferedFrames = (detector.referenceTemplateFrames * 3 + 120).coerceAtMost(1_200)

        fun consumeMatchedFrames(evaluation: VoiceUtteranceEvaluation) {
            if (!evaluation.accepted) return
            val consume = (evaluation.matchEndFrameExclusive - bufferStartFrame)
                .toInt().coerceIn(0, featureBuffer.size)
            if (consume > 0) {
                featureBuffer.subList(0, consume).clear()
                bufferStartFrame += consume
            }
            framesSinceFullScan = 0
            onMatch(
                StreamingVoiceTemplateDetector.Detection(
                    score = evaluation.positiveScore,
                    negativeScore = evaluation.negativeScore,
                    templateIndex = evaluation.templateIndex,
                    frameIndex = evaluation.matchEndFrameExclusive,
                    startFrame = evaluation.matchStartFrame,
                    endFrameExclusive = evaluation.matchEndFrameExclusive,
                    templateCoverage = evaluation.templateCoverage,
                    supportingTemplates = evaluation.supportingTemplates
                )
            )
        }

        try {
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "Android did not enter microphone recording state."
            }
            val activeMicrophoneDescription = VoiceAudioInput.describeActiveMicrophones(recorder)
            onStarted()

            while (currentCoroutineContext().isActive) {
                val read = recorder.read(readBuffer, 0, readBuffer.size, AudioRecord.READ_NON_BLOCKING)
                if (read == 0) {
                    delay(2L)
                    continue
                }
                if (read < 0) {
                    if (!currentCoroutineContext().isActive) break
                    throw IllegalStateException("Microphone read failed with AudioRecord error " + read + ".")
                }
                inputSamplesCaptured += read
                var inputEnergy = 0.0
                for (i in 0 until read) {
                    val sample = readBuffer[i].toDouble()
                    inputEnergy += sample * sample
                }
                val inputLevel = sqrt(inputEnergy / read) / 32768.0
                onLevel(inputLevel)

                val pcm16k = resampler.process(readBuffer, read)
                for (sample in pcm16k) {
                    ring[writeIndex] = sample
                    writeIndex = (writeIndex + 1) % ring.size
                    outputSamplesCaptured++
                    samplesSinceFeature++

                    if (outputSamplesCaptured >= ring.size && samplesSinceFeature >= 160) {
                        samplesSinceFeature = 0
                        for (j in ring.indices) orderedFrame[j] = ring[(writeIndex + j) % ring.size]
                        var frameEnergy = 0.0
                        for (value in orderedFrame) {
                            val normalized = value.toDouble()
                            frameEnergy += normalized * normalized
                        }
                        val frameRms = sqrt(frameEnergy / orderedFrame.size) / 32768.0
                        val decision = vad.process(frameRms, inSpeech)
                        noiseFloorRms = decision.noiseFloorRms
                        startThresholdRms = decision.startThresholdRms
                        signalToNoiseDb = decision.snrDb

                        if (decision.active) {
                            val feature = VoiceMfcc.extract(
                                orderedFrame,
                                precedingPcmSample = previousFramePreEmphasisSample
                            ).lastOrNull()
                            // Each new 400-sample window advances by 160 samples;
                            // sample 159 is therefore the true sample immediately
                            // before the next overlapping window.
                            previousFramePreEmphasisSample = orderedFrame[159]
                            if (feature != null) {
                                if (featureBuffer.isEmpty()) bufferStartFrame = featureFramesCaptured
                                featureBuffer += feature
                                featureFramesCaptured++
                                audioActivityWindows++
                                lastSpeechLevel = frameRms
                                inSpeech = true
                                silenceBoundaryTracker.onSpeechFrame()
                                framesSinceFullScan++

                                if (featureBuffer.size >= detector.minimumFramesForFullEvaluation &&
                                    framesSinceFullScan >= fullScanIntervalFrames
                                ) {
                                    val evaluation = withContext(Dispatchers.Default) {
                                        detector.evaluateFullStream(featureBuffer, bufferStartFrame)
                                    }
                                    utterancesEvaluated++
                                    if (evaluation.accepted || utterancesEvaluated % 5L == 0L) {
                                        onUtteranceEvaluated(evaluation)
                                    }
                                    framesSinceFullScan = 0
                                    consumeMatchedFrames(evaluation)
                                }

                                if (featureBuffer.size > maximumBufferedFrames) {
                                    val partial = withContext(Dispatchers.Default) {
                                        detector.evaluatePartialUtterance(featureBuffer, bufferStartFrame)
                                    }
                                    utterancesEvaluated++
                                    onUtteranceEvaluated(partial)
                                    if (partial.accepted) {
                                        consumeMatchedFrames(partial)
                                    } else {
                                        // A very long stream without a phrase match must not grow unbounded.
                                        val discard = featureBuffer.size - maximumBufferedFrames / 2
                                        featureBuffer.subList(0, discard).clear()
                                        bufferStartFrame += discard
                                    }
                                }
                            }
                        } else {
                            // Track silence even when a successful continuous match
                            // already consumed every feature from the current buffer.
                            // Otherwise the next phrase stays stuck in continuation VAD.
                            val boundaryReached = silenceBoundaryTracker.onQuietFrame(
                                hasActiveUtterance = inSpeech || featureBuffer.isNotEmpty()
                            )
                            if (boundaryReached) {
                                // Final full scan catches the final frames before the partial fallback.
                                if (featureBuffer.size >= detector.minimumFramesForFullEvaluation) {
                                    val full = withContext(Dispatchers.Default) {
                                        detector.evaluateFullStream(featureBuffer, bufferStartFrame)
                                    }
                                    utterancesEvaluated++
                                    onUtteranceEvaluated(full)
                                    framesSinceFullScan = 0
                                    consumeMatchedFrames(full)
                                }
                                if (featureBuffer.size >= detector.minimumFramesForPartialEvaluation) {
                                    val partial = withContext(Dispatchers.Default) {
                                        detector.evaluatePartialUtterance(featureBuffer, bufferStartFrame)
                                    }
                                    utterancesEvaluated++
                                    onUtteranceEvaluated(partial)
                                    consumeMatchedFrames(partial)
                                }
                                featureBuffer.forEach { it.fill(0f) }
                                featureBuffer.clear()
                                lastSpeechLevel = 0.0
                                bufferStartFrame = featureFramesCaptured
                                framesSinceFullScan = 0
                                inSpeech = false
                            }
                        }
                    }
                }

                val now = System.nanoTime()
                if (now - lastStatsAt >= 150_000_000L) {
                    lastStatsAt = now
                    onStats(
                        VoiceMicrophoneStats(
                            rmsLevel = maxOf(inputLevel, lastSpeechLevel),
                            totalSamplesCaptured = inputSamplesCaptured,
                            audioActivityWindows = audioActivityWindows,
                            featureFramesCaptured = featureFramesCaptured,
                            utterancesEvaluated = utterancesEvaluated,
                            noiseFloorRms = noiseFloorRms,
                            startThresholdRms = startThresholdRms,
                            signalToNoiseDb = signalToNoiseDb,
                            inputSampleRateHz = inputRate,
                            agcEnabled = effects.agcEnabled,
                            activeMicrophones = activeMicrophoneDescription
                        )
                    )
                }
            }
            // User-initiated cancellation/Stop is normal and must not be reported as an error.
        } finally {
            runCatching { recorder.stop() }
            effects.close()
            runCatching { recorder.release() }
            detector.reset()
            ring.fill(0)
            orderedFrame.fill(0)
            readBuffer.fill(0)
            featureBuffer.forEach { it.fill(0f) }
            featureBuffer.clear()
            onStopped()
        }
    }
}
