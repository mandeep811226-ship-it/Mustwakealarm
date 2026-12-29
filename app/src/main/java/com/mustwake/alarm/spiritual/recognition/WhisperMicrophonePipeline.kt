package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds one native Whisper model context for the full microphone listening session. */
class WhisperMicrophonePipeline(
    private val context: Context,
    private val native: WhisperNativeBridge = WhisperNativeBridge()
) {
    suspend fun listen(
        modelPath: String,
        languageTag: String,
        onTranscript: (String?) -> Unit,
        onListening: () -> Unit = {}
    ): Nothing = coroutineScope {
        check(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        ) { "Microphone permission is required." }

        val nativeContext = withContext(Dispatchers.Default) {
            native.createContextNative(modelPath)
        }
        check(nativeContext != 0L) { "Whisper model could not be initialized." }

        val queue = Channel<ShortArray>(capacity = 4)
        val capture = launch(Dispatchers.IO) {
            val rate = Pcm16UtteranceSegmenter.SAMPLE_RATE
            val min = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            check(min > 0) { "Microphone configuration unavailable." }
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(min, rate)
            )
            check(record.state == AudioRecord.STATE_INITIALIZED) {
                record.release()
                "Microphone initialization failed."
            }
            val echoCanceler = if (AcousticEchoCanceler.isAvailable()) {
                runCatching { AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } }.getOrNull()
            } else null
            val noiseSuppressor = if (NoiseSuppressor.isAvailable()) {
                runCatching { NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } }.getOrNull()
            } else null
            val segmenter = Pcm16UtteranceSegmenter()
            try {
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    "Microphone did not enter recording state."
                }
                onListening()
                val frame = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)
                var filled = 0
                while (currentCoroutineContext().isActive) {
                    val got = record.read(frame, filled, frame.size - filled)
                    if (got < 0) error("Microphone read failed: $got")
                    if (got == 0) {
                        delay(5)
                        continue
                    }
                    filled += got
                    if (filled == frame.size) {
                        segmenter.acceptFrame(frame)?.let { queue.send(it) }
                        filled = 0
                    }
                }
            } finally {
                segmenter.reset()
                runCatching { record.stop() }
                runCatching { echoCanceler?.release() }
                runCatching { noiseSuppressor?.release() }
                record.release()
                queue.close()
            }
        }

        try {
            for (utterance in queue) {
                val transcript = try {
                    withContext(Dispatchers.Default) {
                        native.transcribeNative(
                            nativeContext, utterance,
                            languageTag.substringBefore('-').ifBlank { "auto" }
                        )
                    }
                } finally {
                    utterance.fill(0)
                }
                onTranscript(transcript)
            }
        } finally {
            capture.cancel()
            queue.cancel()
            withContext(NonCancellable + Dispatchers.Default) {
                native.releaseContextNative(nativeContext)
            }
        }
        error("Microphone capture stopped.")
    }
}
