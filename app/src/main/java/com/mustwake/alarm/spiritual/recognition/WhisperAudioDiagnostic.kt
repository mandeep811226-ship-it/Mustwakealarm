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
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.sqrt

/**
 * Isolated record-to-WAV and WAV-to-Whisper diagnostic path.
 *
 * This deliberately bypasses the live utterance segmenter. It lets Test Lab
 * distinguish microphone/PCM capture failures from streaming segmentation
 * and Whisper inference failures. Audio stays in app-private storage.
 */
class WhisperAudioDiagnostic(private val context: Context) {
    data class Recording(
        val file: File,
        val durationMs: Long,
        val sampleCount: Int,
        val rms: Double,
        val peak: Int,
        val sampleRate: Int = SAMPLE_RATE
    )

    data class Transcription(
        val text: String?,
        val inferenceDurationMs: Long,
        val audioDurationMs: Long,
        val sampleCount: Int
    )

    suspend fun recordToWav(durationMs: Long = DEFAULT_DURATION_MS): Recording =
        withContext(Dispatchers.IO) {
            require(durationMs in 1_000L..30_000L) { "Recording duration must be between 1 and 30 seconds." }
            check(
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            ) { "Microphone permission is required." }

            val sampleCount = (SAMPLE_RATE * durationMs / 1_000L).toInt()
            val pcm = ShortArray(sampleCount)
            val minBufferBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            check(minBufferBytes > 0) { "Microphone configuration unavailable (min buffer=$minBufferBytes)." }

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBufferBytes, SAMPLE_RATE * 2)
            )
            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Microphone initialization failed." }
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
                }
                if (NoiseSuppressor.isAvailable()) {
                    ns = runCatching { NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull()
                }
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    "Microphone did not enter recording state."
                }

                val chunk = ShortArray(3_200)
                var offset = 0
                while (offset < pcm.size) {
                    val requested = minOf(chunk.size, pcm.size - offset)
                    val count = recorder.read(chunk, 0, requested, AudioRecord.READ_BLOCKING)
                    check(count > 0) { "Microphone read failed: $count" }
                    chunk.copyInto(pcm, destinationOffset = offset, startIndex = 0, endIndex = count)
                    offset += count
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                recorder.release()
            }

            var sumSquares = 0.0
            var peak = 0
            pcm.forEach { value ->
                val sample = value.toInt()
                val magnitude = kotlin.math.abs(sample)
                if (magnitude > peak) peak = magnitude
                val normalized = sample.toDouble() / Short.MAX_VALUE.toDouble()
                sumSquares += normalized * normalized
            }
            val rms = sqrt(sumSquares / pcm.size)
            val directory = File(context.filesDir, "test-lab/audio").apply { check(mkdirs() || isDirectory) }
            val output = File(directory, "latest-recording.wav")
            writeWav(output, pcm)

            Recording(
                file = output,
                durationMs = pcm.size * 1_000L / SAMPLE_RATE,
                sampleCount = pcm.size,
                rms = rms,
                peak = peak
            )
        }

    suspend fun transcribeWav(
        file: File,
        modelPath: String,
        languageTag: String
    ): Transcription = withContext(Dispatchers.IO) {
        val pcm = readAndValidateWav(file)
        val whisperLanguage = WhisperLanguageTag.toWhisperCode(languageTag)
        val bridge = WhisperNativeBridge()
        val nativeContext = withContext(Dispatchers.Default) {
            bridge.createContextNative(modelPath)
        }
        check(nativeContext != 0L) { "Whisper model could not be initialized." }
        val startedAt = android.os.SystemClock.elapsedRealtime()
        try {
            val text = withContext(Dispatchers.Default) {
                bridge.transcribeNative(
                    nativeContext,
                    pcm,
                    whisperLanguage
                )
            }
            Transcription(
                text = text,
                inferenceDurationMs = android.os.SystemClock.elapsedRealtime() - startedAt,
                audioDurationMs = pcm.size * 1_000L / SAMPLE_RATE,
                sampleCount = pcm.size
            )
        } finally {
            pcm.fill(0)
            withContext(Dispatchers.Default) {
                bridge.releaseContextNative(nativeContext)
            }
        }
    }

    private fun writeWav(file: File, pcm: ShortArray) {
        val dataBytes = pcm.size * BYTES_PER_SAMPLE
        RandomAccessFile(file, "rw").use { output ->
            output.setLength(0L)
            output.writeBytes("RIFF")
            output.writeIntLE(36 + dataBytes)
            output.writeBytes("WAVE")
            output.writeBytes("fmt ")
            output.writeIntLE(16)
            output.writeShortLE(1)
            output.writeShortLE(CHANNELS)
            output.writeIntLE(SAMPLE_RATE)
            output.writeIntLE(SAMPLE_RATE * CHANNELS * BYTES_PER_SAMPLE)
            output.writeShortLE(CHANNELS * BYTES_PER_SAMPLE)
            output.writeShortLE(BITS_PER_SAMPLE)
            output.writeBytes("data")
            output.writeIntLE(dataBytes)
            pcm.forEach { output.writeShortLE(it.toInt()) }
            output.fd.sync()
        }
    }

    private fun readAndValidateWav(file: File): ShortArray {
        require(file.isFile && file.length() >= WAV_HEADER_BYTES) { "Recording WAV is missing or too small." }
        RandomAccessFile(file, "r").use { input ->
            val riff = ByteArray(4).also(input::readFully).decodeToString()
            val riffSize = input.readIntLE()
            val wave = ByteArray(4).also(input::readFully).decodeToString()
            val fmt = ByteArray(4).also(input::readFully).decodeToString()
            val fmtSize = input.readIntLE()
            val audioFormat = input.readUnsignedShortLE()
            val channels = input.readUnsignedShortLE()
            val sampleRate = input.readIntLE()
            val byteRate = input.readIntLE()
            val blockAlign = input.readUnsignedShortLE()
            val bitsPerSample = input.readUnsignedShortLE()
            val dataTag = ByteArray(4).also(input::readFully).decodeToString()
            val dataSize = input.readIntLE()

            require(riff == "RIFF" && wave == "WAVE" && fmt == "fmt " && dataTag == "data") {
                "Invalid WAV header."
            }
            require(fmtSize == 16 && audioFormat == 1) { "WAV must contain uncompressed PCM audio." }
            require(channels == CHANNELS && sampleRate == SAMPLE_RATE && bitsPerSample == BITS_PER_SAMPLE) {
                "WAV format mismatch: expected 16 kHz mono PCM16."
            }
            require(byteRate == SAMPLE_RATE * CHANNELS * BYTES_PER_SAMPLE && blockAlign == CHANNELS * BYTES_PER_SAMPLE) {
                "WAV byte-rate or block alignment is invalid."
            }
            require(dataSize > 0 && dataSize % 2 == 0 && file.length() == (WAV_HEADER_BYTES + dataSize).toLong()) {
                "WAV audio data is empty, truncated, or malformed."
            }
            require(riffSize == 36 + dataSize) { "WAV RIFF length does not match audio data." }

            val pcm = ShortArray(dataSize / BYTES_PER_SAMPLE)
            pcm.indices.forEach { pcm[it] = input.readShortLE().toShort() }
            return pcm
        }
    }

    private fun RandomAccessFile.writeIntLE(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }

    private fun RandomAccessFile.writeShortLE(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }

    private fun RandomAccessFile.readIntLE(): Int {
        val b0 = read()
        val b1 = read()
        val b2 = read()
        val b3 = read()
        require(b3 >= 0) { "Unexpected end of WAV header." }
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private fun RandomAccessFile.readUnsignedShortLE(): Int {
        val b0 = read()
        val b1 = read()
        require(b1 >= 0) { "Unexpected end of WAV header." }
        return b0 or (b1 shl 8)
    }

    private fun RandomAccessFile.readShortLE(): Int {
        val low = read()
        val high = read()
        require(high >= 0) { "Unexpected end of WAV audio." }
        return (low or (high shl 8)).let { if (it and 0x8000 != 0) it - 0x10000 else it }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        const val BITS_PER_SAMPLE = 16
        const val BYTES_PER_SAMPLE = 2
        const val WAV_HEADER_BYTES = 44
        const val DEFAULT_DURATION_MS = 10_000L
    }
}
