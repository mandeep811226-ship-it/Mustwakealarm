package com.mustwake.alarm.ui.screens

import android.content.Intent
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.AlarmDatabase
import com.mustwake.alarm.data.MissionProgress
import com.mustwake.alarm.data.Difficulty
import com.mustwake.alarm.data.MissionType
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.service.AlarmScheduler
import com.mustwake.alarm.service.WakeVerificationStore
import com.mustwake.alarm.ui.components.MathMissionView
import com.mustwake.alarm.ui.components.QuizMissionView
import com.mustwake.alarm.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class RingingStage {
    MAIN_MISSION,
    WAITING_BACKUP_DELAY,
    CONFIRM_AWAKE_PROMPT,
    BACKUP_MISSION,
    VICTORY_MOMENT,
    FINISHED
}

@Composable
fun RingingScreen(
    alarm: AlarmEntity?,
    isBackupMission: Boolean = false,
    occurrenceId: String? = null,
    initialMissionProgress: MissionProgress? = null,
    onAlarmDismissed: () -> Unit,
    onLeaveVerification: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val restoredMissionProgress = remember(occurrenceId, isBackupMission) {
        initialMissionProgress
    }

    var currentTime by remember { mutableStateOf(formatCurrentTime()) }
    var isAudioPausedForSolving by remember { mutableStateOf(false) }
    var idleSecondsLeft by remember { mutableIntStateOf(0) }

    val configuredBackupMinutes = alarm?.backupCheckMinutes ?: 5
    val configuredBackupCount = (alarm?.backupMissionCount ?: 10).coerceAtLeast(10)

    val alarmId = alarm?.id ?: AlarmRingingService.currentRingingAlarmId
    val restoredSession = remember(alarmId, isBackupMission) {
        if (isBackupMission) null else WakeVerificationStore.load(context, alarmId)
    }
    var stage by remember(alarmId, isBackupMission) {
        mutableStateOf(
            when {
                isBackupMission -> RingingStage.BACKUP_MISSION
                restoredSession?.stage == WakeVerificationStore.STAGE_WAITING -> RingingStage.WAITING_BACKUP_DELAY
                restoredSession?.stage == WakeVerificationStore.STAGE_CONFIRM -> RingingStage.CONFIRM_AWAKE_PROMPT
                restoredSession?.stage == WakeVerificationStore.STAGE_BACKUP -> RingingStage.BACKUP_MISSION
                else -> RingingStage.MAIN_MISSION
            }
        )
    }
    var victoryReturnStage by remember(alarmId, isBackupMission) {
        mutableStateOf(
            when {
                isBackupMission -> RingingStage.WAITING_BACKUP_DELAY
                restoredSession?.stage == WakeVerificationStore.STAGE_WAITING -> RingingStage.WAITING_BACKUP_DELAY
                restoredSession?.stage == WakeVerificationStore.STAGE_CONFIRM -> RingingStage.CONFIRM_AWAKE_PROMPT
                else -> RingingStage.WAITING_BACKUP_DELAY
            }
        )
    }
    val persistMissionProgress: (MissionProgress) -> Unit = { progress ->
        if (occurrenceId != null) {
            scope.launch {
                val occurrenceDao = AlarmDatabase.getDatabase(context).occurrenceDao()
                if (isBackupMission || stage == RingingStage.BACKUP_MISSION) {
                    occurrenceDao.saveBackupMissionProgress(occurrenceId, progress.encode(), System.currentTimeMillis())
                } else {
                    occurrenceDao.saveMissionProgress(occurrenceId, progress.encode(), System.currentTimeMillis())
                }
            }
        }
    }
    var phaseDeadlineAt by remember(alarmId, isBackupMission) {
        mutableLongStateOf(restoredSession?.deadlineAtMillis ?: 0L)
    }
    var missionCompletedAtMillis by remember(alarmId, isBackupMission) {
        mutableLongStateOf(restoredSession?.missionCompletedAtMillis ?: 0L)
    }
    var delaySecondsRemaining by remember {
        mutableIntStateOf(
            if (stage == RingingStage.WAITING_BACKUP_DELAY) {
                (((phaseDeadlineAt - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
            } else configuredBackupMinutes * 60
        )
    }
    var confirmSecondsRemaining by remember {
        mutableIntStateOf(
            if (stage == RingingStage.CONFIRM_AWAKE_PROMPT) {
                (((phaseDeadlineAt - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
            } else (alarm?.confirmationWindowSeconds ?: 45)
        )
    }

    val missionType = alarm?.missionType ?: MissionType.MATH
    val difficulty = alarm?.difficulty ?: Difficulty.MEDIUM
    val activeMissionCount = when (stage) {
        RingingStage.BACKUP_MISSION -> configuredBackupCount
        else -> alarm?.missionCount ?: 3
    }
    val label = alarm?.label ?: "WAKE UP!"

    fun pauseAudioForSolving() {
        val canPause = stage == RingingStage.MAIN_MISSION || stage == RingingStage.BACKUP_MISSION
        if (!canPause || missionType == MissionType.NONE) return
        idleSecondsLeft = 12
        if (!isAudioPausedForSolving) {
            isAudioPausedForSolving = true
            val intent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_PAUSE_FOR_SOLVING
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            context.startService(intent)
        }
    }

    fun resumeAudioImmediately() {
        val canResume = stage == RingingStage.MAIN_MISSION || stage == RingingStage.BACKUP_MISSION
        if (!canResume) return
        idleSecondsLeft = 0
        if (isAudioPausedForSolving) {
            isAudioPausedForSolving = false
            val intent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_RESUME_RINGING
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            context.startService(intent)
        }
    }

    fun onMissionCleared() {
        isAudioPausedForSolving = false
        idleSecondsLeft = 0
        if (stage == RingingStage.MAIN_MISSION && configuredBackupMinutes > 0 && missionType != MissionType.NONE) {
            // Stop main ringing and begin the configured post-wake verification loop.
            val stopIntent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_STOP_ALARM
                putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            }
            context.startService(stopIntent)
            delaySecondsRemaining = configuredBackupMinutes * 60
            phaseDeadlineAt = System.currentTimeMillis() + configuredBackupMinutes * 60_000L
            val missionCompletedAt = System.currentTimeMillis()
            missionCompletedAtMillis = missionCompletedAt
            WakeVerificationStore.save(
                context, alarmId, WakeVerificationStore.STAGE_WAITING, phaseDeadlineAt,
                mode = alarm?.verificationMode ?: "PERSISTENT",
                maxRounds = alarm?.verificationMaxRounds ?: 4,
                intervalMinutes = alarm?.verificationIntervalMinutes ?: 5,
                confirmationWindowSeconds = alarm?.confirmationWindowSeconds ?: 45,
                missionCompletedAtMillis = missionCompletedAt
            )
            victoryReturnStage = RingingStage.WAITING_BACKUP_DELAY
            stage = RingingStage.VICTORY_MOMENT
        } else if (stage == RingingStage.BACKUP_MISSION) {
            // Each backup round is a fresh mission instance. Clear the durable snapshot
            // before scheduling the next round so old answers cannot complete it.
            scope.launch {
                if (occurrenceId != null) {
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        AlarmDatabase.getDatabase(context).occurrenceDao()
                            .clearBackupMissionProgress(occurrenceId, System.currentTimeMillis())
                    }
                }
                val stopIntent = Intent(context, AlarmRingingService::class.java).apply {
                    action = AlarmRingingService.ACTION_STOP_ALARM
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                }
                context.startService(stopIntent)
                // A backup mission is not proof of wakefulness; only I'M AWAKE ends Persistent verification.
                val continues = WakeVerificationStore.completeBackupRound(context, alarmId)
                if (continues) {
                    val session = WakeVerificationStore.load(context, alarmId)
                    phaseDeadlineAt = session?.deadlineAtMillis ?: 0L
                    missionCompletedAtMillis = session?.missionCompletedAtMillis ?: System.currentTimeMillis()
                    delaySecondsRemaining = (((phaseDeadlineAt - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
                    victoryReturnStage = RingingStage.WAITING_BACKUP_DELAY
                    stage = RingingStage.VICTORY_MOMENT
                } else {
                    victoryReturnStage = RingingStage.FINISHED
                    stage = RingingStage.VICTORY_MOMENT
                }
            }
        } else {
            WakeVerificationStore.clear(context, alarmId)
            victoryReturnStage = RingingStage.FINISHED
            stage = RingingStage.VICTORY_MOMENT
        }
    }

    // If user tries to close, minimize, or switch away during an active mission, blast audio again
    DisposableEffect(lifecycleOwner, stage) {
        val observer = LifecycleEventObserver { _, event ->
            if ((event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) &&
                (stage == RingingStage.MAIN_MISSION || stage == RingingStage.BACKUP_MISSION)
            ) {
                resumeAudioImmediately()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Live clock ticker
    LaunchedEffect(Unit) {
        while (true) {
            currentTime = formatCurrentTime()
            delay(1000L)
        }
    }

    // 12-second anti-sleep timer while audio is paused during a mission
    LaunchedEffect(isAudioPausedForSolving, idleSecondsLeft, stage) {
        if (isAudioPausedForSolving && (stage == RingingStage.MAIN_MISSION || stage == RingingStage.BACKUP_MISSION)) {
            if (idleSecondsLeft > 0) {
                delay(1000L)
                idleSecondsLeft -= 1
            } else {
                resumeAudioImmediately()
            }
        }
    }

    // Short achievement moment after each completed mission, then return to the
    // already-persisted verification deadline. The countdown is not reset by this UI.
    LaunchedEffect(stage) {
        if (stage == RingingStage.VICTORY_MOMENT) {
            delay(2600L)
            stage = victoryReturnStage
            if (victoryReturnStage == RingingStage.FINISHED) onAlarmDismissed()
        }
    }

    // Post-wake-up delay countdown (3, 5, or 10 minutes)
    LaunchedEffect(stage) {
        if (stage == RingingStage.WAITING_BACKUP_DELAY) {
            while (true) {
                delaySecondsRemaining = (((phaseDeadlineAt - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
                if (delaySecondsRemaining <= 0) break
                delay(1000L)
            }
            val next = WakeVerificationStore.advanceIfDue(context, alarmId)
                ?: WakeVerificationStore.load(context, alarmId)
            if (next?.stage == WakeVerificationStore.STAGE_CONFIRM) {
                phaseDeadlineAt = next.deadlineAtMillis
                confirmSecondsRemaining = (((phaseDeadlineAt - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
                stage = RingingStage.CONFIRM_AWAKE_PROMPT
            } else if (next?.stage == WakeVerificationStore.STAGE_BACKUP) {
                stage = RingingStage.BACKUP_MISSION
            }
        }
    }

    // 45-second window to tap "I'M AWAKE" before triggering the 10+ question backup alarm
    LaunchedEffect(stage) {
        if (stage == RingingStage.CONFIRM_AWAKE_PROMPT) {
            while (true) {
                confirmSecondsRemaining = (((phaseDeadlineAt - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
                if (confirmSecondsRemaining <= 0) break
                delay(1000L)
            }
            // The exact AlarmManager service PendingIntent is the sole owner
            // of this transition. The Activity only observes its persisted result.
            while (true) {
                val currentSession = WakeVerificationStore.load(context, alarmId)
                // The user may explicitly confirm I'M AWAKE from a notification
                // or another Activity instance while this observer is suspended.
                // A cleared session is terminal; never poll forever for BACKUP.
                if (currentSession == null) break
                if (currentSession.stage == WakeVerificationStore.STAGE_BACKUP) {
                    stage = RingingStage.BACKUP_MISSION
                    break
                }
                delay(250L)
            }
        }
    }

    // Animated, non-blocking reinforcement after a mission is completed.
    if (stage == RingingStage.VICTORY_MOMENT) {
        val celebration = rememberInfiniteTransition(label = "mission-victory")
        val glow by celebration.animateFloat(
            initialValue = 0.78f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "victory-glow"
        )
        Column(
            modifier = Modifier.fillMaxSize().background(OledBlack).padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size((104 * glow).dp).clip(RoundedCornerShape(32.dp))
                    .background(MintSuccess.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Mission completed",
                    tint = MintSuccess,
                    modifier = Modifier.size(68.dp)
                )
            }
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = if (victoryReturnStage == RingingStage.WAITING_BACKUP_DELAY && isBackupMission) "ROUND COMPLETE" else "MISSION COMPLETE",
                color = WarmAmber,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "YOU SHOWED UP.",
                color = TextPrimary,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "You kept a promise to yourself. Keep moving — your morning is only getting started.",
                color = TextSecondary,
                fontSize = 16.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "NEXT CHECK IS STILL SCHEDULED",
                color = MintSuccess,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        return
    }

    // Waiting for Post-Wake-Up Check screen
    if (stage == RingingStage.WAITING_BACKUP_DELAY) {
        val mins = delaySecondsRemaining / 60
        val secs = delaySecondsRemaining % 60
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(OledBlack)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MintSuccess,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Main Mission Cleared!",
                color = TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "NEXT CHECK IN",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = String.format(Locale.ROOT, "%02d:%02d", mins, secs),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Post-wake confirmation",
                        color = WarmAmber,
                        fontSize = 13.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Stay out of bed and keep moving. If you miss the check-in, a backup mission with $configuredBackupCount questions will start.",
                color = TextSecondary,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = "At zero, MustWake asks you to confirm that you are awake. You have ${alarm?.confirmationWindowSeconds ?: 45} seconds to respond. Otherwise, the backup mission starts automatically.",
                color = TextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedButton(
                onClick = onLeaveVerification,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = "RETURN TO ALARMS",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Your scheduled check stays active when you leave this screen. You can return from the notification.",
                color = TextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    // Confirmation Prompt ("I'M AWAKE")
    if (stage == RingingStage.CONFIRM_AWAKE_PROMPT) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(OledBlack)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = null,
                tint = WarmAmber,
                modifier = Modifier.size(68.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "POST-WAKE-UP CHECK",
                color = WarmAmber,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Are You Still Awake?",
                color = TextPrimary,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Tap below within ${confirmSecondsRemaining}s or the $configuredBackupCount-question backup alarm will start.",
                color = TextSecondary,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = {
                    WakeVerificationStore.clear(context, alarmId)
                    stage = RingingStage.FINISHED
                    onAlarmDismissed()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MintSuccess)
            ) {
                Text(
                    text = "I'M AWAKE • ALL GOOD",
                    color = OledBlack,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .pointerInput(missionType, stage) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            pauseAudioForSolving()
                        }
                    }
                }
            }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val statusBg = if (isAudioPausedForSolving) {
                WarmAmber.copy(alpha = 0.22f)
            } else {
                ElectricCoral.copy(alpha = pulseAlpha * 0.35f)
            }
            val statusColor = if (isAudioPausedForSolving) WarmAmber else ElectricCoral

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(statusBg)
                    .clickable(enabled = missionType != MissionType.NONE) {
                        if (!isAudioPausedForSolving) pauseAudioForSolving()
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isAudioPausedForSolving) Icons.Default.VolumeOff else Icons.Default.Lock,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isAudioPausedForSolving) {
                        "SOLVING PAUSE • RESUMES IN ${idleSecondsLeft}s"
                    } else if (stage == RingingStage.BACKUP_MISSION) {
                        "BACKUP MISSION ($activeMissionCount) • VOLUME LOCKED"
                    } else if (missionType != MissionType.NONE) {
                        "TAP MISSION TO PAUSE SOUND"
                    } else {
                        "VOLUME LOCKED • SPEAKER ACTIVE"
                    },
                    color = statusColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (isAudioPausedForSolving) Icons.Default.Lock else Icons.Default.VolumeUp,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = currentTime,
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Text(
                text = if (stage == RingingStage.BACKUP_MISSION) "$label (Backup)" else label,
                fontSize = 17.sp,
                color = WarmAmber,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            key(stage) {
                when (missionType) {
                    MissionType.MATH -> {
                        MathMissionView(
                            difficulty = difficulty,
                            totalProblems = activeMissionCount,
                            initialProgress = if (isBackupMission || stage == RingingStage.MAIN_MISSION) restoredMissionProgress else null,
                            onProgressChanged = persistMissionProgress,
                            onAllSolved = { onMissionCleared() }
                        )
                    }
                    MissionType.QUIZ -> {
                        QuizMissionView(
                            totalQuestions = activeMissionCount,
                            initialProgress = if (isBackupMission || stage == RingingStage.MAIN_MISSION) restoredMissionProgress else null,
                            onProgressChanged = persistMissionProgress,
                            onAllSolved = { onMissionCleared() }
                        )
                    }
                    MissionType.NONE -> {
                        Button(
                            onClick = { onMissionCleared() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCoral)
                        ) {
                            Text(
                                text = "STOP ALARM",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = if (missionType == MissionType.NONE) "" else "Closing or idling re-triggers the alarm automatically",
            color = TextSecondary,
            fontSize = 13.sp
        )
    }
}

private fun formatCurrentTime(): String {
    return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
}

private fun formatTimeAt(timestampMillis: Long): String {
    return SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(timestampMillis))
}
