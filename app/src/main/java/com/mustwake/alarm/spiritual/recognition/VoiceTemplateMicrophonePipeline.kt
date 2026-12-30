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

/** Dedicated microphone owner for trained-template detection. Never run beside Whisper capture. */
class VoiceTemplateMicrophonePipeline(private val context: Context) {
    suspend fun listen(
        profile: VoiceTemplateStore.Profile,
        onMatch: (StreamingVoiceTemplateDetector.Detection) -> Unit,
        onLevel: (Double) -> Unit = {}
    ): Nothing = withContext(Dispatchers.IO) {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is required."
        }
        val rate = VoiceMfcc.SAMPLE_RATE
        val minBytes = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBytes > 0) { "Microphone configuration is unavailable." }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes, rate * 2)
        )
        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            "Microphone initialization failed."
        }
        val detector = StreamingVoiceTemplateDetector(profile)
        // Best-effort hardware DSP helps separate the user's voice from alarm playback.
        // Some devices do not expose these effects; the detector still runs without them.
        val echoCanceler = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val noiseSuppressor = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val readBuffer = ShortArray(320)
        // A circular 25 ms window with a 10 ms hop. The old implementation shifted
        // a single sample at a time but left a 5 ms stale gap in each window.
        val ring = ShortArray(400)
        var writeIndex = 0
        var samplesSeen = 0L
        var samplesSinceFeature = 0
        val orderedFrame = ShortArray(400)
        val utteranceFeatures = ArrayList<FloatArray>(256)
        var silenceFrames = 0
        try {
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone did not start." }
            while (currentCoroutineContext().isActive) {
                val read = recorder.read(readBuffer, 0, readBuffer.size)
                check(read > 0) { "Microphone read failed ($read)." }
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
                        val feature = VoiceMfcc.extract(orderedFrame).lastOrNull()
                        if (feature != null) {
                            utteranceFeatures += feature
                            silenceFrames = 0
                            if (utteranceFeatures.size >= 600) {
                                detector.detectUtterance(utteranceFeatures)?.let(onMatch)
                                utteranceFeatures.clear()
                            }
                        } else if (utteranceFeatures.isNotEmpty()) {
                            silenceFrames++
                            // 250 ms of low-energy audio closes one phrase segment.
                            if (silenceFrames >= 25) {
                                detector.detectUtterance(utteranceFeatures)?.let(onMatch)
                                utteranceFeatures.clear()
                                silenceFrames = 0
                            }
                        }
                    }
                }
                onLevel(sqrt(energy / read) / 32768.0)
            }
            error("Microphone capture stopped.")
        } finally {
            runCatching { recorder.stop() }
            runCatching { echoCanceler?.release() }
            runCatching { noiseSuppressor?.release() }
            recorder.release()
            detector.reset()
            ring.fill(0)
            orderedFrame.fill(0)
            utteranceFeatures.forEach { it.fill(0f) }
            utteranceFeatures.clear()
            readBuffer.fill(0)
        }
    }
}
