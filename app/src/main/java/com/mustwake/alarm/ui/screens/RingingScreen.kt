package com.mustwake.alarm.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustwake.alarm.data.AlarmEntity
import com.mustwake.alarm.data.Difficulty
import com.mustwake.alarm.data.MissionType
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
    var currentTime by remember { mutableStateOf(formatCurrentTime()) }

    LaunchedEffect(Unit) {
        while (true) {
            currentTime = formatCurrentTime()
            delay(1000L)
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

    val missionType = alarm?.missionType ?: MissionType.MATH
    val difficulty = alarm?.difficulty ?: Difficulty.MEDIUM
    val missionCount = alarm?.missionCount ?: 3
    val label = alarm?.label ?: "WAKE UP!"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Header: Volume Lock Status + Live Clock
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(ElectricCoral.copy(alpha = pulseAlpha * 0.35f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = ElectricCoral,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "VOLUME LOCKED • SPEAKER ACTIVE",
                    color = ElectricCoral,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.VolumeUp,
                    contentDescription = null,
                    tint = ElectricCoral,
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
                        onAllSolved = onAlarmDismissed
                    )
                }
                MissionType.QUIZ -> {
                    QuizMissionView(
                        totalQuestions = missionCount,
                        onAllSolved = onAlarmDismissed
                    )
                }
                MissionType.NONE -> {
                    Button(
                        onClick = onAlarmDismissed,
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
            text = if (missionType == MissionType.NONE) "" else "Solve all challenges to silence the alarm",
            color = TextSecondary,
            fontSize = 13.sp
        )
    }
}

private fun formatCurrentTime(): String {
    return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())
}
