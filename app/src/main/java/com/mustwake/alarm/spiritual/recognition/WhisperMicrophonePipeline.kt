package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import java.io.File
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlin.math.sqrt
import java.util.concurrent.atomic.AtomicInteger

/** Holds one native Whisper model context for the full microphone listening session. */
class WhisperMicrophonePipeline(
    private val context: Context,
    private val native: WhisperNativeBridge = WhisperNativeBridge()
) {
    private fun diagnostic(level: String = "INFO", event: String, details: String = "") {
        MustWakeDiagnostics.record(
            context = context.applicationContext,
            level = level,
            category = "simran_audio_capture",
            event = event,
            details = details
        )
    }

    suspend fun listen(
        modelPath: String?,
        languageTag: String,
        onTranscript: (String?) -> Unit,
        onListening: () -> Unit = {},
        onRecognitionState: (String) -> Unit = {},
        onAudioLevel: (rms: Double, peak: Int, voicedFrames: Int, totalFrames: Int) -> Unit = { _, _, _, _ -> },
        cloudTranscriber: (suspend (ShortArray) -> String?)? = null
    ): Nothing = coroutineScope {
        val whisperLanguage = WhisperLanguageTag.toWhisperCode(languageTag)
        diagnostic("INFO", "whisper_language_validated", "language=$whisperLanguage")
        val permissionGranted =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        diagnostic("INFO", "permission_checked", "granted=$permissionGranted")
        check(permissionGranted) { "Microphone permission is required." }

        var nativeContext = 0L
        suspend fun ensureWhisperContext(): Long {
            if (nativeContext != 0L) return nativeContext
            val path = modelPath ?: error("Whisper model is not downloaded. Groq transcription failed and offline fallback is unavailable.")
            val modelFile = File(path)
            check(modelFile.isFile && modelFile.canRead()) {
                diagnostic("ERROR", "whisper_model_file_unavailable", "exists=${modelFile.exists()};is_file=${modelFile.isFile};readable=${modelFile.canRead()}")
                "Whisper model is missing or unreadable. Download it to enable offline fallback."
            }
            check(modelFile.length() in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
                diagnostic("ERROR", "whisper_model_file_size_invalid", "size_bytes=${modelFile.length()}")
                "Whisper model file has an invalid size. Download the model again."
            }
            diagnostic("INFO", "whisper_model_file_validated", "size_bytes=${modelFile.length()}")
            nativeContext = withContext(Dispatchers.Default) { native.createContextNative(modelFile.absolutePath) }
            check(nativeContext != 0L) {
                diagnostic("ERROR", "whisper_context_initialization_failed")
                "Whisper model could not be initialized."
            }
            diagnostic("INFO", "whisper_context_initialized")
            return nativeContext
        }

        val queue = Channel<ShortArray>(capacity = Channel.UNLIMITED)
        val pendingUtterances = AtomicInteger(0)
        val maxPendingUtterances = 8
        val capture = launch(Dispatchers.IO) {
            var record: AudioRecord? = null
            var echoCanceler: AcousticEchoCanceler? = null
            var noiseSuppressor: NoiseSuppressor? = null
            // Keep live chunks short. Long 30-second chunks let Whisper hallucinate/repeat
            // words across many separate utterances and make exact phrase validation fail.
            // 2.5 seconds accommodates a short phrase and a few rapid repetitions.
            val segmenter = Pcm16UtteranceSegmenter(maximumUtteranceMillis = 2_500)
            try {
                val rate = Pcm16UtteranceSegmenter.SAMPLE_RATE
                val channelConfig = AudioFormat.CHANNEL_IN_MONO
                val encoding = AudioFormat.ENCODING_PCM_16BIT
                val minBufferBytes = AudioRecord.getMinBufferSize(rate, channelConfig, encoding)
                diagnostic(
                    "INFO",
                    "audio_record_configuration",
                    "source=VOICE_RECOGNITION;sample_rate=$rate;channels=1;encoding=PCM_16BIT;min_buffer_bytes=$minBufferBytes"
                )
                check(minBufferBytes > 0) {
                    diagnostic("ERROR", "audio_record_min_buffer_invalid", "result=$minBufferBytes")
                    "Microphone configuration unavailable (min buffer=$minBufferBytes)."
                }

                val bufferBytes = maxOf(minBufferBytes, rate * 2)
                val audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    rate,
                    channelConfig,
                    encoding,
                    bufferBytes
                )
                record = audioRecord
                diagnostic(
                    "INFO",
                    "audio_record_created",
                    "state=${audioRecord.state};session_id=${audioRecord.audioSessionId};buffer_bytes=$bufferBytes"
                )
                check(audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                    diagnostic("ERROR", "audio_record_initialization_failed", "state=${audioRecord.state}")
                    "Microphone initialization failed."
                }

                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = runCatching {
                        AcousticEchoCanceler.create(audioRecord.audioSessionId)?.apply { enabled = true }
                    }.onFailure {
                        diagnostic("WARN", "echo_canceler_setup_failed", "error=${it.javaClass.simpleName}")
                    }.getOrNull()
                }
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = runCatching {
                        NoiseSuppressor.create(audioRecord.audioSessionId)?.apply { enabled = true }
                    }.onFailure {
                        diagnostic("WARN", "noise_suppressor_setup_failed", "error=${it.javaClass.simpleName}")
                    }.getOrNull()
                }
                diagnostic(
                    "INFO",
                    "audio_effects_configured",
                    "aec_available=${AcousticEchoCanceler.isAvailable()};aec_enabled=${echoCanceler?.enabled == true};ns_available=${NoiseSuppressor.isAvailable()};ns_enabled=${noiseSuppressor?.enabled == true}"
                )

                audioRecord.startRecording()
                diagnostic(
                    "INFO",
                    "audio_record_start_called",
                    "recording_state=${audioRecord.recordingState}"
                )
                check(audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    "Microphone did not enter recording state."
                }
                val routedDevice = audioRecord.routedDevice
                diagnostic(
                    "INFO",
                    "audio_capture_route",
                    "device_type=${routedDevice?.type ?: -1};device_name=${routedDevice?.productName?.toString()?.take(48) ?: "unknown"};sample_rate=$rate;channels=1;encoding=PCM16"
                )
                onListening()
                diagnostic("INFO", "audio_capture_started")

                val frame = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)
                var filled = 0
                var totalSamples = 0L
                var completedFrames = 0L
                var zeroReads = 0L
                var sumSquares = 0.0
                var peak = 0
                var samplesSinceReport = 0L
                var framesSinceReport = 0L
                var voicedFramesSinceReport = 0L
                var maxFrameRmsSinceReport = 0.0
                var lastReportAt = SystemClock.elapsedRealtime()

                while (currentCoroutineContext().isActive) {
                    val got = audioRecord.read(frame, filled, frame.size - filled)
                    if (got < 0) {
                        diagnostic(
                            "ERROR",
                            "audio_record_read_error",
                            "code=$got;total_samples=$totalSamples;completed_frames=$completedFrames"
                        )
                        error("Microphone read failed: $got")
                    }
                    if (got == 0) {
                        zeroReads++
                        delay(5)
                        continue
                    }

                    for (index in filled until filled + got) {
                        val sample = frame[index].toInt()
                        val magnitude = kotlin.math.abs(sample)
                        if (magnitude > peak) peak = magnitude
                        sumSquares += sample.toDouble() * sample.toDouble()
                    }
                    filled += got
                    totalSamples += got
                    samplesSinceReport += got

                    if (filled == frame.size) {
                        completedFrames++
                        var frameEnergy = 0.0
                        for (sample in frame) {
                            val normalized = sample.toDouble() / Short.MAX_VALUE.toDouble()
                            frameEnergy += normalized * normalized
                        }
                        val frameRms = sqrt(frameEnergy / frame.size)
                        framesSinceReport++
                        if (frameRms >= Pcm16UtteranceSegmenter.DEFAULT_RMS_THRESHOLD) voicedFramesSinceReport++
                        if (frameRms > maxFrameRmsSinceReport) maxFrameRmsSinceReport = frameRms
                        val utterance = segmenter.acceptFrame(frame)
                        if (utterance != null) {
                            diagnostic("INFO", "utterance_emitted", "samples=${utterance.size};duration_ms=${utterance.size * 1000L / rate}")
                            onRecognitionState("Speech captured · waiting for offline transcription")
                            run {
                                val pending = pendingUtterances.incrementAndGet()
                                if (pending <= maxPendingUtterances && queue.trySend(utterance).isSuccess) {
                                    diagnostic("INFO", "utterance_queued", "pending=$pending")
                                } else {
                                    pendingUtterances.decrementAndGet()
                                    utterance.fill(0)
                                    diagnostic("WARN", "utterance_queue_overflow", "limit=$maxPendingUtterances")
                                }
                            }
                        }
                        filled = 0
                    }

                    val now = SystemClock.elapsedRealtime()
                    if (now - lastReportAt >= 2_000L) {
                        val rms = if (samplesSinceReport > 0) {
                            sqrt(sumSquares / samplesSinceReport)
                        } else 0.0
                        onAudioLevel(rms, peak, voicedFramesSinceReport.toInt(), framesSinceReport.toInt())
                        diagnostic(
                            "INFO",
                            "audio_capture_level",
                            "interval_ms=${now - lastReportAt};samples=$samplesSinceReport;total_samples=$totalSamples;frames=$completedFrames;window_frames=$framesSinceReport;voiced_frames=$voicedFramesSinceReport;absolute_vad_floor_normalized=${Pcm16UtteranceSegmenter.DEFAULT_RMS_THRESHOLD};absolute_vad_floor_pcm16_approx=${(Pcm16UtteranceSegmenter.DEFAULT_RMS_THRESHOLD * Short.MAX_VALUE).toInt()};adaptive_noise_multiplier=2.0;max_frame_rms=${"%.4f".format(java.util.Locale.ROOT, maxFrameRmsSinceReport)};zero_reads=$zeroReads;rms=${"%.1f".format(java.util.Locale.ROOT, rms)};peak=$peak;recording_state=${audioRecord.recordingState}"
                        )
                        sumSquares = 0.0
                        peak = 0
                        samplesSinceReport = 0
                        framesSinceReport = 0
                        voicedFramesSinceReport = 0
                        maxFrameRmsSinceReport = 0.0
                        zeroReads = 0
                        lastReportAt = now
                    }
                }
            } catch (error: Throwable) {
                diagnostic(
                    "ERROR",
                    "audio_capture_failed",
                    "type=${error.javaClass.simpleName};message=${error.message ?: "none"}"
                )
                throw error
            } finally {
                val finalUtterance = segmenter.finishPending()
                if (finalUtterance != null) {
                    val pending = pendingUtterances.incrementAndGet()
                    if (pending <= maxPendingUtterances && queue.trySend(finalUtterance).isSuccess) {
                        diagnostic("INFO", "pending_utterance_flushed_on_capture_stop", "samples=${finalUtterance.size};pending=$pending")
                    } else {
                        pendingUtterances.decrementAndGet()
                        finalUtterance.fill(0)
                        diagnostic("WARN", "pending_utterance_flush_rejected", "limit=$maxPendingUtterances")
                    }
                }
                segmenter.reset()
                runCatching { record?.stop() }
                runCatching { echoCanceler?.release() }
                runCatching { noiseSuppressor?.release() }
                runCatching { record?.release() }
                diagnostic("INFO", "audio_capture_resources_released")
                queue.close()
            }
        }

        suspend fun transcribeAndDeliver(utterance: ShortArray) {
            try {
                val startedAt = SystemClock.elapsedRealtime()
                var transcript: String? = null
                var provider = "Whisper"
                if (cloudTranscriber != null) {
                    try {
                        onRecognitionState("Groq: sending captured audio securely for transcription…")
                        diagnostic("INFO", "groq_transcription_started", "samples=${utterance.size};duration_ms=${utterance.size * 1000L / Pcm16UtteranceSegmenter.SAMPLE_RATE}")
                        transcript = cloudTranscriber(utterance)
                        if (!transcript.isNullOrBlank()) {
                            provider = "Groq"
                            diagnostic("INFO", "groq_transcription_completed", "transcript_present=true;transcript_length=${transcript.length};duration_ms=${SystemClock.elapsedRealtime() - startedAt}")
                            onRecognitionState("Transcribed by Groq · validating exact phrase…")
                        } else {
                            diagnostic("WARN", "groq_transcription_empty", "fallback=Whisper")
                            onRecognitionState("Groq returned no text · falling back to offline Whisper…")
                        }
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        diagnostic("WARN", "groq_transcription_failed", "type=${error.javaClass.simpleName};fallback=Whisper")
                        onRecognitionState("Groq failed (${error.message ?: error.javaClass.simpleName}) · falling back to offline Whisper…")
                    }
                } else {
                    onRecognitionState("Groq not configured · using offline Whisper…")
                    diagnostic("INFO", "groq_not_configured", "fallback=Whisper")
                }
                if (transcript.isNullOrBlank()) {
                    onRecognitionState("Whisper: transcribing on this device…")
                    diagnostic("INFO", "whisper_transcription_started", "fallback_after_groq=${cloudTranscriber != null}")
                    val (whisperText, metrics) = withContext(NonCancellable + Dispatchers.Default) {
                        val text = native.transcribeNative(ensureWhisperContext(), utterance, whisperLanguage)
                        text to native.getLastMetricsNative(nativeContext)
                    }
                    transcript = whisperText
                    provider = "Whisper"
                    diagnostic("INFO", "whisper_transcription_completed", "duration_ms=${SystemClock.elapsedRealtime() - startedAt};transcript_present=${!whisperText.isNullOrBlank()};transcript_length=${whisperText?.length ?: 0};segments=${metrics?.getOrNull(0)?.toInt() ?: -1};mean_no_speech_prob=${metrics?.getOrNull(1) ?: -1f};mean_token_prob=${metrics?.getOrNull(2) ?: -1f};min_token_prob=${metrics?.getOrNull(3) ?: -1f};encode_ms=${metrics?.getOrNull(4) ?: -1f};decode_ms=${metrics?.getOrNull(5) ?: -1f};sample_ms=${metrics?.getOrNull(6) ?: -1f}")
                }
                withContext(NonCancellable) {
                    onRecognitionState("Transcribed by $provider · checking the complete phrase")
                    onTranscript(transcript)
                }
            } catch (error: Throwable) {
                diagnostic("ERROR", "whisper_transcription_failed", "type=${error.javaClass.simpleName};message=${error.message ?: "none"}")
                throw error
            } finally {
                utterance.fill(0)
            }
        }

        try {
            for (utterance in queue) {
                pendingUtterances.decrementAndGet()
                transcribeAndDeliver(utterance)
            }
        } finally {
            // Cancellation stops microphone capture first; accepted audio is drained
            // before the native context is released.
            withContext(NonCancellable) {
                capture.cancelAndJoin()
                while (true) {
                    val next = queue.tryReceive().getOrNull() ?: break
                    pendingUtterances.decrementAndGet()
                    try {
                        transcribeAndDeliver(next)
                    } catch (error: Throwable) {
                        diagnostic("ERROR", "queued_transcription_drain_failed", "type=${error.javaClass.simpleName}")
                    }
                }
                queue.cancel()
                withContext(Dispatchers.Default) {
                    if (nativeContext != 0L) native.releaseContextNative(nativeContext)
                }
                diagnostic("INFO", "whisper_context_released")
            }
        }
        error("Microphone capture stopped.")
    }
    companion object {
        private const val MIN_MODEL_BYTES = 1L * 1024L * 1024L
        private const val MAX_MODEL_BYTES = 96L * 1024L * 1024L
    }
}
