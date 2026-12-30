package com.mustwake.alarm.spiritual.domain

/**
 * Progress is monotonic. A no-detection alarm re-ring must never reset or
 * decrement accepted repetitions.
 */
data class PracticeProgress(
    val acceptedRepetitions: Int = 0,
    val elapsedPracticeMillis: Long = 0L,
    val lastValidDetectionAtMillis: Long? = null
) {
    init {
        require(acceptedRepetitions >= 0)
        require(elapsedPracticeMillis >= 0L)
    }

    fun acceptRepetition(detectedAtMillis: Long): PracticeProgress {
        val safeTimestamp = lastValidDetectionAtMillis?.let { maxOf(it, detectedAtMillis) }
            ?: detectedAtMillis
        return copy(
            acceptedRepetitions = acceptedRepetitions + 1,
            lastValidDetectionAtMillis = safeTimestamp
        )
    }

    fun withElapsedTime(elapsedMillis: Long): PracticeProgress =
        copy(elapsedPracticeMillis = maxOf(elapsedPracticeMillis, elapsedMillis))
}

object NoDetectionTimeoutPolicy {
    const val DEFAULT_TIMEOUT_MILLIS: Long = 15_000L
    val supportedPresetsMillis: Set<Long> = setOf(10_000L, 15_000L, 20_000L, 25_000L)

    fun deadlineAfter(lastValidDetectionAtMillis: Long?, sessionStartedAtMillis: Long, timeoutMillis: Long): Long {
        require(timeoutMillis in supportedPresetsMillis) {
            "Timeout must be one of the supported 10, 15, 20 or 25 second presets (10 seconds is retained for existing alarms)"
        }
        return (lastValidDetectionAtMillis ?: sessionStartedAtMillis) + timeoutMillis
    }

    fun shouldRering(
        voiceDetectionEnabled: Boolean,
        nowMillis: Long,
        lastValidDetectionAtMillis: Long?,
        sessionStartedAtMillis: Long,
        timeoutMillis: Long
    ): Boolean {
        if (!voiceDetectionEnabled) return false
        return nowMillis >= deadlineAfter(
            lastValidDetectionAtMillis = lastValidDetectionAtMillis,
            sessionStartedAtMillis = sessionStartedAtMillis,
            timeoutMillis = timeoutMillis
        )
    }
}
