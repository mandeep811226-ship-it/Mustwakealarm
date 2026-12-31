package com.mustwake.alarm.spiritual.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local, user-owned practice definition. Built-in entries are seeded by the
 * catalog; user entries can be edited without changing their stable IDs.
 *
 * Voice recognition is the repetition-counting path. The configured full phrase
 * is validated against the offline Punjabi recognizer output. No personal voice
 * enrollment is required; raw microphone audio and transcripts are not persisted.
 */
@Entity(
    tableName = "spiritual_practices",
    indices = [Index(value = ["origin"]), Index(value = ["updatedAtMillis"])]
)
data class SpiritualPracticeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val displayText: String,
    val languageTag: String,
    val origin: String,
    val countingMode: String = "MANUAL",
    val targetMode: String = "COUNT",
    val repetitionTarget: Int? = null,
    val durationMillis: Long? = null,
    val recognitionProfileId: String? = null,
    val voiceRecognitionValidated: Boolean = false,
    val countVisible: Boolean = true,
    val audioMode: String = "NONE",
    val audioUri: String? = null,
    val noDetectionTimeoutSeconds: Int = 15,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val isEnabled: Boolean = true
) {
    init {
        require(id.isNotBlank())
        require(name.isNotBlank())
        require(displayText.isNotBlank())
        require(languageTag.isNotBlank())
        require(origin == "BUILT_IN" || origin == "USER_CREATED")
        require(countingMode in setOf("MANUAL", "VOICE", "DURATION_ONLY"))
        require(targetMode in setOf("COUNT", "DURATION", "COUNT_AND_DURATION"))
        require(noDetectionTimeoutSeconds in setOf(10, 15, 20, 25))
        require(repetitionTarget == null || repetitionTarget > 0)
        require(durationMillis == null || durationMillis > 0L)
        require(
            !voiceRecognitionValidated ||
                (countingMode == "VOICE" && !recognitionProfileId.isNullOrBlank())
        )
    }
}

@Entity(
    tableName = "alarm_practice_settings",
    primaryKeys = ["alarmId"],
    indices = [Index(value = ["practiceId"])]
)
data class AlarmPracticeSettingsEntity(
    val alarmId: Int,
    val practiceId: String,
    val targetMode: String,
    val repetitionTarget: Int?,
    val durationMillis: Long?,
    val countVisible: Boolean = true,
    val noDetectionTimeoutSeconds: Int = 15,
    val updatedAtMillis: Long
) {
    init {
        require(alarmId > 0)
        require(practiceId.isNotBlank())
        require(targetMode in setOf("COUNT", "DURATION", "COUNT_AND_DURATION"))
        require(noDetectionTimeoutSeconds in setOf(10, 15, 20, 25))
    }
}

/** Durable session snapshot; raw microphone audio is intentionally not stored. */
@Entity(
    tableName = "practice_sessions",
    indices = [Index(value = ["alarmId", "state"]), Index(value = ["updatedAtMillis"])]
)
data class PracticeSessionEntity(
    @PrimaryKey val sessionId: String,
    val alarmId: Int,
    val occurrenceId: String?,
    val practiceId: String,
    val state: String,
    val acceptedRepetitions: Int = 0,
    val elapsedPracticeMillis: Long = 0L,
    val sessionStartedAtMillis: Long,
    val lastValidDetectionAtMillis: Long? = null,
    val noDetectionDeadlineAtMillis: Long? = null,
    val alarmRingingForNoDetection: Boolean = false,
    val updatedAtMillis: Long
) {
    init {
        require(sessionId.isNotBlank())
        require(alarmId > 0)
        require(practiceId.isNotBlank())
        require(acceptedRepetitions >= 0)
        require(elapsedPracticeMillis >= 0L)
    }
}
