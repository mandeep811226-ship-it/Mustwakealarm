package com.mustwake.alarm.spiritual.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SpiritualPracticeDao {
    @Query("SELECT * FROM spiritual_practices WHERE isEnabled = 1 ORDER BY origin ASC, name COLLATE NOCASE ASC")
    fun observePractices(): Flow<List<SpiritualPracticeEntity>>

    @Query("SELECT * FROM spiritual_practices WHERE id = :id LIMIT 1")
    suspend fun getPractice(id: String): SpiritualPracticeEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPractice(practice: SpiritualPracticeEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBuiltInIfMissing(practice: SpiritualPracticeEntity): Long

    @Update
    suspend fun updatePractice(practice: SpiritualPracticeEntity)

    @Query("UPDATE spiritual_practices SET countingMode = 'VOICE', recognitionProfileId = NULL, voiceRecognitionValidated = 0, updatedAtMillis = :updatedAt WHERE origin = 'USER_CREATED' AND (countingMode != 'VOICE' OR voiceRecognitionValidated = 0 OR recognitionProfileId IS NULL)")
    suspend fun migrateCustomPracticesToVoiceOnly(updatedAt: Long): Int

    @Query("UPDATE spiritual_practices SET isEnabled = 0, updatedAtMillis = :updatedAt WHERE id = :id AND origin = 'USER_CREATED'")
    suspend fun disableCustomPractice(id: String, updatedAt: Long): Int

    @Query("SELECT COUNT(*) FROM alarms WHERE spiritualPracticeId = :id")
    suspend fun countAlarmAssignments(id: String): Int

    @Query("DELETE FROM spiritual_practices WHERE id = :id AND origin = 'USER_CREATED'")
    suspend fun deleteCustomPractice(id: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAlarmSettings(settings: AlarmPracticeSettingsEntity)

    @Query("SELECT * FROM alarm_practice_settings WHERE alarmId = :alarmId LIMIT 1")
    suspend fun getAlarmSettings(alarmId: Int): AlarmPracticeSettingsEntity?

    @Query("DELETE FROM alarm_practice_settings WHERE alarmId = :alarmId")
    suspend fun clearAlarmSettings(alarmId: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSession(session: PracticeSessionEntity)

    @Query("SELECT * FROM practice_sessions ORDER BY sessionStartedAtMillis DESC LIMIT :limit")
    suspend fun getRecentSessions(limit: Int = 1000): List<PracticeSessionEntity>

    @Query("SELECT * FROM practice_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: String): PracticeSessionEntity?

    @Query("SELECT * FROM practice_sessions WHERE alarmId = :alarmId AND (occurrenceId = :occurrenceId OR occurrenceId IS NULL) AND state IN ('CREATED','LISTENING','PAUSED','INTERRUPTED','TARGET_COMPLETED') ORDER BY CASE WHEN occurrenceId = :occurrenceId THEN 0 ELSE 1 END, updatedAtMillis DESC LIMIT 1")
    suspend fun getActiveSession(alarmId: Int, occurrenceId: String?): PracticeSessionEntity?

    @Query("UPDATE practice_sessions SET state = 'LISTENING', noDetectionDeadlineAtMillis = :deadlineAtMillis, alarmRingingForNoDetection = 0, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId AND ((state IN ('CREATED','PAUSED','INTERRUPTED')) OR (state = 'LISTENING' AND alarmRingingForNoDetection = 1))")
    suspend fun beginListeningSession(sessionId: String, deadlineAtMillis: Long, nowMillis: Long): Int

    @Query("UPDATE practice_sessions SET state = :previousState, noDetectionDeadlineAtMillis = :previousDeadlineAtMillis, alarmRingingForNoDetection = :previousAlarmRingingForNoDetection, updatedAtMillis = :rollbackAtMillis WHERE sessionId = :sessionId AND state = 'LISTENING' AND updatedAtMillis = :startedAtMillis AND acceptedRepetitions = :acceptedRepetitions")
    suspend fun rollbackBeginListening(sessionId: String, previousState: String, acceptedRepetitions: Int, previousDeadlineAtMillis: Long?, previousAlarmRingingForNoDetection: Boolean, startedAtMillis: Long, rollbackAtMillis: Long): Int

    @Query("UPDATE practice_sessions SET acceptedRepetitions = acceptedRepetitions + :repetitionCount, lastValidDetectionAtMillis = :detectedAtMillis, noDetectionDeadlineAtMillis = :nextDeadlineAtMillis, alarmRingingForNoDetection = 0, state = 'LISTENING', updatedAtMillis = :detectedAtMillis WHERE sessionId = :sessionId AND state = 'LISTENING' AND alarmRingingForNoDetection = 0 AND noDetectionDeadlineAtMillis >= :detectedAtMillis AND (lastValidDetectionAtMillis IS NULL OR lastValidDetectionAtMillis <= :minimumPreviousDetectionMillis)")
    suspend fun acceptDetectedRepetition(sessionId: String, repetitionCount: Int, detectedAtMillis: Long, nextDeadlineAtMillis: Long, minimumPreviousDetectionMillis: Long): Int

    @Query("UPDATE practice_sessions SET alarmRingingForNoDetection = 1, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId AND noDetectionDeadlineAtMillis <= :nowMillis AND state IN ('LISTENING','PAUSED') AND alarmRingingForNoDetection = 0")
    suspend fun claimNoDetectionRering(sessionId: String, nowMillis: Long): Int

    @Query("UPDATE practice_sessions SET alarmRingingForNoDetection = 0, noDetectionDeadlineAtMillis = :retryAtMillis, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId AND state IN ('LISTENING','PAUSED') AND alarmRingingForNoDetection = 1")
    suspend fun releaseNoDetectionReringForRetry(sessionId: String, retryAtMillis: Long, nowMillis: Long): Int

    @Query("UPDATE practice_sessions SET alarmRingingForNoDetection = 0, noDetectionDeadlineAtMillis = :nextDeadlineAtMillis, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId AND state = 'LISTENING'")
    suspend fun silenceNoDetectionRering(sessionId: String, nowMillis: Long, nextDeadlineAtMillis: Long): Int

    @Query("UPDATE practice_sessions SET state = :state, noDetectionDeadlineAtMillis = :deadlineAtMillis, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId")
    suspend fun resumeSession(sessionId: String, state: String, deadlineAtMillis: Long, nowMillis: Long): Int

    @Query("UPDATE practice_sessions SET state = :state, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId")
    suspend fun setSessionState(sessionId: String, state: String, nowMillis: Long): Int

    @Query("UPDATE practice_sessions SET elapsedPracticeMillis = :elapsedMillis, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId")
    suspend fun updateElapsedTime(sessionId: String, elapsedMillis: Long, nowMillis: Long): Int

    @Query("UPDATE practice_sessions SET elapsedPracticeMillis = :elapsedMillis, state = :state, updatedAtMillis = :nowMillis WHERE sessionId = :sessionId")
    suspend fun updateElapsedTimeAndState(sessionId: String, elapsedMillis: Long, state: String, nowMillis: Long): Int

    @Query("SELECT * FROM practice_sessions WHERE alarmId = :alarmId AND state = 'AWAITING_AWAKE_CONFIRMATION' ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getAwaitingAwakeSession(alarmId: Int): PracticeSessionEntity?

    @Query("SELECT * FROM practice_sessions WHERE state IN ('CREATED','LISTENING','PAUSED','INTERRUPTED','TARGET_COMPLETED','AWAITING_AWAKE_CONFIRMATION') ORDER BY updatedAtMillis DESC")
    suspend fun getRecoverableSessions(): List<PracticeSessionEntity>
}
