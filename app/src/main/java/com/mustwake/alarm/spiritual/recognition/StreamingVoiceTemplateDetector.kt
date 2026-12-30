package com.mustwake.alarm.spiritual.recognition

/**
 * End-of-utterance positive/negative DTW validator. Matching is deliberately run
 * once per VAD-segmented utterance rather than on every microphone frame, keeping
 * continuous CPU and battery use bounded.
 */
class StreamingVoiceTemplateDetector(
    profile: VoiceTemplateStore.Profile,
    private val minimumMatchGapMillis: Long = 650L
) {
    private val positiveMatcher = SubsequenceDtwMatcher(profile.templates, profile.threshold)
    private val negativeMatcher = profile.negativeTemplates.takeIf { it.isNotEmpty() }?.let { SubsequenceDtwMatcher(it, profile.negativeThreshold) }
    private val templateFrames = profile.templates.map { it.size }.sorted()[profile.templates.size / 2]
    private var elapsedFrames = 0L
    private var lastMatchAtMillis: Long? = null

    data class Detection(val score: Double, val negativeScore: Double, val templateIndex: Int, val frameIndex: Long)

    fun detectUtterance(features: List<FloatArray>): Detection? {
        require(features.all { it.size == 13 && it.all(Float::isFinite) })
        elapsedFrames += features.size
        if (features.size < (templateFrames / 2).coerceAtLeast(1)) return null
        val positive = positiveMatcher.score(features)
        if (!positive.accepted) return null
        val negative = negativeMatcher?.score(features)
        if (negative?.accepted == true) return null

        val nowMillis = System.nanoTime() / 1_000_000L
        val lastMillis = lastMatchAtMillis
        if (lastMillis != null && nowMillis - lastMillis < maxOf(minimumMatchGapMillis, templateFrames * 8L)) return null
        lastMatchAtMillis = nowMillis
        return Detection(positive.score, negative?.score ?: Double.POSITIVE_INFINITY, positive.templateIndex, elapsedFrames)
    }

    fun reset() {
        elapsedFrames = 0L
        lastMatchAtMillis = null
    }
}
