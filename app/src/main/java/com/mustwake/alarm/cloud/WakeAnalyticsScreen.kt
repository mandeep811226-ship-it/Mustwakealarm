package com.mustwake.alarm.cloud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import com.mustwake.alarm.ui.theme.MustWakePalette

private data class WakeGraphPoint(
    val day: LocalDate,
    val count: Int,
    val successful: Int,
    val missed: Int,
    val averageHour: Double?
)

private data class WakeHistoryRow(
    val day: String,
    val time: String,
    val status: String,
    val method: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WakeAnalyticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var periodDays by remember { mutableIntStateOf(7) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var points by remember { mutableStateOf<List<WakeGraphPoint>>(emptyList()) }
    var history by remember { mutableStateOf<List<WakeHistoryRow>>(emptyList()) }
    var averageWakeHour by remember { mutableStateOf<Double?>(null) }
    var showResetConfirmation by remember { mutableStateOf(false) }

    suspend fun load(days: Int) {
        loading = true
        error = null
        try {
            val rows = SupabaseAuthRepository.fetchRows(
                context,
                "wake_sessions",
                "select=local_day,local_wake_hour,status,wake_method,started_at&local_day=gte.${LocalDate.now().minusDays((days - 1).toLong())}&order=scheduled_at.desc&limit=1000"
            )
            val parsed = parseWakeRows(rows)
            val byDay = parsed.groupBy { it.day }
            points = (0 until days).map { offset ->
                val date = LocalDate.now().minusDays((days - 1 - offset).toLong())
                val dayRows = byDay[date].orEmpty()
                val knownHours = dayRows.mapNotNull { it.hour }
                WakeGraphPoint(
                    day = date,
                    count = dayRows.size,
                    successful = dayRows.count { it.status in setOf("completed", "verified_awake", "awaiting_verification") },
                    missed = dayRows.count { it.status in setOf("missed", "failed") },
                    averageHour = averageClockHour(knownHours)
                )
            }
            averageWakeHour = averageClockHour(parsed.mapNotNull { it.hour })
            history = parsed.take(40).map {
                WakeHistoryRow(
                    day = it.day.format(DateTimeFormatter.ofPattern("dd MMM")),
                    time = it.hour?.let(::formatHour) ?: "Time unavailable",
                    status = it.status.replace('_', ' ').replaceFirstChar { c -> c.uppercase() },
                    method = it.method.replace('_', ' ').replaceFirstChar { c -> c.uppercase() }
                )
            }
        } catch (failure: Exception) {
            error = failure.message ?: "Could not load cloud wake history."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(periodDays) { load(periodDays) }

    if (showResetConfirmation) {
        AlertDialog(
            onDismissRequest = { showResetConfirmation = false },
            shape = RoundedCornerShape(26.dp),
            containerColor = MustWakePalette.CardCream,
            title = { Text("Reset wake-up analytics?", color = MustWakePalette.Cocoa, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This permanently deletes cloud wake-up history for this signed-in account. Local alarms, practice sessions and voice profiles are not deleted. Old wake records will not be uploaded again.",
                    color = MustWakePalette.MutedCocoa
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !loading,
                    onClick = {
                        showResetConfirmation = false
                        scope.launch {
                            loading = true
                            error = null
                            val resetError = SupabaseAuthRepository.resetWakeAnalytics(context)
                            if (resetError == null) {
                                load(periodDays)
                            } else {
                                error = resetError
                                loading = false
                            }
                        }
                    }
                ) { Text("Reset history", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmation = false }) { Text("Cancel", color = MustWakePalette.MutedCocoa) }
            }
        )
    }

    Scaffold(
        containerColor = MustWakePalette.Ivory,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("Your progress", fontWeight = FontWeight.Bold, color = MustWakePalette.Cocoa)
                        Text("Wake-up history & consistency", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        enabled = !loading,
                        onClick = { showResetConfirmation = true }
                    ) { Text("Reset", color = MustWakePalette.Terracotta) }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MustWakePalette.Ivory)
            )
        }
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 18.dp, end = 18.dp, top = 0.dp, bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30, 90).forEach { days ->
                        FilterChip(
                            selected = periodDays == days,
                            onClick = { periodDays = days },
                            label = { Text("${days} days") },
                            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MustWakePalette.SoftRose,
                                selectedLabelColor = MustWakePalette.DeepTerracotta
                            )
                        )
                    }
                }
            }
            if (loading) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (error != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            error.orEmpty(),
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            } else {
                val total = points.sumOf { it.count }
                val successes = points.sumOf { it.successful }
                val missed = points.sumOf { it.missed }
                val avgHour = averageWakeHour

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricCard("Wake-ups", total.toString(), Modifier.weight(1f))
                        MetricCard("Completed", successes.toString(), Modifier.weight(1f))
                        MetricCard("Missed", missed.toString(), Modifier.weight(1f))
                    }
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border)
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text("Daily wake-ups", fontWeight = FontWeight.SemiBold, color = MustWakePalette.Cocoa)
                            Text(
                                "Number of recorded alarm occurrences",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(12.dp))
                            WakeCountChart(points, Modifier.fillMaxWidth().height(170.dp))
                        }
                    }
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.SoftRose)
                    ) {
                        Column(Modifier.padding(18.dp)) {
                            Text(
                                "Average wake-up time",
                                fontWeight = FontWeight.SemiBold,
                                color = MustWakePalette.DeepTerracotta
                            )
                            Text(
                                avgHour?.let(::formatHour) ?: "Not enough completed history",
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                color = MustWakePalette.DeepTerracotta
                            )
                            Text(
                                "Based on device-local wake time",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                item {
                    Text(
                        "Recent sessions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (history.isEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas)
                        ) {
                            Text(
                                "No cloud wake records yet. Keep the app online so local history can sync.",
                                modifier = Modifier.padding(18.dp),
                                color = MustWakePalette.MutedCocoa
                            )
                        }
                    }
                } else {
                    items(history) { row ->
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp, MustWakePalette.Border.copy(alpha = 0.75f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.day, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        row.method,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(row.time, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        row.status,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class ParsedWakeRow(
    val day: LocalDate,
    val hour: Double?,
    val status: String,
    val method: String
)

private fun parseWakeRows(rows: JSONArray): List<ParsedWakeRow> =
    (0 until rows.length()).mapNotNull { index ->
        val row = rows.optJSONObject(index) ?: return@mapNotNull null
        val day = runCatching { LocalDate.parse(row.getString("local_day")) }.getOrNull()
            ?: return@mapNotNull null
        val hour = if (row.isNull("local_wake_hour")) null else row.optDouble("local_wake_hour").takeIf { it.isFinite() }
        ParsedWakeRow(
            day = day,
            hour = hour,
            status = row.optString("status", "unknown"),
            method = row.optString("wake_method", "unknown")
        )
    }

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    val container = when (label) {
        "Completed" -> MustWakePalette.PaleOlive
        "Missed" -> MustWakePalette.SoftRose
        else -> MustWakePalette.HeroSurface
    }
    val content = when (label) {
        "Wake-ups" -> MustWakePalette.HeroOnSurface
        "Completed" -> MustWakePalette.OnOliveContainer
        "Missed" -> MustWakePalette.DeepTerracotta
        else -> MustWakePalette.HeroOnSurface
    }
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, fontSize = 11.sp, color = content.copy(alpha = 0.78f), maxLines = 1)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = content)
        }
    }
}

@Composable
private fun WakeCountChart(points: List<WakeGraphPoint>, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Canvas(modifier) {
        if (points.isEmpty()) return@Canvas
        val maxValue = max(1, points.maxOf { it.count })
        val bottom = size.height - 24.dp.toPx()
        val chartHeight = size.height - 34.dp.toPx()
        val step = size.width / points.size
        val barWidth = (step * 0.54f).coerceAtLeast(3.dp.toPx())
        drawLine(muted, Offset(0f, bottom), Offset(size.width, bottom), strokeWidth = 1.dp.toPx())
        points.forEachIndexed { index, point ->
            val barHeight = chartHeight * point.count.toFloat() / maxValue.toFloat()
            val left = index * step + (step - barWidth) / 2f
            drawRoundRect(
                color = primary.copy(alpha = if (point.count == 0) 0.12f else 0.86f),
                topLeft = Offset(left, bottom - barHeight),
                size = Size(barWidth, max(barHeight, 2.dp.toPx())),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx(), 5.dp.toPx())
            )
        }
    }
}


private fun averageClockHour(hours: List<Double>): Double? {
    if (hours.isEmpty()) return null
    val angles = hours.map { it * (2.0 * PI / 24.0) }
    val meanSin = angles.map(::sin).average()
    val meanCos = angles.map(::cos).average()
    if (hypot(meanSin, meanCos) < 1e-6) return null
    val meanAngle = atan2(meanSin, meanCos)
    return ((meanAngle * 24.0 / (2.0 * PI)) + 24.0) % 24.0
}

private fun formatHour(hour: Double): String {
    val normalized = ((hour % 24.0) + 24.0) % 24.0
    val wholeHour = normalized.toInt()
    val minute = ((normalized - wholeHour) * 60.0).toInt().coerceIn(0, 59)
    val displayHour = when {
        wholeHour % 12 == 0 -> 12
        else -> wholeHour % 12
    }
    val suffix = if (wholeHour < 12) "AM" else "PM"
    return "%02d:%02d %s".format(displayHour, minute, suffix)
}
