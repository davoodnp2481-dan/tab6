package com.industrial.simulator.cabinet.teacher

enum class Level(val fa: String) {
    BASIC("مقدماتی"), MID("متوسط"), ADVANCED("پیشرفته");
    fun lower() = if (this == ADVANCED) MID else BASIC
    fun higher() = if (this == BASIC) MID else ADVANCED
}

/** What the teacher currently believes about the student. Built from [TeacherMemory]; never guessed. */
data class LearningProfile(
    val level: Level = Level.BASIC,
    val completed: Int = 0,
    val failed: Int = 0,
    val hintsUsed: Int = 0,
    val sessions: Int = 0,
    val weakTopics: List<String> = emptyList(),
    val strongTopics: List<String> = emptyList(),
    val lastActive: Long = 0L,
) {
    val isNew get() = sessions <= 1 && completed == 0 && failed == 0
}
