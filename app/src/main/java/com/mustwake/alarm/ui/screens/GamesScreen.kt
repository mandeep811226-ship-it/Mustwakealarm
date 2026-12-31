package com.mustwake.alarm.ui.screens

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mustwake.alarm.ui.theme.MustWakePalette
import kotlinx.coroutines.delay
import kotlin.math.sqrt
import kotlin.random.Random

private enum class GameMode { MATH, MEMORY, SEQUENCE, REACTION, STROOP, CHIMP }
private enum class GameDifficulty(
    val label: String,
    val startSequenceLength: Int,
    val mistakeLimit: Int,
    val memoryPairs: Int,
    val memoryColumns: Int
) {
    EASY("Easy", 3, 3, 6, 4),
    AVERAGE("Average", 4, 2, 8, 4),
    HARD("Hard", 5, 1, 10, 5),
    EXTREME("Extreme", 7, 1, 12, 6);

    val mathDurationSeconds: Int get() = when (this) {
        EASY -> 75
        AVERAGE -> 60
        HARD -> 50
        EXTREME -> 40
    }
    val chimpRows: Int get() = when (this) {
        EASY -> 4
        AVERAGE, HARD, EXTREME -> 5
    }
    val chimpColumns: Int get() = when (this) {
        EASY -> 4
        AVERAGE -> 5
        HARD, EXTREME -> 6
    }
    val chimpStartNumbers: Int get() = when (this) {
        EASY -> 4
        AVERAGE -> 5
        HARD -> 7
        EXTREME -> 9
    }
    val chimpStrikes: Int get() = when (this) {
        EASY, AVERAGE -> 3
        HARD -> 2
        EXTREME -> 1
    }
    val chimpMaximumNumbers: Int get() = when (this) {
        EASY -> 12
        AVERAGE -> 15
        HARD -> 20
        EXTREME -> 24
    }
    val reactionRounds: Int get() = when (this) {
        EASY -> 8
        AVERAGE -> 10
        HARD -> 12
        EXTREME -> 15
    }
    val reactionFalseStarts: Int get() = when (this) {
        EASY, AVERAGE -> 3
        HARD -> 2
        EXTREME -> 1
    }
    val reactionMinDelayMs: Long get() = when (this) {
        EASY -> 1600L
        AVERAGE -> 1300L
        HARD -> 900L
        EXTREME -> 650L
    }
    val reactionMaxDelayMs: Long get() = when (this) {
        EASY -> 3000L
        AVERAGE -> 2700L
        HARD -> 2200L
        EXTREME -> 1800L
    }
    val stroopRounds: Int get() = when (this) {
        EASY -> 12
        AVERAGE -> 20
        HARD -> 30
        EXTREME -> 40
    }
    val stroopMistakes: Int get() = when (this) {
        EASY, AVERAGE -> 4
        HARD -> 3
        EXTREME -> 2
    }
    val stroopIncongruentPercent: Int get() = when (this) {
        EASY -> 45
        AVERAGE -> 60
        HARD -> 70
        EXTREME -> 78
    }
}

private fun memoryBestKey(difficulty: GameDifficulty) =
    "memory_best_${difficulty.name.lowercase()}_seconds"

private fun mathBestKey(difficulty: GameDifficulty) =
    "math_best_${difficulty.name.lowercase()}"

private fun sequenceBestKey(difficulty: GameDifficulty) =
    "sequence_best_${difficulty.name.lowercase()}"
private data class MathQuestion(val prompt: String, val answer: Int, val choices: List<Int>)
private data class MemoryTile(val pairId: Int, val face: String)

private fun reactionBestKey(difficulty: GameDifficulty) = "reaction_best_${difficulty.name.lowercase()}_ms"
private fun stroopBestKey(difficulty: GameDifficulty) = "stroop_best_${difficulty.name.lowercase()}_accuracy"
private fun chimpBestKey(difficulty: GameDifficulty) = "chimp_best_${difficulty.name.lowercase()}_numbers"

