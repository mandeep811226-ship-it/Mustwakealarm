package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertEquals
import org.junit.Test

class PhraseNormalizerTest {
    @Test
    fun removesUnicodePunctuationAndWhitespaceWithoutChangingGurmukhiLetters() {
        assertEquals(
            "ਵਾਹਿਗੁਰੂ",
            PhraseNormalizer.normalize("ਵਾਹਿਗੁਰੂ।")
        )
        assertEquals(
            "ਵਾਹਿਗੁਰੂ",
            PhraseNormalizer.normalize(" ਵਾਹਿ ਗੁਰੂ । ")
        )
    }

    @Test
    fun removesInvisibleFormattingCharacters() {
        assertEquals(
            "waheguru",
            PhraseNormalizer.normalize("Wahe\u200B Guru")
        )
    }

    @Test
    fun normalizationDoesNotTransliterateDifferentScripts() {
        assertEquals("waheguru", PhraseNormalizer.normalize("Waheguru"))
        assertEquals("वाहेगुरु", PhraseNormalizer.normalize("वाहेगुरु"))
    }
}
