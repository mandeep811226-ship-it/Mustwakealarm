package com.mustwake.alarm.spiritual.recognition

/** Complete phrase evaluation, including rejected attempts for diagnostics. */
data class VoiceUtteranceEvaluation(
    val accepted: Boolean,
    val positiveScore: Double,
    val negativeScore: Double,
    val featureFrames: Int,
    val reason: String,
    val templateIndex: Int
)

/** Positive phrase-template matching only. Speaker identity checks are intentionally disabled. */
class StreamingVoiceTemplateDetector(
    profile: VoiceTemplateStore.Profile,
    private val minimumMatchGapMillis: Long = 350L,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val positiveMatcher = SubsequenceDtwMatcher(profile.templates, profile.threshold)
    private val templateFrames = profile.templates.map { it.size }.sorted()[profile.templates.size / 2]
    private val minimumUtteranceFrames = kotlin.math.ceil(
        templateFrames * SubsequenceDtwMatcher.DEFAULT_MIN_TEMPLATE_COVERAGE /
            SubsequenceDtwMatcher.DEFAULT_MAX_WARP_RATIO
    ).toInt().coerceAtLeast(8)
    private var elapsedFrames = 0L
    private var lastMatchAtMillis: Long? = null

    data class Detection(val score: Double, val negativeScore: Double, val templateIndex: Int, val frameIndex: Long)

    fun evaluateUtterance(features: List<FloatArray>): VoiceUtteranceEvaluation {
        require(features.all { it.size == 13 && it.all(Float::isFinite) }) { "Utterance contains invalid MFCC feature frames." }
        elapsedFrames += features.size
        if (features.size < minimumUtteranceFrames) {
            return VoiceUtteranceEvaluation(false, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, features.size, "TOO_SHORT", -1)
        }
        val positive = positiveMatcher.score(features)
        if (!positive.accepted) {
            return VoiceUtteranceEvaluation(false, positive.score, Double.POSITIVE_INFINITY, features.size, "NO_POSITIVE_MATCH", positive.templateIndex)
        }
        val nowMillis = clockMillis()
        val lastMillis = lastMatchAtMillis
        if (lastMillis != null && nowMillis - lastMillis < minimumMatchGapMillis) {
            return VoiceUtteranceEvaluation(false, positive.score, Double.POSITIVE_INFINITY, features.size, "DEBOUNCED", positive.templateIndex)
        }
        lastMatchAtMillis = nowMillis
        return VoiceUtteranceEvaluation(true, positive.score, Double.POSITIVE_INFINITY, features.size, "MATCHED", positive.templateIndex)
    }

    fun detectUtterance(features: List<FloatArray>): Detection? {
        val evaluation = evaluateUtterance(features)
        if (!evaluation.accepted) return null
        return Detection(evaluation.positiveScore, Double.POSITIVE_INFINITY, evaluation.templateIndex, elapsedFrames)
    }

    fun reset() { elapsedFrames = 0L; lastMatchAtMillis = null }
}
