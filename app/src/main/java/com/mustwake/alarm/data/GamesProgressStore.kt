package com.mustwake.alarm.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DailyGameChallenge(
    val dateKey: String,
    val gameKey: String,
    val difficulty: String
)

data class GameHistoryEntry(
    val timestampMillis: Long,
    val gameKey: String,
    val difficulty: String,
    val scoreValue: Int,
    val scoreLabel: String,
    val completed: Boolean,
    val isDailyChallenge: Boolean
)

data class GameAchievement(
    val id: String,
    val title: String,
    val description: String,
    val progress: Int,
    val target: Int,
    val unlocked: Boolean
)

data class GamesProgressSnapshot(
    val totalAttempts: Int,
    val completedRounds: Int,
    val dailyStreak: Int,
    val dailyChallenge: DailyGameChallenge,
    val dailyChallengeCompleted: Boolean,
    val recentHistory: List<GameHistoryEntry>,
    val achievements: List<GameAchievement>
)

object GamesProgressStore {
    private const val PREFERENCES = "mustwake_game_progress"
    private const val HISTORY_KEY = "history_v1"
    private const val TOTAL_ATTEMPTS_KEY = "total_attempts"
    private const val TOTAL_COMPLETED_KEY = "total_completed"
    private const val COMPLETED_GAMES_KEY = "completed_games"
    private const val COMPLETED_DIFFICULTIES_KEY = "completed_difficulties"
    private const val EXTREME_COMPLETED_KEY = "extreme_completed"
    private const val PERFECT_STROOP_KEY = "perfect_stroop"
    private const val DAILY_DONE_KEY = "daily_done_date"
    private const val DAILY_STREAK_KEY = "daily_streak"
    private const val BEST_DAILY_STREAK_KEY = "best_daily_streak"

    val gameKeys = listOf("math", "memory", "sequence", "reaction", "stroop", "chimp")
    val difficultyKeys = listOf("Easy", "Average", "Hard", "Extreme")

    fun todayChallenge(nowMillis: Long = System.currentTimeMillis()): DailyGameChallenge {
        val calendar = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val year = calendar.get(Calendar.YEAR)
        val day = calendar.get(Calendar.DAY_OF_YEAR)
        val gameIndex = Math.floorMod(year * 37 + day * 13, gameKeys.size)
        val difficultyIndex = Math.floorMod(day + year, difficultyKeys.size)
        return DailyGameChallenge(
            dateKey = dateKey(nowMillis),
            gameKey = gameKeys[gameIndex],
            difficulty = difficultyKeys[difficultyIndex]
        )
    }

    fun recordRound(
        context: Context,
        gameKey: String,
        difficulty: String,
        scoreValue: Int,
        scoreLabel: String,
        completed: Boolean
    ) {
        val prefs = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val challenge = todayChallenge(now)
        val alreadyCompletedToday = prefs.getString(DAILY_DONE_KEY, null) == challenge.dateKey
        val isDailyChallenge = completed &&
            !alreadyCompletedToday &&
            challenge.gameKey == gameKey &&
            challenge.difficulty.equals(difficulty, ignoreCase = true)

        val existing = runCatching {
            JSONArray(prefs.getString(HISTORY_KEY, "[]") ?: "[]")
        }.getOrDefault(JSONArray())
        val updated = JSONArray()
        updated.put(
            JSONObject()
                .put("timestamp", now)
                .put("game", gameKey)
                .put("difficulty", difficulty)
                .put("score", scoreValue)
                .put("scoreLabel", scoreLabel)
                .put("completed", completed)
                .put("daily", isDailyChallenge)
        )
        // Retain the most recent 99 old records plus the new one.
        for (index in 0 until minOf(existing.length(), 99)) {
            val item = existing.optJSONObject(index) ?: continue
            updated.put(item)
        }

        val editor = prefs.edit()
            .putString(HISTORY_KEY, updated.toString())
            .putInt(TOTAL_ATTEMPTS_KEY, prefs.getInt(TOTAL_ATTEMPTS_KEY, 0) + 1)

        if (completed) {
            editor.putInt(TOTAL_COMPLETED_KEY, prefs.getInt(TOTAL_COMPLETED_KEY, 0) + 1)
            val completedGames = (prefs.getStringSet(COMPLETED_GAMES_KEY, emptySet()) ?: emptySet()).toMutableSet()
            completedGames.add(gameKey)
            val completedDifficulties = (prefs.getStringSet(COMPLETED_DIFFICULTIES_KEY, emptySet()) ?: emptySet()).toMutableSet()
            completedDifficulties.add(difficulty.lowercase(Locale.US))
            editor.putStringSet(COMPLETED_GAMES_KEY, completedGames)
                .putStringSet(COMPLETED_DIFFICULTIES_KEY, completedDifficulties)
            if (difficulty.equals("Extreme", ignoreCase = true)) {
                editor.putInt(EXTREME_COMPLETED_KEY, prefs.getInt(EXTREME_COMPLETED_KEY, 0) + 1)
            }
            if (gameKey == "stroop" && scoreValue >= 100) {
                editor.putBoolean(PERFECT_STROOP_KEY, true)
            }
        }

        if (isDailyChallenge) {
            val today = challenge.dateKey
            val lastDone = prefs.getString(DAILY_DONE_KEY, null)
            if (lastDone != today) {
                val yesterday = previousDateKey(now)
                val previousStreak = prefs.getInt(DAILY_STREAK_KEY, 0)
                val newStreak = if (lastDone == yesterday) previousStreak + 1 else 1
                val bestStreak = prefs.getInt(BEST_DAILY_STREAK_KEY, 0).coerceAtLeast(newStreak)
                editor.putInt(DAILY_STREAK_KEY, newStreak)
                    .putInt(BEST_DAILY_STREAK_KEY, bestStreak)
                    .putString(DAILY_DONE_KEY, today)
            }
        }
        editor.apply()
    }

