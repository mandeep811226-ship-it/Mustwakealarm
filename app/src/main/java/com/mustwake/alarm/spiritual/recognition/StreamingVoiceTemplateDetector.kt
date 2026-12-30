package com.mustwake.alarm.spiritual.recognition

/** Complete utterance evaluation, including rejected attempts for test diagnostics. */
data class VoiceUtteranceEvaluation(
    val accepted: Boolean,
    val positiveScore: Double,
    val negativeScore: Double,
    val featureFrames: Int,
    val reason: String,
    val templateIndex: Int
)

/** End-of-utterance positive/negative DTW validator. */
class StreamingVoiceTemplateDetector(
    profile: VoiceTemplateStore.Profile,
    private val minimumMatchGapMillis: Long = 650L
) {
    private val positiveMatcher = SubsequenceDtwMatcher(profile.templates, profile.threshold)
    private val negativeMatcher = profile.negativeTemplates.takeIf { it.isNotEmpty() }
        ?.let { SubsequenceDtwMatcher(it, profile.negativeThreshold) }
    private val templateFrames = profile.templates.map { it.size }.sorted()[profile.templates.size / 2]
    private var elapsedFrames = 0L
    private var lastMatchAtMillis: Long? = null

    data class Detection(val score: Double, val negativeScore: Double, val templateIndex: Int, val frameIndex: Long)

    fun evaluateUtterance(features: List<FloatArray>): VoiceUtteranceEvaluation {
        require(features.all { it.size == 13 && it.all(Float::isFinite) }) {
            "Utterance contains invalid MFCC feature frames."
        }
        elapsedFrames += features.size
        if (features.size < (templateFrames / 2).coerceAtLeast(1)) {
            return VoiceUtteranceEvaluation(false, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, features.size, "TOO_SHORT", -1)
        }

        val positive = positiveMatcher.score(features)
        if (!positive.accepted) {
            return VoiceUtteranceEvaluation(false, positive.score, Double.POSITIVE_INFINITY, features.size, "NO_POSITIVE_MATCH", positive.templateIndex)
        }

        val negative = negativeMatcher?.score(features)
        if (negative?.accepted == true) {
            return VoiceUtteranceEvaluation(false, positive.score, negative.score, features.size, "NEGATIVE_TEMPLATE_REJECTED", positive.templateIndex)
        }

        val nowMillis = System.nanoTime() / 1_000_000L
        val lastMillis = lastMatchAtMillis
        if (lastMillis != null && nowMillis - lastMillis < maxOf(minimumMatchGapMillis, templateFrames * 8L)) {
            return VoiceUtteranceEvaluation(false, positive.score, negative?.score ?: Double.POSITIVE_INFINITY, features.size, "DEBOUNCED", positive.templateIndex)
        }

        lastMatchAtMillis = nowMillis
        return VoiceUtteranceEvaluation(true, positive.score, negative?.score ?: Double.POSITIVE_INFINITY, features.size, "MATCHED", positive.templateIndex)
    }

    fun detectUtterance(features: List<FloatArray>): Detection? {
        val evaluation = evaluateUtterance(features)
        if (!evaluation.accepted) return null
        return Detection(evaluation.positiveScore, evaluation.negativeScore, evaluation.templateIndex, elapsedFrames)
    }

    fun reset() {
        elapsedFrames = 0L
        lastMatchAtMillis = null
    }
}
