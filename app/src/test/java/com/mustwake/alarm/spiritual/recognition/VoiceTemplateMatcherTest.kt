package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class VoiceTemplateMatcherTest {
    @Test
    fun extractsFiniteFeaturesFromVoicedPcm() {
        val pcm = ShortArray(16_000) { i ->
            (sin(2.0 * Math.PI * 180.0 * i / 16_000.0) * 5_000).toInt().toShort()
        }
        val features = VoiceMfcc.extract(pcm)
        assertTrue(features.size > 50)
        assertTrue(features.all { it.size == 13 && it.all(Float::isFinite) })
    }

    @Test
    fun silenceDoesNotProduceSpeechFeatures() {
        assertTrue(VoiceMfcc.extract(ShortArray(16_000)).isEmpty())
    }

    @Test
    fun subsequenceMatcherFindsAnEmbeddedTemplate() {
        val template = (0 until 12).map { i -> floatArrayOf(i.toFloat(), (i * i).toFloat() / 12f, 1f) }
        val stream = listOf(floatArrayOf(9f, 3f, 0f)) +
            template +
            listOf(floatArrayOf(-2f, 7f, 4f), floatArrayOf(2f, -4f, 1f))
        val result = SubsequenceDtwMatcher(listOf(template), threshold = 0.02).score(stream)
        assertTrue("Expected embedded sequence to match; score=${result.score}", result.accepted)
    }

    @Test
    fun unrelatedSequenceIsRejectedByStrictThreshold() {
        val template = (0 until 12).map { i -> floatArrayOf(i.toFloat(), 1f, 0f) }
        val unrelated = (0 until 20).map { i -> floatArrayOf((20 - i).toFloat(), -1f, 3f) }
        val result = SubsequenceDtwMatcher(listOf(template), threshold = 0.001).score(unrelated)
        assertFalse(result.accepted)
    }

    @Test
    fun invalidTemplateAndThresholdAreRejected() {
        val template = (0 until 4).map { floatArrayOf(1f, 2f) }
        try {
            SubsequenceDtwMatcher(listOf(template), threshold = 0.2)
            throw AssertionError("Expected short template to be rejected")
        } catch (_: IllegalArgumentException) { }
    }
}
