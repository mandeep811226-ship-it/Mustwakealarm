package com.mustwake.alarm.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.Difficulty
import com.mustwake.alarm.data.MissionType
import com.mustwake.alarm.data.QuizBank
import com.mustwake.alarm.spiritual.data.SpiritualPracticeEntity
import com.mustwake.alarm.spiritual.recognition.WhisperModelManager
import com.mustwake.alarm.ui.theme.*
import java.util.Calendar
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditAlarmScreen(
    existingAlarm: AlarmEntity?,
    onDismiss: () -> Unit,
    onSave: (AlarmEntity) -> Unit,
    onPreview: (AlarmEntity) -> Unit,
    onDelete: (AlarmEntity) -> Unit,
    availablePractices: List<SpiritualPracticeEntity> = emptyList()
) {
    val context = LocalContext.current
    val initialCal = remember { Calendar.getInstance() }
    var microphoneGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var whisperReady by remember { mutableStateOf(false) }
    var whisperRetryKey by remember { mutableIntStateOf(0) }
    var whisperSetupStatus by remember { mutableStateOf("Prepare offline voice recognition before saving this alarm.") }
    var whisperDownloadProgress by remember { mutableStateOf<String?>(null) }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphoneGranted = granted
        whisperSetupStatus = if (granted) "Microphone permission granted." else "Microphone permission is required for voice-verified practice."
    }
    val timePickerState = rememberTimePickerState(
        initialHour = existingAlarm?.hour ?: initialCal.get(Calendar.HOUR_OF_DAY),
        initialMinute = existingAlarm?.minute ?: initialCal.get(Calendar.MINUTE),
        is24Hour = false
    )

    var label by remember { mutableStateOf(existingAlarm?.label ?: "Morning Wake Up") }
    var selectedDays by remember {
        mutableStateOf(existingAlarm?.getRepeatDaysList()?.toSet() ?: emptySet())
    }
    var customAudioUri by remember { mutableStateOf(existingAlarm?.customAudioUri) }
    var customAudioName by remember {
        mutableStateOf(existingAlarm?.customAudioName ?: "Default Alarm Sound")
    }
    var targetVolume by remember {
        mutableFloatStateOf((existingAlarm?.targetVolumePercent ?: 100).toFloat())
    }
    var fadeInSeconds by remember {
        mutableIntStateOf(existingAlarm?.gradualFadeInSeconds ?: 15)
    }
    var lockVolumeButtons by remember {
        mutableStateOf(existingAlarm?.lockVolumeButtons ?: true)
    }
    var vibrate by remember {
        mutableStateOf(existingAlarm?.vibrate ?: true)
    }
    var missionType by remember {
        mutableStateOf(existingAlarm?.missionType ?: MissionType.MATH)
    }
    var difficulty by remember {
        mutableStateOf(existingAlarm?.difficulty ?: Difficulty.MEDIUM)
    }
    var missionCount by remember {
        mutableIntStateOf((existingAlarm?.missionCount ?: 3).coerceIn(1, 100))
    }
    var backupCheckMinutes by remember {
        mutableIntStateOf(existingAlarm?.backupCheckMinutes ?: 5)
    }
    var backupMissionCount by remember {
        mutableIntStateOf((existingAlarm?.backupMissionCount ?: 10).coerceAtLeast(10))
    }
    var verificationMode by remember { mutableStateOf(existingAlarm?.verificationMode ?: "PERSISTENT") }
    var verificationMaxRounds by remember { mutableIntStateOf((existingAlarm?.verificationMaxRounds ?: 4).coerceIn(1, 10)) }
    var verificationIntervalMinutes by remember { mutableIntStateOf((existingAlarm?.verificationIntervalMinutes ?: 5).coerceIn(1, 60)) }
    var confirmationWindowSeconds by remember { mutableIntStateOf((existingAlarm?.confirmationWindowSeconds ?: 45).coerceIn(15, 120)) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    var wakeMethod by remember { mutableStateOf(existingAlarm?.wakeMethod ?: "MISSION") }
    var spiritualPracticeId by remember { mutableStateOf(existingAlarm?.spiritualPracticeId) }
    var spiritualTimeoutSeconds by remember { mutableIntStateOf(existingAlarm?.spiritualNoDetectionTimeoutSeconds ?: 15) }

    val whisperModelManager = remember { WhisperModelManager(context) }
    val whisperScope = rememberCoroutineScope()
    LaunchedEffect(wakeMethod) {
        if (wakeMethod == "SPIRITUAL") {
            whisperSetupStatus = "Checking whether the shared offline Whisper model is ready…"
            whisperReady = withContext(kotlinx.coroutines.Dispatchers.IO) { whisperModelManager.isModelReady() }
            whisperSetupStatus = if (whisperReady) "Offline Whisper model verified and ready."
                else "Whisper model is not downloaded. Tap Download & verify."
        } else {
            whisperReady = false
            whisperDownloadProgress = null
        }
    }
    fun downloadWhisperModel() {
        whisperScope.launch {
            whisperReady = false
            whisperSetupStatus = "Downloading offline Whisper Tiny model…"
            try {
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    whisperModelManager.download { downloaded, total ->
                        whisperDownloadProgress = if (total != null && total > 0L) {
                            "Model download: " + (downloaded * 100L / total).coerceIn(0L, 100L) + "%"
                        } else "Downloaded " + downloaded / (1024L * 1024L) + " MB"
                    }
                }
                whisperReady = withContext(kotlinx.coroutines.Dispatchers.IO) { whisperModelManager.isModelReady() }
                check(whisperReady) { "Model SHA-256 verification failed." }
                whisperSetupStatus = "Offline Whisper model downloaded, verified and ready."
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                whisperSetupStatus = "Whisper download failed: " + (error.message ?: "unknown error")
            }
        }
    }
    var practiceMenuExpanded by remember { mutableStateOf(false) }

    var sampleRefreshKey by remember { mutableIntStateOf(0) }
    val sampleMathProblem = remember(difficulty, sampleRefreshKey) {
        QuizBank.generateMathProblem(difficulty)
    }

    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var previewAudioStatus by remember { mutableStateOf("Choose an audio file to test playback.") }

    fun buildDraftAlarm(): AlarmEntity {
        return AlarmEntity(
            id = existingAlarm?.id ?: 0,
            hour = timePickerState.hour,
            minute = timePickerState.minute,
            label = label.trim().ifBlank { "Wake Up" },
            isEnabled = true,
            repeatDays = selectedDays.sorted().joinToString(","),
            customAudioUri = customAudioUri,
            customAudioName = customAudioName,
            targetVolumePercent = targetVolume.roundToInt(),
            gradualFadeInSeconds = fadeInSeconds,
            lockVolumeButtons = lockVolumeButtons,
            vibrate = vibrate,
            missionType = missionType,
            difficulty = difficulty,
            missionCount = missionCount.coerceIn(1, 100),
            backupCheckMinutes = backupCheckMinutes,
            backupMissionCount = backupMissionCount.coerceAtLeast(10),
            verificationMode = verificationMode,
            verificationMaxRounds = verificationMaxRounds,
            verificationIntervalMinutes = verificationIntervalMinutes,
            confirmationWindowSeconds = confirmationWindowSeconds,
            wakeMethod = wakeMethod,
            spiritualPracticeId = spiritualPracticeId,
            spiritualNoDetectionTimeoutSeconds = spiritualTimeoutSeconds
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            previewPlayer?.release()
            previewPlayer = null
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            customAudioUri = uri.toString()
            customAudioName = queryDisplayName(context, uri) ?: "Custom Audio Track"
        }
    }

    Scaffold(
        containerColor = OledBlack,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (existingAlarm == null) "New Alarm" else "Edit Alarm",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextPrimary)
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            previewPlayer?.stop()
                            previewPlayer?.release()
                            previewPlayer = null
                            isPreviewPlaying = false
                            onPreview(buildDraftAlarm())
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = MintSuccess,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = "PREVIEW",
                            color = MintSuccess,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                    TextButton(
                        enabled = wakeMethod != "SPIRITUAL" || (availablePractices.any { it.id == spiritualPracticeId } && microphoneGranted && whisperReady),
                        onClick = { onSave(buildDraftAlarm()) }
                    ) {
                        Text(
                            text = "SAVE",
                            color = ElectricCoral,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OledBlack)
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("WAKE-UP METHOD", color = WarmAmber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = wakeMethod == "MISSION", onClick = { wakeMethod = "MISSION" }, label = { Text("Mission") })
                        FilterChip(selected = wakeMethod == "SPIRITUAL", onClick = { wakeMethod = "SPIRITUAL"; if (!microphoneGranted) microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }, label = { Text("Spiritual Practice") })
                    }
                    if (wakeMethod == "SPIRITUAL") {
                        val selectedPractice = availablePractices.firstOrNull { it.id == spiritualPracticeId }
                        Box {
                            OutlinedButton(onClick = { practiceMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(selectedPractice?.name ?: "Choose a practice")
                            }
                            DropdownMenu(expanded = practiceMenuExpanded, onDismissRequest = { practiceMenuExpanded = false }) {
                                availablePractices.filter { it.isEnabled }.forEach { practice ->
                                    DropdownMenuItem(
                                        text = { Text(practice.name + " — " + practice.displayText) },
                                        onClick = {
                                            spiritualPracticeId = practice.id
                                            practiceMenuExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        Text("Voice-verified Simran requires microphone access and the offline Whisper model. Complete setup before saving this alarm.", color = TextSecondary, fontSize = 12.sp)
                        Text(whisperSetupStatus, color = if (whisperReady && microphoneGranted) MintSuccess else WarmAmber, fontSize = 12.sp)
                        whisperDownloadProgress?.let { Text(it, color = TextSecondary, fontSize = 11.sp) }
                        Button(
                            onClick = { downloadWhisperModel() },
                            enabled = !whisperReady && whisperDownloadProgress == null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (whisperReady) "Whisper model verified" else "Download & verify Whisper model") }
                        if (whisperDownloadProgress != null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        if (!whisperReady && whisperSetupStatus.contains("failed", ignoreCase = true)) {
                            OutlinedButton(onClick = { downloadWhisperModel() }) { Text("Retry Whisper download") }
                        }
                        if (!microphoneGranted) {
                            OutlinedButton(onClick = { microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                                Text("Allow microphone")
                            }
                        }
                        Text("No-detection timeout", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(10, 15, 20).forEach { seconds ->
                                FilterChip(
                                    selected = spiritualTimeoutSeconds == seconds,
                                    onClick = { spiritualTimeoutSeconds = seconds },
                                    label = { Text("${seconds}s") }
                                )
                            }
                        }
                        if (selectedPractice == null) {
                            Text("Create or select a practice in Spiritual Practices first.", color = WarmAmber, fontSize = 12.sp)
                        }
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "SET ALARM TIME",
                        color = WarmAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Choose when MustWake should ring",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(
                            Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, timePickerState.hour)
                                set(Calendar.MINUTE, timePickerState.minute)
                            }.time
                        ),
                        color = TextPrimary,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Tap the hour or minute to adjust", color = TextSecondary, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    TimeInput(
                        state = timePickerState,
                        colors = TimePickerDefaults.colors(
                            clockDialColor = SurfaceDark,
                            selectorColor = ElectricCoral,
                            timeSelectorSelectedContainerColor = ElectricCoral.copy(alpha = 0.25f),
                            timeSelectorUnselectedContainerColor = SurfaceDark,
                            timeSelectorSelectedContentColor = ElectricCoral,
                            timeSelectorUnselectedContentColor = TextPrimary
                        )
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Alarm Label") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCoral,
                            focusedLabelColor = ElectricCoral,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Repeat days", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(if (selectedDays.isEmpty()) "One-time alarm" else if (selectedDays.size == 7) "Every day" else "Choose the days this alarm should repeat", color = TextSecondary, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(8.dp))

                    val dayButtons = listOf(
                        Calendar.SUNDAY to "Su",
                        Calendar.MONDAY to "Mo",
                        Calendar.TUESDAY to "Tu",
                        Calendar.WEDNESDAY to "We",
                        Calendar.THURSDAY to "Th",
                        Calendar.FRIDAY to "Fr",
                        Calendar.SATURDAY to "Sa"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        dayButtons.forEach { (dayInt, letter) ->
                            val isSelected = selectedDays.contains(dayInt)
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) ElectricCoral else SurfaceDark)
                                    .toggleable(value = isSelected, role = Role.Checkbox) {
                                        selectedDays = if (isSelected) {
                                            selectedDays - dayInt
                                        } else {
                                            selectedDays + dayInt
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = letter,
                                    color = if (isSelected) Color.White else TextSecondary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (wakeMethod == "MISSION") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Psychology, contentDescription = null, tint = ElectricCoral)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Wake-Up Mission",
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp
                        )
                    }

                    Text(
                        text = when (missionType) {
                            MissionType.NONE -> "Choose whether the alarm should require a task before it stops."
                            MissionType.MATH -> "Solve arithmetic questions to stop the alarm. You can set the difficulty and question count."
                            MissionType.QUIZ -> "Answer multiple-choice questions to stop the alarm."
                        },
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MissionType.entries.forEach { type ->
                            val selected = missionType == type
                            FilterChip(
                                selected = selected,
                                onClick = { missionType = type },
                                label = {
                                    Text(
                                        when (type) {
                                            MissionType.NONE -> "Off"
                                            MissionType.MATH -> "Math"
                                            MissionType.QUIZ -> "Quiz"
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCoral,
                                    selectedLabelColor = Color.White
                                )
                            )
                        }
                    }

                    if (missionType != MissionType.NONE) {
                        if (missionType == MissionType.MATH) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Math Difficulty", color = TextSecondary, fontSize = 13.sp)
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Difficulty.entries.forEach { diff ->
                                    FilterChip(
                                        selected = difficulty == diff,
                                        onClick = { difficulty = diff },
                                        label = { Text(diff.name, fontSize = 12.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = WarmAmber,
                                            selectedLabelColor = OledBlack
                                        )
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(SurfaceDark)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "SAMPLE (${difficulty.name}) • FRESH NUMBERS DAILY",
                                        color = TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${sampleMathProblem.expression} = ${sampleMathProblem.answer}",
                                        color = WarmAmber,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                IconButton(
                                    onClick = { sampleRefreshKey++ }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "New Sample",
                                        tint = TextSecondary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Mission length", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text("Choose how many questions to answer", color = TextSecondary, fontSize = 12.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { if (missionCount > 1) missionCount-- }, enabled = missionCount > 1) {
                                    Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Decrease question count", tint = if (missionCount > 1) TextPrimary else TextSecondary)
                                }
                                Text("$missionCount", color = ElectricCoral, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                IconButton(onClick = { if (missionCount < 100) missionCount++ }, enabled = missionCount < 100) {
                                    Icon(Icons.Default.AddCircleOutline, contentDescription = "Increase question count", tint = if (missionCount < 100) TextPrimary else TextSecondary)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(5, 10, 25, 50, 100).forEach { preset ->
                                FilterChip(
                                    selected = missionCount == preset,
                                    onClick = { missionCount = preset },
                                    label = { Text("$preset", fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ElectricCoral,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }

                    }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 14.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                        )

                        // Post-Wake-Up Backup Check (Once per alarm)
                        Text(
                            text = "Post-Wake-Up Backup Check",
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = if (backupCheckMinutes == 0) "Disabled. Turn it on to ask for an awake confirmation after the alarm." else "After $backupCheckMinutes minutes, MustWake asks you to confirm you're awake. If you miss it, a backup mission starts.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0 to "Off", 3 to "3 min", 5 to "5 min", 10 to "10 min").forEach { (mins, textLabel) ->
                                FilterChip(
                                    selected = backupCheckMinutes == mins,
                                    onClick = { backupCheckMinutes = mins },
                                    label = { Text(textLabel, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MintSuccess,
                                        selectedLabelColor = OledBlack
                                    )
                                )
                            }
                        }

                        if (backupCheckMinutes > 0) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Text("Verification mode", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (verificationMode == "PERSISTENT") "Repeat checks until you explicitly tap I'M AWAKE."
                                else "Stop after the selected number of backup missions.",
                                color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("PERSISTENT" to "Persistent", "LIMITED" to "Limited").forEach { (mode, title) ->
                                    FilterChip(
                                        selected = verificationMode == mode,
                                        onClick = { verificationMode = mode },
                                        label = { Text(title, fontSize = 12.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MintSuccess,
                                            selectedLabelColor = OledBlack
                                        )
                                    )
                                }
                            }
                            if (verificationMode == "LIMITED") {
                                Text("Maximum backup missions: $verificationMaxRounds", color = TextPrimary, fontSize = 13.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    (1..10).forEach { rounds ->
                                        FilterChip(
                                            selected = verificationMaxRounds == rounds,
                                            onClick = { verificationMaxRounds = rounds },
                                            label = { Text("$rounds", fontSize = 12.sp) }
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Interval between checks", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(1, 3, 5, 10, 15, 20).forEach { minutes ->
                                    FilterChip(
                                        selected = verificationIntervalMinutes == minutes,
                                        onClick = { verificationIntervalMinutes = minutes },
                                        label = { Text("$minutes min", fontSize = 12.sp) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("Confirmation window: $confirmationWindowSeconds seconds", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(15, 30, 45, 60, 90).forEach { seconds ->
                                    FilterChip(
                                        selected = confirmationWindowSeconds == seconds,
                                        onClick = { confirmationWindowSeconds = seconds },
                                        label = { Text("$seconds sec", fontSize = 12.sp) }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Backup mission", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text("$backupMissionCount questions", color = TextSecondary, fontSize = 12.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { if (backupMissionCount > 10) backupMissionCount-- }, enabled = backupMissionCount > 10) {
                                        Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Decrease backup question count", tint = if (backupMissionCount > 10) TextPrimary else TextSecondary)
                                    }
                                    Text("$backupMissionCount", color = MintSuccess, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    IconButton(onClick = { if (backupMissionCount < 100) backupMissionCount++ }, enabled = backupMissionCount < 100) {
                                        Icon(Icons.Default.AddCircleOutline, contentDescription = "Increase backup question count", tint = if (backupMissionCount < 100) TextPrimary else TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = WarmAmber)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Alarm Sound & Volume",
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceDark)
                            .clickable { audioPickerLauncher.launch(arrayOf("audio/*")) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Selected Ringtone",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                            Text(
                                text = customAudioName,
                                color = TextPrimary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Tap to choose a sound • use play to preview",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                            Text(previewAudioStatus, color = if (isPreviewPlaying) MintSuccess else TextSecondary, fontSize = 11.sp)
                        }
                        Row {
                            if (customAudioUri != null) {
                                IconButton(
                                    onClick = {
                                        if (isPreviewPlaying) {
                                            previewPlayer?.stop()
                                            previewPlayer?.release()
                                            previewPlayer = null
                                            isPreviewPlaying = false
                                        } else {
                                            try {
                                                previewPlayer?.release()
                                                previewPlayer = MediaPlayer().apply {
                                                    // Preview on the alarm volume stream, like the real alarm.
                                                    setAudioAttributes(
                                                        android.media.AudioAttributes.Builder()
                                                            .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                                                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                                            .build()
                                                    )
                                                    setOnPreparedListener { player ->
                                                        player.start()
                                                        isPreviewPlaying = true
                                                        previewAudioStatus = "Audio preview is playing. Check your speaker or connected output."
                                                    }
                                                    setOnCompletionListener {
                                                        isPreviewPlaying = false
                                                        previewAudioStatus = "Audio preview completed."
                                                    }
                                                    setOnErrorListener { _, what, extra ->
                                                        isPreviewPlaying = false
                                                        previewAudioStatus = "Audio preview failed (error $what/$extra). Try another file."
                                                        true
                                                    }
                                                    setDataSource(context, Uri.parse(customAudioUri))
                                                    prepareAsync()
                                                }
                                                previewAudioStatus = "Preparing audio preview…"
                                            } catch (error: Exception) {
                                                isPreviewPlaying = false
                                                previewAudioStatus = "Audio preview failed: ${error.message ?: "cannot open file"}"
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = "Preview Audio",
                                        tint = MintSuccess
                                    )
                                }
                            }
                            IconButton(
                                onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = "Import Audio",
                                    tint = WarmAmber
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Alarm volume target", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Selected level: ${targetVolume.roundToInt()}%", color = ElectricCoral, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                        Text("20–100%", color = TextSecondary, fontSize = 11.sp)
                    }
                    Slider(
                        value = targetVolume,
                        onValueChange = { targetVolume = it },
                        valueRange = 20f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCoral,
                            activeTrackColor = ElectricCoral
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Keep alarm volume at target",
                                color = TextPrimary,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Reapplies the selected alarm volume while ringing. Device behaviour may vary.",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = lockVolumeButtons,
                            onCheckedChange = { lockVolumeButtons = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ElectricCoral
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Gradual fade-in", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = when (fadeInSeconds) {
                                0 -> "Starts at the selected volume immediately."
                                else -> "Ringtone volume rises gradually over $fadeInSeconds seconds."
                            },
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                            listOf(0, 15, 30).forEach { sec ->
                                FilterChip(
                                    selected = fadeInSeconds == sec,
                                    onClick = { fadeInSeconds = sec },
                                    label = { Text(if (sec == 0) "Instant" else "${sec}s") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ElectricCoral,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { vibrate = !vibrate }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Vibration", color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text(if (vibrate) "Enabled" else "Disabled", color = TextSecondary, fontSize = 12.sp)
                        }
                        Switch(
                            checked = vibrate,
                            onCheckedChange = { vibrate = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ElectricCoral
                            )
                        )
                    }
                }
            }

            if (existingAlarm != null) {
                OutlinedButton(
                    onClick = { showDeleteConfirmation = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCoral)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete Alarm")
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showDeleteConfirmation && existingAlarm != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("Delete this alarm?") },
            text = {
                Text("“${existingAlarm.label.ifBlank { "Alarm" }}” will be removed and its scheduled ring will be cancelled.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmation = false
                        onDelete(existingAlarm)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = ElectricCoral)
                ) { Text("Delete alarm") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text("Keep alarm")
                }
            }
        )
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (nameIndex != -1 && cursor.moveToFirst()) {
            return cursor.getString(nameIndex)
        }
    }
    return uri.lastPathSegment
}
