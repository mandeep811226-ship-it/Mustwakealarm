package com.mustwake.alarm.spiritual.catalog

import com.mustwake.alarm.spiritual.domain.PracticeCountingMode
import com.mustwake.alarm.spiritual.domain.PracticeId
import com.mustwake.alarm.spiritual.domain.PracticeOrigin
import com.mustwake.alarm.spiritual.domain.PracticeTargetMode
import com.mustwake.alarm.spiritual.domain.SpiritualPractice

/**
 * Built-ins are data, not special-case session implementations.
 *
 * Every built-in practice is configured for strict on-device phrase recognition.
 * No manual repetition path is supported.
 */
object BuiltInPracticeCatalog {
    const val WAHEGURU_SIMRAN_ID = "builtin.waheguru_simran"
    const val MOOL_MANTAR_ID = "builtin.mool_mantar"
    const val SATNAM_WAHEGURU_ID = "builtin.satnam_waheguru"

    val practices: List<SpiritualPractice> = listOf(
        SpiritualPractice(
            id = PracticeId(WAHEGURU_SIMRAN_ID),
            name = "Waheguru Simran",
            displayText = "ਵਾਹਿਗੁਰੂ",
            languageTag = "pa",
            origin = PracticeOrigin.BUILT_IN,
            countingMode = PracticeCountingMode.VOICE,
            defaultTargetMode = PracticeTargetMode.COUNT,
            recognitionProfileId = "builtin:waheguru_simran",
            isVoiceRecognitionValidated = true
        ),
        SpiritualPractice(
            id = PracticeId(MOOL_MANTAR_ID),
            name = "Mool Mantar",
            displayText = "ੴ ਸਤਿ ਨਾਮੁ ਕਰਤਾ ਪੁਰਖੁ ਨਿਰਭਉ ਨਿਰਵੈਰੁ ਅਕਾਲ ਮੂਰਤਿ ਅਜੂਨੀ ਸੈਭੰ ਗੁਰ ਪ੍ਰਸਾਦਿ",
            languageTag = "pa",
            origin = PracticeOrigin.BUILT_IN,
            countingMode = PracticeCountingMode.VOICE,
            defaultTargetMode = PracticeTargetMode.COUNT,
            recognitionProfileId = "builtin:mool_mantar",
            isVoiceRecognitionValidated = true
        ),
        SpiritualPractice(
            id = PracticeId(SATNAM_WAHEGURU_ID),
            name = "Satnam Waheguru",
            displayText = "ਸਤਿਨਾਮ ਵਾਹਿਗੁਰੂ",
            languageTag = "pa",
            origin = PracticeOrigin.BUILT_IN,
            countingMode = PracticeCountingMode.VOICE,
            defaultTargetMode = PracticeTargetMode.COUNT,
            recognitionProfileId = "builtin:satnam_waheguru",
            isVoiceRecognitionValidated = true
        )
    )

    fun find(id: String): SpiritualPractice? = practices.firstOrNull { it.id.value == id }
}
