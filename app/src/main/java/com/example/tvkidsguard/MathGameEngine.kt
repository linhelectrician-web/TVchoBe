package com.example.tvkidsguard

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

data class MathQuestion(
    val prompt: String,
    val correctAnswer: String,
    val choices: List<String>
)

class MathGameEngine(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences("KidsGuardPrefs", Context.MODE_PRIVATE)
    }

    val rewardSecondsPerQuestion: Int
        get() = prefs.getInt("reward_seconds_per_bonus", 5 * 60).coerceIn(60, 30 * 60)

    fun getMaxDailyBonusCount(): Int =
        prefs.getInt("max_daily_bonus_count", 3).coerceIn(0, 10)

    fun getRequiredStreak(): Int =
        prefs.getInt("required_streak", 2).coerceIn(1, 5)

    private val words = listOf(
        "con mèo" to "cat", "con chó" to "dog", "quả táo" to "apple",
        "quyển sách" to "book", "trường học" to "school", "màu đỏ" to "red",
        "con cá" to "fish", "cái bàn" to "table", "mặt trời" to "sun",
        "nước" to "water", "gia đình" to "family", "bạn bè" to "friend",
        "màu xanh" to "blue", "ngôi nhà" to "house", "con chim" to "bird",
        "quả chuối" to "banana", "cây bút" to "pen", "bông hoa" to "flower",
        "ngôi sao" to "star", "mặt trăng" to "moon", "sữa" to "milk"
    )

    fun generateQuestion(): MathQuestion {
        if (Random.nextInt(3) == 0) {
            val (vi, en) = words.random()
            val wrong = words.map { it.second }.filter { it != en }.distinct().shuffled().take(2)
            return MathQuestion("\"$vi\" tiếng Anh là gì?", en, (wrong + en).shuffled())
        }

        val grade = Rules.num(Rules.prefs(context), "grade", 1)
        val max = if (grade <= 1) 20 else 100
        val a = Random.nextInt(1, max)
        val b = Random.nextInt(0, a + 1)

        val (prompt, answer) = when {
            grade >= 3 && Random.nextInt(3) == 0 -> {
                val x = Random.nextInt(2, 10)
                val y = Random.nextInt(1, 11)
                "$x × $y = ?" to x * y
            }
            grade >= 3 && Random.nextInt(3) == 0 -> {
                val y = Random.nextInt(2, 10)
                val ans = Random.nextInt(2, 10)
                "${y * ans} ÷ $y = ?" to ans
            }
            Random.nextBoolean() -> "$b + ${a - b} = ?" to a
            else -> "$a - $b = ?" to a - b
        }

        val wrong = listOf(-4, -3, -2, -1, 1, 2, 3, 4, 10)
            .map { answer + it }
            .filter { it >= 0 && it != answer }
            .distinct()
            .shuffled()
            .take(2)

        return MathQuestion(prompt, answer.toString(), (wrong + answer).map { it.toString() }.shuffled())
    }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun remainingBonusPlaysToday(): Int {
        val today = todayKey()
        val savedDate = prefs.getString("bonus_date", today)
        val used = if (savedDate == today) prefs.getInt("bonus_count", 0) else 0
        return (getMaxDailyBonusCount() - used).coerceAtLeast(0)
    }

    fun consumeBonusPlay(): Boolean {
        val maxPlays = getMaxDailyBonusCount()
        if (maxPlays <= 0) return false
        val today = todayKey()
        val savedDate = prefs.getString("bonus_date", today)
        val used = if (savedDate == today) prefs.getInt("bonus_count", 0) else 0
        if (used >= maxPlays) return false
        prefs.edit().putString("bonus_date", today).putInt("bonus_count", used + 1).commit()
        return true
    }
}
