package com.mustwake.alarm.data

import java.util.Base64

/** Compact, versioned snapshot for restoring an in-flight mission after process death. */
data class MissionProgress(
    val kind: String,
    val index: Int,
    val total: Int,
    val input: String = "",
    val expression: String = "",
    val answer: Int = 0,
    val questions: List<QuizQuestion> = emptyList()
) {
    fun encode(): String {
        fun enc(value: String): String = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.toByteArray(Charsets.UTF_8))
        val questionData = questions.joinToString(";") { question ->
            listOf(
                enc(question.question),
                question.options.joinToString(",") { enc(it) },
                question.correctIndex.toString()
            ).joinToString("~")
        }
        return listOf("v1", kind, index.toString(), total.toString(), enc(input),
            enc(expression), answer.toString(), questionData).joinToString("|")
    }

    companion object {
        fun decode(raw: String?): MissionProgress? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
            fun dec(value: String): String = String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
            val parts = raw.split('|', limit = 8)
            require(parts.size == 8 && parts[0] == "v1")
            val questions = if (parts[7].isBlank()) emptyList() else parts[7].split(';').map { item ->
                val fields = item.split('~')
                require(fields.size == 3)
                QuizQuestion(dec(fields[0]), fields[1].split(',').map(::dec), fields[2].toInt())
            }
            MissionProgress(parts[1], parts[2].toInt(), parts[3].toInt(),
                dec(parts[4]), dec(parts[5]), parts[6].toInt(), questions)
            }.getOrNull()
        }
    }
}
