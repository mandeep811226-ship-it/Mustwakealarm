package com.mustwake.alarm.data

import android.content.Context
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.migration.Migration
import kotlinx.coroutines.flow.Flow
import com.mustwake.alarm.spiritual.data.SpiritualPracticeDao
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import com.mustwake.alarm.spiritual.data.AlarmPracticeSettingsEntity
import com.mustwake.alarm.spiritual.data.PracticeSessionEntity

class Converters {
    @TypeConverter
    fun fromMissionType(value: MissionType): String = value.name

    @TypeConverter
    fun toMissionType(value: String): MissionType =
        runCatching { MissionType.valueOf(value) }.getOrDefault(MissionType.MATH)

    @TypeConverter
    fun fromDifficulty(value: Difficulty): String = value.name

    @TypeConverter
    fun toDifficulty(value: String): Difficulty =
        runCatching { Difficulty.valueOf(value) }.getOrDefault(Difficulty.MEDIUM)
}

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY hour ASC, minute ASC")
    fun getAllAlarmsFlow(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms WHERE isEnabled = 1")
    suspend fun getEnabledAlarms(): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE id = :id LIMIT 1")
    suspend fun getAlarmById(id: Int): AlarmEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlarm(alarm: AlarmEntity): Long

    @Update
    suspend fun updateAlarm(alarm: AlarmEntity)

    @Delete
    suspend fun deleteAlarm(alarm: AlarmEntity)
}

@Dao
interface AlarmOccurrenceDao {
    @Query("SELECT * FROM alarm_occurrences ORDER BY scheduledAtMillis DESC LIMIT :limit")
    suspend fun getRecentOccurrences(limit: Int = 1000): List<AlarmOccurrenceEntity>

    @Query("SELECT * FROM alarm_occurrences WHERE occurrenceId = :occurrenceId LIMIT 1")
    suspend fun getOccurrence(occurrenceId: String): AlarmOccurrenceEntity?

    @Query("SELECT * FROM alarm_occurrences WHERE alarmId = :alarmId AND state IN ('starting', 'ringing') ORDER BY scheduledAtMillis DESC LIMIT 1")
    suspend fun getActiveOccurrence(alarmId: Int): AlarmOccurrenceEntity?

    @Query("UPDATE alarm_occurrences SET missionProgress = :progress, updatedAtMillis = :updatedAtMillis WHERE occurrenceId = :occurrenceId AND state IN ('starting', 'ringing')")
    suspend fun saveMissionProgress(occurrenceId: String, progress: String, updatedAtMillis: Long): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOccurrence(occurrence: AlarmOccurrenceEntity): Long

    @Query(
        "UPDATE alarm_occurrences SET state = :state, updatedAtMillis = :updatedAtMillis " +
            "WHERE occurrenceId = :occurrenceId AND state = :expectedState"
    )
    suspend fun transitionState(
        occurrenceId: String,
        expectedState: String,
        state: String,
        updatedAtMillis: Long
    ): Int

    @Transaction
    suspend fun claimOccurrence(occurrence: AlarmOccurrenceEntity): Boolean {
        val existing = getOccurrence(occurrence.occurrenceId)
        if (existing == null) return insertOccurrence(occurrence) != -1L
        if (existing.state != AlarmOccurrenceEntity.STATE_FAILED) return false
        return transitionState(
            occurrenceId = occurrence.occurrenceId,
            expectedState = AlarmOccurrenceEntity.STATE_FAILED,
            state = AlarmOccurrenceEntity.STATE_STARTING,
            updatedAtMillis = occurrence.updatedAtMillis
        ) == 1
    }

    @Query(
        "UPDATE alarm_occurrences SET state = :state, updatedAtMillis = :updatedAtMillis " +
            "WHERE occurrenceId = :occurrenceId"
    )
    suspend fun setState(occurrenceId: String, state: String, updatedAtMillis: Long): Int

    @Query("UPDATE alarm_occurrences SET backupMissionProgress = :progress, updatedAtMillis = :updatedAtMillis WHERE occurrenceId = :occurrenceId AND state IN ('starting', 'ringing')")
    suspend fun saveBackupMissionProgress(occurrenceId: String, progress: String, updatedAtMillis: Long): Int
    @Query("UPDATE alarm_occurrences SET backupMissionProgress = NULL, updatedAtMillis = :updatedAtMillis WHERE occurrenceId = :occurrenceId AND state IN ('starting', 'ringing')")
    suspend fun clearBackupMissionProgress(occurrenceId: String, updatedAtMillis: Long): Int

    @Query("DELETE FROM alarm_occurrences WHERE updatedAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int
}

@Entity(tableName = "diagnostic_events", indices = [Index(value = ["timestampMillis"]), Index(value = ["level"])])
data class DiagnosticEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val level: String,
    val category: String,
    val event: String,
    val details: String,
    val alarmId: Int? = null,
    val occurrenceId: String? = null
)

@Dao
interface DiagnosticEventDao {
    @Insert
    suspend fun insert(event: DiagnosticEventEntity): Long

