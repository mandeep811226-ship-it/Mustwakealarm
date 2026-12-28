package com.mustwake.alarm.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustwake.alarm.data.MissionProgress
import com.mustwake.alarm.data.QuizBank
import com.mustwake.alarm.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun QuizMissionView(
    totalQuestions: Int,
    initialProgress: MissionProgress? = null,
    onProgressChanged: (MissionProgress) -> Unit = {},
    onAllSolved: () -> Unit
) {
    val questions = remember(totalQuestions, initialProgress) {
        initialProgress?.takeIf { it.kind == "quiz" && it.questions.isNotEmpty() }?.questions
            ?: QuizBank.getRandomQuestions(totalQuestions)
    }
    var currentIndex by remember { mutableIntStateOf(initialProgress?.takeIf { it.kind == "quiz" }?.index ?: 0) }
    var wrongOptionIndex by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    val currentQuestion = questions.getOrNull(currentIndex)

    LaunchedEffect(initialProgress, questions) {
        if (initialProgress == null) {
            onProgressChanged(MissionProgress("quiz", currentIndex, questions.size, questions = questions))
        }
    }

    if (currentQuestion == null) {
        LaunchedEffect(Unit) { onAllSolved() }
        return
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "QUIZ MISSION",
                    color = WarmAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "QUESTION ${currentIndex + 1} / ${questions.size}",
                    color = MintSuccess,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = ((currentIndex + 1).toFloat() / questions.size.coerceAtLeast(1)).coerceIn(0f, 1f),
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                color = MintSuccess,
                trackColor = SurfaceDark
            )
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Choose the correct answer to continue.",
                color = TextSecondary,
                fontSize = 13.sp
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = currentQuestion.question,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                lineHeight = 26.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                currentQuestion.options.forEachIndexed { index, optionText ->
                    val isWrong = wrongOptionIndex == index
                    val bgColor = if (isWrong) ElectricCoral.copy(alpha = 0.25f) else SurfaceDark
                    val textColor = if (isWrong) ElectricCoral else TextPrimary

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(bgColor)
                            .clickable(role = Role.Button) {
                                if (index == currentQuestion.correctIndex) {
                                    wrongOptionIndex = null
                                    if (currentIndex + 1 >= questions.size) {
                                        onAllSolved()
                                    } else {
                                        currentIndex++
                                        onProgressChanged(MissionProgress("quiz", currentIndex, questions.size, questions = questions))
                                    }
                                } else {
                                    wrongOptionIndex = index
                                    scope.launch {
                                        delay(700L)
                                        wrongOptionIndex = null
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val letter = ('A' + index)
                        Text(
                            text = "$letter.",
                            color = WarmAmber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = optionText,
                            color = textColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
