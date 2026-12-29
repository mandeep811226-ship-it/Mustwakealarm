package com.mustwake.alarm.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Locale

enum class MissionType {
    NONE,
    MATH,
    QUIZ
}

enum class Difficulty {
    EASY,
    MEDIUM,
    HARD,
    EXTREME
}

@Entity(tableName = "alarms")
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val hour: Int,
    val minute: Int,
    val label: String = "Wake Up",
    val isEnabled: Boolean = true,
    // Comma-separated Calendar day ints: e.g., "2,3,4,5,6" (Mon-Fri). Empty = One-time alarm
    val repeatDays: String = "",
    // Persistable URI string from Android Document Picker (null = default system alarm sound)
    val customAudioUri: String? = null,
    val customAudioName: String = "Default Alarm Sound",
    // Volume settings (0 to 100 percentage of max alarm stream)
    val targetVolumePercent: Int = 100,
    val gradualFadeInSeconds: Int = 15,
    val lockVolumeButtons: Boolean = true,
    val vibrate: Boolean = true,
    // Mission settings (supports up to 100 problems)
    val missionType: MissionType = MissionType.MATH,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val missionCount: Int = 3,
    // Post-wake-up backup check: 0 = Off, or 3, 5, 10 minutes after main mission
    val backupCheckMinutes: Int = 5,
    // Minimum 10 questions for the one-time backup mission if check is missed
    val backupMissionCount: Int = 10,
    // Persistent repeats until explicit I'M AWAKE; Limited stops after max rounds.
    val verificationMode: String = "PERSISTENT",
    val verificationMaxRounds: Int = 4,
    val verificationIntervalMinutes: Int = 5,
    val confirmationWindowSeconds: Int = 45,
    // Exactly one wake method is selected for each alarm.
    val wakeMethod: String = "MISSION",
    val spiritualPracticeId: String? = null,
    val spiritualNoDetectionTimeoutSeconds: Int = 15
) {
    fun getFormattedTime(): String {
        val amPm = if (hour < 12) "AM" else "PM"
        val displayHour = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return String.format(Locale.ROOT, "%02d:%02d %s", displayHour, minute, amPm)
    }

    fun getRepeatDaysList(): List<Int> {
        if (repeatDays.isBlank()) return emptyList()
        return repeatDays.split(",").mapNotNull { it.trim().toIntOrNull() }
    }
}