    fun snapshot(context: Context, nowMillis: Long = System.currentTimeMillis()): GamesProgressSnapshot {
        val prefs = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val challenge = todayChallenge(nowMillis)
        val history = parseHistory(prefs.getString(HISTORY_KEY, "[]"))
        val lastDone = prefs.getString(DAILY_DONE_KEY, null)
        val today = challenge.dateKey
        val yesterday = previousDateKey(nowMillis)
        val savedStreak = prefs.getInt(DAILY_STREAK_KEY, 0)
        val activeStreak = if (lastDone == today || lastDone == yesterday) savedStreak else 0
        val bestDailyStreak = prefs.getInt(BEST_DAILY_STREAK_KEY, savedStreak).coerceAtLeast(savedStreak)
        val completedRounds = prefs.getInt(TOTAL_COMPLETED_KEY, history.count { it.completed })
        val uniqueGames = prefs.getStringSet(COMPLETED_GAMES_KEY, emptySet()) ?: emptySet()
        val completedDifficulties = prefs.getStringSet(COMPLETED_DIFFICULTIES_KEY, emptySet()) ?: emptySet()
        val extremeRounds = prefs.getInt(EXTREME_COMPLETED_KEY, history.count {
            it.completed && it.difficulty.equals("Extreme", true)
        })
        val perfectStroop = prefs.getBoolean(
            PERFECT_STROOP_KEY,
            history.any { it.completed && it.gameKey == "stroop" && it.scoreValue >= 100 }
        )
        val achievements = listOf(
            GameAchievement("first_round", "First spark", "Complete your first game round.", completedRounds.coerceAtMost(1), 1, completedRounds >= 1),
            GameAchievement("explorer", "Curious mind", "Complete rounds in 3 different games.", uniqueGames.size.coerceAtMost(3), 3, uniqueGames.size >= 3),
            GameAchievement("all_games", "Full collection", "Complete a round in all 6 games.", uniqueGames.size, gameKeys.size, uniqueGames.size == gameKeys.size),
            GameAchievement("difficulty_explorer", "Four ways to focus", "Complete a round on every difficulty.", completedDifficulties.size.coerceAtMost(difficultyKeys.size), difficultyKeys.size, completedDifficulties.size == difficultyKeys.size),
            GameAchievement("extreme", "Beyond the limit", "Complete a round on Extreme difficulty.", extremeRounds.coerceAtMost(1), 1, extremeRounds > 0),
            GameAchievement("daily_three", "Steady rhythm", "Complete daily challenges on 3 consecutive days.", bestDailyStreak.coerceAtMost(3), 3, bestDailyStreak >= 3),
            GameAchievement("daily_seven", "A week of focus", "Complete daily challenges on 7 consecutive days.", bestDailyStreak.coerceAtMost(7), 7, bestDailyStreak >= 7),
            GameAchievement("perfect_stroop", "Sharp eyes", "Finish a Stroop round with 100% accuracy.", if (perfectStroop) 1 else 0, 1, perfectStroop),
            GameAchievement("twenty_five", "Practice makes progress", "Complete 25 game rounds.", completedRounds.coerceAtMost(25), 25, completedRounds >= 25)
        )
        return GamesProgressSnapshot(
            totalAttempts = prefs.getInt(TOTAL_ATTEMPTS_KEY, history.size),
            completedRounds = completedRounds,
            dailyStreak = activeStreak,
            dailyChallenge = challenge,
            dailyChallengeCompleted = lastDone == today,
            recentHistory = history.take(12),
            achievements = achievements
        )
    }

    fun allHistory(context: Context): List<GameHistoryEntry> {
        val prefs = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return parseHistory(prefs.getString(HISTORY_KEY, "[]"))
    }

    fun gameTitle(gameKey: String): String = when (gameKey) {
        "math" -> "Math Sprint"
        "memory" -> "Memory Match"
        "sequence" -> "Sequence Recall"
        "reaction" -> "Reaction Rush"
        "stroop" -> "Stroop Switch"
        "chimp" -> "Chimp Grid"
        else -> "Game"
    }

    fun dateLabel(timestampMillis: Long): String =
        SimpleDateFormat("MMM d · h:mm a", Locale.getDefault()).format(Date(timestampMillis))

    private fun parseHistory(raw: String?): List<GameHistoryEntry> {
        val array = runCatching { JSONArray(raw ?: "[]") }.getOrDefault(JSONArray())
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(
                    GameHistoryEntry(
                        timestampMillis = item.optLong("timestamp"),
                        gameKey = item.optString("game", "unknown"),
                        difficulty = item.optString("difficulty", "Easy"),
                        scoreValue = item.optInt("score"),
                        scoreLabel = item.optString("scoreLabel", ""),
                        completed = item.optBoolean("completed"),
                        isDailyChallenge = item.optBoolean("daily")
                    )
                )
            }
        }.sortedByDescending { it.timestampMillis }
    }

    private fun dateKey(timestampMillis: Long): String =
        SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(timestampMillis))

    private fun previousDateKey(timestampMillis: Long): String {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = timestampMillis
            add(Calendar.DAY_OF_YEAR, -1)
        }
        return dateKey(calendar.timeInMillis)
    }
}
