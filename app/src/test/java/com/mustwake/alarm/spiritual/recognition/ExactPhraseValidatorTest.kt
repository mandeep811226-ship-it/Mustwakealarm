package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertEquals
import org.junit.Test

class ExactPhraseValidatorTest {
    private val profile = PhraseRecognitionProfile(
        id = "waheguru",
        languageTag = "pa-IN",
        acceptedPhrases = setOf("ਵਾਹਿਗੁਰੂ", "वाहेगुरु", "waheguru")
    )

    @Test
    fun acceptsOnlyExactWhitelistedPhraseAfterUnicodeNormalization() {
        assertEquals(
            PhraseRecognitionResult.Accepted(PhraseNormalizer.normalize("ਵਾਹਿਗੁਰੂ")),
            ExactPhraseValidator.validate("ਵਾਹਿਗੁਰੂ।", profile)
        )
        assertEquals(
            PhraseRecognitionResult.Accepted("waheguru"),
            ExactPhraseValidator.validate("Wahe Guru", profile)
        )
    }

    @Test
    fun rejectsPartialPhraseAndAdditionalWords() {
        assertEquals(
            PhraseRecognitionResult.Uncertain,
            ExactPhraseValidator.validate("wahe", profile)
        )
        assertEquals(
            PhraseRecognitionResult.Uncertain,
            ExactPhraseValidator.validate("waheguru ji", profile)
        )
    }

    @Test
    fun acceptsConfiguredPunjabiAndHindiScriptsIndependently() {
        assertEquals(
            PhraseRecognitionResult.Accepted(PhraseNormalizer.normalize("ਵਾਹਿਗੁਰੂ")),
            ExactPhraseValidator.validate("ਵਾਹਿ ਗੁਰੂ", profile)
        )
        assertEquals(
            PhraseRecognitionResult.Accepted(PhraseNormalizer.normalize("वाहेगुरु")),
            ExactPhraseValidator.validate("वाहेगुरु।", profile)
        )
    }

    @Test
    fun doesNotTransliterateOrAcceptMixedScripts() {
        val omittedMatra = ExactPhraseValidator.validate("वाहिगुरु", profile)
        assert(omittedMatra is PhraseRecognitionResult.Accepted)
        assert(!(omittedMatra as PhraseRecognitionResult.Accepted).exact)
        assertEquals(
            PhraseRecognitionResult.Uncertain,
            ExactPhraseValidator.validate("ਵਾਹिगुरु", profile)
        )
    }

    @Test
    fun acceptsUpToTwelveSeparatedRepetitionsButRejectsThirteen() {
        assertEquals(
            PhraseRecognitionResult.Accepted("waheguru", 12),
            ExactPhraseValidator.validate("Wahe Guru, ".repeat(11) + "Wahe Guru", profile)
        )
        assertEquals(
            PhraseRecognitionResult.Uncertain,
            ExactPhraseValidator.validate("Waheguru ".repeat(13), profile)
        )
    }

    @Test
    fun reportsEachExactPunjabiRepetitionInOneSegment() {
        val punjabi = PhraseRecognitionProfile(
            id = "builtin.waheguru.pa",
            languageTag = "pa-IN",
            acceptedPhrases = setOf("ਵਾਹਿਗੁਰੂ", "waheguru")
        )
        assertEquals(
            PhraseRecognitionResult.Accepted(PhraseNormalizer.normalize("ਵਾਹਿਗੁਰੂ"), 3),
            ExactPhraseValidator.validate("ਵਾਹਿਗੁਰੂ ਵਾਹਿਗੁਰੂ ਵਾਹਿਗੁਰੂ", punjabi)
        )
    }

    @Test
    fun doesNotTreatEmptyOrNullTranscriptAsARepetition() {
        assertEquals(PhraseRecognitionResult.NoMatch, ExactPhraseValidator.validate(null, profile))
        assertEquals(PhraseRecognitionResult.NoMatch, ExactPhraseValidator.validate("   ", profile))
    }
}
