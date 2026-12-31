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
        repeat(24) { assertNull(segmenter.acceptFrame(silence())) }
        val utterance = segmenter.acceptFrame(silence())
        // The default trailing-silence window is 500 ms (25 frames).
        // Ten pre-roll frames + twelve speech frames + twenty-five silence frames.
        assertEquals(47 * Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME, utterance?.size)
    }

    @Test
    fun capturesShortQuietWordInsteadOfDiscardingIt() {
        val quietSegmenter = Pcm16UtteranceSegmenter()
        repeat(10) { assertNull(quietSegmenter.acceptFrame(silence())) }
        repeat(3) { assertNull(quietSegmenter.acceptFrame(quietVoice())) }
        repeat(24) { assertNull(quietSegmenter.acceptFrame(silence())) }

        val utterance = quietSegmenter.acceptFrame(silence())

        assertTrue("A 60 ms quiet speech fragment should be retained", utterance != null)
        assertEquals(
            (10 + 3 + 25) * Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME,
            utterance!!.size
        )
    }

    @Test
    fun fastSpeechProfileClosesAfterThreeHundredMillisecondsOfSilence() {
        val fastSegmenter = Pcm16UtteranceSegmenter(trailingSilenceMillis = 300)
        repeat(12) { assertNull(fastSegmenter.acceptFrame(voice())) }
        repeat(14) { assertNull(fastSegmenter.acceptFrame(silence())) }

        val utterance = fastSegmenter.acceptFrame(silence())

        assertTrue("Fast profile should close after 300 ms trailing silence", utterance != null)
        assertEquals(
            (12 + 15) * Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME,
            utterance!!.size
        )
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
        repeat(1_499) {
            assertNull(segmenter.acceptFrame(voice()))
        }

        val emitted = segmenter.acceptFrame(voice())

        assertTrue("The segmenter must emit at the configured 30-second bound", emitted != null)
        assertEquals(30_000 * 16, emitted!!.size)
    }


    @Test
    fun detectsQuieterSpeechBelowThePreviousFixedThreshold() {
        val quietSegmenter = Pcm16UtteranceSegmenter()
        repeat(20) { assertNull(quietSegmenter.acceptFrame(silence())) }
        repeat(12) { assertNull(quietSegmenter.acceptFrame(quietVoice())) }
        repeat(24) { assertNull(quietSegmenter.acceptFrame(silence())) }
        val utterance = quietSegmenter.acceptFrame(silence())
        assertTrue("Quiet speech should produce an utterance", utterance != null)
        // Twenty pre-roll frames are capped to the configured 300 ms (15 frames).
        assertEquals(
            (15 + 12 + 25) * Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME,
            utterance!!.size
        )
    }

    @Test
    fun supportsLongFullPracticePhrasesUpToThirtySeconds() {
        val longSegmenter = Pcm16UtteranceSegmenter()
        var emitted: ShortArray? = null
        repeat(1_500) {
            val result = longSegmenter.acceptFrame(voice())
            if (result != null) emitted = result
        }
        assertTrue("A 30-second phrase must not be truncated at 12 seconds", emitted != null)
        assertEquals(30_000 * 16, emitted!!.size)
    }

    private fun quietVoice(): ShortArray = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME) { index ->
        if (index % 2 == 0) 500 else -500
    }

    private fun silence() = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME)

    private fun voice(): ShortArray = ShortArray(Pcm16UtteranceSegmenter.SAMPLES_PER_FRAME) { index ->
        if (index % 2 == 0) 2_000 else -2_000
    }
}
