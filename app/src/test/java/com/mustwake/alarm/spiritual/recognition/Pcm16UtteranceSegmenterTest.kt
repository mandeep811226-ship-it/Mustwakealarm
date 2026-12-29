package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Pcm16UtteranceSegmenterTest {
    private val segmenter = Pcm16UtteranceSegmenter()

    @Test
    fun emitsOnlyAfterSpeechAndTrailingSilence() {
        repeat(10) { assertNull(segmenter.acceptFrame(silence())) }
        repeat(12) { assertNull(segmenter.acceptFrame(voice())) }
        repeat(29) { assertNull(segmenter.acceptFrame(silence())) }
        val utterance = segmenter.acceptFrame(silence())
        assertEquals(52 * Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME, utterance?.size)
    }

    @Test
    fun shortNoiseBurstIsNotEmittedAsAnUtterance() {
        repeat(2) { segmenter.acceptFrame(voice()) }
        repeat(30) { assertNull(segmenter.acceptFrame(silence())) }
    }

    @Test
    fun finishPendingFlushesValidSpeechWithoutWaitingForTrailingSilence() {
        repeat(10) { segmenter.acceptFrame(silence()) }
        repeat(12) { segmenter.acceptFrame(voice()) }

        val utterance = segmenter.finishPending()

        assertEquals(22 * Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME, utterance?.size)
        assertNull(segmenter.finishPending())
    }

    @Test
    fun finishPendingDiscardsNoiseAndTooShortSpeech() {
        repeat(5) { segmenter.acceptFrame(silence()) }
        assertNull(segmenter.finishPending())

        repeat(2) { segmenter.acceptFrame(voice()) }
        assertNull(segmenter.finishPending())
    }

    @Test
    fun longSpeechIsBoundedByMaximumUtteranceDuration() {
        var emitted: ShortArray? = null
        repeat(600) {
            val result = segmenter.acceptFrame(voice())
            if (result != null) emitted = result
        }
        assertTrue(emitted != null)
        assertTrue(emitted!!.size <= 12_000 * 16)
    }

    private fun silence() = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)

    private fun voice(): ShortArray = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME) { index ->
        if (index % 2 == 0) 2_000 else -2_000
    }
}
