package com.mustwake.alarm.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustwake.alarm.data.MissionProgress
import com.mustwake.alarm.data.Difficulty
import com.mustwake.alarm.data.QuizBank
import com.mustwake.alarm.ui.theme.*

@Composable
fun MathMissionView(
    difficulty: Difficulty,
    totalProblems: Int,
    initialProgress: MissionProgress? = null,
    onProgressChanged: (MissionProgress) -> Unit = {},
    onAllSolved: () -> Unit
) {
    var currentIndex by remember { mutableIntStateOf(initialProgress?.takeIf { it.kind == "math" }?.index ?: 1) }
    var problem by remember {
        mutableStateOf(initialProgress?.takeIf { it.kind == "math" }?.let {
            com.mustwake.alarm.data.MathProblem(it.expression, it.answer)
        } ?: QuizBank.generateMathProblem(difficulty))
    }
    var userInput by remember { mutableStateOf(initialProgress?.input.orEmpty()) }
    var isWrong by remember { mutableStateOf(false) }

    LaunchedEffect(initialProgress, problem, currentIndex) {
        if (initialProgress == null) {
            onProgressChanged(MissionProgress("math", currentIndex, totalProblems, userInput, problem.expression, problem.answer))
        }
    }

    fun submitAnswer() {
        val parsed = userInput.toIntOrNull()
        if (parsed == problem.answer) {
            isWrong = false
            userInput = ""
            if (currentIndex >= totalProblems) {
                onAllSolved()
            } else {
                currentIndex++
                problem = QuizBank.generateMathProblem(difficulty)
                onProgressChanged(MissionProgress("math", currentIndex, totalProblems, "", problem.expression, problem.answer))
            }
        } else {
            isWrong = true
            userInput = ""
            onProgressChanged(MissionProgress("math", currentIndex, totalProblems, "", problem.expression, problem.answer))
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MATH • ${difficulty.name}",
                    color = WarmAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$currentIndex / $totalProblems",
                    color = MintSuccess,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = (currentIndex.toFloat() / totalProblems.coerceAtLeast(1)).coerceIn(0f, 1f),
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                color = MintSuccess,
                trackColor = SurfaceDark
            )
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Solve the equation to continue.",
                color = TextSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Equation Display
            Text(
                text = "${problem.expression} = ?",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Answer Box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isWrong) ElectricCoral.copy(alpha = 0.25f) else SurfaceDark),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        userInput.isNotEmpty() -> userInput
                        isWrong -> "Not quite — try again"
                        else -> "Your answer"
                    },
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        userInput.isNotEmpty() -> TextPrimary
                        isWrong -> ElectricCoral
                        else -> TextSecondary
                    }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Built-in Numeric Keypad
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("-", "0", "DEL")
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { key ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SurfaceDark)
                                    .clickable(role = Role.Button) {
                                        isWrong = false
                                        when (key) {
                                            "DEL" -> {
                                                if (userInput.isNotEmpty()) {
                                                    userInput = userInput.dropLast(1)
                                                }
                                            }
                                            "-" -> {
                                                if (userInput.isEmpty()) userInput = "-"
                                            }
                                            else -> {
                                                if (userInput.length < 7) userInput += key
                                            }
                                        }
                                        onProgressChanged(MissionProgress("math", currentIndex, totalProblems, userInput, problem.expression, problem.answer))
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (key == "DEL") {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = "Delete",
                                        tint = TextPrimary
                                    )
                                } else {
                                    Text(
                                        text = key,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { submitAnswer() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MintSuccess)
            ) {
                Text(
                    text = "SUBMIT ANSWER",
                    color = OledBlack,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        }
    }
}
