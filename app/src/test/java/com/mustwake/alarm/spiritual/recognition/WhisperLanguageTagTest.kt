package com.mustwake.alarm.spiritual.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WhisperLanguageTagTest {
    @Test
    fun stripsRegionAndNormalizesCase() {
        assertEquals("pa", WhisperLanguageTag.toWhisperCode("pa-IN"))
        assertEquals("hi", WhisperLanguageTag.toWhisperCode("HI_in"))
        assertEquals("en", WhisperLanguageTag.toWhisperCode("en-US"))
    }

    @Test
    fun supportsAutomaticLanguageDetection() {
        assertEquals("auto", WhisperLanguageTag.toWhisperCode("auto"))
        assertEquals("auto", WhisperLanguageTag.toWhisperCode(""))
        assertEquals("auto", WhisperLanguageTag.toWhisperCode("   "))
    }

    @Test
    fun rejectsMalformedLanguageTags() {
        assertThrows(IllegalArgumentException::class.java) {
            WhisperLanguageTag.toWhisperCode("@@invalid")
        }
        assertThrows(IllegalArgumentException::class.java) {
            WhisperLanguageTag.toWhisperCode("p")
        }
    }
}
