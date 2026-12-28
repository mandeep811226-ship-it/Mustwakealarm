package com.mustwake.alarm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MissionProgressTest {
    @Test
    fun mathProgressRoundTripsExpressionAnswerAndTypedInput() {
        val original = MissionProgress("math", 4, 10, "-27", "(8 × 9) - 99", -27)
        assertEquals(original, MissionProgress.decode(original.encode()))
    }

    @Test
    fun quizProgressRoundTripsQuestionSnapshotAndIndex() {
        val questions = listOf(
            QuizQuestion("Question | one?", listOf("A, one", "B", "C", "D"), 0),
            QuizQuestion("Second question", listOf("1", "2", "3", "4"), 2)
        )
        val original = MissionProgress("quiz", 1, 2, questions = questions)
        assertEquals(original, MissionProgress.decode(original.encode()))
    }

    @Test
    fun invalidOrUnknownSnapshotReturnsNull() {
        assertNull(MissionProgress.decode("not-a-versioned-snapshot"))
        assertNull(MissionProgress.decode(null))
    }
}
