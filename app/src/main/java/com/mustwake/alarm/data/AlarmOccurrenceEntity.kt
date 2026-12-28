package com.mustwake.alarm.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One concrete firing of a configured alarm. The stable occurrenceId makes a
 * duplicate AlarmManager broadcast idempotent across process restarts.
 */
@Entity(
    tableName = "alarm_occurrences",
    indices = [Index(value = ["alarmId", "scheduledAtMillis"]), Index(value = ["state"])]
)
data class AlarmOccurrenceEntity(
    @PrimaryKey
    val occurrenceId: String,
    val alarmId: Int,
    val scheduledAtMillis: Long,
    val state: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    /** Reserved for serialized mission state; null until the mission engine persists progress. */
    val missionProgress: String? = null,
    val backupMissionProgress: String? = null,
    /** Reserved for durable follow-up stage association. */
    val wakeStage: String? = null
) {
    companion object {
        fun stableId(alarmId: Int, scheduledAtMillis: Long): String =
            alarmId.toString() + ":" + scheduledAtMillis.toString()

        const val STATE_STARTING = "starting"
        const val STATE_RINGING = "ringing"
        const val STATE_FAILED = "failed"
        const val STATE_DISMISSED = "dismissed"
        const val STATE_MISSED = "missed"
    }
}
