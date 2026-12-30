package com.mustwake.alarm.spiritual.recognition

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 16 kHz mono PCM16 -> 13-dimensional log-mel cepstra.
 * Window, mel bank, DCT and FFT twiddles are cached; each frame uses an O(N log N)
 * radix-2 FFT instead of the previous O(N^2) direct DFT.
 */
object VoiceMfcc {
    const val SAMPLE_RATE = 16_000
    private const val FRAME = 400
    private const val HOP = 160
    private const val FFT_SIZE = 512
    private const val FILTERS = 26
    private const val COEFFICIENTS = 13
    private val window = DoubleArray(FRAME) { i -> 0.54 - 0.46 * cos(2.0 * PI * i / (FRAME - 1)) }
    private val melBank: Array<DoubleArray> = run {
        val bank = Array(FILTERS) { DoubleArray(FFT_SIZE / 2 + 1) }
        val low = hzToMel(20.0)
        val high = hzToMel(SAMPLE_RATE / 2.0)
        val points = IntArray(FILTERS + 2) { i ->
            (melToHz(low + (high - low) * i / (FILTERS + 1)) * FFT_SIZE / SAMPLE_RATE)
                .toInt().coerceIn(0, FFT_SIZE / 2)
        }
        for (m in 0 until FILTERS) {
            for (k in points[m] until points[m + 1]) {
                bank[m][k] = (k - points[m]).toDouble() / (points[m + 1] - points[m]).coerceAtLeast(1)
            }
            for (k in points[m + 1] until points[m + 2]) {
                bank[m][k] = (points[m + 2] - k).toDouble() / (points[m + 2] - points[m + 1]).coerceAtLeast(1)
            }
        }
        bank
    }
    private val dct = Array(COEFFICIENTS) { c ->
        DoubleArray(FILTERS) { m -> cos(PI * c * (m + 0.5) / FILTERS) }
    }
    private val bitReverse = IntArray(FFT_SIZE) { i ->
        Integer.reverse(i) ushr (32 - Integer.numberOfTrailingZeros(FFT_SIZE))
    }
    private val twiddleReal = DoubleArray(FFT_SIZE / 2) { k -> cos(2.0 * PI * k / FFT_SIZE) }
    private val twiddleImag = DoubleArray(FFT_SIZE / 2) { k -> -sin(2.0 * PI * k / FFT_SIZE) }

    fun extract(pcm16: ShortArray, precedingPcmSample: Short = 0): List<FloatArray> {
        if (pcm16.size < FRAME) return emptyList()
        val output = ArrayList<FloatArray>((pcm16.size - FRAME) / HOP + 1)
        val re = DoubleArray(FFT_SIZE)
        val im = DoubleArray(FFT_SIZE)
        val spectrum = DoubleArray(FFT_SIZE / 2 + 1)
        var offset = 0
        while (offset + FRAME <= pcm16.size) {
            // FFT mutates every bin. Clear all bins on every overlapping frame so
            // the 112 zero-padding bins never retain transformed values from a
            // previous frame.
            re.fill(0.0)
            im.fill(0.0)
            // Frames overlap by 240 samples. Use the true preceding PCM sample,
            // not the final sample of the previous overlapping frame.
            var previousRaw = if (offset > 0) pcm16[offset - 1].toDouble() / 32768.0 else precedingPcmSample.toDouble() / 32768.0
            var energy = 0.0
            for (i in 0 until FRAME) {
                val raw = pcm16[offset + i].toDouble() / 32768.0
                val emphasized = (raw - 0.97 * previousRaw) * window[i]
                previousRaw = raw
                re[i] = emphasized
                im[i] = 0.0
                energy += emphasized * emphasized
            }
            if (energy / FRAME > 1e-6) {
                fft(re, im)
                for (k in spectrum.indices) spectrum[k] = (re[k] * re[k] + im[k] * im[k]) / FFT_SIZE
                val logs = DoubleArray(FILTERS) { m ->
                    var sum = 0.0
                    for (k in spectrum.indices) sum += spectrum[k] * melBank[m][k]
                    ln(sum.coerceAtLeast(1e-10))
                }
                val feature = FloatArray(COEFFICIENTS) { c ->
                    var value = 0.0
                    for (m in 0 until FILTERS) value += logs[m] * dct[c][m]
                    value.toFloat()
                }
                val mean = feature.average().toFloat()
                var variance = 0.0
                for (v in feature) variance += (v - mean) * (v - mean)
                val scale = sqrt(variance / feature.size).toFloat().coerceAtLeast(1e-4f)
                for (i in feature.indices) feature[i] = (feature[i] - mean) / scale
                output += feature
            }
            offset += HOP
        }
        return output
    }

