package com.mustwake.alarm.spiritual.domain

/**
 * Stable identifiers are persisted in Room and attached to alarm settings.
 * Never derive an ID from a translated/display name.
 */
@JvmInline
value class PracticeId(val value: String) {
    init {
        require(value.isNotBlank()) { "Practice ID cannot be blank" }
    }
}

enum class PracticeOrigin {
    BUILT_IN,
    USER_CREATED
}

enum class PracticeTargetMode {
    COUNT,
    DURATION,
    COUNT_AND_DURATION
}

enum class PracticeCountingMode {
    MANUAL,
    VOICE,
    DURATION_ONLY
}

enum class PracticeSessionState {
    CREATED,
    LISTENING,
    PAUSED,
    INTERRUPTED,
    TARGET_COMPLETED,
    AWAITING_AWAKE_CONFIRMATION,
    COMPLETED,
    CANCELLED
}

data class PracticeTarget(
    val mode: PracticeTargetMode,
    val repetitionTarget: Int? = null,
    val durationMillis: Long? = null
) {
    init {
        require(repetitionTarget == null || repetitionTarget > 0) {
            "Repetition target must be positive"
        }
        require(durationMillis == null || durationMillis > 0L) {
            "Duration target must be positive"
        }
        when (mode) {
            PracticeTargetMode.COUNT -> require(repetitionTarget != null)
            PracticeTargetMode.DURATION -> require(durationMillis != null)
            PracticeTargetMode.COUNT_AND_DURATION -> {
                require(repetitionTarget != null)
                require(durationMillis != null)
            }
        }
    }
}

data class SpiritualPractice(
    val id: PracticeId,
    val name: String,
    val displayText: String,
    val languageTag: String,
    val origin: PracticeOrigin,
    val countingMode: PracticeCountingMode,
    val defaultTargetMode: PracticeTargetMode,
    val recognitionProfileId: String? = null,
    val isVoiceRecognitionValidated: Boolean = false,
    val bundledAudioIds: List<String> = emptyList(),
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    init {
        require(name.isNotBlank()) { "Practice name cannot be blank" }
        require(languageTag.isNotBlank()) { "Language tag cannot be blank" }
        require(
            !isVoiceRecognitionValidated ||
                (!recognitionProfileId.isNullOrBlank() && countingMode == PracticeCountingMode.VOICE)
        ) {
            "Validated voice counting requires a voice mode and recognition profile"
        }
    }

    val allowsVoiceCounting: Boolean
        get() = countingMode == PracticeCountingMode.VOICE &&
            isVoiceRecognitionValidated &&
            !recognitionProfileId.isNullOrBlank()
}
