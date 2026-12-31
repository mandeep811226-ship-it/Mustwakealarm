package com.mustwake.alarm.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import com.mustwake.alarm.spiritual.data.AlarmPracticeSettingsEntity
import com.mustwake.alarm.spiritual.data.PracticeSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@androidx.room.Entity(tableName = "alarms")
data class HistoricalV1AlarmEntity(
    @androidx.room.PrimaryKey(autoGenerate = true) val id: Int = 0,
    val hour: Int,
    val minute: Int,
    val label: String = "Wake Up",
    val isEnabled: Boolean = true,
    val repeatDays: String = "",
    val customAudioUri: String? = null,
    val customAudioName: String = "Default Alarm Sound",
    val targetVolumePercent: Int = 100,
    val gradualFadeInSeconds: Int = 15,
    val lockVolumeButtons: Boolean = true,
    val vibrate: Boolean = true,
    val missionType: MissionType = MissionType.MATH,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val missionCount: Int = 3
)

@Dao
interface LegacyAlarmDao {
    @Insert
    suspend fun insert(alarm: HistoricalV1AlarmEntity): Long

    @Query("SELECT * FROM alarms WHERE id = :id LIMIT 1")
    suspend fun getById(id: Int): HistoricalV1AlarmEntity?
}

@Database(entities = [HistoricalV1AlarmEntity::class], version = 1, exportSchema = false)
@androidx.room.TypeConverters(Converters::class)
abstract class LegacyAlarmDatabase : RoomDatabase() {
    abstract fun alarms(): LegacyAlarmDao
}

@RunWith(AndroidJUnit4::class)
class AlarmDatabaseMigrationTest {
    @Test
    fun versionOneAlarmsSurviveMigrationAndOccurrenceTableWorks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "mustwake-migration-test-${System.nanoTime()}.db"
        val legacy = Room.databaseBuilder(context, LegacyAlarmDatabase::class.java, name)
            .allowMainThreadQueries().build()
        val alarmId = legacy.alarms().insert(
            HistoricalV1AlarmEntity(hour = 6, minute = 45, label = "Existing alarm", repeatDays = "2,3,4")
        ).toInt()
        legacy.close()

