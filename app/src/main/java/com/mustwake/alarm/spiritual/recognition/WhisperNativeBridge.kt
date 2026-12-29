package com.mustwake.alarm.spiritual.recognition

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

    @Synchronized
    external fun releaseContextNative(contextHandle: Long)
}
