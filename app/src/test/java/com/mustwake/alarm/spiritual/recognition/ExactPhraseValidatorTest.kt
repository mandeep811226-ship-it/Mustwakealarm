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
    fun doesNotTreatEmptyOrNullTranscriptAsARepetition() {
        assertEquals(PhraseRecognitionResult.NoMatch, ExactPhraseValidator.validate(null, profile))
        assertEquals(PhraseRecognitionResult.NoMatch, ExactPhraseValidator.validate("   ", profile))
    }
}
