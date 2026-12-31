package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** Offline Punjabi IndicConformer capture + NeMo CTC decoding. Audio remains in memory only. */
class IndicConformerMicrophonePipeline(private val context: Context) {
    suspend fun listen(
        modelPath: String,
        tokensPath: String,
        onTranscript: (String?) -> Unit,
        onStarted: () -> Unit = {},
        onLevel: (Double) -> Unit = {},
        onStopped: () -> Unit = {}
    ): Nothing = withContext(Dispatchers.IO) {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is required."
        }
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = modelPath),
                tokens = tokensPath,
                numThreads = 2,
                provider = "cpu"
            )
        )
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuffer > 0) { "Android microphone buffer is unavailable ($minBuffer)." }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, SAMPLE_RATE * 2)
        )
        var recognizer: OfflineRecognizer? = null
        val segmenter = Pcm16UtteranceSegmenter(maximumUtteranceMillis = 30_000)
        val frame = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)
        var filled = 0
        try {
            val activeRecognizer = OfflineRecognizer(config = config)
            recognizer = activeRecognizer
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone initialization failed." }
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone did not start." }
            onStarted()
            diagnostic("indicconformer_capture_started", "sample_rate=16000;language=pa")
            while (currentCoroutineContext().isActive) {
                val n = recorder.read(frame, filled, frame.size - filled, AudioRecord.READ_BLOCKING)
                if (n < 0) error("Microphone read failed: $n")
                if (n == 0) continue
                filled += n
                if (filled == frame.size) {
                    var energy = 0.0
                    frame.forEach { val v = it.toDouble() / 32768.0; energy += v * v }
                    onLevel(sqrt(energy / frame.size))
                    val utterance = segmenter.acceptFrame(frame)
                    filled = 0
                    if (utterance != null) {
                        try {
                            val samples = FloatArray(utterance.size) { utterance[it] / 32768.0f }
                            val stream = activeRecognizer.createStream()
                            try {
                                stream.acceptWaveform(samples, SAMPLE_RATE)
                                activeRecognizer.decode(stream)
                                val transcript = activeRecognizer.getResult(stream).text
                                diagnostic("indicconformer_transcription_completed", "present=${transcript.isNotBlank()};length=${transcript.length}")
                                onTranscript(transcript)
                            } finally {
                                stream.release()
                                samples.fill(0f)
                                utterance.fill(0)
                            }
                        } finally {
                            frame.fill(0)
                        }
                    }
                }
            }
        } finally {
            segmenter.reset()
            frame.fill(0)
            runCatching { recorder.stop() }
            recorder.release()
            recognizer?.release()
            onStopped()
            diagnostic("indicconformer_capture_stopped", "audio_buffers_cleared=true")
        }
        error("Microphone capture stopped.")
    }

    private fun diagnostic(event: String, details: String) {
        MustWakeDiagnostics.record(context, category = "SPIRITUAL_RECOGNITION", event = event, details = details)
    }

    companion object { private const val SAMPLE_RATE = 16_000 }
}
