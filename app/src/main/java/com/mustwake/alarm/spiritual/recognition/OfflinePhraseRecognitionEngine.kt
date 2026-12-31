package com.mustwake.alarm.spiritual.recognition

import java.text.Normalizer
import java.util.Locale

data class PhraseRecognitionProfile(val id: String, val languageTag: String, val acceptedPhrases: Set<String>) {
    init { require(id.isNotBlank()); require(languageTag.isNotBlank()); require(acceptedPhrases.isNotEmpty()) }
}
sealed interface PhraseRecognitionResult {
    data class Accepted(
        val normalizedPhrase: String,
        val repetitionCount: Int = 1,
        val similarity: Double = 1.0,
        val exact: Boolean = true
    ): PhraseRecognitionResult
    data object NoMatch: PhraseRecognitionResult
    data object Uncertain: PhraseRecognitionResult
}
object PhraseNormalizer {
    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{P}\\p{Z}\\s\\p{Cf}]+"), "")
}
object ExactPhraseValidator {
    private const val MIN_APPROXIMATE_SIMILARITY = 0.60

    fun validate(transcript: String?, profile: PhraseRecognitionProfile): PhraseRecognitionResult {
        if (transcript.isNullOrBlank()) return PhraseRecognitionResult.NoMatch
        val normalized = PhraseNormalizer.normalize(transcript)
        if (normalized.isBlank()) return PhraseRecognitionResult.NoMatch
        val allowed = profile.acceptedPhrases.map(PhraseNormalizer::normalize).filter { it.isNotBlank() }.toSet()

        allowed.forEach { phrase ->
            for (repetitions in 1..12) {
                val expected = phrase.repeat(repetitions)
                if (normalized == expected) {
                    return PhraseRecognitionResult.Accepted(phrase, repetitions, 1.0, true)
                }
            }
        }

        // ASR may omit or substitute a Punjabi vowel sign/character. Permit a
        // bounded edit-distance mismatch, but never fuzzy-match very short words.
        var best: PhraseRecognitionResult.Accepted? = null
        allowed.forEach { phrase ->
            if (phrase.length < 4) return@forEach
            for (repetitions in 1..12) {
                val expected = phrase.repeat(repetitions)
                if (kotlin.math.abs(normalized.length - expected.length) > 1) continue
                val similarity = similarity(normalized, expected)
                if (similarity >= MIN_APPROXIMATE_SIMILARITY &&
                    (best == null || similarity > best!!.similarity)
                ) {
                    best = PhraseRecognitionResult.Accepted(phrase, repetitions, similarity, false)
                }
            }
        }
        return best ?: PhraseRecognitionResult.Uncertain
    }

    private fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val previous = IntArray(b.length + 1) { it }
        val current = IntArray(b.length + 1)
        for (i in a.indices) {
            current[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
            }
            for (j in previous.indices) previous[j] = current[j]
        }
        val distance = previous[b.length]
        return 1.0 - distance.toDouble() / maxOf(a.length, b.length)
    }
}
