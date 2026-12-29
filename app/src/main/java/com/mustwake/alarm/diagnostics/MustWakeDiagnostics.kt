package com.mustwake.alarm.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.data.DiagnosticEventEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local, privacy-conscious diagnostic history.
 * Keeps up to 25,000 records and seven days of history (whichever limit is reached first).
 * Export defaults to the most recent four days.
 */
object MustWakeDiagnostics {
    const val MAX_EVENTS = 25_000
    const val RETENTION_DAYS = 7L
    const val EXPORT_DAYS = 4L
    private const val TAG = "MustWakeDiagnostics"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writesSinceTrim = AtomicInteger(0)
    private val writeMutex = Mutex()
    private val eventSequence = java.util.concurrent.atomic.AtomicLong(0L)

    fun record(
        context: Context,
        level: String = "INFO",
        category: String,
        event: String,
        details: String = "",
        alarmId: Int? = null,
        occurrenceId: String? = null
    ) {
        val safeLevel = level.uppercase(Locale.ROOT).take(10)
        val safeCategory = category.take(48)
        val safeEvent = event.take(120)
        val timestampMillis = System.currentTimeMillis()
        val sequence = eventSequence.incrementAndGet()
        val safeDetails = sanitizeDetails("sequence=$sequence; $details")
        when (safeLevel) {
            "ERROR" -> Log.e(TAG, "$safeCategory/$safeEvent: $safeDetails")
            "WARN" -> Log.w(TAG, "$safeCategory/$safeEvent: $safeDetails")
            else -> Log.i(TAG, "$safeCategory/$safeEvent: $safeDetails")
        }
        scope.launch {
            writeMutex.withLock {
                runCatching {
                val dao = AlarmDatabase.getDatabase(context.applicationContext).diagnosticEventDao()
                dao.insert(
                    DiagnosticEventEntity(
                        timestampMillis = timestampMillis,
                        level = safeLevel,
                        category = safeCategory,
                        event = safeEvent,
                        details = safeDetails,
                        alarmId = alarmId,
                        occurrenceId = occurrenceId
                    )
                )
                if (writesSinceTrim.incrementAndGet() >= 20) {
                    writesSinceTrim.set(0)
                    val cutoff = System.currentTimeMillis() - RETENTION_DAYS * 24L * 60L * 60L * 1000L
                    dao.deleteOlderThan(cutoff)
                    dao.keepNewest(MAX_EVENTS)
                }
                }.onFailure { Log.e(TAG, "Could not persist diagnostic event", it) }
            }
        }
    }


    /**
     * Keep diagnostic exports useful without leaking common credential or
     * content-URI patterns accidentally included in exception messages.
     */
    internal fun sanitizeDetails(value: String): String {
        var safe = value.replace(Regex("[\\r\\n\\t]+"), " ")
        safe = safe.replace(
            Regex("(?i)(bearer\\s+)[A-Za-z0-9._~+/-]+=*"),
            "$1[REDACTED]"
        )
        safe = safe.replace(
            Regex("(?i)(api[_-]?key|access[_-]?token|refresh[_-]?token|password)(\\s*[:=]\\s*)[^\\s,;]+"),
            "$1$2[REDACTED]"
        )
        safe = safe.replace(
            Regex("content://[^\\s,;]+"),
            "[CONTENT_URI_REDACTED]"
        )
        return safe.take(1200)
    }

    suspend fun exportText(context: Context, days: Long = EXPORT_DAYS): String {
        val dao = AlarmDatabase.getDatabase(context.applicationContext).diagnosticEventDao()
        val since = System.currentTimeMillis() - days.coerceIn(1L, RETENTION_DAYS) * 24L * 60L * 60L * 1000L
        // Fetch newest-first with a hard SQL limit, then reverse for chronological
        // readability. Avoid loading an unbounded multi-day history into memory.
        val rows = dao.getSince(since, MAX_EVENTS).asReversed()
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.ROOT)
        return buildString {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            appendLine("MustWake diagnostic report")
            appendLine("Format: MustWake-Events-v2")
            appendLine("Generated: ${formatter.format(Date())}")
            appendLine("Window: last ${days.coerceIn(1L, RETENTION_DAYS)} days")
            appendLine("Records: ${rows.size}")
            appendLine("Storage cap: $MAX_EVENTS records; retention: $RETENTION_DAYS days")
            appendLine("App: ${context.packageName} version=${packageInfo.versionName ?: "unknown"} (${packageInfo.versionCode})")
            appendLine("Android: SDK ${Build.VERSION.SDK_INT}; release=${Build.VERSION.RELEASE}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Timezone: ${java.util.TimeZone.getDefault().id}")
            appendLine("Ordering: event sequence is assigned when record() is called; writes are serialized.")
            appendLine("Privacy: transcript text and content URIs are not intentionally stored by Simran diagnostics.")
            appendLine("------------------------------------------------------------")
            rows.forEach { row ->
                append(formatter.format(Date(row.timestampMillis)))
                append(" | ").append(row.level)
                append(" | ").append(row.category)
                append(" | ").append(row.event.replace("|", "\\|"))
                row.alarmId?.let { append(" | alarmId=").append(it) }
                row.occurrenceId?.let { append(" | occurrence=").append(it.replace("|", "\\|")) }
                if (row.details.isNotBlank()) append(" | ").append(sanitizeDetails(row.details).replace("|", "\\|"))
                appendLine()
            }
            if (rows.isEmpty()) appendLine("No diagnostic events recorded in this period.")
        }
    }
}