    /** Returns null only when every extracted MFCC frame is structurally and numerically valid. */
    fun validateFeatures(features: List<FloatArray>, minimumFrames: Int = 8): String? {
        if (features.size < minimumFrames) {
            return "Only " + features.size + " feature frames were extracted; at least " + minimumFrames + " are required."
        }
        features.forEachIndexed { frameIndex, frame ->
            if (frame.size != COEFFICIENTS) {
                return "Frame " + (frameIndex + 1) + " has " + frame.size + " coefficients; expected " + COEFFICIENTS + "."
            }
            val invalidCoefficient = frame.indexOfFirst { !it.isFinite() }
            if (invalidCoefficient >= 0) {
                return "Frame " + (frameIndex + 1) + ", coefficient " + (invalidCoefficient + 1) + " is not finite."
            }
        }
        return null
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        for (i in 0 until FFT_SIZE) {
            val j = bitReverse[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var size = 2
        while (size <= FFT_SIZE) {
            val half = size / 2
            val stride = FFT_SIZE / size
            var base = 0
            while (base < FFT_SIZE) {
                for (j in 0 until half) {
                    val tw = j * stride
                    val wr = twiddleReal[tw]
                    val wi = twiddleImag[tw]
                    val odd = base + j + half
                    val even = base + j
                    val tr = wr * re[odd] - wi * im[odd]
                    val ti = wr * im[odd] + wi * re[odd]
                    re[odd] = re[even] - tr
                    im[odd] = im[even] - ti
                    re[even] += tr
                    im[even] += ti
                }
                base += size
            }
            size = size shl 1
        }
    }

    private fun hzToMel(hz: Double) = 2595.0 * ln(1.0 + hz / 700.0)
    private fun melToHz(mel: Double) = 700.0 * (exp(mel / 2595.0) - 1.0)
}

/**
 * Subsequence DTW with explicit path-length bounds and restricted slope transitions.
 * A candidate cannot stretch one frame across an arbitrarily long stream or compress
 * an entire phrase into a tiny region. Scores are mean cosine distance per path step.
 */
class SubsequenceDtwMatcher(
    private val templates: List<List<FloatArray>>,
    private val threshold: Double,
    private val maxWarpRatio: Double = DEFAULT_MAX_WARP_RATIO,
    private val minimumTemplateCoverage: Double = DEFAULT_MIN_TEMPLATE_COVERAGE
) {
    companion object {
        const val DEFAULT_MAX_WARP_RATIO = 1.8
        const val DEFAULT_MIN_TEMPLATE_COVERAGE = 0.50
    }

    data class Match(
        val accepted: Boolean,
        val score: Double,
        val templateIndex: Int,
        val templateCoverage: Double = 1.0,
        val supportingTemplates: Int = 0,
        val streamStartFrame: Int = -1,
        val streamEndFrameExclusive: Int = -1
    )

    private data class WindowDistance(
        val score: Double,
        val startFrame: Int,
        val endFrameExclusive: Int
    )

    private data class CandidateWindow(
        val originalTemplateIndex: Int,
        val frames: List<FloatArray>,
        val coverage: Double
    )

    init {
        require(templates.isNotEmpty() && templates.all { it.size >= 8 }) {
            "DTW needs at least one template with 8 or more feature frames."
        }
        require(threshold > 0.0 && threshold.isFinite()) {
            "DTW threshold must be finite and greater than zero."
        }
        require(maxWarpRatio in 1.0..3.0) {
            "DTW duration tolerance must be between 1x and 3x."
        }
        require(minimumTemplateCoverage in 0.50..1.0) {
            "Partial phrase coverage must be between 50% and 100%."
        }
        require(templates.all { t ->
            t.all { it.size == t.first().size && it.isNotEmpty() && it.all(Float::isFinite) }
        }) { "DTW template frames contain inconsistent dimensions or non-finite values." }
        require(templates.map { it.first().size }.distinct().size == 1) {
            "Template feature dimensions must match."
        }
    }

    private val candidateWindows: List<CandidateWindow> =
        templates.flatMapIndexed { templateIndex, template ->
            buildCandidateWindows(template, templateIndex)
        }

    /**
     * Match against full templates and continuous 50%, 75%, and 100% windows.
     * Partial windows tolerate a clipped/unclear start or ending, while a
     * cross-sample quorum prevents one accidental fragment match from counting.
     */
    fun score(stream: List<FloatArray>): Match {
        require(stream.all {
            it.size == templates.first().first().size && it.all(Float::isFinite)
        }) { "DTW input frames contain invalid dimensions or non-finite values." }
        if (stream.isEmpty()) return Match(false, Double.POSITIVE_INFINITY, -1, 0.0, 0)

        val bestByTemplate = arrayOfNulls<WindowDistance>(templates.size)
        val coverageByTemplate = DoubleArray(templates.size)
        candidateWindows
            .filter { it.coverage + 1e-9 >= minimumTemplateCoverage }
            .forEach { candidate ->
                val value = constrainedSubsequenceDistance(candidate.frames, stream)
                val index = candidate.originalTemplateIndex
                if (bestByTemplate[index] == null || value.score < bestByTemplate[index]!!.score) {
                    bestByTemplate[index] = value
                    coverageByTemplate[index] = candidate.coverage
                }
            }

        val ranked = bestByTemplate.indices
            .filter { bestByTemplate[it] != null }
            .sortedBy { bestByTemplate[it]!!.score }
        // A simple majority of independent enrollment samples must support a
        // phrase. A 25% quorum lets one or two accidental alignments win.
        val quorum = kotlin.math.ceil(templates.size * 0.50).toInt()
            .coerceAtLeast(1).coerceAtMost(templates.size)
        val supporting = ranked.take(quorum)
        val score = supporting.maxOfOrNull { bestByTemplate[it]!!.score } ?: Double.POSITIVE_INFINITY
        val bestIndex = supporting.firstOrNull() ?: -1
        val supportingCount = bestByTemplate.count { it != null && it.score <= threshold }
        val coverage = if (bestIndex >= 0) coverageByTemplate[bestIndex] else 0.0
        val starts = supporting.map { bestByTemplate[it]!!.startFrame }.sorted()
        val ends = supporting.map { bestByTemplate[it]!!.endFrameExclusive }.sorted()
        val middle = starts.size / 2
        val matchedStart = starts.getOrNull(middle) ?: -1
        val matchedEnd = ends.getOrNull(middle) ?: -1
        val accepted = score <= threshold && supporting.size == quorum
        return Match(accepted, score, bestIndex, coverage, supportingCount, matchedStart, matchedEnd)
    }

    private fun buildCandidateWindows(
        template: List<FloatArray>,
        templateIndex: Int
    ): List<CandidateWindow> {
        val result = ArrayList<CandidateWindow>()
        val seen = HashSet<String>()
        val lengths = listOf(0.50, 0.75, 1.0).map { fraction ->
            kotlin.math.ceil(template.size * fraction).toInt().coerceAtLeast(8).coerceAtMost(template.size)
        }.distinct()
        lengths.forEach { length ->
            val finalStart = template.size - length
            val starts = if (length == template.size) listOf(0)
                else if (length.toDouble() / template.size <= 0.55) {
                    listOf(0, finalStart / 2, finalStart)
                } else {
                    listOf(0, finalStart)
                }
            starts.distinct().forEach { start ->
                val key = "$start:$length"
                if (seen.add(key)) {
                    result += CandidateWindow(
                        originalTemplateIndex = templateIndex,
                        frames = template.subList(start, start + length),
                        coverage = length.toDouble() / template.size
                    )
                }
            }
        }
        return result
    }

    /**
     * Constrained subsequence DTW. Every frame in the selected template window
     * must align, while the spoken stream may run from 1/3x to 3x its duration.
     */
    private fun constrainedSubsequenceDistance(
        template: List<FloatArray>,
        stream: List<FloatArray>
    ): WindowDistance {
        val n = template.size
        val m = stream.size
        val minLength = kotlin.math.ceil(n / maxWarpRatio).toInt().coerceAtLeast(1)
        val maxLength = kotlin.math.floor(n * maxWarpRatio).toInt()
        if (m < minLength) return WindowDistance(Double.POSITIVE_INFINITY, -1, -1)

        var prevCost = DoubleArray(m + 1) { Double.POSITIVE_INFINITY }
        var prevLen = IntArray(m + 1)
        var prevDir = IntArray(m + 1)
        var prevRun = IntArray(m + 1)
        var prevSteps = IntArray(m + 1)
        var currSteps = IntArray(m + 1)
        var currCost = DoubleArray(m + 1) { Double.POSITIVE_INFINITY }
        var currLen = IntArray(m + 1)
        var currDir = IntArray(m + 1)
        var currRun = IntArray(m + 1)
        val maxConsecutiveWarpSteps = kotlin.math.ceil(maxWarpRatio).toInt() - 1

        for (i in 1..n) {
            currCost.fill(Double.POSITIVE_INFINITY)
            currLen.fill(0)
            currDir.fill(0)
            currRun.fill(0)
            currSteps.fill(0)
            for (j in 1..m) {
                val local = cosineDistance(template[i - 1], stream[j - 1])
                var chosenCost = Double.POSITIVE_INFINITY
                var chosenLen = 0
                var chosenDir = 0
                var chosenRun = 0
                var chosenSteps = 0

                if (i == 1) {
                    chosenCost = local
                    chosenLen = 1
                    chosenDir = 1
                    chosenRun = 0
                    chosenSteps = 1
                } else {
                    if (prevCost[j - 1].isFinite() && prevLen[j - 1] < maxLength) {
                        val candidateCost = prevCost[j - 1] + local
                        val candidateSteps = prevSteps[j - 1] + 1
                        val chosenAverage = if (chosenSteps > 0) chosenCost / chosenSteps else Double.POSITIVE_INFINITY
                        if (candidateCost / candidateSteps < chosenAverage) {
                            chosenCost = candidateCost
                            chosenLen = prevLen[j - 1] + 1
                            chosenDir = 1
                            chosenRun = 0
                            chosenSteps = candidateSteps
                        }
                    }
                    if (prevCost[j].isFinite() && prevLen[j] < maxLength &&
                        (prevDir[j] != 2 || prevRun[j] < maxConsecutiveWarpSteps)
                    ) {
                        // A fast utterance may advance through template time
                        // without an input frame for every template frame. Treat
                        // this as a bounded skip, not as a mismatching repeated frame.
                        val candidateCost = prevCost[j]
                        val candidateSteps = prevSteps[j]
                        val chosenAverage = if (chosenSteps > 0) chosenCost / chosenSteps else Double.POSITIVE_INFINITY
                        if (candidateSteps > 0 && candidateCost / candidateSteps < chosenAverage) {
                            chosenCost = candidateCost
                            chosenLen = prevLen[j]
                            chosenDir = 2
                            chosenRun = if (prevDir[j] == 2) prevRun[j] + 1 else 1
                            chosenSteps = candidateSteps
                        }
                    }
                    if (currCost[j - 1].isFinite() && currLen[j - 1] < maxLength &&
                        (currDir[j - 1] != 3 || currRun[j - 1] < maxConsecutiveWarpSteps)
                    ) {
                        val candidateCost = currCost[j - 1] + local
                        val candidateSteps = currSteps[j - 1] + 1
                        val chosenAverage = if (chosenSteps > 0) chosenCost / chosenSteps else Double.POSITIVE_INFINITY
                        if (candidateCost / candidateSteps < chosenAverage) {
                            chosenCost = candidateCost
                            chosenLen = currLen[j - 1] + 1
                            chosenDir = 3
                            chosenRun = if (currDir[j - 1] == 3) currRun[j - 1] + 1 else 1
                            chosenSteps = candidateSteps
                        }
                    }
                }

                if (chosenLen in minLength..maxLength) {
                    currCost[j] = chosenCost
                    currLen[j] = chosenLen
                    currDir[j] = chosenDir
                    currRun[j] = chosenRun
                    currSteps[j] = chosenSteps
                } else if (chosenLen > 0 && i < n && chosenLen <= maxLength) {
                    currCost[j] = chosenCost
                    currLen[j] = chosenLen
                    currDir[j] = chosenDir
                    currRun[j] = chosenRun
                    currSteps[j] = chosenSteps
                }
            }
            val costSwap = prevCost; prevCost = currCost; currCost = costSwap
            val lenSwap = prevLen; prevLen = currLen; currLen = lenSwap
            val dirSwap = prevDir; prevDir = currDir; currDir = dirSwap
            val runSwap = prevRun; prevRun = currRun; currRun = runSwap
            val stepsSwap = prevSteps; prevSteps = currSteps; currSteps = stepsSwap
        }

        var best = Double.POSITIVE_INFINITY
        var bestStart = -1
        var bestEnd = -1
        for (j in 1..m) {
            val consumedFrames = prevLen[j]
            val pathSteps = prevSteps[j]
            if (consumedFrames in minLength..maxLength && pathSteps > 0 && prevCost[j].isFinite()) {
                val candidate = prevCost[j] / pathSteps
                if (candidate < best) {
                    best = candidate
                    bestStart = j - consumedFrames
                    bestEnd = j
                }
            }
        }
        return WindowDistance(best, bestStart, bestEnd)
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