        val migrated = Room.databaseBuilder(context, AlarmDatabase::class.java, name)
            .addMigrations(AlarmDatabase.MIGRATION_1_2, AlarmDatabase.MIGRATION_2_3, AlarmDatabase.MIGRATION_3_4, AlarmDatabase.MIGRATION_4_5, AlarmDatabase.MIGRATION_5_6, AlarmDatabase.MIGRATION_6_7)
            .allowMainThreadQueries().build()
        try {
            val preserved = migrated.alarmDao().getAlarmById(alarmId)
            assertNotNull(preserved)
            assertEquals("Existing alarm", preserved?.label)
            assertEquals("2,3,4", preserved?.repeatDays)
            assertEquals("LIMITED", preserved?.verificationMode)
            assertEquals(1, preserved?.verificationMaxRounds)
            assertEquals(5, preserved?.verificationIntervalMinutes)
            assertEquals(45, preserved?.confirmationWindowSeconds)
            assertEquals("MISSION", preserved?.wakeMethod)
            assertEquals(15, preserved?.spiritualNoDetectionTimeoutSeconds)

            val practice = SpiritualPracticeEntity(
                id = "custom.migration-check",
                name = "Migration Jaap",
                displayText = "ਸਤਿਨਾਮ ਵਾਹਿਗੁਰੂ",
                languageTag = "pa",
                origin = "USER_CREATED",
                createdAtMillis = 1_798_452_000_000L,
                updatedAtMillis = 1_798_452_000_000L
            )
            migrated.spiritualPracticeDao().insertPractice(practice)
            assertEquals(practice, migrated.spiritualPracticeDao().getPractice(practice.id))
            migrated.spiritualPracticeDao().saveAlarmSettings(
                AlarmPracticeSettingsEntity(
                    alarmId = alarmId,
                    practiceId = practice.id,
                    targetMode = "COUNT",
                    repetitionTarget = 108,
                    durationMillis = null,
                    noDetectionTimeoutSeconds = 15,
                    updatedAtMillis = practice.updatedAtMillis
                )
            )
            assertEquals(practice.id, migrated.spiritualPracticeDao().getAlarmSettings(alarmId)?.practiceId)
            val session = PracticeSessionEntity(
                sessionId = "migration-session",
                alarmId = alarmId,
                occurrenceId = null,
                practiceId = practice.id,
                state = "LISTENING",
                acceptedRepetitions = 7,
                sessionStartedAtMillis = practice.createdAtMillis,
                updatedAtMillis = practice.updatedAtMillis
            )
            migrated.spiritualPracticeDao().saveSession(session)
            assertEquals(7, migrated.spiritualPracticeDao().getSession(session.sessionId)?.acceptedRepetitions)

            // Start Jaap must arm its deadline only after the user action.
            val flowSession = PracticeSessionEntity(
                sessionId = "explicit-start-session",
                alarmId = alarmId,
                occurrenceId = null,
                practiceId = practice.id,
                state = "CREATED",
                acceptedRepetitions = 3,
                sessionStartedAtMillis = 1_798_452_000_000L,
                noDetectionDeadlineAtMillis = null,
                updatedAtMillis = 1_798_452_000_000L
            )
            migrated.spiritualPracticeDao().saveSession(flowSession)
            assertEquals(null, migrated.spiritualPracticeDao().getSession(flowSession.sessionId)?.noDetectionDeadlineAtMillis)
            val firstDeadline = 1_798_452_015_000L
            assertEquals(1, migrated.spiritualPracticeDao().beginListeningSession(flowSession.sessionId, firstDeadline, 1_798_452_000_000L))
            assertEquals(1, migrated.spiritualPracticeDao().acceptDetectedRepetition(
                flowSession.sessionId, 1_798_452_001_000L, firstDeadline + 15_000L, 1_798_452_000_750L
            ))
            val rollbackSession = flowSession.copy(sessionId = "start-ack-rollback-session", state = "CREATED", acceptedRepetitions = 2, updatedAtMillis = 1_798_452_020_000L)
            migrated.spiritualPracticeDao().saveSession(rollbackSession)
            val rollbackAt = rollbackSession.updatedAtMillis
            assertEquals(1, migrated.spiritualPracticeDao().beginListeningSession(rollbackSession.sessionId, rollbackAt + 15_000L, rollbackAt))
            assertEquals(1, migrated.spiritualPracticeDao().rollbackBeginListening(
                rollbackSession.sessionId, rollbackSession.state, rollbackSession.acceptedRepetitions,
                rollbackSession.noDetectionDeadlineAtMillis, rollbackSession.alarmRingingForNoDetection,
                rollbackAt, rollbackAt + 1L
            ))
            val rolledBack = migrated.spiritualPracticeDao().getSession(rollbackSession.sessionId)
            assertEquals("CREATED", rolledBack?.state)
            assertEquals(null, rolledBack?.noDetectionDeadlineAtMillis)
            assertEquals(2, rolledBack?.acceptedRepetitions)

            // A failed resume from the re-ring state must restore the expired deadline
            // and ringing flag, not strand a LISTENING session with no active timer.
            val reRingingSession = rollbackSession.copy(
                sessionId = "rer-ing-rollback-session",
                state = "LISTENING",
                acceptedRepetitions = 6,
                noDetectionDeadlineAtMillis = rollbackAt - 500L,
                alarmRingingForNoDetection = true,
                updatedAtMillis = rollbackAt + 10L
            )
            migrated.spiritualPracticeDao().saveSession(reRingingSession)
            val reRingingStartAt = reRingingSession.updatedAtMillis
            assertEquals(1, migrated.spiritualPracticeDao().beginListeningSession(
                reRingingSession.sessionId, reRingingStartAt + 15_000L, reRingingStartAt
            ))
            assertEquals(1, migrated.spiritualPracticeDao().rollbackBeginListening(
                reRingingSession.sessionId, reRingingSession.state, reRingingSession.acceptedRepetitions,
                reRingingSession.noDetectionDeadlineAtMillis, reRingingSession.alarmRingingForNoDetection,
                reRingingStartAt, reRingingStartAt + 1L
            ))
            val reRingingRestored = migrated.spiritualPracticeDao().getSession(reRingingSession.sessionId)
            assertEquals("LISTENING", reRingingRestored?.state)
            assertEquals(6, reRingingRestored?.acceptedRepetitions)
            assertEquals(true, reRingingRestored?.alarmRingingForNoDetection)
            assertEquals(reRingingSession.noDetectionDeadlineAtMillis, reRingingRestored?.noDetectionDeadlineAtMillis)

            // If Android rejects a re-ring foreground-service start, the claim
            // must be released with a new durable retry deadline and no lost count.
            val retryDispatchSession = reRingingSession.copy(
                sessionId = "rer-ing-dispatch-retry-session",
                acceptedRepetitions = 9,
                updatedAtMillis = rollbackAt + 20L
            )
            migrated.spiritualPracticeDao().saveSession(retryDispatchSession)
            val retryNow = retryDispatchSession.updatedAtMillis + 1L
            val retryDeadline = retryNow + 5_000L
            assertEquals(1, migrated.spiritualPracticeDao().releaseNoDetectionReringForRetry(
                retryDispatchSession.sessionId, retryDeadline, retryNow
            ))
            val retryScheduled = migrated.spiritualPracticeDao().getSession(retryDispatchSession.sessionId)
            assertEquals("LISTENING", retryScheduled?.state)
            assertEquals(false, retryScheduled?.alarmRingingForNoDetection)
            assertEquals(9, retryScheduled?.acceptedRepetitions)
            assertEquals(retryDeadline, retryScheduled?.noDetectionDeadlineAtMillis)
            assertEquals(0, migrated.spiritualPracticeDao().releaseNoDetectionReringForRetry(
                retryDispatchSession.sessionId, retryDeadline + 5_000L, retryNow + 1L
            ))

            val afterFirstPhrase = migrated.spiritualPracticeDao().getSession(flowSession.sessionId)
            assertEquals(4, afterFirstPhrase?.acceptedRepetitions)
            val expiredAt = firstDeadline + 15_001L
            assertEquals(1, migrated.spiritualPracticeDao().claimNoDetectionRering(flowSession.sessionId, expiredAt))
            // A late callback after re-ring must not increment the repetition count.
            assertEquals(0, migrated.spiritualPracticeDao().acceptDetectedRepetition(
                flowSession.sessionId, expiredAt + 1L, expiredAt + 15_001L, expiredAt - 249L
            ))
            assertEquals(1, migrated.spiritualPracticeDao().beginListeningSession(
                flowSession.sessionId, expiredAt + 15_000L, expiredAt
            ))
            val resumed = migrated.spiritualPracticeDao().getSession(flowSession.sessionId)
            assertEquals(4, resumed?.acceptedRepetitions)
            assertEquals(false, resumed?.alarmRingingForNoDetection)

            val occurrence = AlarmOccurrenceEntity(
                occurrenceId = AlarmOccurrenceEntity.stableId(alarmId, 1_798_452_000_000L),
                alarmId = alarmId,
                scheduledAtMillis = 1_798_452_000_000L,
                state = AlarmOccurrenceEntity.STATE_RINGING,
                createdAtMillis = 1_798_452_000_000L,
                updatedAtMillis = 1_798_452_000_000L
            )
            migrated.occurrenceDao().insertOccurrence(occurrence)
            assertEquals(occurrence, migrated.occurrenceDao().getOccurrence(occurrence.occurrenceId))
            assertFalse(migrated.occurrenceDao().claimOccurrence(occurrence.copy(updatedAtMillis = occurrence.updatedAtMillis + 1L)))
            migrated.occurrenceDao().saveBackupMissionProgress(occurrence.occurrenceId, "backup-snapshot", occurrence.updatedAtMillis + 1L)
            assertEquals("backup-snapshot", migrated.occurrenceDao().getOccurrence(occurrence.occurrenceId)?.backupMissionProgress)
            migrated.occurrenceDao().setState(
                occurrence.occurrenceId,
                AlarmOccurrenceEntity.STATE_DISMISSED,
                occurrence.updatedAtMillis + 2L
            )
            assertEquals(AlarmOccurrenceEntity.STATE_DISMISSED, migrated.occurrenceDao().getOccurrence(occurrence.occurrenceId)?.state)

            val eventId = migrated.diagnosticEventDao().insert(
                DiagnosticEventEntity(
                    timestampMillis = 1_798_452_000_000L,
                    level = "ERROR",
                    category = "TEST",
                    event = "migration_verified",
                    details = "Diagnostic table survived migration",
                    alarmId = alarmId,
                    occurrenceId = occurrence.occurrenceId
                )
            )
            val exportedEvents = migrated.diagnosticEventDao().getSince(1_798_451_999_999L, 25_000)
            assertEquals(1, exportedEvents.size)
            assertEquals(eventId, exportedEvents.single().id)
            assertEquals("migration_verified", exportedEvents.single().event)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
