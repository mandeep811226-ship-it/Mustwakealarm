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
    @Test
    fun phraseMatcherDoesNotApplyLegacySpeakerNegativeTemplates() {
        fun feature(index: Int) = FloatArray(13) { if (it == index % 13) 1f else 0f }
        val phrase = (0 until 12).map { feature(it) }
        val legacyNegative = (0 until 12).map { feature(12) }
        val profile = VoiceTemplateStore.Profile(
            practiceId = "test", threshold = 0.01, templates = listOf(phrase),
            negativeThreshold = 0.02, negativeTemplates = listOf(legacyNegative)
        )
        val result = StreamingVoiceTemplateDetector(profile).detectUtterance(phrase + listOf(feature(4), feature(6), feature(8)))
        assertTrue("Phrase matching must work without speaker verification", result != null)
        assertTrue("Negative speaker score must be unused", result?.negativeScore?.isInfinite() == true)
    }

    @Test
    fun constrainedDtwRejectsCandidateThatIsTooShort() {
        val template = (0 until 12).map { i -> floatArrayOf(i.toFloat(), 1f, 0f) }
        val tooShort = (0 until 6).map { i -> template[i * 2] }
        val result = SubsequenceDtwMatcher(listOf(template), threshold = 0.01, maxWarpRatio = 1.2).score(tooShort)
        assertFalse("Duration-constrained DTW must reject an implausibly short phrase", result.accepted)
    }


    @Test
    fun singleSpeakerProfileWorksWithoutNegativeSamples() {
        fun feature(index: Int) = FloatArray(13) { if (it == index % 13) 1f else 0f }
        val phrase = (0 until 14).map { feature(it) }
        val profile = VoiceTemplateStore.Profile(
            practiceId = "single-speaker",
            threshold = 0.02,
            templates = listOf(phrase, phrase.map { it.copyOf() }),
            negativeThreshold = 0.04,
            negativeTemplates = emptyList()
        )
        val detection = StreamingVoiceTemplateDetector(profile).detectUtterance(
            phrase + listOf(feature(3), feature(6), feature(9))
        )
        assertTrue("A single-speaker profile must work without negative templates", detection != null)
    }



    @Test
    fun phraseDetectorUsesShortDeterministicDebounce() {
        fun feature(index: Int) = FloatArray(13) { if (it == index % 13) 1f else 0f }
        val phrase = (0 until 14).map { feature(it) }
        var now = 1_000L
        val profile = VoiceTemplateStore.Profile("debounce", 0.02, listOf(phrase), 0.04, emptyList())
        val detector = StreamingVoiceTemplateDetector(profile, minimumMatchGapMillis = 350L, clockMillis = { now })
        assertTrue(detector.evaluateUtterance(phrase).accepted)
        now += 200L
        assertFalse(detector.evaluateUtterance(phrase).accepted)
        now += 200L
        assertTrue(detector.evaluateUtterance(phrase).accepted)
    }

    @Test
    fun slowPhraseTempoRemainsWithinDefaultDurationWarpPolicy() {
        val phrase = (0 until 16).map { i -> FloatArray(13) { d -> if (d == i % 13) 1f else 0f } }
        val slowPhrase = phrase.flatMap { listOf(it.copyOf(), it.copyOf()) }
        assertTrue(SubsequenceDtwMatcher(listOf(phrase), threshold = 0.02).score(slowPhrase).accepted)
    }

    @Test
    fun voiceActivityGateUsesHysteresisAndIgnoresSilence() {
        assertFalse(VoiceActivityGate.isActive(0.001, false))
        assertTrue(VoiceActivityGate.isActive(0.005, false))
        assertTrue(VoiceActivityGate.isActive(0.003, true))
        assertTrue(VoiceActivityGate.isActive(0.003, false))
        assertFalse(VoiceActivityGate.isActive(Double.NaN, true))
    }


}
