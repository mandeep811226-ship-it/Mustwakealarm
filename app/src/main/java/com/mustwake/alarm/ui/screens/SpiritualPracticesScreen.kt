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
import com.mustwake.alarm.spiritual.recognition.VoiceTemplateStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpiritualPracticesScreen(dao: SpiritualPracticeDao, onBack: () -> Unit) {
    val savedPractices by dao.observePractices().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val voiceTemplateStore = remember { VoiceTemplateStore(context) }
    var voiceProfileUiRevision by remember { mutableIntStateOf(0) }
    var trainedProfileIds by remember { mutableStateOf<Set<String>>(emptySet()) }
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
    LaunchedEffect(savedPractices, voiceProfileUiRevision) {
        trainedProfileIds = withContext(Dispatchers.IO) {
            savedPractices.filter { voiceTemplateStore.isTrained(it.id) }.map { it.id }.toSet()
        }
    }
    var enrollingPractice by remember { mutableStateOf<SpiritualPracticeEntity?>(null) }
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

    Scaffold(topBar = {
        TopAppBar(title = { Text("Spiritual Practices") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
        }, actions = {
            IconButton(onClick = { openEditor() }) { Icon(Icons.Default.Add, contentDescription = "Create practice") }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Built-in practices", style = MaterialTheme.typography.titleMedium) }
            items(savedPractices.filter { it.origin == "BUILT_IN" }, key = { it.id }) { practice ->
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(practice.name, style = MaterialTheme.typography.titleMedium)
                        Text(practice.displayText, style = MaterialTheme.typography.headlineSmall)
                        Text("Built-in practice • Voice recognition only", style = MaterialTheme.typography.bodySmall)
                        val builtInVoiceTrained = practice.id in trainedProfileIds
                        Text(if (builtInVoiceTrained) "Voice trained" else "Voice not trained", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { enrollingPractice = practice }) { Text(if (builtInVoiceTrained) "Retrain voice" else "Record my voice") }
                            TextButton(onClick = { voiceTemplateStore.delete(practice.id); voiceProfileUiRevision++ }) { Text("Delete voice data", color = MaterialTheme.colorScheme.error) }
                            TextButton(onClick = { openEditor(practice) }) { Text("Edit") }
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("My practices", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { openEditor() }) { Icon(Icons.Default.Add, null); Text("Create") }
                }
            }
            items(savedPractices.filter { it.origin == "USER_CREATED" }, key = { it.id }) { custom ->
                Card(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val customVoiceTrained = custom.id in trainedProfileIds
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(custom.name, style = MaterialTheme.typography.titleMedium)
                                Text(custom.displayText, style = MaterialTheme.typography.headlineSmall)
                                Text("Custom practice • " + custom.languageTag, style = MaterialTheme.typography.bodySmall)
                                Text(if (customVoiceTrained) "Voice trained" else "Voice not trained", style = MaterialTheme.typography.labelMedium)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    if (dao.countAlarmAssignments(custom.id) > 0) {
                                        Toast.makeText(context, "This practice is assigned to an alarm. Change that alarm first.", Toast.LENGTH_LONG).show()
                                    } else {
                                        voiceTemplateStore.delete(custom.id)
                                        voiceProfileUiRevision++
                                        dao.deleteCustomPractice(custom.id)
                                    }
                                }
                            }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete practice")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { enrollingPractice = custom }) { Text(if (customVoiceTrained) "Retrain voice" else "Record my voice") }
                            TextButton(onClick = { voiceTemplateStore.delete(custom.id); voiceProfileUiRevision++ }) { Text("Delete voice data", color = MaterialTheme.colorScheme.error) }
                            TextButton(onClick = { openEditor(custom) }) { Text("Edit") }
                            TextButton(onClick = {
                                val timestamp = System.currentTimeMillis()
                                val duplicate = custom.copy(
                                    id = "custom." + UUID.randomUUID().toString(),
                                    name = custom.name + " (Copy)",
                                    createdAtMillis = timestamp,
                                    updatedAtMillis = timestamp
                                )
                                scope.launch { dao.insertPractice(duplicate) }
                            }) { Text("Duplicate") }
                        }
                    }
                }
            }
            item {
                Button(onClick = { openEditor() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null); Text("Create your own practice")
                }
            }
        }
    }
    enrollingPractice?.let { practice ->
        VoiceEnrollmentDialog(
            practiceId = practice.id,
            practiceName = practice.name,
            onSaved = { voiceProfileUiRevision++; enrollingPractice = null },
            onDismiss = { enrollingPractice = null }
        )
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
                    if (phraseChanged) { voiceTemplateStore.delete(previous!!.id); voiceProfileUiRevision++ }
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
