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
        assertEquals(
            PhraseRecognitionResult.Uncertain,
            ExactPhraseValidator.validate("वाहिगुरु", profile)
        )
        assertEquals(
            PhraseRecognitionResult.Uncertain,
            ExactPhraseValidator.validate("ਵਾਹिगुरु", profile)
        )
    }

    @Test
    fun acceptsUpToFourSeparatedRepetitionsButRejectsFive() {
        assertEquals(
            PhraseRecognitionResult.Accepted("waheguru", 4),
            ExactPhraseValidator.validate("Wahe Guru, Wahe Guru, Wahe Guru, Wahe Guru", profile)
        )
        assertEquals(
            PhraseRecognitionResult.Uncertain,
            ExactPhraseValidator.validate("Waheguru ".repeat(5), profile)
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