private fun readReactionBest(prefs: android.content.SharedPreferences, difficulty: GameDifficulty): String {
    val value = prefs.getInt(reactionBestKey(difficulty), 0)
    return if (value > 0) "${value} ms" else "Not set"
}
private fun readStroopBest(prefs: android.content.SharedPreferences, difficulty: GameDifficulty): String {
    val value = prefs.getInt(stroopBestKey(difficulty), 0)
    return if (value > 0) "$value%" else "Not set"
}
private fun readChimpBest(prefs: android.content.SharedPreferences, difficulty: GameDifficulty): String {
    val value = prefs.getInt(chimpBestKey(difficulty), 0)
    return if (value > 0) "$value numbers" else "Not set"
}

@Composable
fun GamesScreen() {
    var selectedGame by rememberSaveable { mutableStateOf<GameMode?>(null) }
    var difficultyName by rememberSaveable { mutableStateOf(GameDifficulty.EASY.name) }
    val difficulty = GameDifficulty.valueOf(difficultyName)
    BackHandler(enabled = selectedGame != null) { selectedGame = null }

    when (selectedGame) {
        GameMode.MATH -> MathSprintScreen(difficulty = difficulty, onBack = { selectedGame = null })
        GameMode.MEMORY -> MemoryMatchScreen(difficulty = difficulty, onBack = { selectedGame = null })
        GameMode.SEQUENCE -> SequenceRecallScreen(difficulty = difficulty, onBack = { selectedGame = null })
        GameMode.REACTION -> ReactionRushScreen(difficulty = difficulty, onBack = { selectedGame = null })
        GameMode.STROOP -> StroopSwitchScreen(difficulty = difficulty, onBack = { selectedGame = null })
        GameMode.CHIMP -> ChimpGridScreen(difficulty = difficulty, onBack = { selectedGame = null })
        null -> GamesHubScreen(
            selectedDifficulty = difficulty,
            onDifficultySelected = { difficultyName = it.name },
            onSelectGame = { selectedGame = it }
        )
    }
}

