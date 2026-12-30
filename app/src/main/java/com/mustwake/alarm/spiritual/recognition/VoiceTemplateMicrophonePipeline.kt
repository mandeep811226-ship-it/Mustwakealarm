package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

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
        val readBuffer = ShortArray(320)
        val frame = ShortArray(400)
        var frameFill = 0
        val hop = ShortArray(160)
        var hopFill = 0
        try {
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone did not start." }
            while (currentCoroutineContext().isActive) {
                val read = recorder.read(readBuffer, 0, readBuffer.size)
                check(read > 0) { "Microphone read failed ($read)." }
                var energy = 0.0
                var peak = 0
                for (i in 0 until read) {
                    val sample = readBuffer[i]
                    energy += sample.toDouble() * sample
                    peak = maxOf(peak, kotlin.math.abs(sample.toInt()))
                    if (frameFill < frame.size) {
                        frame[frameFill++] = sample
                        if (frameFill == frame.size) {
                            val feature = VoiceMfcc.extract(frame).lastOrNull()
                            if (feature != null) detector.accept(feature)?.let(onMatch)
                        }
                    } else {
                        hop[hopFill++] = sample
                        if (hopFill == hop.size) {
                            frame.copyInto(frame, 0, 160, 400)
                            hop.copyInto(frame, 240)
                            hopFill = 0
                            val feature = VoiceMfcc.extract(frame).lastOrNull()
                            if (feature != null) detector.accept(feature)?.let(onMatch)
                        }
                    }
                }
                onLevel(kotlin.math.sqrt(energy / read) / 32768.0)
            }
            error("Microphone capture stopped.")
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            detector.reset()
            frame.fill(0)
            hop.fill(0)
            readBuffer.fill(0)
        }
    }
}
