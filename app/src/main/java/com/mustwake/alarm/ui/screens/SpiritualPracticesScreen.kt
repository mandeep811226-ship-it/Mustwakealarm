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
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
    var practiceFilter by rememberSaveable { mutableStateOf("ALL") }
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
        val builtInPractices = savedPractices.filter { it.origin == "BUILT_IN" }
        val customPractices = savedPractices.filter { it.origin == "USER_CREATED" }
        val visibleBuiltIns = if (practiceFilter == "MINE") emptyList() else builtInPractices
        val visibleCustom = if (practiceFilter == "BUILT_IN") emptyList() else customPractices

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.HeroSurface)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MustWakePalette.HeroOnSurface.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    "YOUR RITUAL SPACE",
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                    color = MustWakePalette.HeroAccent,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                )
                            }
                            Icon(Icons.Default.Spa, contentDescription = null, tint = MustWakePalette.HeroAccent, modifier = Modifier.size(25.dp))
                        }
                        Text(
                            "Make room for a quieter mind.",
                            color = MustWakePalette.HeroOnSurface,
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            "Choose a built-in Jaap or shape a practice of your own.",
                            color = MustWakePalette.HeroOnSurface.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Surface(
                                color = MustWakePalette.HeroOnSurface.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(builtInPractices.size.toString(), color = MustWakePalette.HeroOnSurface, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    Text("Built-in", color = MustWakePalette.HeroOnSurface.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Surface(
                                color = MustWakePalette.HeroOnSurface.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(customPractices.size.toString(), color = MustWakePalette.HeroOnSurface, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    Text("Your practices", color = MustWakePalette.HeroOnSurface.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Button(
                            onClick = { openEditor() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MustWakePalette.HeroAccent,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Create a practice", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    listOf("ALL" to "All", "BUILT_IN" to "Built-in", "MINE" to "My practices").forEach { (key, label) ->
                        FilterChip(
                            selected = practiceFilter == key,
                            onClick = { practiceFilter = key },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (visibleBuiltIns.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Built for daily practice", style = MaterialTheme.typography.titleLarge, color = MustWakePalette.Cocoa)
                        Text("Offline Punjabi voice recognition", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                    }
                }
                items(visibleBuiltIns, key = { it.id }) { practice ->
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(17.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Text(practice.name, style = MaterialTheme.typography.titleMedium, color = MustWakePalette.Cocoa)
                                Surface(color = MustWakePalette.PaleOlive, shape = RoundedCornerShape(50)) {
                                    Row(
                                        Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Default.Mic, contentDescription = null, tint = MustWakePalette.OnOliveContainer, modifier = Modifier.size(14.dp))
                                        Text("OFFLINE", color = MustWakePalette.OnOliveContainer, style = MaterialTheme.typography.labelSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    }
                                }
                            }
                            Text(
                                practice.displayText,
                                style = MaterialTheme.typography.headlineMedium,
                                color = MustWakePalette.DeepTerracotta
                            )
                            Text(
                                "Punjabi · Voice verified counting · No manual counter",
                                style = MaterialTheme.typography.bodySmall,
                                color = MustWakePalette.MutedCocoa
                            )
                            androidx.compose.material3.HorizontalDivider(color = MustWakePalette.Border)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "Target · ${practice.repetitionTarget ?: 0} repetitions",
                                    color = MustWakePalette.MutedCocoa,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                TextButton(onClick = { openEditor(practice) }) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Settings", color = MustWakePalette.Terracotta)
                                }
                            }
                        }
                    }
                }
            }

            if (visibleCustom.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Your personal practices", style = MaterialTheme.typography.titleLarge, color = MustWakePalette.Cocoa)
                        Text("Built around your own chosen words and goals", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
                    }
                }
                items(visibleCustom, key = { it.id }) { custom ->
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MustWakePalette.Border)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.Top
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(custom.name, style = MaterialTheme.typography.titleMedium, color = MustWakePalette.Cocoa)
                                    Text(custom.displayText, style = MaterialTheme.typography.headlineSmall, color = MustWakePalette.DeepTerracotta)
                                    Text(
                                        "${custom.languageTag.uppercase()} · VOICE ONLY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MustWakePalette.MutedCocoa
                                    )
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        if (dao.countAlarmAssignments(custom.id) > 0) {
                                            Toast.makeText(context, "This practice is assigned to an alarm. Change that alarm first.", Toast.LENGTH_LONG).show()
                                        } else {
                                            dao.deleteCustomPractice(custom.id)
                                        }
                                    }
                                }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete practice", tint = MustWakePalette.Terracotta)
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { openEditor(custom) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Edit")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val timestamp = System.currentTimeMillis()
                                        val duplicate = custom.copy(
                                            id = "custom." + UUID.randomUUID().toString(),
                                            name = custom.name + " (Copy)",
                                            createdAtMillis = timestamp,
                                            updatedAtMillis = timestamp
                                        )
                                        scope.launch { dao.insertPractice(duplicate) }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Duplicate")
                                }
                            }
                        }
                    }
                }
            }

            if (visibleCustom.isEmpty() && practiceFilter == "MINE") {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Spa, contentDescription = null, tint = MustWakePalette.Olive, modifier = Modifier.size(32.dp))
                            Text("Your practice space is waiting.", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleMedium)
                            Text("Create a personal Jaap with your own phrase and target.", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            OutlinedButton(onClick = { openEditor() }) { Text("Create your first practice") }
                        }
                    }
                }
            }

            item {
                Text(
                    "Voice-only counting · Your selected phrase is recognised on this device. Alarm and practice progress remain separate.",
                    color = MustWakePalette.MutedCocoa,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp)
                )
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
