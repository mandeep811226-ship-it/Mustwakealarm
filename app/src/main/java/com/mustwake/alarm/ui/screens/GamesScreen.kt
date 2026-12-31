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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import com.mustwake.alarm.data.GamesProgressStore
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
    EXTREME("Extreme", 7, 1, 12, 5);

    val mathDurationSeconds: Int get() = when (this) {
        EASY -> 75
        AVERAGE -> 60
        HARD -> 50
        EXTREME -> 40
    }
    val chimpRows: Int get() = when (this) {
        EASY -> 4
        AVERAGE -> 5
        HARD, EXTREME -> 6
    }
    val chimpColumns: Int get() = when (this) {
        EASY -> 4
        AVERAGE, HARD, EXTREME -> 5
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
    var hubRefreshToken by rememberSaveable { mutableIntStateOf(0) }
    val difficulty = GameDifficulty.valueOf(difficultyName)
    fun returnToHub() {
        selectedGame = null
        hubRefreshToken += 1
    }
    BackHandler(enabled = selectedGame != null) { returnToHub() }

    when (selectedGame) {
        GameMode.MATH -> MathSprintScreen(difficulty = difficulty, onBack = ::returnToHub)
        GameMode.MEMORY -> MemoryMatchScreen(difficulty = difficulty, onBack = ::returnToHub)
        GameMode.SEQUENCE -> SequenceRecallScreen(difficulty = difficulty, onBack = ::returnToHub)
        GameMode.REACTION -> ReactionRushScreen(difficulty = difficulty, onBack = ::returnToHub)
        GameMode.STROOP -> StroopSwitchScreen(difficulty = difficulty, onBack = ::returnToHub)
        GameMode.CHIMP -> ChimpGridScreen(difficulty = difficulty, onBack = ::returnToHub)
        null -> GamesHubScreen(
            selectedDifficulty = difficulty,
            refreshToken = hubRefreshToken,
            onDifficultySelected = { difficultyName = it.name },
            onSelectGame = { selectedGame = it },
            onPlayDailyChallenge = { game, level ->
                difficultyName = level.name
                selectedGame = game
            }
        )
    }
}

