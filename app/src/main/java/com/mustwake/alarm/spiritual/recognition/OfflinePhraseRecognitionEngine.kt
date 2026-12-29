package com.mustwake.alarm.spiritual.recognition

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Build.VERSION_CODES
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import android.os.Bundle
import android.annotation.TargetApi
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.text.Normalizer
import java.util.Locale

/**
 * Strict on-device phrase recognizer adapter.
 *
 * It never falls back to a network recognizer. A transcript is accepted only
 * when the on-device service supplies a confidence score meeting the profile
 * threshold and the normalized transcript exactly matches an approved phrase.
 * Unsupported devices cannot complete a voice-only repetition practice.
 */
data class PhraseRecognitionProfile(
    val id: String,
    val languageTag: String,
    val acceptedPhrases: Set<String>,
    val minimumConfidence: Float = 0.82f
) {
    init {
        require(id.isNotBlank())
        require(languageTag.isNotBlank())
        require(acceptedPhrases.isNotEmpty())
        require(minimumConfidence in 0f..1f)
    }
}

sealed interface PhraseRecognitionResult {
    data class Accepted(val normalizedPhrase: String, val confidence: Float) : PhraseRecognitionResult
    data class Uncertain(val transcript: String?, val confidence: Float?) : PhraseRecognitionResult
    data object NoMatch : PhraseRecognitionResult
    data class Failure(val errorCode: Int) : PhraseRecognitionResult
}

object PhraseNormalizer {
    fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(Regex("[\\p{Punct}\\s]+"), "")
            .trim()
}

