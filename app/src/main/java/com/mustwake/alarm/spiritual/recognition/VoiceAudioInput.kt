package com.mustwake.alarm.spiritual.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.Closeable
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Shared capture configuration for enrollment and live listening. */
object VoiceAudioInput {
    const val TARGET_SAMPLE_RATE_HZ = 16_000
    private val candidateRates = intArrayOf(48_000, 44_100, 16_000)

    fun createRecorder(context: Context): AudioRecord {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "Microphone permission is not granted."
        }
        val failures = ArrayList<String>()
        candidateRates.forEach { rate ->
            val minimum = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minimum <= 0) {
                failures += rate.toString() + " Hz minimum-buffer error=" + minimum
                return@forEach
            }
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minimum, rate / 5 * 2)
                )
            }.getOrElse {
                failures += rate.toString() + " Hz " + it.javaClass.simpleName + ": " + (it.message ?: "no message")
                return@forEach
            }
            if (recorder.state == AudioRecord.STATE_INITIALIZED &&
                recorder.sampleRate in setOf(16_000, 44_100, 48_000)
            ) {
                return recorder
            }
            failures += rate.toString() + " Hz recorder not initialized or reported unsupported actual rate " + recorder.sampleRate
            runCatching { recorder.release() }
        }
        throw IllegalStateException(
            "Android could not initialize a supported microphone input rate. " + failures.joinToString("; ")
        )
    }

    /**
     * Callers must already hold RECORD_AUDIO; both enrollment and live capture
     * check the runtime permission before constructing/using AudioRecord.
     */
    @SuppressLint("MissingPermission")
    fun describeActiveMicrophones(recorder: AudioRecord): String {
        if (Build.VERSION.SDK_INT < 28) return "active microphone details unavailable on this Android API"
        return runCatching {
            val microphones = recorder.activeMicrophones
            if (microphones.isEmpty()) "Android did not report an active microphone"
            else microphones.joinToString("; ") { microphone ->
                "type=" + microphone.type
            }
        }.getOrElse { "active microphone query unavailable: " + it.javaClass.simpleName }
    }
}

/**
 * Identical effects for enrollment and live capture. AGC is enabled when the
 * device implements it; NS/AEC stay disabled on both paths to avoid asymmetric
 * suppression of quiet speech.
 */
class VoiceAudioEffectsSession private constructor(
    private val agc: AutomaticGainControl?,
    val agcAvailable: Boolean,
    val agcEnabled: Boolean
) : Closeable {
    override fun close() {
        runCatching { agc?.release() }
    }

    companion object {
        fun attach(audioSessionId: Int): VoiceAudioEffectsSession {
            val available = runCatching { AutomaticGainControl.isAvailable() }.getOrDefault(false)
            val effect = if (available) runCatching {
                AutomaticGainControl.create(audioSessionId)
            }.getOrNull() else null
            if (effect != null) runCatching { effect.enabled = true }
            val enabled = runCatching { effect?.enabled == true }.getOrDefault(false)
            return VoiceAudioEffectsSession(effect, available, enabled)
        }
    }
}

/** Streaming windowed-sinc resampler from 48/44.1/16 kHz to the 16 kHz MFCC rate. */
class VoicePcm16kResampler(private val inputSampleRateHz: Int) {
    private val radius = 16
    private val history = ShortArray(64)
    private var totalInputSamples = 0L
    private var nextOutputPosition = 0.0
    private val direct = inputSampleRateHz == VoiceAudioInput.TARGET_SAMPLE_RATE_HZ
    private val step = inputSampleRateHz.toDouble() / VoiceAudioInput.TARGET_SAMPLE_RATE_HZ
    private val cutoff = 0.45 * VoiceAudioInput.TARGET_SAMPLE_RATE_HZ / inputSampleRateHz.coerceAtLeast(1)

    init {
        require(inputSampleRateHz in setOf(16_000, 44_100, 48_000)) {
            "Unsupported microphone sample rate: " + inputSampleRateHz + " Hz"
        }
    }

    fun process(input: ShortArray, length: Int = input.size): ShortArray {
        require(length in 0..input.size)
        if (length == 0) return ShortArray(0)
        if (direct) return input.copyOf(length)

        val output = ShortArray(ceil(length / step).toInt() + 4)
        var outputCount = 0
        for (i in 0 until length) {
            history[(totalInputSamples % history.size).toInt()] = input[i]
            totalInputSamples++
            while (nextOutputPosition + radius < totalInputSamples) {
                val center = floor(nextOutputPosition).toLong()
                val fraction = nextOutputPosition - center
                var weighted = 0.0
                var weightSum = 0.0
                for (tap in -radius..radius) {
                    val absoluteIndex = center + tap
                    if (absoluteIndex < 0L || absoluteIndex >= totalInputSamples) continue
                    val distance = tap - fraction
                    val normalized = distance / radius
                    val window = 0.42 + 0.5 * cos(PI * normalized) + 0.08 * cos(2.0 * PI * normalized)
                    val x = 2.0 * cutoff * distance
                    val sinc = if (kotlin.math.abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)
                    val weight = 2.0 * cutoff * sinc * window
                    weighted += history[(absoluteIndex % history.size).toInt()].toDouble() * weight
                    weightSum += weight
                }
                val value = if (kotlin.math.abs(weightSum) > 1e-9) weighted / weightSum else 0.0
                output[outputCount++] = value.toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                nextOutputPosition += step
            }
        }
        return output.copyOf(outputCount)
    }
}
