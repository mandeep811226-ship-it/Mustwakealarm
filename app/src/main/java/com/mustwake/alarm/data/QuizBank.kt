package com.mustwake.alarm.data

import kotlin.random.Random

data class MathProblem(
    val expression: String,
    val answer: Int
)

data class QuizQuestion(
    val question: String,
    val options: List<String>,
    val correctIndex: Int
)

object QuizBank {

    // Generates fresh random arithmetic equations every time with no fixed question list
    fun generateMathProblem(difficulty: Difficulty): MathProblem {
        return when (difficulty) {
            Difficulty.EASY -> {
                val a = Random.nextInt(12, 50)
                val b = Random.nextInt(11, 45)
                if (Random.nextBoolean()) {
                    MathProblem("$a + $b", a + b)
                } else {
                    val max = maxOf(a, b)
                    val min = minOf(a, b)
                    MathProblem("$max - $min", max - min)
                }
            }
            Difficulty.MEDIUM -> {
                val a = Random.nextInt(15, 65)
                val b = Random.nextInt(14, 55)
                val c = Random.nextInt(5, 25)
                MathProblem("$a + $b - $c", a + b - c)
            }
            Difficulty.HARD -> {
                val a = Random.nextInt(6, 16)
                val b = Random.nextInt(7, 15)
                val c = Random.nextInt(15, 60)
                MathProblem("($a × $b) + $c", (a * b) + c)
            }
            Difficulty.EXTREME -> {
                val a = Random.nextInt(12, 24)
                val b = Random.nextInt(6, 14)
                val c = Random.nextInt(25, 95)
                MathProblem("($a × $b) - $c", (a * b) - c)
            }
        }
    }

    private val defaultQuestions = listOf(
        QuizQuestion(
            "Which planet is known as the Red Planet?",
            listOf("Venus", "Mars", "Jupiter", "Saturn"),
            1
        ),
        QuizQuestion(
            "What is the chemical symbol for Gold?",
            listOf("Ag", "Gd", "Au", "Go"),
            2
        ),
        QuizQuestion(
            "Which gas do plants absorb from the atmosphere for photosynthesis?",
            listOf("Oxygen", "Nitrogen", "Carbon Dioxide", "Hydrogen"),
            2
        ),
        QuizQuestion(
            "What is the largest ocean on Earth?",
            listOf("Atlantic Ocean", "Indian Ocean", "Arctic Ocean", "Pacific Ocean"),
            3
        ),
        QuizQuestion(
            "How many bones are in an adult human body?",
            listOf("186", "206", "226", "256"),
            1
        ),
        QuizQuestion(
            "Which element has the atomic number 1?",
            listOf("Helium", "Oxygen", "Hydrogen", "Carbon"),
            2
        ),
        QuizQuestion(
            "What is the speed of light approximately in km/s?",
            listOf("150,000 km/s", "300,000 km/s", "450,000 km/s", "600,000 km/s"),
            1
        ),
        QuizQuestion(
            "Which organ in the human body produces insulin?",
            listOf("Liver", "Kidney", "Pancreas", "Stomach"),
            2
        ),
        QuizQuestion(
            "What is the capital of Australia?",
            listOf("Sydney", "Melbourne", "Canberra", "Perth"),
            2
        ),
        QuizQuestion(
            "Which vitamin is produced when human skin is exposed to sunlight?",
            listOf("Vitamin A", "Vitamin B12", "Vitamin C", "Vitamin D"),
            3
        ),
        QuizQuestion(
            "What is the hardest natural substance on Earth?",
            listOf("Quartz", "Titanium", "Diamond", "Graphene"),
            2
        ),
        QuizQuestion(
            "Which blood type is known as the universal donor?",
            listOf("A+", "AB+", "O-", "B-"),
            2
        ),
        QuizQuestion(
            "What does 'HTTP' stand for?",
            listOf(
                "HyperText Transfer Protocol",
                "High Transmission Text Program",
                "Hyperlink Terminal Transfer Process",
                "Host Transfer Text Protocol"
            ),
            0
        ),
        QuizQuestion(
            "Which continent has the largest land area?",
            listOf("Africa", "North America", "Asia", "Europe"),
            2
        ),
        QuizQuestion(
            "What is the powerhouse of the cell?",
            listOf("Nucleus", "Ribosome", "Mitochondria", "Golgi Body"),
            2
        )
    )

    fun getRandomQuestions(count: Int): List<QuizQuestion> {
        val result = mutableListOf<QuizQuestion>()
        while (result.size < count) {
            result.addAll(defaultQuestions.shuffled())
        }
        return result.take(count)
    }
}
