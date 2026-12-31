package com.mustwake.alarm.cloud

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mustwake.alarm.data.AlarmDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class MustWakeCloudSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val account = SupabaseAuthRepository.refreshIfNeeded(applicationContext)
                ?: return Result.success()
            val prefs = applicationContext.getSharedPreferences("mustwake_cloud_sync", Context.MODE_PRIVATE)
            val boundUser = prefs.getString("bound_user_id", null)
            if (boundUser != null && boundUser != account.userId) {
                // Never mix another account's locally retained history into this user's cloud data.
                return Result.failure()
            }
            if (boundUser == null) {
                prefs.edit().putString("bound_user_id", account.userId).apply()
            }

            val installationId = getInstallationId(applicationContext)
            val database = AlarmDatabase.getDatabase(applicationContext)
            val practiceRows = database.spiritualPracticeDao().getRecentSessions(1000)
            val practiceByOccurrence = practiceRows
                .filter { !it.occurrenceId.isNullOrBlank() }
                .associateBy { it.occurrenceId!! }
            val analyticsResetAt = prefs.getLong("analytics_reset_at", 0L)
            // Keep pre-reset local occurrences out of future cloud uploads.
            val occurrenceRows = database.occurrenceDao()
                .getRecentOccurrences(1000)
                .filter { it.scheduledAtMillis >= analyticsResetAt }
            val wakePayload = JSONArray()
            occurrenceRows.forEach { occurrence ->
                val matchingPractice = practiceByOccurrence[occurrence.occurrenceId]
                val completedAt = when {
                    occurrence.state == "dismissed" -> occurrence.updatedAtMillis
                    (matchingPractice?.state == "COMPLETED" || matchingPractice?.state == "AWAITING_AWAKE_CONFIRMATION") ->
                        matchingPractice.updatedAtMillis
                    else -> null
                }
                val status = when {
                    occurrence.state == "dismissed" -> "completed"
                    matchingPractice?.state == "COMPLETED" -> "completed"
                    matchingPractice?.state == "AWAITING_AWAKE_CONFIRMATION" -> "awaiting_verification"
                    else -> occurrence.state.lowercase()
                }
                val localEventTime = completedAt ?: occurrence.createdAtMillis
                val localTime = Instant.ofEpochMilli(localEventTime).atZone(ZoneId.systemDefault())
                val alarm = database.alarmDao().getAlarmById(occurrence.alarmId)
                wakePayload.put(
                    JSONObject()
                        .put("occurrence_id", "$installationId:${occurrence.occurrenceId}")
                        .put("user_id", account.userId)
                        .put("alarm_id", occurrence.alarmId)
                        .put("scheduled_at", Instant.ofEpochMilli(occurrence.scheduledAtMillis).toString())
                        .put("started_at", Instant.ofEpochMilli(occurrence.createdAtMillis).toString())
                        .put("completed_at", completedAt?.let { Instant.ofEpochMilli(it).toString() } ?: JSONObject.NULL)
                        .put("updated_at", Instant.ofEpochMilli(occurrence.updatedAtMillis).toString())
                        .put("status", status)
                        .put("wake_method", alarm?.wakeMethod ?: "UNKNOWN")
                        .put("local_day", localTime.toLocalDate().toString())
                        .put("local_wake_hour", completedAt?.let { localTime.hour + localTime.minute / 60.0 } ?: JSONObject.NULL)
                )
            }
            upsertBatches(applicationContext, "wake_sessions", "user_id,occurrence_id", wakePayload)

            val practicePayload = JSONArray()
            practiceRows.forEach { session ->
                practicePayload.put(
                    JSONObject()
                        .put("session_id", session.sessionId)
                        .put("user_id", account.userId)
                        .put("alarm_id", session.alarmId)
                        .put("occurrence_id", session.occurrenceId?.let { "$installationId:$it" } ?: JSONObject.NULL)
                        .put("practice_id", session.practiceId)
                        .put("state", session.state)
                        .put("accepted_repetitions", session.acceptedRepetitions)
                        .put("elapsed_practice_ms", session.elapsedPracticeMillis)
                        .put("session_started_at", Instant.ofEpochMilli(session.sessionStartedAtMillis).toString())
                        .put("last_valid_detection_at", session.lastValidDetectionAtMillis?.let {
                            Instant.ofEpochMilli(it).toString()
                        } ?: JSONObject.NULL)
                        .put("updated_at", Instant.ofEpochMilli(session.updatedAtMillis).toString())
                )
            }
            upsertBatches(applicationContext, "practice_sessions", "user_id,session_id", practicePayload)

            // Upload event metadata only. Free-form details are intentionally excluded because
            // diagnostic messages can contain device-specific or user-generated data.
            val since = System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L
            val diagnosticRows = database.diagnosticEventDao().getSince(since, 25_000)
            val diagnosticPayload = JSONArray()
            diagnosticRows.forEach { event ->
                diagnosticPayload.put(
                    JSONObject()
                        .put("event_id", "$installationId:diagnostic-${event.id}")
                        .put("user_id", account.userId)
                        .put("occurred_at", Instant.ofEpochMilli(event.timestampMillis).toString())
                        .put("level", event.level)
                        .put("category", event.category)
                        .put("event", event.event)
                        .put("alarm_id", event.alarmId ?: JSONObject.NULL)
                        .put("occurrence_id", event.occurrenceId?.let { "$installationId:$it" } ?: JSONObject.NULL)
                )
            }
            upsertBatches(applicationContext, "diagnostic_events", "user_id,event_id", diagnosticPayload)

            prefs.edit()
                .putLong("last_successful_sync_at", System.currentTimeMillis())
                .putString("last_sync_user_email", account.email.orEmpty())
                .apply()
            Result.success()
        } catch (error: Exception) {
            com.mustwake.alarm.diagnostics.MustWakeDiagnostics.record(
                applicationContext,
                level = "WARN",
                category = "CLOUD_SYNC",
                event = "cloud_sync_failed",
                details = error.javaClass.simpleName
            )
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    private suspend fun upsertBatches(
        context: Context,
        table: String,
        conflictColumn: String,
        payload: JSONArray
    ) {
        var offset = 0
        while (offset < payload.length()) {
            val batch = JSONArray()
            val end = minOf(offset + 200, payload.length())
            for (index in offset until end) batch.put(payload.getJSONObject(index))
            check(SupabaseAuthRepository.upsert(context, table, conflictColumn, batch)) {
                "Cloud session expired; sign in again."
            }
            offset = end
        }
    }
}

private fun getInstallationId(context: Context): String {
    val preferences = context.getSharedPreferences("mustwake_cloud_sync", Context.MODE_PRIVATE)
    val existing = preferences.getString("installation_id", null)
    if (!existing.isNullOrBlank()) return existing
    val created = java.util.UUID.randomUUID().toString()
    preferences.edit().putString("installation_id", created).apply()
    return created
}

object MustWakeCloudSyncScheduler {
    private const val PERIODIC_WORK = "mustwake-cloud-periodic-sync"
    private const val ONE_TIME_WORK = "mustwake-cloud-sync-now"

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val periodic = PeriodicWorkRequestBuilder<MustWakeCloudSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic
        )
        val immediate = OneTimeWorkRequestBuilder<MustWakeCloudSyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_TIME_WORK,
            ExistingWorkPolicy.KEEP,
            immediate
        )
    }
}
