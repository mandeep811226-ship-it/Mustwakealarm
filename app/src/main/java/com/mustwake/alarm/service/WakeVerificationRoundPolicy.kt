package com.mustwake.alarm.service

/**
 * Pure policy for deciding whether a completed backup mission ends Limited
 * verification or schedules another round. Mission completion never means
 * the user explicitly confirmed they are awake.
 */
internal object WakeVerificationRoundPolicy {
    data class Decision(
        val stopVerification: Boolean,
        val nextDeadlineAtMillis: Long
    )

    fun afterCompletedRound(
        mode: String,
        completedRounds: Int,
        maxRounds: Int,
        intervalMinutes: Int,
        nowMillis: Long
    ): Decision {
        val safeCompleted = completedRounds.coerceAtLeast(1)
        val safeMax = maxRounds.coerceIn(1, 10)
        if (mode == "LIMITED" && safeCompleted >= safeMax) {
            return Decision(stopVerification = true, nextDeadlineAtMillis = 0L)
        }
        val safeInterval = intervalMinutes.coerceIn(1, 60)
        return Decision(
            stopVerification = false,
            nextDeadlineAtMillis = nowMillis + safeInterval * 60_000L
        )
    }
}
