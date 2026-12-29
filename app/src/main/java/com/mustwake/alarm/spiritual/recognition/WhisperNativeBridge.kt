package com.mustwake.alarm.spiritual.recognition

/**
 * Converts app locale tags to the language code expected by whisper.cpp.
 * BCP-47 region/script suffixes are intentionally removed (pa-IN -> pa).
 */
internal object WhisperLanguageTag {
    private val codePattern = Regex("^[a-z]{2,3}$")

    fun toWhisperCode(tag: String): String {
        val normalized = tag.trim().replace('_', '-').lowercase(java.util.Locale.ROOT)
        if (normalized.isBlank() || normalized == "auto") return "auto"
        val language = normalized.substringBefore('-')
        require(codePattern.matches(language)) { "Unsupported Whisper language tag: $tag" }
        return language
    }
}

/**
 * Serializes every JNI operation that touches a Whisper context.
 *
 * whisper.cpp contexts are not safe to free while whisper_full() is using them.
 * Keeping create/transcribe/release on the same monitor prevents a concurrent
 * release from racing an in-flight native inference call. Cancellation of the
 * calling coroutine does not interrupt a synchronous JNI call; the monitor
 * keeps the context alive until that call returns.
 */
class WhisperNativeBridge {
    init {
        System.loadLibrary("mustwake_whisper")
    }

    @Synchronized
    external fun createContextNative(modelPath: String): Long

    @Synchronized
    external fun transcribeNative(
        contextHandle: Long,
        pcm16: ShortArray,
        languageTag: String
    ): String?

    /** Returns [segmentCount, meanNoSpeechProbability, meanTokenProbability, minTokenProbability]. */
    @Synchronized
    external fun getLastMetricsNative(contextHandle: Long): FloatArray?

    @Synchronized
    external fun releaseContextNative(contextHandle: Long)
}
