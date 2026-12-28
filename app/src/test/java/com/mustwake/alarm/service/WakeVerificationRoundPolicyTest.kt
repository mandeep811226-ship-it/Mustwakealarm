package com.mustwake.alarm.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeVerificationRoundPolicyTest {
    @Test
    fun limitedModeStopsAtConfiguredCompletedRoundCap() {
        val result = WakeVerificationRoundPolicy.afterCompletedRound(
            mode = "LIMITED",
            completedRounds = 3,
            maxRounds = 3,
            intervalMinutes = 5,
            nowMillis = 10_000L
        )
        assertTrue(result.stopVerification)
        assertEquals(0L, result.nextDeadlineAtMillis)
    }

    @Test
    fun limitedModeSchedulesAnotherRoundBelowCap() {
        val result = WakeVerificationRoundPolicy.afterCompletedRound(
            mode = "LIMITED",
            completedRounds = 2,
            maxRounds = 3,
            intervalMinutes = 5,
            nowMillis = 10_000L
        )
        assertFalse(result.stopVerification)
        assertEquals(310_000L, result.nextDeadlineAtMillis)
    }

    @Test
    fun persistentModeDoesNotStopAtConfiguredRoundCap() {
        val result = WakeVerificationRoundPolicy.afterCompletedRound(
            mode = "PERSISTENT",
            completedRounds = 50,
            maxRounds = 1,
            intervalMinutes = 3,
            nowMillis = 100_000L
        )
        assertFalse(result.stopVerification)
        assertEquals(280_000L, result.nextDeadlineAtMillis)
    }

    @Test
    fun invalidSettingsAreClampedToSupportedRange() {
        val result = WakeVerificationRoundPolicy.afterCompletedRound(
            mode = "LIMITED",
            completedRounds = 1,
            maxRounds = 0,
            intervalMinutes = 0,
            nowMillis = 1_000L
        )
        assertTrue(result.stopVerification)
    }
}
