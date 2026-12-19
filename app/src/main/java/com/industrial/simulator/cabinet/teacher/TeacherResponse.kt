package com.industrial.simulator.cabinet.teacher

enum class Reaction { SILENT, GREETING, WARNING, HINT, EXPLANATION, PRAISE, SIM_REPORT, IDLE_OFFER, ANSWER, QUESTION, EVALUATION }

enum class Tone { FRIENDLY, CALM, ALERT, ENCOURAGING }

/** Lower rank = more important. */
enum class Priority(val rank: Int) { CRITICAL(0), DIRECT(1), MISTAKE(2), EXPLAIN(3), PRAISE(4), INFO(5) }

/** The three tutoring styles: a clue, the concept, or the full solution. */
enum class TeachMode { HINT, TEACH, SOLVE }

/** The brain's complete answer to one situation. [speak] = false means "stay quiet" (the text may still be shown). */
data class TeacherResponse(
    val speak: Boolean,
    val reaction: Reaction,
    val text: String = "",
    val detail: Level = Level.BASIC,
    val tone: Tone = Tone.FRIENDLY,
    val priority: Priority = Priority.INFO,
    val estimatedMs: Long = 0L,
    val eventType: EventType? = null,
    val highlights: List<HighlightTarget> = emptyList(),
    val diagnosis: Diagnosis? = null,
    val topic: String? = null,
    val mode: TeachMode? = null,
    /** Why the teacher spoke or stayed silent (for tests and for the debug view). */
    val reason: String = "",
    /** Spoken because the student asked for it; allowed even while automatic speech is muted. */
    val direct: Boolean = false,
    /** Cooldown / dedupe key: the same key is not spoken again too soon. */
    val key: String = "",
) {
    companion object {
        fun silent(reason: String, event: EventType? = null) = TeacherResponse(false, Reaction.SILENT, reason = reason, eventType = event)

        /** Rough speaking time of a Persian text at normal rate. */
        fun estimate(text: String, rate: Float = 1f): Long = (text.length * 1000L / (13f * rate.coerceAtLeast(0.3f))).toLong() + 400L
    }
}
