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
    fun variedOverlappingFramesRemainFiniteAndDeterministic() {
        val pcm = ShortArray(32_000) { i ->
            val t = i.toDouble() / 16_000.0
            val chirp = sin(2.0 * Math.PI * (110.0 + 95.0 * t) * t)
            val harmonic = sin(2.0 * Math.PI * 310.0 * t) * 0.35
            ((chirp + harmonic) * 7_000).toInt().coerceIn(-32_000, 32_000).toShort()
        }
        val first = VoiceMfcc.extract(pcm)
        val second = VoiceMfcc.extract(pcm)
        assertTrue(first.size > 100)
        assertTrue(first.all { it.size == 13 && it.all(Float::isFinite) })
        assertTrue(first.indices.all { index -> first[index].contentEquals(second[index]) })
        assertTrue(VoiceMfcc.validateFeatures(first) == null)
    }

    @Test
    fun liveOverlappingFrameExtractionMatchesEnrollmentBatchExtraction() {
        val pcm = ShortArray(4_800) { index ->
            val t = index.toDouble() / 16_000.0
            (sin(2.0 * Math.PI * 180.0 * t) * 5_000.0).toInt().toShort()
        }
        val batch = VoiceMfcc.extract(pcm)
        val liveFrames = ArrayList<FloatArray>()
        var start = 0
        var previousSample: Short = 0
        while (start + 400 <= pcm.size) {
            val window = pcm.copyOfRange(start, start + 400)
            liveFrames += VoiceMfcc.extract(window, precedingPcmSample = previousSample).single()
            previousSample = window[159]
            start += 160
        }
        assertTrue("Live per-frame extraction must produce the same frame count as batch enrollment", batch.size == liveFrames.size)
        assertTrue(
            "Live frame pre-emphasis must match batch extraction",
            batch.indices.all { index ->
                batch[index].indices.all { coefficient ->
                    kotlin.math.abs(batch[index][coefficient] - liveFrames[index][coefficient]) < 1e-5f
                }
            }
        )
    }

    @Test
    fun resamplerConverts48KhzTo16KhzAndPreservesSpeechBandTone() {
        val input = ShortArray(48_000) { index ->
            (sin(2.0 * Math.PI * 1_000.0 * index / 48_000.0) * 8_000.0).toInt().toShort()
        }
        val output = VoicePcm16kResampler(48_000).process(input)
        assertTrue("The 48 kHz stream should be converted to approximately one second at 16 kHz", output.size in 15_980..16_000)
        val rms = kotlin.math.sqrt(output.map { it.toDouble() * it }.average())
        assertTrue("A 1 kHz speech-band tone should survive resampling", rms > 4_000.0)
    }

    @Test
    fun direct16KhzResamplingPreservesEveryInputSample() {
        val input = ShortArray(1_600) { index -> (sin(index * 0.1) * 4_000).toInt().toShort() }
        val output = VoicePcm16kResampler(16_000).process(input)
        assertTrue(input.contentEquals(output))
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
    fun dtwReturnsTheMatchedFrameRangeInsideAContinuousStream() {
        fun frame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else if (dimension == (index + 1) % 13) 0.15f else 0f
        }
        val template = (0 until 24).map(::frame)
        val stream = (0 until 9).map(::frame) + template + (24 until 31).map(::frame)
        val match = SubsequenceDtwMatcher(
            List(4) { template.map { it.copyOf() } },
            threshold = 0.02,
            minimumTemplateCoverage = 1.0
        ).score(stream)
        assertTrue(match.accepted)
        assertTrue("The matched start should be within the stream", match.streamStartFrame in 8..10)
        assertTrue("The matched end should follow the start", match.streamEndFrameExclusive > match.streamStartFrame)
        assertTrue(match.templateCoverage >= 1.0)
        assertTrue(match.supportingTemplates >= 2)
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
    fun streamingDetectorCountsSeparateRepeatedPhrasesButSuppressesOverlappingRescans() {
        fun frame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else if (dimension == (index + 1) % 13) 0.1f else 0f
        }
        val template = (0 until 24).map(::frame)
        val profile = VoiceTemplateStore.Profile(
            practiceId = "stream-test",
            threshold = 0.02,
            templates = List(6) { template.map { it.copyOf() } },
            negativeThreshold = 0.04,
            negativeTemplates = emptyList()
        )
        val detector = StreamingVoiceTemplateDetector(profile, minimumMatchGapMillis = 0L, clockMillis = { 1_000L })
        val firstStream = (0 until 9).map(::frame) + template + (24 until 31).map(::frame)
        val first = detector.evaluateFullStream(firstStream, 0L)
        assertTrue("The first phrase in the stream should be accepted", first.accepted)
        assertTrue(first.matchStartFrame >= 0L)
        assertTrue(first.matchEndFrameExclusive > first.matchStartFrame)

        val duplicate = detector.evaluateFullStream(firstStream, 0L)
        assertFalse("The same overlapping phrase scan must not count again", duplicate.accepted)
        assertTrue(duplicate.reason == "OVERLAPPING_DUPLICATE")

        val nextPhraseStream = firstStream.drop(first.matchEndFrameExclusive.toInt()) + template
        val second = detector.evaluateFullStream(nextPhraseStream, first.matchEndFrameExclusive)
        assertTrue("The immediately following phrase should be counted", second.accepted)
        assertTrue(second.matchStartFrame >= first.matchEndFrameExclusive - 2L)
    }

    @Test
    fun enrolledNegativeSpeechIsMeasuredAndDoesNotBlockTheTargetPhrase() {
        fun targetFrame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else 0f
        }
        fun negativeFrame() = FloatArray(13) { dimension -> if (dimension == 12) 1f else 0f }
        val target = (0 until 30).map(::targetFrame)
        val negative = List(30) { negativeFrame() }
        val profile = VoiceTemplateStore.Profile(
            practiceId = "negative-phrase-score",
            threshold = 0.02,
            templates = List(6) { target.map { it.copyOf() } },
            negativeThreshold = 0.04,
            negativeTemplates = List(3) { negative.map { it.copyOf() } }
        )
        val result = StreamingVoiceTemplateDetector(profile).detectUtterance(target)
        assertTrue("The enrolled target phrase should still count", result != null)
        assertTrue("Negative speech score should be measured", result?.negativeScore?.isFinite() == true)
        assertTrue("The target phrase should not match the negative samples", (result?.negativeScore ?: 0.0) > profile.negativeThreshold)
    }

    @Test
    fun enrolledNegativePhraseIsRejectedAsNonTargetSpeech() {
        fun targetFrame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else 0f
        }
        fun negativeFrame() = FloatArray(13) { dimension -> if (dimension == 12) 1f else 0f }
        val target = (0 until 30).map(::targetFrame)
        val negative = List(30) { negativeFrame() }
        val profile = VoiceTemplateStore.Profile(
            practiceId = "negative-phrase-rejection",
            threshold = 0.02,
            templates = List(6) { target.map { it.copyOf() } },
            negativeThreshold = 0.04,
            negativeTemplates = List(3) { negative.map { it.copyOf() } }
        )
        val result = StreamingVoiceTemplateDetector(profile).evaluateUtterance(negative)
        assertFalse("A non-target phrase must never count", result.accepted)
        assertTrue("Negative phrase must be identified explicitly", result.reason == "NEGATIVE_PHRASE_MATCHED")
        assertTrue("Negative phrase score must be below its rejection threshold", result.negativeScore <= profile.negativeThreshold)
    }

    @Test
    fun normalFastAndSlowSpeakingRateVariationsAreSupported() {
        fun frame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else if (dimension == (index + 1) % 13) 0.12f else 0f
        }
        val template = (0 until 24).map(::frame)
        val slow = template.flatMapIndexed { index, frame ->
            if (index % 2 == 0) listOf(frame.copyOf(), frame.copyOf()) else listOf(frame.copyOf())
        }
        val fast = template.filterIndexed { index, _ -> index % 4 != 3 }
        val matcher = SubsequenceDtwMatcher(listOf(template), threshold = 0.02)
        assertTrue("A phrase spoken up to 1.5x slower should align", matcher.score(slow).accepted)
        assertTrue("A phrase spoken at 0.75x duration should align", matcher.score(fast).accepted)
    }

    @Test
    fun continuousPartialPhraseCoverageOfAtLeastHalfCanMatch() {
        fun frame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else if (dimension == (index + 1) % 13) 0.10f else 0f
        }
        val template = (0 until 30).map(::frame)
        val otherTemplates = List(4) { sample ->
            template.map { row -> row.copyOf().also { it[(sample + 7) % 13] += sample * 0.0001f } }
        }
        val partialUtterance = template.subList(7, 24).map { it.copyOf() } // 17/30 frames
        val match = SubsequenceDtwMatcher(otherTemplates, threshold = 0.03).score(partialUtterance)
        assertTrue("A continuous phrase fragment covering more than half the template should match", match.accepted)
        assertTrue(match.templateCoverage >= 0.50)
        assertTrue(match.supportingTemplates >= 2)
    }

    @Test
    fun aSingleTemplateAccidentalFragmentIsNotEnoughForMultiSampleProfiles() {
        fun frame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else 0f
        }
        val templates = List(4) { sample ->
            (0 until 20).map { index ->
                FloatArray(13) { dimension ->
                    when {
                        dimension == index % 9 -> 1f
                        dimension == 9 + sample -> 0.8f
                        else -> 0f
                    }
                }
            }
        }
        val stream = templates.first().subList(1, 18)
        val result = SubsequenceDtwMatcher(templates, threshold = 0.000001).score(stream)
        assertFalse("At least two enrolled samples must independently support a match", result.accepted)
    }

    @Test
    fun rejectsUtterancesTooShortForTheMinimumSpeedAdjustedWindow() {
        fun frame(index: Int) = FloatArray(13) { dimension -> if (dimension == index % 13) 1f else 0f }
        val template = (0 until 24).map(::frame)
        val tooShort = listOf(frame(1), frame(2))
        val result = SubsequenceDtwMatcher(listOf(template), threshold = 0.01).score(tooShort)
        assertFalse("A tiny fragment below the speed-adjusted minimum must be rejected", result.accepted)
    }


    @Test
    fun detectorNeverAcceptsPartialPhraseAsARepetition() {
        fun frame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else if (dimension == (index + 1) % 13) 0.1f else 0f
        }
        val template = (0 until 30).map(::frame)
        val profile = VoiceTemplateStore.Profile(
            practiceId = "partial-rejection",
            threshold = 0.03,
            templates = List(6) { template.map { it.copyOf() } },
            negativeThreshold = 0.06,
            negativeTemplates = emptyList()
        )
        val detector = StreamingVoiceTemplateDetector(profile, minimumMatchGapMillis = 0L)
        val partial = template.subList(6, 22).map { it.copyOf() }
        val result = detector.evaluatePartialUtterance(partial, 0L)
        assertFalse("A partial phrase must never become an accepted repetition", result.accepted)
        assertTrue("Partial matches must be explicit in diagnostics", result.reason == "PARTIAL_NOT_COUNTABLE")
        assertTrue("Single-clip validation must not fall back to partial matching", detector.detectUtterance(partial) == null)
    }

    @Test
    fun fullPhraseMatcherRejectsFragmentsShorterThanTheConfiguredWarpLimit() {
        fun frame(index: Int) = FloatArray(13) { dimension ->
            if (dimension == index % 13) 1f else if (dimension == (index + 1) % 13) 0.1f else 0f
        }
        val template = (0 until 30).map(::frame)
        val matcher = SubsequenceDtwMatcher(
            List(6) { template.map { it.copyOf() } },
            threshold = 0.03,
            minimumTemplateCoverage = 1.0
        )
        val halfPhrase = template.take(15).map { it.copyOf() }
        assertFalse("A half-length fragment must not align as the full phrase", matcher.score(halfPhrase).accepted)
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
    fun normalTempoVariationRemainsWithinDefaultDurationWarpPolicy() {
        val phrase = (0 until 16).map { i -> FloatArray(13) { d -> if (d == i % 13) 1f else 0f } }
        val slowPhrase = phrase.flatMapIndexed { index, frame ->
            if (index % 2 == 0) listOf(frame.copyOf(), frame.copyOf()) else listOf(frame.copyOf())
        }
        assertTrue(SubsequenceDtwMatcher(listOf(phrase), threshold = 0.02).score(slowPhrase).accepted)
    }

    @Test
    fun adaptiveVoiceActivityGateDetectsQuieterInputAboveTheNoiseFloor() {
        val detector = AdaptiveVoiceActivityDetector(initialNoiseFloorRms = 0.0002)
        repeat(80) { detector.process(0.00018, false) }
        val quietSpeech = detector.process(0.0011, false)
        assertTrue("Quiet speech should pass the adaptive start gate", quietSpeech.active)
        assertTrue(quietSpeech.snrDb > 5.0)
        val quieterTail = detector.process(0.0005, true)
        assertTrue("Hysteresis should preserve low-level phrase tails", quieterTail.active)
        val silence = detector.process(0.0001, true)
        assertFalse(silence.active)
    }

    @Test
    fun adaptiveVadRejectsCalibratedRoomNoiseButAcceptsClearerSpeech() {
        val vad = AdaptiveVoiceActivityDetector(
            initialNoiseFloorRms = 0.005,
            minimumStartRms = 0.00055,
            maximumStartRms = 0.025
        )
        repeat(10) {
            assertFalse("Calibrated room noise must not open speech", vad.process(0.005, false).active)
        }
        assertTrue("Speech clearly above the calibrated room noise should pass", vad.process(0.020, false).active)
    }

    @Test
    fun silenceBoundaryResetsVADAfterMatchedPhraseConsumesTheFeatureBuffer() {
        val tracker = VoiceSilenceBoundaryTracker(requiredQuietFrames = 4)
        tracker.onSpeechFrame()
        assertFalse(tracker.onQuietFrame(hasActiveUtterance = true))
        assertFalse(tracker.onQuietFrame(hasActiveUtterance = true))
        assertFalse(tracker.onQuietFrame(hasActiveUtterance = true))
        assertTrue("A phrase must leave continuation mode after the full quiet boundary", tracker.onQuietFrame(hasActiveUtterance = true))

        // Following silence while there is no current utterance must not trigger repeatedly.
        assertFalse(tracker.onQuietFrame(hasActiveUtterance = false))
        tracker.onSpeechFrame()
        assertFalse(tracker.onQuietFrame(hasActiveUtterance = true))
        assertFalse(tracker.onQuietFrame(hasActiveUtterance = true))
    }

    @Test
    fun voiceActivityGateUsesHysteresisAndIgnoresSilence() {
        assertFalse(VoiceActivityGate.isActive(0.0004, false))
        assertTrue(VoiceActivityGate.isActive(0.001, false))
        assertTrue(VoiceActivityGate.isActive(0.0005, true))
        assertTrue(VoiceActivityGate.isActive(0.003, false))
        assertFalse(VoiceActivityGate.isActive(Double.NaN, true))
    }


}
