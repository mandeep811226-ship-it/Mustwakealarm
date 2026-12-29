package com.mustwake.alarm.spiritual.recognition

import java.text.Normalizer
import java.util.Locale

data class PhraseRecognitionProfile(val id: String, val languageTag: String, val acceptedPhrases: Set<String>) {
    init { require(id.isNotBlank()); require(languageTag.isNotBlank()); require(acceptedPhrases.isNotEmpty()) }
}
sealed interface PhraseRecognitionResult {
    data class Accepted(val normalizedPhrase: String): PhraseRecognitionResult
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
        val allowed=profile.acceptedPhrases.map(PhraseNormalizer::normalize).toSet()
        return if(normalized in allowed) PhraseRecognitionResult.Accepted(normalized) else PhraseRecognitionResult.Uncertain
    }
}