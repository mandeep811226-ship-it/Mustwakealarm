package com.mustwake.alarm.spiritual.recognition

class WhisperNativeBridge {
    init { System.loadLibrary("mustwake_whisper") }
    external fun createContextNative(modelPath: String): Long
    external fun transcribeNative(contextHandle: Long, pcm16: ShortArray, languageTag: String): String?
    external fun releaseContextNative(contextHandle: Long)
}
