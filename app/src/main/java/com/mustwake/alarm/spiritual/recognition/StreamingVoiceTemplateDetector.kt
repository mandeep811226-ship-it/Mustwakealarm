package com.mustwake.alarm.spiritual.recognition

/**
 * Streaming, overlap-aware detector for one enrolled phrase. Feed features in
 * capture order. A match is emitted once, then suppressed until the matching
 * region has moved beyond the enrolled template duration plus a short guard.
 */
class StreamingVoiceTemplateDetector(
    profile: VoiceTemplateStore.Profile,
    private val minimumMatchGapMillis: Long = 250L
) {
    private val matcher = SubsequenceDtwMatcher(profile.templates, profile.threshold)
    private val templateFrames = profile.templates.map { it.size }.sorted()[profile.templates.size / 2]
    private val history = ArrayDeque<FloatArray>()
    private var framesSeen = 0L
    private var lastMatchFrame = Long.MIN_VALUE / 2

    data class Detection(val score: Double, val templateIndex: Int, val frameIndex: Long)

    fun accept(feature: FloatArray): Detection? {
        require(feature.size == 13 && feature.all(Float::isFinite))
        history.addLast(feature.copyOf())
        val capacity = (templateFrames * 3).coerceAtLeast(templateFrames + 8)
        while (history.size > capacity) history.removeFirst()
        framesSeen++
        if (history.size < templateFrames) return null
        // Re-check at 5-frame intervals to reduce repeated DTW cost.
        if (framesSeen % 5L != 0L) return null
        val result = matcher.score(history.toList())
        if (!result.accepted) return null
        val frameMillis = 10L // MFCC hop is 160 samples at 16 kHz.
        val now = framesSeen * frameMillis
        val last = lastMatchFrame * frameMillis
        if (now - last < maxOf(minimumMatchGapMillis, (templateFrames * frameMillis * 0.65).toLong())) return null
        lastMatchFrame = framesSeen
        // Consume the matched window. Keeping it in the rolling buffer would
        // allow the same spoken repetition to be emitted again after debounce.
        history.forEach { it.fill(0f) }
        history.clear()
        return Detection(result.score, result.templateIndex, framesSeen)
    }

    fun reset() {
        history.clear()
        framesSeen = 0L
        lastMatchFrame = Long.MIN_VALUE / 2
    }
}
