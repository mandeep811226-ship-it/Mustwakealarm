package com.mustwake.alarm.service

/**
 * Pure deadline transition rules shared by the Activity and AlarmManager receiver.
 * Keeping this free of Android APIs makes the state machine deterministic to test.
 */
internal object WakeVerificationTransition {
    data class NextStage(val stage: String, val deadlineAtMillis: Long)

    fun next(
        stage: String,
        deadlineAtMillis: Long,
        nowMillis: Long,
        confirmWindowMillis: Long
    ): NextStage? {
        if (deadlineAtMillis > nowMillis) return null
        return when (stage) {
            WakeVerificationStore.STAGE_WAITING ->
                NextStage(WakeVerificationStore.STAGE_CONFIRM, nowMillis + confirmWindowMillis)
            WakeVerificationStore.STAGE_CONFIRM ->
                NextStage(WakeVerificationStore.STAGE_BACKUP, 0L)
            else -> null
        }
    }
}
