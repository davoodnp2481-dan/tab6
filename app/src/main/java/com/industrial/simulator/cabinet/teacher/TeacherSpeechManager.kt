package com.industrial.simulator.cabinet.teacher

data class Utterance(val id: Long, val text: String, val tone: Tone, val priority: Priority, val key: String, val direct: Boolean, val queuedAt: Long)

/**
 * The only way anything gets spoken. It decides ordering, interruption and spacing so the teacher never turns
 * into a constant loudspeaker: one voice at a time, important messages cut in, unimportant ones are dropped
 * instead of queueing up, and the student can stop everything.
 */
class TeacherSpeechManager(
    private val engine: VoiceEngine,
    private val rules: TeacherRules,
    private val settings: () -> TeacherConfig,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onState: (speaking: Boolean, current: Utterance?) -> Unit = { _, _ -> },
) {
    private val lock = Any()
    private val queue = ArrayList<Utterance>()
    private val recent = LinkedHashMap<String, Long>()
    private var current: Utterance? = null
    private var interrupted: Utterance? = null
    private var lastEndedAt = 0L
    private var seq = 0L
    var last: Utterance? = null; private set

    val speaking: Boolean get() = synchronized(lock) { current != null }

    enum class Result { SPOKEN, QUEUED, DROPPED_DUPLICATE, DROPPED_BUSY, DROPPED_MUTED }

    fun submit(text: String, tone: Tone, priority: Priority, key: String = text, direct: Boolean = false, force: Boolean = false): Result {
        val now = clock()
        val cfg = settings()
        val u = synchronized(lock) {
            if (!cfg.enabled) return Result.DROPPED_MUTED
            if (!direct && (cfg.muted || !cfg.autoSpeech)) return Result.DROPPED_MUTED
            val norm = text.trim()
            if (!force) {
                recent[norm]?.let { if (now - it < (if (priority == Priority.CRITICAL) 20_000L else rules.dedupeMs)) return Result.DROPPED_DUPLICATE }
                if (current?.text?.trim() == norm || queue.any { it.text.trim() == norm }) return Result.DROPPED_DUPLICATE
            }
            Utterance(++seq, norm, tone, priority, key, direct, now)
        }
        synchronized(lock) {
            val cur = current
            if (cur != null) {
                if (u.priority.rank < cur.priority.rank) {
                    // more important: cut the current one; keep it for resuming when it was a real explanation
                    interrupted = if (cur.priority.rank in 1..Priority.EXPLAIN.rank) cur else null
                    current = null
                    engine.stop()
                } else {
                    if (u.priority.rank > Priority.EXPLAIN.rank || queue.size >= rules.maxQueue) return Result.DROPPED_BUSY
                    queue.add(u); queue.sortWith(compareBy({ it.priority.rank }, { it.queuedAt }))
                    return Result.QUEUED
                }
            }
            queue.add(u); queue.sortWith(compareBy({ it.priority.rank }, { it.queuedAt }))
        }
        pump()
        return if (synchronized(lock) { current?.id == u.id }) Result.SPOKEN else Result.QUEUED
    }

    /** Call regularly (about once a second): expires old items and starts the next one after the quiet gap. */
    fun tick() {
        val now = clock()
        synchronized(lock) { queue.removeAll { it.priority != Priority.CRITICAL && !it.direct && now - it.queuedAt > rules.queueTtlMs } }
        pump()
    }

    private fun pump() {
        val next: Utterance
        synchronized(lock) {
            if (current != null || queue.isEmpty()) return
            val head = queue.first()
            val urgent = head.priority.rank <= Priority.DIRECT.rank
            if (!urgent && clock() - lastEndedAt < rules.minGapMs) return
            next = queue.removeAt(0)
            current = next
            last = next
            recent[next.text] = clock()
            while (recent.size > 50) recent.remove(recent.keys.first())
        }
        onState(true, next)
        val cfg = settings()
        engine.speak(SpeechNormalizer.normalize(next.text), next.tone, cfg.rate, cfg.volume) { finished(next.id) }
    }

    private fun finished(id: Long) {
        var resume: Utterance? = null
        synchronized(lock) {
            if (current?.id != id) return            // it was cut by something more important
            current = null; lastEndedAt = clock()
            if (queue.isEmpty()) { resume = interrupted?.takeIf { clock() - it.queuedAt < 20_000L }; interrupted = null }
        }
        onState(false, null)
        resume?.let { submit(it.text, it.tone, it.priority, it.key, it.direct, force = true) }
        pump()
    }

    /** Stops speaking and forgets everything waiting (the student's stop button). */
    fun stop() {
        synchronized(lock) { queue.clear(); interrupted = null; current = null; lastEndedAt = clock() }
        engine.stop()
        onState(false, null)
    }

    fun repeatLast(): Result? = last?.let { submit(it.text, it.tone, Priority.DIRECT, it.key, direct = true, force = true) }

    /** Drops one waiting message or stops it if it is the one being spoken. */
    fun cancel(key: String) {
        val wasCurrent = synchronized(lock) {
            queue.removeAll { it.key == key }
            (current?.key == key).also { if (it) current = null }
        }
        if (wasCurrent) { engine.stop(); onState(false, null); pump() }
    }

    fun release() { stop(); engine.release() }
}