class OfflinePhraseRecognitionEngine(
    context: Context,
    private val profile: PhraseRecognitionProfile,
    private val onResult: (PhraseRecognitionResult) -> Unit,
    private val onVoiceActivity: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var checkingSupport = false
    private var lastAcceptedAtMillis = 0L
    private val languageCandidates = run {
        val baseLanguage = profile.languageTag.substringBefore('-').lowercase(Locale.ROOT)
        val fallbacks = when (baseLanguage) {
            "pa" -> listOf("pa-IN", "pa", "hi-IN", "en-IN")
            "hi" -> listOf("hi-IN", "hi", "pa-IN", "en-IN")
            "en" -> listOf("en-IN", "en-US", "en", "hi-IN", "pa-IN")
            else -> listOf("hi-IN", "pa-IN", "en-IN")
        }
        (listOf(profile.languageTag, baseLanguage) + fallbacks).distinct()
    }
    private var languageCandidateIndex = 0
    private var modelDownloadRequested = false
    private val activeLanguageTag: String get() = languageCandidates[languageCandidateIndex.coerceIn(languageCandidates.indices)]

    val isAvailable: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)

    @TargetApi(Build.VERSION_CODES.S)
    fun start() {
        mainHandler.post {
            if (!isAvailable || listening || checkingSupport) {
                if (!isAvailable) MustWakeDiagnostics.record(appContext, level = "ERROR", category = "SPIRITUAL_RECOGNITION", event = "on_device_recognition_unavailable", details = "sdk=${Build.VERSION.SDK_INT}; profile=${profile.id}; requestedLanguage=${profile.languageTag}; onDeviceAvailable=false")
                return@post
            }
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext).also { speech ->
                    speech.setRecognitionListener(listener)
                }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguageTag)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            val speechServices = runCatching {
                appContext.packageManager.queryIntentServices(
                    Intent("android.speech.RecognitionService"),
                    0
                ).map { it.serviceInfo.packageName }.distinct()
            }.getOrDefault(emptyList())
            MustWakeDiagnostics.record(
                appContext,
                category = "SPIRITUAL_RECOGNITION",
                event = "recognition_provider_detected",
                details = "providerPackages=${speechServices.joinToString(",")}; profile=${profile.id}"
            )
            if (Build.VERSION.SDK_INT >= VERSION_CODES.TIRAMISU) {
                checkingSupport = true
                try {
                    recognizer?.checkRecognitionSupport(
                        intent,
                        appContext.mainExecutor,
                        object : RecognitionSupportCallback {
                            override fun onSupportResult(support: RecognitionSupport) {
                                checkingSupport = false
                                val installed = support.installedOnDeviceLanguages
                                val downloadable = support.supportedOnDeviceLanguages
                                val pending = support.pendingOnDeviceLanguages
                                val online = support.onlineLanguages
                                MustWakeDiagnostics.record(
                                    appContext,
                                    category = "SPIRITUAL_RECOGNITION",
                                    event = "recognition_language_support",
                                    details = "requested=$activeLanguageTag; installed=$installed; downloadable=$downloadable; pending=$pending; online=$online; providerPackages=${speechServices.joinToString(",")}"
                                )
                                val language = activeLanguageTag.lowercase(Locale.ROOT)
                                val base = language.substringBefore('-')
                                val isInstalled = installed.any {
                                    it.equals(language, ignoreCase = true) ||
                                        it.substringBefore('-').equals(base, ignoreCase = true)
                                }
                                val canDownload = downloadable.any {
                                    it.equals(language, ignoreCase = true) ||
                                        it.substringBefore('-').equals(base, ignoreCase = true)
                                }
                                val isPending = pending.any {
                                    it.equals(language, ignoreCase = true) ||
                                        it.substringBefore('-').equals(base, ignoreCase = true)
                                }
                                if (isInstalled) {
                                    startListening(intent)
                                } else if (canDownload || isPending) {
                                    if (canDownload && !modelDownloadRequested) {
                                        modelDownloadRequested = true
                                        runCatching {
                                            recognizer?.triggerModelDownload(intent)
                                                ?: error("Speech recognizer instance is unavailable")
                                            MustWakeDiagnostics.record(
                                                appContext,
                                                category = "SPIRITUAL_RECOGNITION",
                                                event = "language_model_download_requested",
                                                details = "language=$activeLanguageTag; profile=${profile.id}; initialDownloadMayRequireNetwork=true"
                                            )
                                        }.onFailure { error ->
                                            MustWakeDiagnostics.record(
                                                appContext,
                                                level = "ERROR",
                                                category = "SPIRITUAL_RECOGNITION",
                                                event = "language_model_download_request_failed",
                                                details = "language=$activeLanguageTag; exception=${error.javaClass.simpleName}; message=${error.message.orEmpty()}"
                                            )
                                        }
                                    } else {
                                        MustWakeDiagnostics.record(
                                            appContext,
                                            category = "SPIRITUAL_RECOGNITION",
                                            event = "language_model_still_pending",
                                            details = "language=$activeLanguageTag; pending=$pending"
                                        )
                                    }
                                    onResult(PhraseRecognitionResult.Failure(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
                                } else {
                                    MustWakeDiagnostics.record(
                                        appContext,
                                        level = "ERROR",
                                        category = "SPIRITUAL_RECOGNITION",
                                        event = "language_not_supported_on_device",
                                        details = "language=$activeLanguageTag; installed=$installed; downloadable=$downloadable; pending=$pending; online=$online"
                                    )
                                    if (languageCandidateIndex < languageCandidates.lastIndex) {
                                        languageCandidateIndex += 1
                                        MustWakeDiagnostics.record(
                                            appContext,
                                            level = "WARN",
                                            category = "SPIRITUAL_RECOGNITION",
                                            event = "recognition_language_fallback",
                                            details = "to=$activeLanguageTag; profile=${profile.id}"
                                        )
                                    }
                                    onResult(PhraseRecognitionResult.Failure(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
                                }
                            }

                            override fun onError(error: Int) {
                                checkingSupport = false
                                MustWakeDiagnostics.record(
                                    appContext,
                                    level = "WARN",
                                    category = "SPIRITUAL_RECOGNITION",
                                    event = "recognition_support_check_error",
                                    details = "code=$error; language=$activeLanguageTag; fallingBackToStartListening=true"
                                )
                                startListening(intent)
                            }
                        }
                    )
                } catch (error: RuntimeException) {
                    checkingSupport = false
                    MustWakeDiagnostics.record(
                        appContext,
                        level = "ERROR",
                        category = "SPIRITUAL_RECOGNITION",
                        event = "recognition_support_check_exception",
                        details = "language=$activeLanguageTag; exception=${error.javaClass.simpleName}; message=${error.message.orEmpty()}"
                    )
                    startListening(intent)
                }
            } else {
                startListening(intent)
            }
        }
    }

    private fun startListening(intent: Intent) {
        if (listening) return
        listening = true
        MustWakeDiagnostics.record(
            appContext,
            category = "SPIRITUAL_RECOGNITION",
            event = "recognition_start_requested",
            details = "profile=${profile.id}; requestedLanguage=${profile.languageTag}; activeLanguage=$activeLanguageTag; onDeviceAvailable=true"
        )
        try {
            recognizer?.startListening(intent)
        } catch (error: RuntimeException) {
            listening = false
            MustWakeDiagnostics.record(
                appContext,
                level = "ERROR",
                category = "SPIRITUAL_RECOGNITION",
                event = "recognition_start_exception",
                details = "profile=${profile.id}; language=$activeLanguageTag; exception=${error.javaClass.simpleName}; message=${error.message.orEmpty()}"
            )
            onResult(PhraseRecognitionResult.Failure(SpeechRecognizer.ERROR_CLIENT))
        }
    }

    fun stop() {
        mainHandler.post {
            listening = false
            recognizer?.stopListening()
        }
    }

    fun release() {
        mainHandler.post {
            listening = false
            recognizer?.destroy()
            recognizer = null
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() { onVoiceActivity() }
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            listening = false
            val failedLanguage = activeLanguageTag
            val errorName = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "AUDIO"
                SpeechRecognizer.ERROR_CLIENT -> "CLIENT"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "INSUFFICIENT_PERMISSIONS"
                SpeechRecognizer.ERROR_NETWORK -> "NETWORK"
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "NETWORK_TIMEOUT"
                SpeechRecognizer.ERROR_NO_MATCH -> "NO_MATCH"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "RECOGNIZER_BUSY"
                SpeechRecognizer.ERROR_SERVER -> "SERVER"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "SPEECH_TIMEOUT"
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "LANGUAGE_NOT_SUPPORTED"
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "LANGUAGE_UNAVAILABLE"
                SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> "CANNOT_CHECK_SUPPORT"
                SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> "CANNOT_LISTEN_TO_DOWNLOAD_EVENTS"
                else -> "UNKNOWN"
            }
            MustWakeDiagnostics.record(
                appContext,
                level = if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) "WARN" else "ERROR",
                category = "SPIRITUAL_RECOGNITION",
                event = "recognition_error",
                details = "code=$error; name=$errorName; profile=${profile.id}; failedLanguage=$failedLanguage; candidateIndex=$languageCandidateIndex; candidateCount=${languageCandidates.size}; onDeviceAvailable=$isAvailable"
            )
            if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED && languageCandidateIndex < languageCandidates.lastIndex) {
                languageCandidateIndex += 1
                MustWakeDiagnostics.record(appContext, level = "WARN", category = "SPIRITUAL_RECOGNITION", event = "recognition_language_fallback", details = "from=$failedLanguage; to=$activeLanguageTag; profile=${profile.id}")
            }
            onResult(PhraseRecognitionResult.Failure(error))
        }

        override fun onResults(results: Bundle?) {
            listening = false
            val transcripts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
            val normalizedAllowed = profile.acceptedPhrases.map(PhraseNormalizer::normalize).toSet()
            val candidates = transcripts.mapIndexed { index, transcript ->
                transcript to scores?.getOrNull(index)
            }
            val exact = candidates.firstOrNull { (transcript, score) ->
                PhraseNormalizer.normalize(transcript) in normalizedAllowed &&
                    (score == null || score >= profile.minimumConfidence)
            }
            if (exact != null) {
                MustWakeDiagnostics.record(appContext, category = "SPIRITUAL_RECOGNITION", event = "phrase_match_accepted_candidate", details = "profile=${profile.id}; language=$activeLanguageTag; confidence=${exact.second ?: -1f}; transcriptStored=false")
                val now = System.currentTimeMillis()
                // Suppress recognizer duplicate callbacks for the same utterance window.
                if (now - lastAcceptedAtMillis >= 700L) {
                    lastAcceptedAtMillis = now
                    onResult(PhraseRecognitionResult.Accepted(
                        PhraseNormalizer.normalize(exact.first),
                        exact.second ?: 0f
                    ))
                }
            } else if (candidates.isEmpty()) {
                MustWakeDiagnostics.record(appContext, level = "WARN", category = "SPIRITUAL_RECOGNITION", event = "recognition_empty_result", details = "profile=${profile.id}; language=$activeLanguageTag; transcriptStored=false")
                onResult(PhraseRecognitionResult.NoMatch)
            } else {
                MustWakeDiagnostics.record(appContext, level = "WARN", category = "SPIRITUAL_RECOGNITION", event = "recognition_phrase_not_matched", details = "profile=${profile.id}; language=$activeLanguageTag; candidateCount=${candidates.size}; transcriptStored=false")
                onResult(PhraseRecognitionResult.Uncertain(
                    candidates.first().first,
                    candidates.first().second
                ))
            }
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
