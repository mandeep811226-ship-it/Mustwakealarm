package com.mustwake.alarm.spiritual.recognition

class WhisperNativeBridge {
    init { System.loadLibrary("mustwake_whisper") }
    external fun transcribeNative(modelPath: String, pcm16: ShortArray, languageTag: String): String?
}