package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatedPhraseTest {
    private val profile = PhraseRecognitionProfile("test", "en", setOf("waheguru"))
    private fun check(text: String) = ExactPhraseValidator.validate(text, profile)

    @Test fun oneToTwelveRepetitionsAreAccepted() {
        (1..12).forEach { n ->
            assertTrue(
                "Expected $n exact repetitions to be accepted",
                check(List(n) { "Waheguru," }.joinToString(" ")) is PhraseRecognitionResult.Accepted
            )
        }
    }

    @Test fun partialExtraAndThirteenRepetitionsAreRejected() {
        val invalid = listOf(
            "wahe",
            "hello waheguru",
            "waheguru waheg",
            List(13) { "waheguru" }.joinToString(" ")
        )
        invalid.forEach {
            assertEquals("Expected uncertain result for: $it", PhraseRecognitionResult.Uncertain, check(it))
        }
    }
}
