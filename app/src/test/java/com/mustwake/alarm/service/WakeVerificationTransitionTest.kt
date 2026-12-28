package com.mustwake.alarm.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeVerificationTransitionTest {
    @Test
    fun waitingDeadlineAdvancesToConfirmationWithNewDeadline() {
        val next = WakeVerificationTransition.next(
            WakeVerificationStore.STAGE_WAITING,
            deadlineAtMillis = 1_000L,
            nowMillis = 1_000L,
            confirmWindowMillis = 45_000L
        )

        assertEquals(WakeVerificationStore.STAGE_CONFIRM, next?.stage)
        assertEquals(46_000L, next?.deadlineAtMillis)
    }

    @Test
    fun confirmationDeadlineAdvancesToBackup() {
        val next = WakeVerificationTransition.next(
            WakeVerificationStore.STAGE_CONFIRM,
            deadlineAtMillis = 46_000L,
            nowMillis = 46_500L,
            confirmWindowMillis = 45_000L
        )

        assertEquals(WakeVerificationStore.STAGE_BACKUP, next?.stage)
        assertEquals(0L, next?.deadlineAtMillis)
    }

    @Test
    fun userSelectedConfirmationWindowControlsNextDeadline() {
        val next = WakeVerificationTransition.next(
            WakeVerificationStore.STAGE_WAITING,
            deadlineAtMillis = 5_000L,
            nowMillis = 5_000L,
            confirmWindowMillis = 90_000L
        )
        assertEquals(WakeVerificationStore.STAGE_CONFIRM, next?.stage)
        assertEquals(95_000L, next?.deadlineAtMillis)
    }

    @Test
    fun futureDeadlineDoesNotAdvance() {
        assertNull(
            WakeVerificationTransition.next(
                WakeVerificationStore.STAGE_WAITING,
                deadlineAtMillis = 2_000L,
                nowMillis = 1_999L,
                confirmWindowMillis = 45_000L
            )
        )
    }

    @Test
    fun backupStageIsTerminal() {
        assertNull(
            WakeVerificationTransition.next(
                WakeVerificationStore.STAGE_BACKUP,
                deadlineAtMillis = 0L,
                nowMillis = 50_000L,
                confirmWindowMillis = 45_000L
            )
        )
    }
}