@Composable
private fun GamesHubScreen(
    selectedDifficulty: GameDifficulty,
    onDifficultySelected: (GameDifficulty) -> Unit,
    onSelectGame: (GameMode) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    val mathBest = prefs.getInt(mathBestKey(selectedDifficulty), 0)
    val memoryBest = prefs.getInt(
        memoryBestKey(selectedDifficulty),
        if (selectedDifficulty == GameDifficulty.AVERAGE) prefs.getInt("memory_best_seconds", 0) else 0
    )
    val sequenceBest = prefs.getInt(sequenceBestKey(selectedDifficulty), 0)

    Scaffold(containerColor = MustWakePalette.Ivory) { insets ->
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Play & refresh", style = MaterialTheme.typography.headlineSmall, color = MustWakePalette.Cocoa)
                    Text("A little challenge for your mind. No alarms, no missions, no pressure.", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                Card(
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.DeepTerracotta)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.13f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.SportsEsports, null, tint = MustWakePalette.SoftGold, modifier = Modifier.size(29.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("FREE PLAY", color = MustWakePalette.SoftGold, style = MaterialTheme.typography.labelMedium)
                            Text("Train your focus, one round at a time.", color = Color.White, style = MaterialTheme.typography.titleLarge)
                            Text("Your scores stay on this device.", color = Color.White.copy(alpha = 0.76f), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        "CHOOSE YOUR LEVEL",
                        color = MustWakePalette.MutedCocoa,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    DifficultySelector(
                        selected = selectedDifficulty,
                        onSelected = onDifficultySelected
                    )
                    Text(
                        when (selectedDifficulty) {
                            GameDifficulty.EASY -> "A relaxed warm-up to get started."
                            GameDifficulty.AVERAGE -> "A balanced challenge for daily practice."
                            GameDifficulty.HARD -> "A sharper test of speed and memory."
                            GameDifficulty.EXTREME -> "Maximum challenge: tighter limits, harder patterns and faster decisions."
                        },
                        color = MustWakePalette.MutedCocoa,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            item {
                GameChoiceCard(
                    title = "Math Sprint",
                    subtitle = "Solve quick calculations in a 60-second round.",
                    detail = when (selectedDifficulty) {
                        GameDifficulty.EASY -> "Addition · subtraction · small numbers"
                        GameDifficulty.AVERAGE -> "Add · subtract · multiply"
                        GameDifficulty.HARD -> "All operations · larger numbers"
                        GameDifficulty.EXTREME -> "Multi-step calculations · large numbers"
                    },
                    best = "${selectedDifficulty.label} best: $mathBest",
                    icon = { Icon(Icons.Default.Calculate, null, tint = MustWakePalette.Terracotta, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.SoftRose,
                    onClick = { onSelectGame(GameMode.MATH) }
                )
            }
            item {
                GameChoiceCard(
                    title = "Memory Match",
                    subtitle = "Flip cards and match every hidden pair.",
                    detail = "${selectedDifficulty.memoryPairs} pairs · Move counter · Timed",
                    best = if (memoryBest > 0) "${selectedDifficulty.label} best: ${formatGameTime(memoryBest)}" else "${selectedDifficulty.label} best: Not set",
                    icon = { Icon(Icons.Default.GridView, null, tint = MustWakePalette.Olive, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.PaleOlive,
                    onClick = { onSelectGame(GameMode.MEMORY) }
                )
            }
            item {
                GameChoiceCard(
                    title = "Sequence Recall",
                    subtitle = "Memorise the number pattern, then repeat it without looking.",
                    detail = "Starts with ${selectedDifficulty.startSequenceLength} numbers · ${selectedDifficulty.mistakeLimit} mistake(s) allowed",
                    best = "${selectedDifficulty.label} best level: $sequenceBest",
                    icon = { Icon(Icons.Default.Psychology, null, tint = MustWakePalette.Gold, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.SoftGold,
                    onClick = { onSelectGame(GameMode.SEQUENCE) }
                )
            }
            item {
                GameChoiceCard(
                    title = "Reaction Rush",
                    subtitle = "Tap as soon as the signal appears. Avoid false starts.",
                    detail = "${selectedDifficulty.reactionRounds} signals · ${selectedDifficulty.reactionFalseStarts} false start(s) allowed",
                    best = "Best average: ${readReactionBest(prefs, selectedDifficulty)}",
                    icon = { Icon(Icons.Default.Timer, null, tint = MustWakePalette.Terracotta, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.SoftRose,
                    onClick = { onSelectGame(GameMode.REACTION) }
                )
            }
            item {
                GameChoiceCard(
                    title = "Stroop Switch",
                    subtitle = "Ignore the word when asked for ink colour. Extreme adds rule switching.",
                    detail = "${selectedDifficulty.stroopRounds} trials · ${selectedDifficulty.stroopMistakes} mistakes allowed",
                    best = "Best accuracy: ${readStroopBest(prefs, selectedDifficulty)}",
                    icon = { Icon(Icons.Default.Visibility, null, tint = MustWakePalette.Gold, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.SoftGold,
                    onClick = { onSelectGame(GameMode.STROOP) }
                )
            }
            item {
                GameChoiceCard(
                    title = "Chimp Grid",
                    subtitle = "Remember numbered positions, then tap them in order after labels vanish.",
                    detail = "${selectedDifficulty.chimpStartNumbers} starting numbers · ${selectedDifficulty.chimpStrikes} strike(s) · ${selectedDifficulty.chimpColumns}×${selectedDifficulty.chimpRows} grid",
                    best = "Best set: ${readChimpBest(prefs, selectedDifficulty)}",
                    icon = { Icon(Icons.Default.GridView, null, tint = MustWakePalette.Olive, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.PaleOlive,
                    onClick = { onSelectGame(GameMode.CHIMP) }
                )
            }
            item {
                Text(
                    "These are standalone mini-games. They never change your alarms, wake missions or spiritual-practice progress.",
                    color = MustWakePalette.MutedCocoa,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun DifficultySelector(
    selected: GameDifficulty,
    onSelected: (GameDifficulty) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        GameDifficulty.values().forEach { difficulty ->
            val active = selected == difficulty
            Card(
                modifier = Modifier.weight(1f).height(48.dp)
                    .clickable(role = Role.Button) { onSelected(difficulty) },
                shape = RoundedCornerShape(15.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (active) MustWakePalette.SoftRose else MustWakePalette.CardCream
                ),
                border = BorderStroke(
                    if (active) 2.dp else 1.dp,
                    if (active) MustWakePalette.Terracotta else MustWakePalette.Border
                )
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        difficulty.label,
                        color = if (active) MustWakePalette.DeepTerracotta else MustWakePalette.MutedCocoa,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun GameChoiceCard(
    title: String,
    subtitle: String,
    detail: String,
    best: String,
    icon: @Composable () -> Unit,
    tint: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(23.dp),
        colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
        border = BorderStroke(1.dp, MustWakePalette.Border)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(17.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(tint), contentAlignment = Alignment.Center) { icon() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = MustWakePalette.Cocoa, style = MaterialTheme.typography.titleLarge)
                Text(subtitle, color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodySmall)
                Text(detail, color = MustWakePalette.Terracotta, style = MaterialTheme.typography.labelSmall)
                Text(best, color = MustWakePalette.Olive, style = MaterialTheme.typography.labelMedium)
            }
            Icon(Icons.Default.ArrowForward, contentDescription = null, tint = MustWakePalette.MutedCocoa, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun GamePageHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Back to games", tint = MustWakePalette.Cocoa)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MustWakePalette.Cocoa)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
        }
    }
}

@Composable
private fun GameMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(17.dp),
        colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas)
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = MustWakePalette.DeepTerracotta, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MustWakePalette.MutedCocoa, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun MathSprintScreen(difficulty: GameDifficulty, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    var best by remember(difficulty) { mutableIntStateOf(prefs.getInt(mathBestKey(difficulty), 0)) }
    var question by remember(difficulty) { mutableStateOf(createMathQuestion(difficulty)) }
    var running by remember { mutableStateOf(false) }
    var secondsLeft by remember(difficulty) { mutableIntStateOf(difficulty.mathDurationSeconds) }
    var score by remember { mutableIntStateOf(0) }
    var streak by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf("Choose a level and start when ready.") }

    LaunchedEffect(running) {
        while (running && secondsLeft > 0) {
            delay(1_000L)
            secondsLeft = (secondsLeft - 1).coerceAtLeast(0)
            if (secondsLeft == 0) {
                running = false
                if (score > best) {
                    best = score
                    prefs.edit().putInt(mathBestKey(difficulty), best).apply()
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {
        GamePageHeader("Math Sprint", "${difficulty.mathDurationSeconds}-second calculation challenge", onBack)
        Surface(
            color = MustWakePalette.SoftRose,
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, MustWakePalette.Border)
        ) {
            Text(
                "${difficulty.label.uppercase()} MODE",
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                color = MustWakePalette.DeepTerracotta,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            GameMetric("TIME", "$secondsLeft s", Modifier.weight(1f))
            GameMetric("SCORE", "$score", Modifier.weight(1f))
            GameMetric("BEST", "$best", Modifier.weight(1f))
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MustWakePalette.DeepTerracotta)
        ) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Text(if (running) "SOLVE THIS" else if (secondsLeft == 0) "ROUND COMPLETE" else "READY TO PLAY", color = MustWakePalette.SoftGold, style = MaterialTheme.typography.labelMedium)
                Text(question.prompt, color = Color.White, style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
                Text(feedback, color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        }
        for (row in question.choices.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { choice ->
                    Button(
                        onClick = {
                            if (running) {
                                if (choice == question.answer) {
                                    score += 10
                                    streak += 1
                                    feedback = if (streak > 1) "Correct · $streak in a row" else "Correct!"
                                } else {
                                    streak = 0
                                    feedback = "Not quite. Keep going."
                                }
                                question = createMathQuestion(difficulty)
                            }
                        },
                        enabled = running,
                        modifier = Modifier.weight(1f).height(58.dp),
                        shape = RoundedCornerShape(17.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MustWakePalette.SoftRose,
                            contentColor = MustWakePalette.DeepTerracotta,
                            disabledContainerColor = MustWakePalette.WarmCanvas,
                            disabledContentColor = MustWakePalette.MutedCocoa
                        )
                    ) { Text(choice.toString(), style = MaterialTheme.typography.titleLarge) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (!running) {
            Button(
                onClick = {
                    score = 0
                    streak = 0
                    secondsLeft = difficulty.mathDurationSeconds
                    question = createMathQuestion(difficulty)
                    feedback = "Go! Solve as many as you can."
                    running = true
                },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(17.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MustWakePalette.Terracotta)
            ) {
                Icon(if (secondsLeft == 0) Icons.Default.Refresh else Icons.Default.Timer, null)
                Spacer(Modifier.width(8.dp))
                Text(if (secondsLeft == 0) "Play again" else "Start 60-second round")
            }
        }
        Text("Scoring: +10 for each correct answer. Wrong answers do not reduce your score.", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
    }
}

private fun createMathQuestion(difficulty: GameDifficulty): MathQuestion {
    if (difficulty == GameDifficulty.EXTREME) {
        val a = Random.nextInt(18, 86)
        val b = Random.nextInt(2, 9)
        val c = Random.nextInt(12, 91)
        val (prompt, answer) = when (Random.nextInt(3)) {
            0 -> "$a × $b + $c" to (a * b + c)
            1 -> "${a * b} ÷ $b + $c" to (a + c)
            else -> "$a × $b − $c" to (a * b - c).coerceAtLeast(0)
        }
        val choices = buildSet {
            add(answer)
            while (size < 4) {
                val offset = Random.nextInt(-24, 25)
                add((answer + if (offset == 0) 13 else offset).coerceAtLeast(0))
            }
        }.toList().shuffled()
        return MathQuestion(prompt, answer, choices)
    }
    val operators = when (difficulty) {
        GameDifficulty.EASY -> listOf("+", "-")
        GameDifficulty.AVERAGE -> listOf("+", "-", "×")
        GameDifficulty.HARD, GameDifficulty.EXTREME -> listOf("+", "-", "×", "÷")
    }
    val operator = operators.random()
    val range = when (difficulty) {
        GameDifficulty.EASY -> 2..15
        GameDifficulty.AVERAGE -> 3..40
        GameDifficulty.HARD -> 10..100
        GameDifficulty.EXTREME -> 20..180
    }
    val (prompt, answer) = when (operator) {
        "+" -> {
            val a = Random.nextInt(range.first, range.last + 1)
            val b = Random.nextInt(range.first, range.last + 1)
            "$a + $b" to (a + b)
        }
        "-" -> {
            val a = Random.nextInt(range.first, range.last + 1)
            val b = Random.nextInt(range.first, range.last + 1)
            "${maxOf(a, b)} − ${minOf(a, b)}" to kotlin.math.abs(a - b)
        }
        "×" -> {
            val upper = when (difficulty) { GameDifficulty.EASY -> 10; GameDifficulty.AVERAGE -> 15; GameDifficulty.HARD -> 25; GameDifficulty.EXTREME -> 35 }
            val a = Random.nextInt(2, upper + 1)
            val b = Random.nextInt(2, upper + 1)
            "$a × $b" to (a * b)
        }
        else -> {
            val divisor = Random.nextInt(2, 13)
            val quotient = Random.nextInt(2, 13)
            "${divisor * quotient} ÷ $divisor" to quotient
        }
    }
    val choices = buildSet {
        add(answer)
        while (size < 4) {
            val offset = Random.nextInt(-12, 13)
            val candidate = (answer + if (offset == 0) 7 else offset).coerceAtLeast(0)
            add(candidate)
        }
    }.toList().shuffled()
    return MathQuestion(prompt, answer, choices)
}

@Composable
private fun MemoryMatchScreen(difficulty: GameDifficulty, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    val pairCount = difficulty.memoryPairs
    val gridColumns = difficulty.memoryColumns
    val rowCount = (pairCount * 2 + gridColumns - 1) / gridColumns
    var bestSeconds by remember(difficulty) {
        mutableIntStateOf(
            prefs.getInt(
                memoryBestKey(difficulty),
                if (difficulty == GameDifficulty.AVERAGE) prefs.getInt("memory_best_seconds", 0) else 0
            )
        )
    }
    var tiles by remember(difficulty) { mutableStateOf(createMemoryDeck(pairCount)) }
    var revealed by remember { mutableStateOf(emptyList<Int>()) }
    var matched by remember { mutableStateOf(emptySet<Int>()) }
    var moves by remember { mutableIntStateOf(0) }
    var elapsed by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var complete by remember { mutableStateOf(false) }

    LaunchedEffect(started, complete) {
        while (started && !complete) {
            delay(1_000L)
            elapsed += 1
        }
    }
    LaunchedEffect(revealed) {
        if (revealed.size == 2) {
            val first = tiles[revealed[0]]
            val second = tiles[revealed[1]]
            if (first.pairId == second.pairId) {
                matched = matched + first.pairId
                revealed = emptyList()
            } else {
                delay(750L)
                revealed = emptyList()
            }
        }
    }
    LaunchedEffect(matched.size) {
        if (matched.size == pairCount && !complete) {
            complete = true
            started = false
            if (bestSeconds == 0 || elapsed < bestSeconds) {
                bestSeconds = elapsed
                prefs.edit().putInt(memoryBestKey(difficulty), bestSeconds).apply()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GamePageHeader(
            "Memory Match",
            "${difficulty.label} · Find ${pairCount} matching pairs",
            onBack
        )
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            GameMetric("TIME", formatGameTime(elapsed), Modifier.weight(1f))
            GameMetric("MOVES", "$moves", Modifier.weight(1f))
            GameMetric("PAIRS", "${matched.size}/$pairCount", Modifier.weight(1f))
        }
        if (!started && !complete && moves == 0) {
            Text("Tap two cards to reveal them. Remember where each symbol appears.", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodyMedium)
        }
        for (rowIndex in 0 until rowCount) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (columnIndex in 0 until gridColumns) {
                    val index = rowIndex * gridColumns + columnIndex
                    if (index < tiles.size) {
                        val tile = tiles[index]
                        val isFaceUp = tile.pairId in matched || index in revealed
                        Card(
                            modifier = Modifier.weight(1f).aspectRatio(if (gridColumns == 5) 0.98f else 1.06f).clickable(
                                enabled = !complete && (started || moves == 0) && tile.pairId !in matched && index !in revealed && revealed.size < 2,
                                role = Role.Button,
                                onClick = {
                                    if (!started) started = true
                                    val next = revealed + index
                                    if (next.size == 2) moves += 1
                                    revealed = next
                                }
                            ),
                            shape = RoundedCornerShape(15.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isFaceUp) MustWakePalette.PaleOlive else MustWakePalette.DeepTerracotta
                            ),
                            border = BorderStroke(1.dp, if (isFaceUp) MustWakePalette.Olive else MustWakePalette.Terracotta)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    if (isFaceUp) tile.face else "✦",
                                    color = if (isFaceUp) MustWakePalette.Cocoa else MustWakePalette.SoftGold,
                                    fontSize = if (isFaceUp) 27.sp else 22.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (complete) {
            Card(colors = CardDefaults.cardColors(containerColor = MustWakePalette.PaleOlive), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("All pairs matched!", color = MustWakePalette.Olive, style = MaterialTheme.typography.titleLarge)
                    Text("Finished in ${formatGameTime(elapsed)} with $moves moves.", color = MustWakePalette.Cocoa)
                    Text(if (bestSeconds == elapsed) "New personal best!" else "Nice focus. Try to beat your time.", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    tiles = createMemoryDeck(pairCount)
                    revealed = emptyList()
                    matched = emptySet()
                    moves = 0
                    elapsed = 0
                    started = false
                    complete = false
                },
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MustWakePalette.Terracotta)
            ) {
                Icon(Icons.Default.Refresh, null)
                Spacer(Modifier.width(7.dp))
                Text("Restart")
            }
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text("All games") }
        }
    }
}

private fun createMemoryDeck(pairCount: Int): List<MemoryTile> {
    val faces = listOf("☀", "✿", "☘", "♫", "◆", "★", "♥", "☾", "❖", "✧", "●", "♠").take(pairCount)
    return faces.flatMapIndexed { index, face ->
        listOf(MemoryTile(index, face), MemoryTile(index, face))
    }.shuffled()
}

@Composable
private fun SequenceRecallScreen(difficulty: GameDifficulty, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    var bestLevel by remember(difficulty) { mutableIntStateOf(prefs.getInt(sequenceBestKey(difficulty), 0)) }
    var active by remember { mutableStateOf(false) }
    var level by remember { mutableIntStateOf(1) }
    var mistakes by remember { mutableIntStateOf(0) }
    var numbers by remember(difficulty) { mutableStateOf(createNumberSequence(difficulty.startSequenceLength)) }
    val mistakeLimit = difficulty.mistakeLimit
    var sequenceRound by remember { mutableIntStateOf(0) }
    var nextIndex by remember { mutableIntStateOf(0) }
    var showing by remember { mutableStateOf(true) }
    var feedback by remember { mutableStateOf("Memorise the numbers in the order shown.") }

    LaunchedEffect(sequenceRound, active) {
        if (active) {
            showing = true
            delay((numbers.size * 650L) + 800L)
            showing = false
            feedback = "Now tap the numbers in the same order."
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        GamePageHeader("Sequence Recall", "${difficulty.label} · Repeat the pattern in order", onBack)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            GameMetric("LEVEL", "$level", Modifier.weight(1f))
            GameMetric("MISTAKES", "$mistakes / $mistakeLimit", Modifier.weight(1f))
            GameMetric("BEST", "$bestLevel", Modifier.weight(1f))
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(23.dp),
            colors = CardDefaults.cardColors(containerColor = MustWakePalette.DeepTerracotta)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (!active) "READY" else if (showing) "MEMORISE THIS" else "REPEAT THE SEQUENCE", color = MustWakePalette.SoftGold, style = MaterialTheme.typography.labelMedium)
                Text(
                    if (!active) "Watch closely" else if (showing) numbers.joinToString("   ") else List(numbers.size) { if (it < nextIndex) numbers[it].toString() else "•" }.joinToString("   "),
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center
                )
                Text(feedback, color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        }
        for (row in (1..9).chunked(3)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { number ->
                    Button(
                        onClick = {
                            if (active && !showing) {
                                if (number == numbers[nextIndex]) {
                                    if (nextIndex == numbers.lastIndex) {
                                        level += 1
                                        if (level - 1 > bestLevel) {
                                            bestLevel = level - 1
                                            prefs.edit().putInt(sequenceBestKey(difficulty), bestLevel).apply()
                                        }
                                        numbers = createNumberSequence((difficulty.startSequenceLength + level - 1).coerceAtMost(9))
                                        showing = true
                                        sequenceRound += 1
                                        nextIndex = 0
                                        feedback = "Correct! Next level."
                                    } else {
                                        nextIndex += 1
                                        feedback = "Good. Keep going."
                                    }
                                } else {
                                    mistakes += 1
                                    if (mistakes >= mistakeLimit) {
                                        active = false
                                        feedback = "Game over. You reached level $level."
                                    } else {
                                        nextIndex = 0
                                        numbers = createNumberSequence((difficulty.startSequenceLength + level - 1).coerceAtMost(9))
                                        sequenceRound += 1
                                        feedback = "Not that order. Watch the new pattern."
                                    }
                                }
                            }
                        },
                        enabled = active && !showing,
                        modifier = Modifier.weight(1f).height(66.dp),
                        shape = RoundedCornerShape(17.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MustWakePalette.SoftRose,
                            contentColor = MustWakePalette.DeepTerracotta,
                            disabledContainerColor = MustWakePalette.WarmCanvas,
                            disabledContentColor = MustWakePalette.MutedCocoa
                        )
                    ) { Text(number.toString(), style = MaterialTheme.typography.titleLarge) }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (!active) {
            Button(
                onClick = {
                    level = 1
                    mistakes = 0
                    nextIndex = 0
                    numbers = createNumberSequence(difficulty.startSequenceLength)
                    showing = true
                    sequenceRound += 1
                    feedback = "Watch the numbers, then repeat them."
                    active = true
                },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(17.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MustWakePalette.Terracotta)
            ) {
                Icon(Icons.Default.Refresh, null)
                Spacer(Modifier.width(8.dp))
                Text(if (mistakes >= mistakeLimit) "Try again" else "Start sequence")
            }
        }
        Text("Each level adds one number. ${mistakeLimit} incorrect tap(s) end the round.", style = MaterialTheme.typography.bodySmall, color = MustWakePalette.MutedCocoa)
    }
}

private fun createNumberSequence(length: Int): List<Int> =
    (1..9).shuffled().take(length.coerceIn(3, 9))

private fun formatGameTime(seconds: Int): String =
    "%02d:%02d".format(seconds / 60, seconds % 60)
