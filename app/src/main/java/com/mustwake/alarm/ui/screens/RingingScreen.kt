package com.mustwake.alarm.ui.screens

import android.content.Intent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.Difficulty
import com.mustwake.alarm.data.MissionType
import com.mustwake.alarm.service.AlarmRingingService
import com.mustwake.alarm.ui.components.MathMissionView
import com.mustwake.alarm.ui.components.QuizMissionView
import com.mustwake.alarm.ui.theme.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RingingScreen(
    alarm: AlarmEntity?,
    onAlarmDismissed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var currentTime by remember { mutableStateOf(formatCurrentTime()) }
    var isAudioPausedForSolving by remember { mutableStateOf(false) }
    var idleSecondsLeft by remember { mutableIntStateOf(0) }
    var isDismissed by remember { mutableStateOf(false) }

    val missionType = alarm?.missionType ?: MissionType.MATH
    val difficulty = alarm?.difficulty ?: Difficulty.MEDIUM
    val missionCount = alarm?.missionCount ?: 3
    val label = alarm?.label ?: "WAKE UP!"

    fun pauseAudioForSolving() {
        if (isDismissed || missionType == MissionType.NONE) return
        idleSecondsLeft = 12
        if (!isAudioPausedForSolving) {
            isAudioPausedForSolving = true
            val intent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_PAUSE_FOR_SOLVING
            }
            context.startService(intent)
        }
    }

    fun resumeAudioImmediately() {
        if (isDismissed) return
        idleSecondsLeft = 0
        if (isAudioPausedForSolving) {
            isAudioPausedForSolving = false
            val intent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_RESUME_RINGING
            }
            context.startService(intent)
        }
    }

    // If user tries to close, minimize, or switch away from the mission window, blast audio again!
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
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

    // 12-second anti-sleep countdown while audio is paused for solving
    LaunchedEffect(isAudioPausedForSolving, idleSecondsLeft) {
        if (isAudioPausedForSolving && !isDismissed) {
            if (idleSecondsLeft > 0) {
                delay(1000L)
                idleSecondsLeft -= 1
            } else {
                resumeAudioImmediately()
            }
        }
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
            .pointerInput(missionType) {
                // Any touch on the mission screen pauses audio & resets the 12-second solve timer
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) {
                            pauseAudioForSolving()
                        }
                    }
                }
            }
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Header: Audio Status Pill + Live Clock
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
                    } else if (missionType != MissionType.NONE) {
                        "TAP MISSION TO PAUSE SOUND"
                    } else {
                        "VOLUME LOCKED • SPEAKER ACTIVE"
                    },
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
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
                fontSize = 54.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Text(
                text = label,
                fontSize = 18.sp,
                color = WarmAmber,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Center: Wake-Up Mission Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            when (missionType) {
                MissionType.MATH -> {
                    MathMissionView(
                        difficulty = difficulty,
                        totalProblems = missionCount,
                        onAllSolved = {
                            isDismissed = true
                            onAlarmDismissed()
                        }
                    )
                }
                MissionType.QUIZ -> {
                    QuizMissionView(
                        totalQuestions = missionCount,
                        onAllSolved = {
                            isDismissed = true
                            onAlarmDismissed()
                        }
                    )
                }
                MissionType.NONE -> {
                    Button(
                        onClick = {
                            isDismissed = true
                            onAlarmDismissed()
                        },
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

        // Bottom Footer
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
