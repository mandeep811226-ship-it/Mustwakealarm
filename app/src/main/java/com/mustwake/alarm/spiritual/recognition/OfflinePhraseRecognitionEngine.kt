package com.mustwake.alarm.spiritual.recognition

import java.text.Normalizer
import java.util.Locale

data class PhraseRecognitionProfile(val id: String, val languageTag: String, val acceptedPhrases: Set<String>) {
    init { require(id.isNotBlank()); require(languageTag.isNotBlank()); require(acceptedPhrases.isNotEmpty()) }
}
sealed interface PhraseRecognitionResult {
    data class Accepted(val normalizedPhrase: String, val repetitionCount: Int = 1): PhraseRecognitionResult
    data object NoMatch: PhraseRecognitionResult
    data object Uncertain: PhraseRecognitionResult
}
object PhraseNormalizer {
    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{P}\\p{Z}\\s\\p{Cf}]+"), "")
}
object ExactPhraseValidator {
    fun validate(transcript: String?, profile: PhraseRecognitionProfile): PhraseRecognitionResult {
        if (transcript.isNullOrBlank()) return PhraseRecognitionResult.NoMatch
        val normalized=PhraseNormalizer.normalize(transcript)
        if(normalized.isBlank()) return PhraseRecognitionResult.NoMatch
        val allowed = profile.acceptedPhrases.map(PhraseNormalizer::normalize).filter { it.isNotBlank() }.toSet()
        // Accept exact repetitions of a configured full phrase (e.g. Wahe Guru, Wahe Guru).
        val matched = allowed.firstNotNullOfOrNull { phrase ->
            when {
                normalized == phrase -> phrase to 1
                else -> (2..12).firstOrNull { repetitions -> normalized == phrase.repeat(repetitions) }?.let { phrase to it }
            }
        }
        return if (matched != null) PhraseRecognitionResult.Accepted(matched.first, matched.second) else PhraseRecognitionResult.Uncertain
    }
}