    @Query("SELECT * FROM diagnostic_events ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 500): Flow<List<DiagnosticEventEntity>>

    @Query("SELECT * FROM diagnostic_events WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis DESC LIMIT :limit")
    suspend fun getSince(sinceMillis: Long, limit: Int): List<DiagnosticEventEntity>

    @Query("DELETE FROM diagnostic_events WHERE timestampMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM diagnostic_events WHERE id NOT IN (SELECT id FROM diagnostic_events ORDER BY timestampMillis DESC LIMIT :keepCount)")
    suspend fun keepNewest(keepCount: Int): Int
}

@Database(
    entities = [AlarmEntity::class, AlarmOccurrenceEntity::class, DiagnosticEventEntity::class, SpiritualPracticeEntity::class, AlarmPracticeSettingsEntity::class, PracticeSessionEntity::class],
    version = 7,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AlarmDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun occurrenceDao(): AlarmOccurrenceDao
    abstract fun diagnosticEventDao(): DiagnosticEventDao
    abstract fun spiritualPracticeDao(): SpiritualPracticeDao

    companion object {
        @Volatile
        private var INSTANCE: AlarmDatabase? = null

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS alarm_occurrences (
                        occurrenceId TEXT NOT NULL,
                        alarmId INTEGER NOT NULL,
                        scheduledAtMillis INTEGER NOT NULL,
                        state TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        missionProgress TEXT,
                        wakeStage TEXT,
                        PRIMARY KEY(occurrenceId)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_alarm_occurrences_alarmId_scheduledAtMillis " +
                        "ON alarm_occurrences(alarmId, scheduledAtMillis)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_alarm_occurrences_state ON alarm_occurrences(state)"
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarm_occurrences ADD COLUMN backupMissionProgress TEXT")
            }
        }
        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Existing alarms retain their previous one-backup-check behaviour.
                // New alarms default to Persistent in AlarmEntity.
                db.execSQL("ALTER TABLE alarms ADD COLUMN verificationMode TEXT NOT NULL DEFAULT 'LIMITED'")
                db.execSQL("ALTER TABLE alarms ADD COLUMN verificationMaxRounds INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE alarms ADD COLUMN verificationIntervalMinutes INTEGER NOT NULL DEFAULT 5")
                db.execSQL("ALTER TABLE alarms ADD COLUMN confirmationWindowSeconds INTEGER NOT NULL DEFAULT 45")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS diagnostic_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestampMillis INTEGER NOT NULL,
                        level TEXT NOT NULL,
                        category TEXT NOT NULL,
                        event TEXT NOT NULL,
                        details TEXT NOT NULL,
                        alarmId INTEGER,
                        occurrenceId TEXT
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_events_timestampMillis ON diagnostic_events(timestampMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_diagnostic_events_level ON diagnostic_events(level)")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS spiritual_practices (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        displayText TEXT NOT NULL,
                        languageTag TEXT NOT NULL,
                        origin TEXT NOT NULL,
                        countingMode TEXT NOT NULL,
                        targetMode TEXT NOT NULL,
                        repetitionTarget INTEGER,
                        durationMillis INTEGER,
                        recognitionProfileId TEXT,
                        voiceRecognitionValidated INTEGER NOT NULL,
                        countVisible INTEGER NOT NULL,
                        audioMode TEXT NOT NULL,
                        audioUri TEXT,
                        noDetectionTimeoutSeconds INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL,
                        isEnabled INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spiritual_practices_origin ON spiritual_practices(origin)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spiritual_practices_updatedAtMillis ON spiritual_practices(updatedAtMillis)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS alarm_practice_settings (
                        alarmId INTEGER NOT NULL PRIMARY KEY,
                        practiceId TEXT NOT NULL,
                        targetMode TEXT NOT NULL,
                        repetitionTarget INTEGER,
                        durationMillis INTEGER,
                        countVisible INTEGER NOT NULL,
                        noDetectionTimeoutSeconds INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_alarm_practice_settings_practiceId ON alarm_practice_settings(practiceId)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS practice_sessions (
                        sessionId TEXT NOT NULL PRIMARY KEY,
                        alarmId INTEGER NOT NULL,
                        occurrenceId TEXT,
                        practiceId TEXT NOT NULL,
                        state TEXT NOT NULL,
                        acceptedRepetitions INTEGER NOT NULL,
                        elapsedPracticeMillis INTEGER NOT NULL,
                        sessionStartedAtMillis INTEGER NOT NULL,
                        lastValidDetectionAtMillis INTEGER,
                        noDetectionDeadlineAtMillis INTEGER,
                        alarmRingingForNoDetection INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_practice_sessions_alarmId_state ON practice_sessions(alarmId, state)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_practice_sessions_updatedAtMillis ON practice_sessions(updatedAtMillis)")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarms ADD COLUMN wakeMethod TEXT NOT NULL DEFAULT 'MISSION'")
                db.execSQL("ALTER TABLE alarms ADD COLUMN spiritualPracticeId TEXT")
                db.execSQL("ALTER TABLE alarms ADD COLUMN spiritualNoDetectionTimeoutSeconds INTEGER NOT NULL DEFAULT 15")
            }
        }

        fun getDatabase(context: Context): AlarmDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AlarmDatabase::class.java,
                    "alarms.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
