package com.industrial.simulator.cabinet.teacher

/**
 * All timing and gating numbers of the teacher in one place, so "how talkative is the teacher" is a single,
 * testable policy. Times are in milliseconds.
 */
class TeacherRules(private val intervention: () -> Intervention = { Intervention.MEDIUM }) {
    /** Quiet time after the last utterance before another automatic one may start. */
    val minGapMs get() = when (intervention()) { Intervention.LOW -> 9000L; Intervention.MEDIUM -> 5000L; Intervention.HIGH -> 3000L }

    /** The same topic is not explained again inside this window (unless the student asks). */
    val topicCooldownMs get() = when (intervention()) { Intervention.LOW -> 180_000L; Intervention.MEDIUM -> 90_000L; Intervention.HIGH -> 45_000L }

    /** A minor mistake is only commented on after the student has stopped acting for this long. */
    val settleMs get() = when (intervention()) { Intervention.LOW -> 3500L; Intervention.MEDIUM -> 2200L; Intervention.HIGH -> 1500L }

    /** More than [burstEvents] actions inside [burstWindowMs] = the student is working fast: do not interrupt. */
    val burstEvents = 6
    val burstWindowMs = 3000L

    /** No activity for this long = offer help (once; later offers are spaced by [idleRepeatMs]). */
    val idleAfterMs = 45_000L
    val idleRepeatMs = 300_000L
    val maxIdleOffersPerSession = 2

    /** The same sentence is not spoken again inside this window. */
    val dedupeMs = 120_000L

    /** A queued utterance older than this is dropped instead of being said late. */
    val queueTtlMs = 40_000L
    val maxQueue = 2

    val praiseGapMs get() = when (intervention()) { Intervention.LOW -> 240_000L; Intervention.MEDIUM -> 90_000L; Intervention.HIGH -> 45_000L }

    /** Whether an automatic message of this priority is allowed at the current intervention level. */
    fun allows(p: Priority) = when (intervention()) {
        Intervention.LOW -> p.rank <= Priority.MISTAKE.rank
        Intervention.MEDIUM -> p.rank <= Priority.PRAISE.rank
        Intervention.HIGH -> true
    }
}
