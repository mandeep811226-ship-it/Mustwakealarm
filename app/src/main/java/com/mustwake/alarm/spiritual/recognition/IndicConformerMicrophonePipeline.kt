package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt
import kotlin.math.abs
import java.util.UUID

/** Live microphone metrics for the Test Lab. No audio samples are exposed or persisted. */
data class IndicConformerCaptureMetrics(
    val totalSamples: Long,
    val elapsedMillis: Long,
    val frameRms: Double,
    val peakAmplitude: Int,
    val speechDetected: Boolean,
    val utteranceBufferMillis: Long,
    val noiseFloorRms: Double
)

/** Offline Punjabi IndicConformer capture + NeMo CTC decoding. Audio remains in memory only. */
class IndicConformerMicrophonePipeline(private val context: Context) {
    suspend fun listen(
        modelPath: String,
        tokensPath: String,
        captureContext: String = "unspecified",
        onTranscript: (String?) -> Unit,
        onStarted: () -> Unit = {},
        onLevel: (Double) -> Unit = {},
        onCaptureMetrics: (IndicConformerCaptureMetrics) -> Unit = {},
        onUtteranceCaptured: (Long, Double, Int) -> Unit = { _, _, _ -> },
        onInferenceCompleted: (Long, Long, Int) -> Unit = { _, _, _ -> },
        onStopped: () -> Unit = {}
    ): Nothing = withContext(Dispatchers.IO) {
        val captureSessionId = UUID.randomUUID().toString().take(8)
        val safeCaptureContext = captureContext.replace(Regex("[^A-Za-z0-9_-]"), "").take(24)
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is required."
        }
        val config = createRecognizerConfig(modelPath, tokensPath)
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuffer > 0) { "Android microphone buffer is unavailable ($minBuffer)." }
        // AudioRecord bufferSizeInBytes is measured in BYTES, not samples.
        // Four seconds of buffering protects capture while the offline decoder
        // briefly blocks on a longer utterance (observed inference up to ~2.4 s).
        val recordBufferBytes = maxOf(minBuffer, SAMPLE_RATE * 2 * RECORD_BUFFER_MILLIS / 1_000)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            recordBufferBytes
        )
        var recognizer: OfflineRecognizer? = null
        val segmenter = Pcm16UtteranceSegmenter(
            trailingSilenceMillis = 300,
            maximumUtteranceMillis = 30_000
        )
        // Keep native ASR off the AudioRecord read loop.
        val inferenceQueue = Channel<ShortArray>(capacity = INFERENCE_QUEUE_CAPACITY)
        var droppedInferenceUtterances = 0
        val inferenceWorker = launch(Dispatchers.Default, start = CoroutineStart.LAZY) {
            for (utterance in inferenceQueue) {
                try {
                    val audioDurationMillis = utterance.size.toLong() * 1_000L / SAMPLE_RATE
                    var utteranceEnergy = 0.0
                    var utterancePeak = 0
                    utterance.forEach {
                        val absolute = abs(it.toInt())
                        if (absolute > utterancePeak) utterancePeak = absolute
                        val v = it.toDouble() / 32768.0
                        utteranceEnergy += v * v
                    }
                    val utteranceRms = sqrt(utteranceEnergy / utterance.size)
                    onUtteranceCaptured(audioDurationMillis, utteranceRms, utterancePeak)
                    diagnostic(
                        "indicconformer_utterance_captured",
                        "capture_session_id=$captureSessionId;source=$safeCaptureContext;audio_duration_ms=$audioDurationMillis;rms=${"%.5f".format(java.util.Locale.ROOT, utteranceRms)};peak=$utterancePeak"
                    )
                    val samples = FloatArray(utterance.size) { utterance[it] / 32768.0f }
                    val decoder = recognizer ?: error("Punjabi recognizer is not ready.")
                    val stream = decoder.createStream()
                    try {
                        stream.acceptWaveform(samples, SAMPLE_RATE)
                        val inferenceStartedAt = SystemClock.elapsedRealtime()
                        decoder.decode(stream)
                        val inferenceDurationMillis = SystemClock.elapsedRealtime() - inferenceStartedAt
                        val transcript = decoder.getResult(stream).text
                        onInferenceCompleted(audioDurationMillis, inferenceDurationMillis, transcript.length)
                        diagnostic(
                            "indicconformer_transcription_completed",
                            "capture_session_id=$captureSessionId;source=$safeCaptureContext;present=${transcript.isNotBlank()};length=${transcript.length};audio_duration_ms=$audioDurationMillis;inference_ms=$inferenceDurationMillis"
                        )
                        onTranscript(transcript)
                    } finally {
                        stream.release()
                        samples.fill(0f)
                    }
                } finally {
                    utterance.fill(0)
                }
            }
        }
        val frame = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)
        var filled = 0
        var totalSamples = 0L
        var captureStartedAt = 0L
        var lastMetricsCallbackAt = 0L
        var speechActiveFrames = 0L
        var capturedUtterances = 0
        var maximumFrameRms = 0.0
        var maximumPeakAmplitude = 0
        try {
            val loadStartedAt = SystemClock.elapsedRealtime()
            recognizer = obtainRecognizer(config, modelPath, tokensPath)
            diagnostic(
                "indicconformer_recognizer_ready",
                "source=$safeCaptureContext;initialization_ms=${SystemClock.elapsedRealtime() - loadStartedAt};reused=${recognizerWasReused(modelPath, tokensPath)}"
            )
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone initialization failed." }
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone did not start." }
            captureStartedAt = SystemClock.elapsedRealtime()
            onStarted()
            diagnostic("indicconformer_capture_started", "capture_session_id=$captureSessionId;source=$safeCaptureContext;sample_rate=16000;language=pa;input=VOICE_RECOGNITION;channels=mono;encoding=pcm16;record_buffer_bytes=$recordBufferBytes;record_buffer_ms=$RECORD_BUFFER_MILLIS")
            inferenceWorker.start()
            while (currentCoroutineContext().isActive) {
                val n = recorder.read(frame, filled, frame.size - filled, AudioRecord.READ_BLOCKING)
                if (n < 0) error("Microphone read failed: $n")
                if (n == 0) continue
                filled += n
                if (filled == frame.size) {
                    var energy = 0.0
                    var peakAmplitude = 0
                    frame.forEach {
                        val absolute = abs(it.toInt())
                        if (absolute > peakAmplitude) peakAmplitude = absolute
                        val v = it.toDouble() / 32768.0
                        energy += v * v
                    }
                    val frameRms = sqrt(energy / frame.size)
                    totalSamples += frame.size
                    if (frameRms > maximumFrameRms) maximumFrameRms = frameRms
                    if (peakAmplitude > maximumPeakAmplitude) maximumPeakAmplitude = peakAmplitude
                    onLevel(frameRms)
                    val utterance = segmenter.acceptFrame(frame)
                    if (segmenter.isCollectingSpeech) speechActiveFrames++
                    val nowElapsed = SystemClock.elapsedRealtime()
                    if (nowElapsed - lastMetricsCallbackAt >= METRICS_CALLBACK_INTERVAL_MILLIS) {
                        lastMetricsCallbackAt = nowElapsed
                        onCaptureMetrics(
                            IndicConformerCaptureMetrics(
                                totalSamples = totalSamples,
                                elapsedMillis = nowElapsed - captureStartedAt,
                                frameRms = frameRms,
                                peakAmplitude = peakAmplitude,
                                speechDetected = segmenter.isCollectingSpeech,
                                utteranceBufferMillis = segmenter.bufferedDurationMillis,
                                noiseFloorRms = segmenter.currentNoiseFloorRms
                            )
                        )
                    }
                    filled = 0
                    if (utterance != null) {
                        capturedUtterances++
                        val queued = inferenceQueue.trySend(utterance)
                        if (queued.isFailure) {
                            droppedInferenceUtterances++
                            utterance.fill(0)
                            diagnostic(
                                "indicconformer_inference_queue_full",
                                "capture_session_id=$captureSessionId;source=$safeCaptureContext;dropped=$droppedInferenceUtterances;queue_capacity=$INFERENCE_QUEUE_CAPACITY"
                            )
                        }
                        frame.fill(0)
                    }
                }
            }
        } finally {
            inferenceQueue.close()
            inferenceWorker.cancelAndJoin()
            while (true) {
                val pending = inferenceQueue.tryReceive().getOrNull() ?: break
                pending.fill(0)
            }
            segmenter.reset()
            frame.fill(0)
            runCatching { recorder.stop() }
            recorder.release()
            onStopped()
            val elapsed = if (captureStartedAt > 0L) SystemClock.elapsedRealtime() - captureStartedAt else 0L
            diagnostic(
                "indicconformer_capture_stopped",
                "capture_session_id=$captureSessionId;source=$safeCaptureContext;audio_buffers_cleared=true;total_samples=$totalSamples;capture_duration_ms=$elapsed;speech_active_frames=$speechActiveFrames;utterances_captured=$capturedUtterances;inference_queue_dropped=$droppedInferenceUtterances;max_frame_rms=${"%.5f".format(java.util.Locale.ROOT, maximumFrameRms)};max_peak_amplitude=$maximumPeakAmplitude"
            )
        }
        // Cancellation is the normal way the UI stops this long-running capture loop.
        // Re-throw it as cancellation instead of surfacing a false model-unavailable error.
        currentCoroutineContext().ensureActive()
        error("Microphone capture stopped unexpectedly.")
    }

    private fun diagnostic(event: String, details: String) {
        MustWakeDiagnostics.record(context, category = "SPIRITUAL_RECOGNITION", event = event, details = details)
    }

    companion object {
        @Volatile private var cachedRecognizer: OfflineRecognizer? = null
        @Volatile private var cachedModelPath: String? = null
        @Volatile private var cachedTokensPath: String? = null
        @Volatile private var lastRecognizerWasReused: Boolean = false

        private fun createRecognizerConfig(modelPath: String, tokensPath: String) = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = modelPath),
                tokens = tokensPath,
                numThreads = 2,
                provider = "cpu"
            )
        )

        @Synchronized
        private fun obtainRecognizer(config: OfflineRecognizerConfig, modelPath: String, tokensPath: String): OfflineRecognizer {
            val current = cachedRecognizer
            if (current != null && cachedModelPath == modelPath && cachedTokensPath == tokensPath) {
                lastRecognizerWasReused = true
                return current
            }
            current?.release()
            lastRecognizerWasReused = false
            val created = OfflineRecognizer(config = config)
            cachedRecognizer = created
            cachedModelPath = modelPath
            cachedTokensPath = tokensPath
            return created
        }

        @Synchronized
        private fun recognizerWasReused(modelPath: String, tokensPath: String): Boolean =
            lastRecognizerWasReused && cachedModelPath == modelPath && cachedTokensPath == tokensPath

        suspend fun prepare(context: android.content.Context, modelPath: String, tokensPath: String) = withContext(Dispatchers.IO) {
            val started = SystemClock.elapsedRealtime()
            val config = createRecognizerConfig(modelPath, tokensPath)
            obtainRecognizer(config, modelPath, tokensPath)
            MustWakeDiagnostics.record(
                context,
                category = "SPIRITUAL_RECOGNITION",
                event = "indicconformer_recognizer_prepared",
                details = "initialization_ms=${SystemClock.elapsedRealtime() - started}"
            )
        }

        private const val SAMPLE_RATE = 16_000
        private const val RECORD_BUFFER_MILLIS = 4_000
        private const val INFERENCE_QUEUE_CAPACITY = 4
        private const val METRICS_CALLBACK_INTERVAL_MILLIS = 200L
    }
}
