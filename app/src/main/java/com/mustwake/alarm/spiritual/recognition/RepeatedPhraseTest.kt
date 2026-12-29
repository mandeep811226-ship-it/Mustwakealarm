package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatedPhraseTest {
    private val profile = PhraseRecognitionProfile("test", "en", setOf("waheguru"))
    private fun check(text: String) = ExactPhraseValidator.validate(text, profile)

    @Test fun oneToFourRepetitionsAreAccepted() {
        (1..4).forEach { n ->
            assertTrue(check(List(n) { "Waheguru," }.joinToString(" ")) is PhraseRecognitionResult.Accepted)
        }
    }

    @Test fun partialExtraAndTooManyAreRejected() {
        listOf("wahe", "hello waheguru", "waheguru waheg", List(5) { "waheguru" }.joinToString(" ")).forEach {
            assertEquals(PhraseRecognitionResult.Uncertain, check(it))
        }
    }
}
