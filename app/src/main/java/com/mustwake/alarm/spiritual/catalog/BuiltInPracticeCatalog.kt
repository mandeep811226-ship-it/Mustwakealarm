package com.mustwake.alarm.spiritual.catalog

import com.mustwake.alarm.spiritual.domain.PracticeCountingMode
import com.mustwake.alarm.spiritual.domain.PracticeId
import com.mustwake.alarm.spiritual.domain.PracticeOrigin
import com.mustwake.alarm.spiritual.domain.PracticeTargetMode
import com.mustwake.alarm.spiritual.domain.SpiritualPractice

/**
 * Built-ins are data, not special-case session implementations.
 *
 * Voice recognition remains disabled until a matching offline profile has
 * passed pronunciation and false-positive validation on real devices.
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
            countingMode = PracticeCountingMode.MANUAL,
            defaultTargetMode = PracticeTargetMode.COUNT
        ),
        SpiritualPractice(
            id = PracticeId(MOOL_MANTAR_ID),
            name = "Mool Mantar",
            displayText = "ੴ",
            languageTag = "pa",
            origin = PracticeOrigin.BUILT_IN,
            countingMode = PracticeCountingMode.MANUAL,
            defaultTargetMode = PracticeTargetMode.COUNT
        ),
        SpiritualPractice(
            id = PracticeId(SATNAM_WAHEGURU_ID),
            name = "Satnam Waheguru",
            displayText = "ਸਤਿਨਾਮ ਵਾਹਿਗੁਰੂ",
            languageTag = "pa",
            origin = PracticeOrigin.BUILT_IN,
            countingMode = PracticeCountingMode.MANUAL,
            defaultTargetMode = PracticeTargetMode.COUNT
        )
    )

    fun find(id: String): SpiritualPractice? = practices.firstOrNull { it.id.value == id }
}
