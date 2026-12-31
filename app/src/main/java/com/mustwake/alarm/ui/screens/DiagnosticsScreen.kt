package com.mustwake.alarm.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.diagnostics.MustWakeDiagnostics
import com.mustwake.alarm.ui.theme.ElectricCoral
import com.mustwake.alarm.ui.theme.MintSuccess
import com.mustwake.alarm.ui.theme.SurfaceCard
import com.mustwake.alarm.ui.theme.TextPrimary
import com.mustwake.alarm.ui.theme.TextSecondary
import com.mustwake.alarm.ui.theme.MustWakePalette
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = androidx.compose.runtime.remember { AlarmDatabase.getDatabase(context).diagnosticEventDao() }
    val events by dao.observeRecent(500).collectAsState(initial = emptyList())
    val formatter = SimpleDateFormat("MMM dd HH:mm:ss", Locale.ROOT)
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("Diagnostic log", color = TextPrimary, fontWeight = FontWeight.Bold)
                        Text("On-device engineering events", color = TextSecondary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextPrimary) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MustWakePalette.Ivory)
            )
        },
        containerColor = MustWakePalette.Ivory
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("LOCAL DIAGNOSTICS", color = ElectricCoral, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
                    Text("Stores up to ${MustWakeDiagnostics.MAX_EVENTS} events for up to ${MustWakeDiagnostics.RETENTION_DAYS} days.", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("Export includes the last four days. Logs stay on this device unless you choose to share the report.", color = TextSecondary, fontSize = 12.sp)
                    exportStatus?.let { Text(it, color = if (it.startsWith("Export failed")) ElectricCoral else MintSuccess, fontSize = 12.sp) }
                    Button(
                        onClick = {
                            if (exporting) return@Button
                            scope.launch {
                                exporting = true
                                exportStatus = "Preparing structured diagnostic export…"
                                try {
                                    val report = withContext(Dispatchers.IO) {
                                        MustWakeDiagnostics.exportJsonLines(context.applicationContext, 4)
                                    }
                                    check(report.isNotBlank()) { "No diagnostic events were found in the selected period." }
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/x-ndjson"
                                        putExtra(Intent.EXTRA_SUBJECT, "MustWake structured engineering events — last 4 days")
                                        putExtra(Intent.EXTRA_TEXT, report)
                                    }
                                    context.startActivity(Intent.createChooser(send, "Share structured event report"))
                                    exportStatus = "Structured report ready to share."
                                } catch (error: Throwable) {
                                    if (error is kotlinx.coroutines.CancellationException) throw error
                                    exportStatus = "Export failed: ${error.javaClass.simpleName}: ${error.message ?: "unknown error"}"
                                    MustWakeDiagnostics.record(context.applicationContext, "ERROR", "diagnostics_export", "diagnostics_jsonl_export_failed", "type=${error.javaClass.simpleName};message=${error.message ?: "none"}")
                                } finally {
                                    exporting = false
                                }
                            }
                        },
                        enabled = !exporting,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MustWakePalette.Terracotta)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(Modifier.height(1.dp))
                        Text(if (exporting) "Preparing export…" else "Export structured JSONL")
                    }
                    Button(
                        onClick = {
                            if (exporting) return@Button
                            scope.launch {
                                exporting = true
                                exportStatus = "Preparing last-four-days diagnostic report…"
                                try {
                                    val report = withContext(Dispatchers.IO) {
                                        MustWakeDiagnostics.exportText(context.applicationContext, 4)
                                    }
                                    check(report.isNotBlank()) { "The diagnostic report is empty." }
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "MustWake diagnostic report — last 4 days")
                                        putExtra(Intent.EXTRA_TEXT, report)
                                    }
                                    context.startActivity(Intent.createChooser(send, "Share diagnostic report"))
                                    exportStatus = "Diagnostic report ready to share."
                                } catch (error: Throwable) {
                                    if (error is kotlinx.coroutines.CancellationException) throw error
                                    exportStatus = "Export failed: ${error.javaClass.simpleName}: ${error.message ?: "unknown error"}"
                                    MustWakeDiagnostics.record(context.applicationContext, "ERROR", "diagnostics_export", "diagnostics_text_export_failed", "type=${error.javaClass.simpleName};message=${error.message ?: "none"}")
                                } finally {
                                    exporting = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MustWakePalette.HeroSurface, contentColor = MustWakePalette.HeroOnSurface)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null)
                        Spacer(Modifier.height(1.dp))
                        Text(if (exporting) "Preparing export…" else "Export last 4 days")
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Recent events · ${events.size}", color = MustWakePalette.Cocoa, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(events, key = { it.id }) { event ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border.copy(alpha = 0.7f))
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${event.level} · ${event.category}", color = if (event.level == "ERROR") ElectricCoral else if (event.level == "WARN") Color(0xFFFFB74D) else MintSuccess, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Text(formatter.format(Date(event.timestampMillis)), color = TextSecondary, fontSize = 10.sp)
                            }
                            Text(event.event, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            if (event.details.isNotBlank()) Text(event.details, color = TextSecondary, fontSize = 11.sp)
                            event.alarmId?.let { Text("Alarm ID: $it", color = TextSecondary, fontSize = 10.sp) }
                        }
                    }
                }
            }
        }
    }
}
