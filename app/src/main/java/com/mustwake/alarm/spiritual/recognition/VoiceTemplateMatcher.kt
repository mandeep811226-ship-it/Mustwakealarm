package com.mustwake.alarm.spiritual.recognition

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Offline feature extraction and subsequence-DTW matching for enrolled voice templates.
 *
 * Input is 16 kHz mono PCM16. This class has no Android or microphone dependencies;
 * callers must run it off the UI thread and feed complete frames in capture order.
 * It deliberately returns a score only: callers must calibrate a threshold using
 * positive enrollment samples and negative speech/noise before accepting matches.
 */
object VoiceMfcc {
    const val SAMPLE_RATE = 16_000
    private const val FRAME = 400
    private const val HOP = 160
    private const val FFT_SIZE = 512
    private const val FILTERS = 26
    private const val COEFFICIENTS = 13

    fun extract(pcm16: ShortArray): List<FloatArray> {
        if (pcm16.size < FRAME) return emptyList()
        val frames = ArrayList<FloatArray>()
        val spectrum = DoubleArray(FFT_SIZE / 2 + 1)
        val mel = Array(FILTERS) { DoubleArray(FFT_SIZE / 2 + 1) }
        val lowMel = hzToMel(20.0)
        val highMel = hzToMel(SAMPLE_RATE / 2.0)
        val points = IntArray(FILTERS + 2) { i ->
            val hz = melToHz(lowMel + (highMel - lowMel) * i / (FILTERS + 1))
            (hz * FFT_SIZE / SAMPLE_RATE).toInt().coerceIn(0, FFT_SIZE / 2)
        }
        for (m in 0 until FILTERS) {
            for (k in points[m] until points[m + 1]) {
                val width = (points[m + 1] - points[m]).coerceAtLeast(1)
                mel[m][k] = (k - points[m]).toDouble() / width
            }
            for (k in points[m + 1] until points[m + 2]) {
                val width = (points[m + 2] - points[m + 1]).coerceAtLeast(1)
                mel[m][k] = (points[m + 2] - k).toDouble() / width
            }
        }
        var previous = 0.0
        var offset = 0
        while (offset + FRAME <= pcm16.size) {
            val samples = DoubleArray(FRAME)
            var energy = 0.0
            for (i in 0 until FRAME) {
                val raw = pcm16[offset + i].toDouble() / 32768.0
                val emphasized = raw - 0.97 * previous
                previous = raw
                val windowed = emphasized * (0.54 - 0.46 * cos(2.0 * PI * i / (FRAME - 1)))
                samples[i] = windowed
                energy += windowed * windowed
            }
            if (energy / FRAME > 1e-8) {
                for (k in spectrum.indices) {
                    var re = 0.0
                    var im = 0.0
                    for (i in samples.indices) {
                        val angle = 2.0 * PI * k * i / FFT_SIZE
                        re += samples[i] * cos(angle)
                        im -= samples[i] * kotlin.math.sin(angle)
                    }
                    spectrum[k] = (re * re + im * im) / FFT_SIZE
                }
                val logs = DoubleArray(FILTERS) { m ->
                    var sum = 0.0
                    for (k in spectrum.indices) sum += spectrum[k] * mel[m][k]
                    ln(sum.coerceAtLeast(1e-10))
                }
                val feature = FloatArray(COEFFICIENTS) { c ->
                    var value = 0.0
                    for (m in 0 until FILTERS) value += logs[m] * cos(PI * c * (m + 0.5) / FILTERS)
                    value.toFloat()
                }
                // Per-frame cepstral mean/scale normalization reduces loudness dependence.
                val mean = feature.average().toFloat()
                val variance = feature.map { (it - mean) * (it - mean) }.average().toFloat()
                val scale = sqrt(variance.toDouble()).toFloat().coerceAtLeast(1e-4f)
                for (i in feature.indices) feature[i] = (feature[i] - mean) / scale
                frames += feature
            }
            offset += HOP
        }
        return frames
    }

    private fun hzToMel(hz: Double) = 2595.0 * ln(1.0 + hz / 700.0)
    private fun melToHz(mel: Double) = 700.0 * (exp(mel / 2595.0) - 1.0)
}

/** Normalized subsequence DTW. Lower scores indicate a closer enrolled-template match. */
class SubsequenceDtwMatcher(
    private val templates: List<List<FloatArray>>,
    private val threshold: Double,
    private val maxWarpRatio: Double = 2.5
) {
    init {
        require(templates.isNotEmpty() && templates.all { it.size >= 5 })
        require(threshold > 0.0)
        require(maxWarpRatio >= 1.0)
        require(templates.all { template -> template.all { it.isNotEmpty() && it.all(Float::isFinite) } })
    }

    data class Match(val accepted: Boolean, val score: Double, val templateIndex: Int)

    fun score(stream: List<FloatArray>): Match {
        require(stream.all { it.isNotEmpty() && it.all(Float::isFinite) })
        if (stream.isEmpty()) return Match(false, Double.POSITIVE_INFINITY, -1)
        var best = Double.POSITIVE_INFINITY
        var bestIndex = -1
        templates.forEachIndexed { index, template ->
            val value = subsequenceDistance(template, stream)
            if (value < best) { best = value; bestIndex = index }
        }
        return Match(best <= threshold, best, bestIndex)
    }

    private fun subsequenceDistance(template: List<FloatArray>, stream: List<FloatArray>): Double {
        val n = template.size
        val m = stream.size
        if (m < (n / maxWarpRatio).toInt().coerceAtLeast(1)) return Double.POSITIVE_INFINITY
        var previous = DoubleArray(m + 1) { 0.0 }
        var current = DoubleArray(m + 1) { Double.POSITIVE_INFINITY }
        for (i in 1..n) {
            current[0] = Double.POSITIVE_INFINITY
            for (j in 1..m) {
                val cost = cosineDistance(template[i - 1], stream[j - 1])
                current[j] = cost + minOf(previous[j], current[j - 1], previous[j - 1])
            }
            val swap = previous
            previous = current
            current = swap
            current.fill(Double.POSITIVE_INFINITY)
        }
        var best = Double.POSITIVE_INFINITY
        for (end in 1..m) {
            val startMin = (end - n * maxWarpRatio).toInt().coerceAtLeast(0)
            val startMax = (end - n / maxWarpRatio).toInt().coerceAtLeast(0)
            if (startMax < startMin) continue
            val length = end - startMin
            val normalized = previous[end] / n
            if (length >= n / maxWarpRatio && length <= n * maxWarpRatio && normalized < best) best = normalized
        }
        return best
    }

    private fun cosineDistance(a: FloatArray, b: FloatArray): Double {
        require(a.size == b.size) { "MFCC dimensions must match." }
        var dot = 0.0
        var aa = 0.0
        var bb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            aa += a[i] * a[i]
            bb += b[i] * b[i]
        }
        if (aa < 1e-12 || bb < 1e-12) return 1.0
        return (1.0 - dot / sqrt(aa * bb)).coerceIn(0.0, 2.0)
    }
}
