package com.mustwake.alarm.spiritual.recognition

/**
 * Streaming enrolled-speaker phrase detector. Both positive and negative enrollment
 * sets must pass; a positive match that resembles enrolled non-target speech is rejected.
 */
class StreamingVoiceTemplateDetector(
    profile: VoiceTemplateStore.Profile,
    private val minimumMatchGapMillis: Long = 350L
) {
    private val positiveMatcher = SubsequenceDtwMatcher(profile.templates, profile.threshold)
    private val negativeMatcher = SubsequenceDtwMatcher(profile.negativeTemplates, profile.negativeThreshold)
    private val templateFrames = profile.templates.map { it.size }.sorted()[profile.templates.size / 2]
    private val history = ArrayDeque<FloatArray>()
    private var framesSeen = 0L
    private var lastMatchFrame = Long.MIN_VALUE / 2

    data class Detection(val score: Double, val negativeScore: Double, val templateIndex: Int, val frameIndex: Long)

    fun accept(feature: FloatArray): Detection? {
        require(feature.size == 13 && feature.all(Float::isFinite))
        history.addLast(feature.copyOf())
        val capacity = (templateFrames * 3).coerceAtLeast(templateFrames + 8)
        while (history.size > capacity) history.removeFirst()
        framesSeen++
        if (history.size < templateFrames || framesSeen % 5L != 0L) return null

        val window = history.toList()
        val positive = positiveMatcher.score(window)
        if (!positive.accepted) return null
        val negative = negativeMatcher.score(window)
        // Reject if any enrolled negative sample is also a close subsequence match.
        if (negative.accepted) return null

        val frameMillis = 10L
        val now = framesSeen * frameMillis
        val last = lastMatchFrame * frameMillis
        if (now - last < maxOf(minimumMatchGapMillis, (templateFrames * frameMillis * 0.8).toLong())) return null
        lastMatchFrame = framesSeen
        history.forEach { it.fill(0f) }
        history.clear()
        return Detection(positive.score, negative.score, positive.templateIndex, framesSeen)
    }

    fun reset() {
        history.forEach { it.fill(0f) }
        history.clear()
        framesSeen = 0L
        lastMatchFrame = Long.MIN_VALUE / 2
    }
}
