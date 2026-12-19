package com.industrial.simulator.cabinet.teacher

/** Everything the teacher can notice about the student's work. */
enum class EventType {
    SESSION_START, LESSON_OPENED,
    PART_SELECTED, TERMINAL_SELECTED, PART_ADDED, PART_REMOVED, PART_MOVED, PART_ROTATED, WRONG_PART,
    WIRE_ADDED, WIRE_CORRECT, WIRE_SUSPECT, WIRE_SHORT, WIRE_REMOVED, WIRE_REROUTED, MISTAKE_FIXED, MISTAKE_REPEATED,
    PROBE_USED,
    SIM_STARTED, SIM_STOPPED, BUTTON_PRESSED, SWITCH_CHANGED, PROTECTION_TRIPPED, SIM_FAULT,
    COIL_PULLED, COIL_DROPPED, MOTOR_RUNNING, MOTOR_STOPPED,
    ATTEMPT_FAILED, CIRCUIT_COMPLETED,
    IDLE, HELP_REQUESTED,
}

enum class Severity { INFO, NOTICE, WARNING, CRITICAL }

/** One standard record per observed behaviour. Created by [TeacherObserver], consumed by [TeacherBrain]. */
data class TeacherEvent(
    val eventType: EventType,
    val timestamp: Long,
    val componentId: Int? = null,
    val componentType: String? = null,
    val terminal: String? = null,
    val relatedComponent: Int? = null,
    val previousState: String? = null,
    val currentState: String? = null,
    val severity: Severity = Severity.INFO,
    val metadata: Map<String, String> = emptyMap(),
    /** Evidence-backed finding attached by the observer when the event is about a mistake. */
    val diagnosis: Diagnosis? = null,
)

/** What the student asked for with the on-screen buttons (there is no voice input). */
enum class HelpKind { GUIDE, CAUSE, PART_FUNCTION, CHECK, EXAMPLE, SIMPLER, EXPERT, QUESTION, MUTE, UNMUTE, REPEAT, STOP, SOLUTION, ANSWER,
    /** "No, explain it": explain the topic of the last sentence. */ EXPLAIN,
    /** "Yes, I know it": the learner already knows the topic of the last sentence. */ KNOWN }
