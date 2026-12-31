package com.mustwake.alarm.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mustwake.alarm.spiritual.catalog.BuiltInPracticeCatalog
import com.mustwake.alarm.spiritual.data.SpiritualPracticeDao
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import com.mustwake.alarm.ui.theme.MustWakePalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpiritualPracticesScreen(dao: SpiritualPracticeDao, onBack: () -> Unit) {
    val savedPractices by dao.observePractices().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val now = remember { System.currentTimeMillis() }
    LaunchedEffect(Unit) {
        dao.migrateCustomPracticesToVoiceOnly(System.currentTimeMillis())
        BuiltInPracticeCatalog.practices.forEach { practice ->
            val seeded = SpiritualPracticeEntity(
                id = practice.id.value, name = practice.name, displayText = practice.displayText,
                languageTag = practice.languageTag, origin = "BUILT_IN",
                countingMode = "VOICE", targetMode = "COUNT", repetitionTarget = 108,
                recognitionProfileId = "builtin:" + practice.id.value.removePrefix("builtin."),
                voiceRecognitionValidated = false,
                noDetectionTimeoutSeconds = 15, createdAtMillis = now, updatedAtMillis = now
            )
            dao.insertBuiltInIfMissing(seeded)
            // Upgrade already-installed built-ins that were previously seeded as MANUAL.
            val existing = dao.getPractice(practice.id.value)
            if (existing != null && (
                existing.countingMode != "VOICE" ||
                    existing.recognitionProfileId.isNullOrBlank() ||
                    existing.voiceRecognitionValidated
            )) {
                dao.updatePractice(existing.copy(
                    countingMode = "VOICE",
                    recognitionProfileId = seeded.recognitionProfileId,
                    voiceRecognitionValidated = false,
                    updatedAtMillis = System.currentTimeMillis()
                ))
            }
        }
    }
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SpiritualPracticeEntity?>(null) }
    var name by remember { mutableStateOf("") }
    var mantra by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("pa") }
    var targetMode by remember { mutableStateOf("COUNT") }
    var repetitionTarget by remember { mutableStateOf("108") }
    var durationMinutes by remember { mutableStateOf("10") }
    var countVisible by remember { mutableStateOf(true) }
    var audioUri by remember { mutableStateOf<String?>(null) }
    var audioMode by remember { mutableStateOf("NONE") }
    fun openEditor(item: SpiritualPracticeEntity? = null) {
        editing = item
        name = item?.name.orEmpty()
        mantra = item?.displayText.orEmpty()
        language = item?.languageTag ?: "pa"
        targetMode = item?.targetMode ?: "COUNT"
        repetitionTarget = (item?.repetitionTarget ?: 108).toString()
        durationMinutes = ((item?.durationMillis ?: 600_000L) / 60_000L).coerceIn(1L, 1_440L).toString()
        countVisible = item?.countVisible ?: true
        audioUri = item?.audioUri
        audioMode = item?.audioMode ?: "NONE"
        showEditor = true
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            audioUri = uri.toString()
            audioMode = "LOCAL_FILE"
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                        Text("Spiritual Practices", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("A quiet moment, made part of your day", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { openEditor() }) { Icon(Icons.Default.Add, contentDescription = "Create practice", tint = MustWakePalette.Terracotta) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MustWakePalette.Ivory)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.DeepTerracotta)
                ) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("YOUR DAILY RITUAL", color = MustWakePalette.SoftGold, style = MaterialTheme.typography.labelMedium)
                        Text("Make space for what grounds you.", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.headlineSmall)
                        Text("Choose a built-in practice or create one in your own words.", color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Built-in practices", style = MaterialTheme.typography.titleLarge, color = MustWakePalette.Cocoa)
                    Text("Ready to use · Offline voice recognition", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                }
            }
            items(savedPractices.filter { it.origin == "BUILT_IN" }, key = { it.id }) { practice ->
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border)
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(practice.name, style = MaterialTheme.typography.titleMedium, color = MustWakePalette.Cocoa)
                        Text(practice.displayText, style = MaterialTheme.typography.headlineSmall, color = MustWakePalette.DeepTerracotta)
                        Surface(color = MustWakePalette.PaleOlive, shape = RoundedCornerShape(50)) {
                            Text("BUILT-IN  ·  VOICE ONLY", modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = MustWakePalette.Olive, style = MaterialTheme.typography.labelMedium)
                        }
                        Text("Punjabi IndicConformer · Offline recognition · No personal training", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                        TextButton(onClick = { openEditor(practice) }) { Text("View practice settings", color = MustWakePalette.Terracotta) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("My practices", style = MaterialTheme.typography.titleLarge, color = MustWakePalette.Cocoa)
                        Text("Your personal rituals", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                    }
                    TextButton(onClick = { openEditor() }) { Icon(Icons.Default.Add, null); Text("Create", color = MustWakePalette.Terracotta) }
                }
            }
            items(savedPractices.filter { it.origin == "USER_CREATED" }, key = { it.id }) { custom ->
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas)
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.Top) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(custom.name, style = MaterialTheme.typography.titleMedium, color = MustWakePalette.Cocoa)
                                Text(custom.displayText, style = MaterialTheme.typography.headlineSmall, color = MustWakePalette.DeepTerracotta)
                                Text("Custom practice · ${custom.languageTag}", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    if (dao.countAlarmAssignments(custom.id) > 0) {
                                        Toast.makeText(context, "This practice is assigned to an alarm. Change that alarm first.", Toast.LENGTH_LONG).show()
                                    } else {
                                        dao.deleteCustomPractice(custom.id)
                                    }
                                }
                            }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Delete practice", tint = MustWakePalette.Terracotta) }
                        }
                        Text("Punjabi offline speech recognition · Set language tag to pa", style = MaterialTheme.typography.labelSmall, color = MustWakePalette.MutedCocoa)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { openEditor(custom) }) { Text("Edit", color = MustWakePalette.Terracotta) }
                            TextButton(onClick = {
                                val timestamp = System.currentTimeMillis()
                                val duplicate = custom.copy(
                                    id = "custom." + UUID.randomUUID().toString(),
                                    name = custom.name + " (Copy)",
                                    createdAtMillis = timestamp,
                                    updatedAtMillis = timestamp
                                )
                                scope.launch { dao.insertPractice(duplicate) }
                            }) { Text("Duplicate", color = MustWakePalette.Terracotta) }
                        }
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = { openEditor() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MustWakePalette.Terracotta)
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Create your own practice")
                }
            }
        }
    }
    if (showEditor) {
        AlertDialog(onDismissRequest = { showEditor = false },
            title = { Text(if (editing == null) "Create your practice" else "Edit practice") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Practice name") }, singleLine = true, enabled = editing?.origin != "BUILT_IN")
                    OutlinedTextField(mantra, { mantra = it }, label = { Text("Mantra / Jaap text") }, minLines = 2, enabled = editing?.origin != "BUILT_IN")
                    OutlinedTextField(language, { language = it }, label = { Text("Language tag (pa, hi, sa, en)") }, singleLine = true, enabled = editing?.origin != "BUILT_IN")
                    Text("Progress target", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = targetMode == "COUNT", onClick = { targetMode = "COUNT" }, label = { Text("Count") })
                        FilterChip(selected = targetMode == "DURATION", onClick = { targetMode = "DURATION" }, label = { Text("Duration") })
                        FilterChip(selected = targetMode == "COUNT_AND_DURATION", onClick = { targetMode = "COUNT_AND_DURATION" }, label = { Text("Both") })
                    }
                    if (targetMode != "DURATION") {
                        OutlinedTextField(repetitionTarget, { repetitionTarget = it.filter(Char::isDigit) }, label = { Text("Repetition target") }, singleLine = true)
                    }
                    if (targetMode != "COUNT") {
                        OutlinedTextField(durationMinutes, { durationMinutes = it.filter(Char::isDigit).take(4) }, label = { Text("Duration in minutes") }, supportingText = { Text("Enter 1–1440 minutes.") }, singleLine = true)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Show repetition count")
                        Switch(checked = countVisible, onCheckedChange = { countVisible = it })
                    }
                    Text("Background audio", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = audioMode == "NONE", onClick = { audioMode = "NONE"; audioUri = null }, label = { Text("Off") })
                        FilterChip(selected = audioMode == "LOCAL_FILE", onClick = { audioPicker.launch(arrayOf("audio/*")) }, label = { Text("Choose audio") })
                    }
                    if (audioUri != null) Text("Selected local audio file", style = MaterialTheme.typography.bodySmall)
                    Text("Voice-only counting: the exact mantra text above is the phrase the phone will listen for. No manual counter is available.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && mantra.isNotBlank() && language.isNotBlank() && (targetMode == "DURATION" || (repetitionTarget.toIntOrNull() ?: 0) > 0) && (targetMode == "COUNT" || (durationMinutes.toLongOrNull() ?: 0L) in 1L..1_440L), onClick = {
                    val timestamp = System.currentTimeMillis()
                    val previous = editing
                    val phraseChanged = previous != null && previous.displayText.trim() != mantra.trim()
                    val entity = SpiritualPracticeEntity(
                        id = previous?.id ?: ("custom." + UUID.randomUUID().toString()),
                        name = name.trim(), displayText = mantra.trim(), languageTag = language.trim(),
                        origin = previous?.origin ?: "USER_CREATED", countingMode = "VOICE",
                        targetMode = targetMode, repetitionTarget = if (targetMode == "DURATION") null else repetitionTarget.toIntOrNull(),
                        durationMillis = if (targetMode == "COUNT") null else (durationMinutes.toLongOrNull() ?: 10L).coerceIn(1L, 1_440L) * 60_000L,
                        recognitionProfileId = previous?.recognitionProfileId ?: "custom-phrase",
                        voiceRecognitionValidated = if (phraseChanged) false else (previous?.voiceRecognitionValidated ?: false), countVisible = countVisible,
                        audioMode = audioMode, audioUri = audioUri,
                        noDetectionTimeoutSeconds = previous?.noDetectionTimeoutSeconds ?: 15,
                        createdAtMillis = previous?.createdAtMillis ?: timestamp, updatedAtMillis = timestamp
                    )
                    scope.launch { if (previous == null) dao.insertPractice(entity) else dao.updatePractice(entity) }
                    showEditor = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text("Cancel") } }
        )
    }
}