@Composable
private fun GamesHubScreen(
    selectedDifficulty: GameDifficulty,
    refreshToken: Int,
    onDifficultySelected: (GameDifficulty) -> Unit,
    onSelectGame: (GameMode) -> Unit,
    onPlayDailyChallenge: (GameMode, GameDifficulty) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    val progress = remember(refreshToken) { GamesProgressStore.snapshot(context) }
    var showAllHistory by rememberSaveable { mutableStateOf(false) }
    val challenge = progress.dailyChallenge
    val challengeMode = when (challenge.gameKey) {
        "math" -> GameMode.MATH
        "memory" -> GameMode.MEMORY
        "sequence" -> GameMode.SEQUENCE
        "reaction" -> GameMode.REACTION
        "stroop" -> GameMode.STROOP
        else -> GameMode.CHIMP
    }
    val challengeDifficulty = GameDifficulty.valueOf(challenge.difficulty.uppercase())
    val mathBest = prefs.getInt(mathBestKey(selectedDifficulty), 0)
    val memoryBest = prefs.getInt(
        memoryBestKey(selectedDifficulty),
        if (selectedDifficulty == GameDifficulty.AVERAGE) prefs.getInt("memory_best_seconds", 0) else 0
    )
    val sequenceBest = prefs.getInt(sequenceBestKey(selectedDifficulty), 0)
    val recordRows = listOf(
        "Math Sprint" to if (mathBest > 0) "$mathBest pts" else "—",
        "Memory Match" to if (memoryBest > 0) formatGameTime(memoryBest) else "—",
        "Sequence Recall" to if (sequenceBest > 0) "Level $sequenceBest" else "—",
        "Reaction Rush" to readReactionBest(prefs, selectedDifficulty),
        "Stroop Switch" to readStroopBest(prefs, selectedDifficulty),
        "Chimp Grid" to readChimpBest(prefs, selectedDifficulty)
    )

    Scaffold(containerColor = MustWakePalette.Ivory) { insets ->
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Games", color = MustWakePalette.Cocoa, style = MaterialTheme.typography.headlineSmall)
                        Text("Small challenges. Real progress.", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.bodySmall)
                    }
                    Surface(color = MustWakePalette.SoftRose, shape = RoundedCornerShape(50)) {
                        Row(
                            Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.SportsEsports, contentDescription = null, tint = MustWakePalette.Terracotta, modifier = Modifier.size(16.dp))
                            Text("6 GAMES", color = MustWakePalette.DeepTerracotta, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(25.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.HeroSurface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(50.dp).clip(CircleShape)
                                    .background(MustWakePalette.HeroOnSurface.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.EmojiEvents, contentDescription = null, tint = MustWakePalette.HeroAccent, modifier = Modifier.size(26.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("YOUR GAME JOURNEY", color = MustWakePalette.HeroAccent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "${progress.completedRounds} rounds completed",
                                    color = MustWakePalette.HeroOnSurface,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Scores and achievements stay on this device.",
                                    color = MustWakePalette.HeroOnSurface.copy(alpha = 0.76f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GameSummaryMetric(progress.dailyStreak.toString(), "DAY STREAK", Modifier.weight(1f), dark = true)
                            GameSummaryMetric(progress.totalAttempts.toString(), "TOTAL RUNS", Modifier.weight(1f), dark = true)
                            GameSummaryMetric(progress.achievements.count { it.unlocked }.toString(), "BADGES", Modifier.weight(1f), dark = true)
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(23.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (progress.dailyChallengeCompleted) MustWakePalette.PaleOlive else MustWakePalette.CardCream
                    ),
                    border = BorderStroke(1.dp, MustWakePalette.Border)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "TODAY'S CHALLENGE",
                                color = if (progress.dailyChallengeCompleted) MustWakePalette.OnOliveContainer else MustWakePalette.Terracotta,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                color = if (progress.dailyChallengeCompleted) MustWakePalette.OnOliveContainer.copy(alpha = 0.10f) else MustWakePalette.SoftRose,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    if (progress.dailyChallengeCompleted) "COMPLETED" else challenge.difficulty.uppercase(),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    color = if (progress.dailyChallengeCompleted) MustWakePalette.OnOliveContainer else MustWakePalette.DeepTerracotta,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            GamesProgressStore.gameTitle(challenge.gameKey),
                            color = if (progress.dailyChallengeCompleted) MustWakePalette.OnOliveContainer else MustWakePalette.Cocoa,
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            "Complete one ${challenge.difficulty} round to keep your daily streak moving.",
                            color = if (progress.dailyChallengeCompleted) MustWakePalette.OnOliveContainer.copy(alpha = 0.78f) else MustWakePalette.MutedCocoa,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                if (progress.dailyChallengeCompleted) "Today's challenge is saved."
                                else "Optional · skipping a day never affects your alarms.",
                                color = if (progress.dailyChallengeCompleted) MustWakePalette.OnOliveContainer else MustWakePalette.MutedCocoa,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { onPlayDailyChallenge(challengeMode, challengeDifficulty) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (progress.dailyChallengeCompleted) MustWakePalette.OnOliveContainer else MustWakePalette.Terracotta,
                                    contentColor = if (progress.dailyChallengeCompleted) MustWakePalette.PaleOlive else MustWakePalette.OnTerracotta
                                ),
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 9.dp)
                            ) {
                                Text(if (progress.dailyChallengeCompleted) "Replay" else "Play")
                                Spacer(Modifier.width(5.dp))
                                Icon(Icons.Default.ArrowForward, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("CHOOSE YOUR DIFFICULTY", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    DifficultySelector(selected = selectedDifficulty, onSelected = onDifficultySelected)
                    Text(
                        when (selectedDifficulty) {
                            GameDifficulty.EASY -> "Easy · Learn the mechanics at a relaxed pace."
                            GameDifficulty.AVERAGE -> "Average · A balanced everyday challenge."
                            GameDifficulty.HARD -> "Hard · Faster decisions and tighter margins."
                            GameDifficulty.EXTREME -> "Extreme · High intensity, fewer mistakes and denser puzzles."
                        },
                        color = MustWakePalette.MutedCocoa,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            item {
                Text("GAME LIBRARY", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            item {
                GameChoiceCard(
                    title = "Math Sprint",
                    subtitle = "Solve quick calculations before the timer ends.",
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
                    subtitle = "Flip cards, remember positions and match every pair.",
                    detail = "${selectedDifficulty.memoryPairs} pairs · Timed · Move counter",
                    best = if (memoryBest > 0) "${selectedDifficulty.label} best: ${formatGameTime(memoryBest)}" else "${selectedDifficulty.label} best: Not set",
                    icon = { Icon(Icons.Default.GridView, null, tint = MustWakePalette.OnOliveContainer, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.PaleOlive,
                    onClick = { onSelectGame(GameMode.MEMORY) }
                )
            }
            item {
                GameChoiceCard(
                    title = "Sequence Recall",
                    subtitle = "Memorise number patterns and repeat them in order.",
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
                    subtitle = "Wait for the signal. Tap quickly without false starts.",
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
                    subtitle = "Ignore distractions and follow the instruction.",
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
                    subtitle = "Remember where the numbers were, then tap in order.",
                    detail = "${selectedDifficulty.chimpStartNumbers} starting numbers · ${selectedDifficulty.chimpStrikes} strike(s) · ${selectedDifficulty.chimpColumns}×${selectedDifficulty.chimpRows}",
                    best = "Best set: ${readChimpBest(prefs, selectedDifficulty)}",
                    icon = { Icon(Icons.Default.GridView, null, tint = MustWakePalette.OnOliveContainer, modifier = Modifier.size(27.dp)) },
                    tint = MustWakePalette.PaleOlive,
                    onClick = { onSelectGame(GameMode.CHIMP) }
                )
            }

            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("PERSONAL RECORDS", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text(selectedDifficulty.label.uppercase(), color = MustWakePalette.Terracotta, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(21.dp),
                    colors = CardDefaults.cardColors(containerColor = MustWakePalette.CardCream),
                    border = BorderStroke(1.dp, MustWakePalette.Border)
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        recordRows.forEachIndexed { index, record ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(record.first, color = MustWakePalette.Cocoa, style = MaterialTheme.typography.bodySmall)
                                Text(record.second, color = MustWakePalette.DeepTerracotta, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            }
                            if (index != recordRows.lastIndex) androidx.compose.material3.HorizontalDivider(color = MustWakePalette.Border)
                        }
                    }
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ACHIEVEMENTS", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("${progress.achievements.count { it.unlocked }}/${progress.achievements.size} unlocked", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                }
            }
            items(progress.achievements.chunked(2).size) { index ->
                val pair = progress.achievements.chunked(2)[index]
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    pair.forEach { achievement ->
                        Card(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (achievement.unlocked) MustWakePalette.PaleOlive else MustWakePalette.WarmCanvas
                            ),
                            border = BorderStroke(1.dp, MustWakePalette.Border)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(
                                    if (achievement.unlocked) Icons.Default.EmojiEvents else Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = if (achievement.unlocked) MustWakePalette.OnOliveContainer else MustWakePalette.MutedCocoa,
                                    modifier = Modifier.size(21.dp)
                                )
                                Text(
                                    achievement.title,
                                    color = if (achievement.unlocked) MustWakePalette.OnOliveContainer else MustWakePalette.Cocoa,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    achievement.description,
                                    color = if (achievement.unlocked) MustWakePalette.OnOliveContainer.copy(alpha = 0.82f) else MustWakePalette.MutedCocoa,
                                    style = MaterialTheme.typography.labelSmall,
                                    minLines = 2
                                )
                                if (!achievement.unlocked) {
                                    Text(
                                        "${achievement.progress}/${achievement.target}",
                                        color = MustWakePalette.Terracotta,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                } else {
                                    Text("UNLOCKED", color = MustWakePalette.OnOliveContainer, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("GAME HISTORY", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text("Your latest rounds on this device", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { showAllHistory = !showAllHistory }) {
                        Text(if (showAllHistory) "Show less" else "View all")
                    }
                }
            }
            if (progress.recentHistory.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas)
                    ) {
                        Text(
                            "Your completed rounds and attempts will appear here.",
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            color = MustWakePalette.MutedCocoa,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            } else {
                val historyItems = if (showAllHistory) GamesProgressStore.allHistory(context) else progress.recentHistory.take(4)
                items(historyItems.size) { index ->
                    val entry = historyItems[index]
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(MustWakePalette.SoftRose),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.SportsEsports, contentDescription = null, tint = MustWakePalette.Terracotta, modifier = Modifier.size(18.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(GamesProgressStore.gameTitle(entry.gameKey), color = MustWakePalette.Cocoa, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("${entry.difficulty} · ${GamesProgressStore.dateLabel(entry.timestampMillis)}", color = MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(entry.scoreLabel.ifBlank { "Played" }, color = MustWakePalette.DeepTerracotta, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            Text(if (entry.isDailyChallenge) "DAILY" else if (entry.completed) "COMPLETE" else "ATTEMPT", color = if (entry.isDailyChallenge) MustWakePalette.OnOliveContainer else MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (index != historyItems.lastIndex) androidx.compose.material3.HorizontalDivider(color = MustWakePalette.Border)
                }
            }

            item {
                Text(
                    "Daily challenges are optional. Skipping a day never affects your alarms, wake missions or spiritual-practice progress.",
                    color = MustWakePalette.MutedCocoa,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun GameSummaryMetric(value: String, label: String, modifier: Modifier = Modifier, dark: Boolean = false) {
    Surface(
        modifier = modifier,
        color = if (dark) MustWakePalette.HeroOnSurface.copy(alpha = 0.10f) else MustWakePalette.WarmCanvas,
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(horizontal = 9.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, color = if (dark) MustWakePalette.HeroOnSurface else MustWakePalette.Cocoa, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, color = if (dark) MustWakePalette.HeroOnSurface.copy(alpha = 0.72f) else MustWakePalette.MutedCocoa, style = MaterialTheme.typography.labelSmall)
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
                GamesProgressStore.recordRound(context, "math", difficulty.label, score, "$score pts", completed = true)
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
            colors = CardDefaults.cardColors(containerColor = MustWakePalette.HeroSurface)
        ) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Text(if (running) "SOLVE THIS" else if (secondsLeft == 0) "ROUND COMPLETE" else "READY TO PLAY", color = MustWakePalette.HeroAccent, style = MaterialTheme.typography.labelMedium)
                Text(question.prompt, color = MustWakePalette.HeroOnSurface, style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
                Text(feedback, color = MustWakePalette.HeroOnSurface.copy(alpha = 0.82f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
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
        val c = Random.nextInt(5, a * b)
        val (prompt, answer) = when (Random.nextInt(3)) {
            0 -> "$a × $b + $c" to (a * b + c)
            1 -> "${a * b} ÷ $b + $c" to (a + c)
            else -> "$a × $b − $c" to (a * b - c)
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
            GamesProgressStore.recordRound(
                context, "memory", difficulty.label, elapsed,
                "$moves moves · ${formatGameTime(elapsed)}", completed = true
            )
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
                                containerColor = if (isFaceUp) MustWakePalette.PaleOlive else MustWakePalette.HeroSurface
                            ),
                            border = BorderStroke(1.dp, if (isFaceUp) MustWakePalette.Olive else MustWakePalette.Terracotta)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    if (isFaceUp) tile.face else "✦",
                                    color = if (isFaceUp) MustWakePalette.OnOliveContainer else MustWakePalette.HeroAccent,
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
                    Text("All pairs matched!", color = MustWakePalette.OnOliveContainer, style = MaterialTheme.typography.titleLarge)
                    Text("Finished in ${formatGameTime(elapsed)} with $moves moves.", color = MustWakePalette.OnOliveContainer)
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
            colors = CardDefaults.cardColors(containerColor = MustWakePalette.HeroSurface)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (!active) "READY" else if (showing) "MEMORISE THIS" else "REPEAT THE SEQUENCE", color = MustWakePalette.HeroAccent, style = MaterialTheme.typography.labelMedium)
                Text(
                    if (!active) "Watch closely" else if (showing) numbers.joinToString("   ") else List(numbers.size) { if (it < nextIndex) numbers[it].toString() else "•" }.joinToString("   "),
                    color = MustWakePalette.HeroOnSurface,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center
                )
                Text(feedback, color = MustWakePalette.HeroOnSurface.copy(alpha = 0.82f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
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
                                        GamesProgressStore.recordRound(
                                            context, "sequence", difficulty.label, level,
                                            "Level $level", completed = true
                                        )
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
                                        GamesProgressStore.recordRound(
                                            context, "sequence", difficulty.label, level - 1,
                                            "Reached level $level", completed = false
                                        )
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


private enum class ReactionPhase { IDLE, WAITING, READY, FINISHED, FAILED }

@Composable
private fun DifficultyPill(difficulty: GameDifficulty) {
    Surface(
        color = if (difficulty == GameDifficulty.EXTREME) MustWakePalette.SoftRose else MustWakePalette.WarmCanvas,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (difficulty == GameDifficulty.EXTREME) MustWakePalette.Terracotta else MustWakePalette.Border)
    ) {
        Text(
            "${difficulty.label.uppercase()} MODE",
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            color = MustWakePalette.DeepTerracotta,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun GameActionButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(17.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MustWakePalette.Terracotta)
    ) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ReactionRushScreen(difficulty: GameDifficulty, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    var phase by remember { mutableStateOf(ReactionPhase.IDLE) }
    var token by remember { mutableIntStateOf(0) }
    var signalAt by remember { mutableLongStateOf(0L) }
    var falseStarts by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf(emptyList<Int>()) }
    var bestAverage by remember(difficulty) { mutableIntStateOf(prefs.getInt(reactionBestKey(difficulty), 0)) }

    LaunchedEffect(phase, token) {
        if (phase == ReactionPhase.WAITING) {
            delay(Random.nextLong(difficulty.reactionMinDelayMs, difficulty.reactionMaxDelayMs + 1L))
            if (phase == ReactionPhase.WAITING) {
                signalAt = SystemClock.elapsedRealtime()
                phase = ReactionPhase.READY
            }
        }
    }

    val average = results.takeIf { it.isNotEmpty() }?.average()?.toInt()

    fun finishRound() {
        phase = ReactionPhase.FINISHED
        val completedAverage = results.average().toInt()
        if (bestAverage == 0 || completedAverage < bestAverage) {
            bestAverage = completedAverage
            prefs.edit().putInt(reactionBestKey(difficulty), bestAverage).apply()
        }
        GamesProgressStore.recordRound(
            context, "reaction", difficulty.label, completedAverage,
            "$completedAverage ms average", completed = true
        )
    }

    fun registerTap() {
        when (phase) {
            ReactionPhase.WAITING -> {
                falseStarts += 1
                if (falseStarts >= difficulty.reactionFalseStarts) {
                    GamesProgressStore.recordRound(
                        context, "reaction", difficulty.label, results.size,
                        "$falseStarts false starts · ${results.size} signals", completed = false
                    )
                    phase = ReactionPhase.FAILED
                } else {
                    token += 1
                }
            }
            ReactionPhase.READY -> {
                val elapsed = (SystemClock.elapsedRealtime() - signalAt).toInt().coerceAtLeast(1)
                results = results + elapsed
                if (results.size >= difficulty.reactionRounds) {
                    finishRound()
                } else {
                    phase = ReactionPhase.WAITING
                    token += 1
                }
            }
            else -> Unit
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        GamePageHeader("Reaction Rush", "Wait for the signal. Then tap as fast as you can.", onBack)
        DifficultyPill(difficulty)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            GameMetric("SIGNALS", "${results.size}/${difficulty.reactionRounds}", Modifier.weight(1f))
            GameMetric("FALSE STARTS", "$falseStarts/${difficulty.reactionFalseStarts}", Modifier.weight(1f))
            GameMetric("BEST AVG", if (bestAverage > 0) "${bestAverage} ms" else "—", Modifier.weight(1f))
        }
        Card(
            modifier = Modifier.fillMaxWidth().height(230.dp).clickable(
                enabled = phase == ReactionPhase.WAITING || phase == ReactionPhase.READY,
                role = Role.Button,
                onClick = { registerTap() }
            ),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = when (phase) {
                    ReactionPhase.READY -> MustWakePalette.Olive
                    ReactionPhase.FAILED -> MustWakePalette.SoftRose
                    ReactionPhase.FINISHED -> MustWakePalette.PaleOlive
                    else -> MustWakePalette.HeroSurface
                }
            )
        ) {
            Column(
                Modifier.fillMaxSize().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    when (phase) {
                        ReactionPhase.IDLE -> "READY?"
                        ReactionPhase.WAITING -> "WAIT FOR IT…"
                        ReactionPhase.READY -> "TAP NOW!"
                        ReactionPhase.FINISHED -> "ROUND COMPLETE"
                        ReactionPhase.FAILED -> "FALSE START LIMIT"
                    },
                    color = when (phase) { ReactionPhase.FAILED -> MustWakePalette.DeepTerracotta; ReactionPhase.READY -> MustWakePalette.OnOlive; ReactionPhase.FINISHED -> MustWakePalette.OnOliveContainer; else -> MustWakePalette.HeroOnSurface },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Icon(
                    Icons.Default.Timer,
                    contentDescription = null,
                    tint = when (phase) { ReactionPhase.FAILED -> MustWakePalette.Terracotta; ReactionPhase.READY -> MustWakePalette.OnOlive; ReactionPhase.FINISHED -> MustWakePalette.OnOliveContainer; else -> MustWakePalette.HeroAccent },
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    when (phase) {
                        ReactionPhase.IDLE -> "Press start, then wait for the card to turn green."
                        ReactionPhase.WAITING -> "Don't tap yet. An early tap counts as a false start."
                        ReactionPhase.READY -> "Tap this card immediately."
                        ReactionPhase.FINISHED -> "Average: ${average ?: 0} ms"
                        ReactionPhase.FAILED -> "Too many early taps. Reset and try again."
                    },
                    color = when (phase) { ReactionPhase.FAILED -> MustWakePalette.DeepTerracotta; ReactionPhase.READY -> MustWakePalette.OnOlive; ReactionPhase.FINISHED -> MustWakePalette.OnOliveContainer; else -> MustWakePalette.HeroOnSurface.copy(alpha = 0.86f) },
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            GameMetric("LAST", results.lastOrNull()?.let { "$it ms" } ?: "—", Modifier.weight(1f))
            GameMetric("AVERAGE", average?.let { "$it ms" } ?: "—", Modifier.weight(1f))
            GameMetric("BEST", if (bestAverage > 0) "$bestAverage ms" else "—", Modifier.weight(1f))
        }
        if (phase == ReactionPhase.FINISHED || phase == ReactionPhase.FAILED || phase == ReactionPhase.IDLE) {
            GameActionButton(
                text = when (phase) {
                    ReactionPhase.FINISHED, ReactionPhase.FAILED -> "Play again"
                    else -> "Start reaction test"
                }
            ) {
                falseStarts = 0
                results = emptyList()
                phase = ReactionPhase.WAITING
                token += 1
            }
        }
        Text(
            "Timing is an in-game estimate. Screen refresh and touch hardware affect the result, so compare scores on the same device.",
            color = MustWakePalette.MutedCocoa,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

private data class StroopColour(val name: String, val colour: Color, val textColour: Color)
private data class StroopTrial(val wordIndex: Int, val inkIndex: Int, val targetWord: Boolean)

private val stroopColours = listOf(
    StroopColour("RED", Color(0xFFC9473C), Color.White),
    StroopColour("BLUE", Color(0xFF356FAE), Color.White),
    StroopColour("GREEN", Color(0xFF648451), Color.White),
    StroopColour("YELLOW", Color(0xFFE5B64C), Color(0xFF382A24))
)

private fun createStroopTrial(difficulty: GameDifficulty, index: Int): StroopTrial {
    val targetWord = difficulty == GameDifficulty.EXTREME && (index / 3) % 2 == 1
    val word = Random.nextInt(stroopColours.size)
    val congruent = Random.nextInt(100) >= difficulty.stroopIncongruentPercent
    val ink = if (congruent) word else stroopColours.indices.filter { it != word }.random()
    return StroopTrial(wordIndex = word, inkIndex = ink, targetWord = targetWord)
}

@Composable
private fun StroopSwitchScreen(difficulty: GameDifficulty, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    var running by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    var correct by remember { mutableIntStateOf(0) }
    var mistakes by remember { mutableIntStateOf(0) }
    var bestAccuracy by remember(difficulty) { mutableIntStateOf(prefs.getInt(stroopBestKey(difficulty), 0)) }
    var currentTrial by remember(difficulty) { mutableStateOf(createStroopTrial(difficulty, 0)) }
    val maxMistakes = difficulty.stroopMistakes
    val accuracy = if (round > 0) (correct * 100) / round else 0

    fun chooseAnswer(choice: Int) {
        if (!running || finished) return
        val expected = if (currentTrial.targetWord) currentTrial.wordIndex else currentTrial.inkIndex
        if (choice == expected) {
            correct += 1
        } else {
            mistakes += 1
        }
        round += 1
        val reachedTrialLimit = round >= difficulty.stroopRounds
        val reachedMistakeLimit = mistakes >= maxMistakes
        if (reachedTrialLimit || reachedMistakeLimit) {
            running = false
            finished = true
            val finalAccuracy = (correct * 100) / round.coerceAtLeast(1)
            if (finalAccuracy > bestAccuracy) {
                bestAccuracy = finalAccuracy
                prefs.edit().putInt(stroopBestKey(difficulty), bestAccuracy).apply()
            }
            GamesProgressStore.recordRound(
                context, "stroop", difficulty.label, finalAccuracy,
                "$finalAccuracy% accuracy · $correct correct", completed = reachedTrialLimit
            )
        } else {
            currentTrial = createStroopTrial(difficulty, round)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        GamePageHeader("Stroop Switch", "Follow the instruction. Ignore the distraction.", onBack)
        DifficultyPill(difficulty)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            GameMetric("TRIAL", "${(round + if (finished) 0 else 1).coerceAtMost(difficulty.stroopRounds)}/${difficulty.stroopRounds}", Modifier.weight(1f))
            GameMetric("CORRECT", "$correct", Modifier.weight(1f))
            GameMetric("MISTAKES", "$mistakes/$maxMistakes", Modifier.weight(1f))
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(containerColor = MustWakePalette.HeroSurface)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(21.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    if (currentTrial.targetWord) "FOLLOW THE WORD" else "FOLLOW THE INK COLOUR",
                    color = MustWakePalette.HeroAccent,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stroopColours[currentTrial.wordIndex].name,
                    color = stroopColours[currentTrial.inkIndex].colour,
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center
                )
                Text(
                    if (currentTrial.targetWord) "Choose what the word says." else "Choose the colour of the letters.",
                    color = MustWakePalette.HeroOnSurface.copy(alpha = 0.84f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
        }
        if (difficulty == GameDifficulty.EXTREME) {
            Text(
                "EXTREME RULE: instruction switches every 3 trials.",
                color = MustWakePalette.Terracotta,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
        }
        for (row in 0..1) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                for (column in 0..1) {
                    val optionIndex = row * 2 + column
                    val option = stroopColours[optionIndex]
                    Button(
                        onClick = { chooseAnswer(optionIndex) },
                        enabled = running,
                        modifier = Modifier.weight(1f).height(60.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = option.colour,
                            contentColor = option.textColour,
                            disabledContainerColor = option.colour.copy(alpha = 0.35f),
                            disabledContentColor = option.textColour.copy(alpha = 0.72f)
                        )
                    ) {
                        Text(option.name, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (finished) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MustWakePalette.PaleOlive)
            ) {
                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("ROUND COMPLETE", color = MustWakePalette.OnOliveContainer, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Accuracy: $accuracy% · $correct correct · $mistakes mistakes", color = MustWakePalette.OnOliveContainer)
                    Text("Best accuracy: $bestAccuracy%", color = MustWakePalette.OnOliveContainer.copy(alpha = 0.78f), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!running) {
            GameActionButton(text = if (finished) "Play again" else "Start Stroop round") {
                round = 0
                correct = 0
                mistakes = 0
                currentTrial = createStroopTrial(difficulty, 0)
                finished = false
                running = true
            }
        }
        Text(
            "Classic Stroop trials ask you to select the ink colour, not read the word. Extreme alternates the target rule to add a task-switch challenge.",
            color = MustWakePalette.MutedCocoa,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

private fun createChimpBoard(numberCount: Int, cellCount: Int): List<Int> {
    val board = MutableList(cellCount) { 0 }
    val positions = (0 until cellCount).shuffled().take(numberCount)
    positions.forEachIndexed { index, position -> board[position] = index + 1 }
    return board
}

@Composable
private fun ChimpGridScreen(difficulty: GameDifficulty, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mustwake_game_stats", Context.MODE_PRIVATE) }
    val rows = difficulty.chimpRows
    val columns = difficulty.chimpColumns
    val cellCount = rows * columns
    val maxNumbers = difficulty.chimpMaximumNumbers.coerceAtMost(cellCount)
    var numberCount by remember(difficulty) { mutableIntStateOf(difficulty.chimpStartNumbers) }
    var board by remember(difficulty) { mutableStateOf(createChimpBoard(difficulty.chimpStartNumbers, cellCount)) }
    var expectedNumber by remember { mutableIntStateOf(1) }
    var labelsHidden by remember { mutableStateOf(false) }
    var foundCells by remember { mutableStateOf(emptySet<Int>()) }
    var strikes by remember { mutableIntStateOf(0) }
    var level by remember { mutableIntStateOf(1) }
    var active by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var bestNumbers by remember(difficulty) { mutableIntStateOf(prefs.getInt(chimpBestKey(difficulty), 0)) }
    var message by remember { mutableStateOf("Study the numbered tiles. Tap 1 first.") }

    fun saveBest(value: Int) {
        if (value > bestNumbers) {
            bestNumbers = value
            prefs.edit().putInt(chimpBestKey(difficulty), bestNumbers).apply()
        }
    }
    fun makeNewLayout(showInstruction: String) {
        board = createChimpBoard(numberCount, cellCount)
        expectedNumber = 1
        labelsHidden = false
        foundCells = emptySet()
        message = showInstruction
    }
    fun handleCellTap(index: Int) {
        if (!active || finished) return
        val number = board[index]
        if (number == expectedNumber) {
            foundCells = foundCells + index
            if (number == numberCount) {
                saveBest(numberCount)
                GamesProgressStore.recordRound(
                    context, "chimp", difficulty.label, numberCount,
                    "$numberCount numbers · Level $level", completed = true
                )
                if (numberCount >= maxNumbers) {
                    active = false
                    finished = true
                    message = "Maximum board cleared. Chimp master!"
                } else {
                    level += 1
                    numberCount = (numberCount + 1).coerceAtMost(maxNumbers)
                    makeNewLayout("Level cleared. Remember the new layout.")
                }
            } else {
                expectedNumber += 1
                labelsHidden = true
                message = "Good. Find $expectedNumber next."
            }
        } else {
            strikes += 1
            if (strikes >= difficulty.chimpStrikes) {
                GamesProgressStore.recordRound(
                    context, "chimp", difficulty.label, bestNumbers,
                    "$strikes strikes · Level $level", completed = false
                )
                active = false
                finished = true
                message = "Run over. Best set reached: $bestNumbers."
            } else {
                makeNewLayout("Wrong tile. New layout — try again.")
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        GamePageHeader("Chimp Grid", "Remember positions. Tap the hidden numbers in order.", onBack)
        DifficultyPill(difficulty)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            GameMetric("NUMBERS", "$numberCount", Modifier.weight(1f))
            GameMetric("LEVEL", "$level", Modifier.weight(1f))
            GameMetric("STRIKES", "$strikes/${difficulty.chimpStrikes}", Modifier.weight(1f))
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MustWakePalette.WarmCanvas)
        ) {
            Text(
                message,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp),
                color = MustWakePalette.DeepTerracotta,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (column in 0 until columns) {
                    val index = row * columns + column
                    val number = board[index]
                    val found = index in foundCells
                    val visibleLabel = number > 0 && (!labelsHidden || found)
                    Card(
                        modifier = Modifier.weight(1f).aspectRatio(1f).clickable(
                            enabled = active && !finished,
                            role = Role.Button,
                            onClick = { handleCellTap(index) }
                        ),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                found -> MustWakePalette.PaleOlive
                                visibleLabel -> MustWakePalette.SoftRose
                                else -> MustWakePalette.CardCream
                            }
                        ),
                        border = BorderStroke(1.dp, if (found) MustWakePalette.Olive else MustWakePalette.Border)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                when {
                                    found -> "✓"
                                    visibleLabel -> number.toString()
                                    else -> ""
                                },
                                color = if (found) MustWakePalette.OnOliveContainer else MustWakePalette.DeepTerracotta,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            GameMetric("NEXT", if (active && !finished) "$expectedNumber" else "—", Modifier.weight(1f))
            GameMetric("BEST SET", "$bestNumbers", Modifier.weight(1f))
        }
        if (!active) {
            GameActionButton(text = if (finished) "Play again" else "Start Chimp Grid") {
                if (finished) {
                    numberCount = difficulty.chimpStartNumbers
                    board = createChimpBoard(numberCount, cellCount)
                }
                expectedNumber = 1
                labelsHidden = false
                foundCells = emptySet()
                strikes = 0
                level = 1
                active = true
                finished = false
                message = "Study the numbered tiles. Tap 1 first."
            }
        } else if (level == 1 && strikes == 0 && expectedNumber == 1 && !labelsHidden && !finished) {
            Text(
                "Study the layout. It will stay the same when you begin.",
                color = MustWakePalette.MutedCocoa,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (labelsHidden && active) {
            Text(
                "All remaining numbers are hidden. Use their original positions.",
                color = MustWakePalette.MutedCocoa,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

private fun formatGameTime(seconds: Int): String =
    "%02d:%02d".format(seconds / 60, seconds % 60)
