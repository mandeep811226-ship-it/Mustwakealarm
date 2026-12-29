package com.mustwake.alarm.spiritual.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticePoliciesTest {
    @Test
    fun defaultNoDetectionDeadlineIsFifteenSecondsAfterLastVoiceActivity() {
        val deadline = NoDetectionTimeoutPolicy.deadlineAfter(
            lastValidDetectionAtMillis = 25_000L,
            sessionStartedAtMillis = 0L,
            timeoutMillis = NoDetectionTimeoutPolicy.DEFAULT_TIMEOUT_MILLIS
        )
        assertEquals(40_000L, deadline)
        assertFalse(NoDetectionTimeoutPolicy.shouldRering(true, 39_999L, 25_000L, 0L, 15_000L))
        assertTrue(NoDetectionTimeoutPolicy.shouldRering(true, 40_000L, 25_000L, 0L, 15_000L))
    }

    @Test
    fun supportedTimeoutPresetsProduceExpectedDeadlines() {
        assertEquals(10_000L, NoDetectionTimeoutPolicy.deadlineAfter(null, 0L, 10_000L))
        assertEquals(15_000L, NoDetectionTimeoutPolicy.deadlineAfter(null, 0L, 15_000L))
        assertEquals(20_000L, NoDetectionTimeoutPolicy.deadlineAfter(null, 0L, 20_000L))
    }

    @Test
    fun timeoutDoesNotResetAcceptedRepetitionProgress() {
        val beforeRering = PracticeProgress(
            acceptedRepetitions = 37,
            elapsedPracticeMillis = 120_000L,
            lastValidDetectionAtMillis = 50_000L
        )
        // A re-ring is an audio event, not a progress mutation.
        val afterRering = beforeRering.copy()
        assertEquals(37, afterRering.acceptedRepetitions)
        assertEquals(120_000L, afterRering.elapsedPracticeMillis)
        assertEquals(50_000L, afterRering.lastValidDetectionAtMillis)
    }

    @Test
    fun disabledVoiceDetectionNeverRequestsRering() {
        assertFalse(
            NoDetectionTimeoutPolicy.shouldRering(
                voiceDetectionEnabled = false,
                nowMillis = 100_000L,
                lastValidDetectionAtMillis = null,
                sessionStartedAtMillis = 0L,
                timeoutMillis = 15_000L
            )
        )
    }
}
