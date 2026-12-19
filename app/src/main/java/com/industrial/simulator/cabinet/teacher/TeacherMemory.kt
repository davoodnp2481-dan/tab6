package com.industrial.simulator.cabinet.teacher

data class TopicStat(
    val topic: String, val successes: Int = 0, val errors: Int = 0, val hints: Int = 0,
    val lastSeen: Long = 0L, val lastError: Long = 0L,
) {
    /** Needs review: more than one slip and slips outweigh successes. */
    val weak get() = errors >= 2 && errors > successes
    val strong get() = successes >= 3 && successes >= errors * 2
}

/** Persistent storage contract. SQLite on the phone ([SqliteTeacherStore]), memory in tests. */
interface TeacherStore {
    fun topics(): List<TopicStat>
    fun putTopic(t: TopicStat)
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun clearAll()
}

class InMemoryTeacherStore : TeacherStore {
    private val t = HashMap<String, TopicStat>()
    private val kv = HashMap<String, String>()
    override fun topics() = t.values.toList()
    override fun putTopic(t: TopicStat) { this.t[t.topic] = t }
    override fun get(key: String) = kv[key]
    override fun put(key: String, value: String) { kv[key] = value }
    override fun clearAll() { t.clear(); kv.clear() }
}

data class SessionInfo(val isNew: Boolean, val daysAway: Int)

/**
 * The teacher's long-term memory of the student: lessons done, repeated mistakes, topics to review, estimated
 * level. Only what was actually observed is stored; nothing leaves the phone. Cleared only on the student's request.
 */
class TeacherMemory(private val store: TeacherStore, private val clock: () -> Long = System::currentTimeMillis) {
    private fun num(key: String) = store.get(key)?.toLongOrNull() ?: 0L
    private fun inc(key: String, by: Long = 1) = store.put(key, (num(key) + by).toString())

    fun startSession(): SessionInfo {
        val last = num("last_active"); val now = clock()
        val first = num("sessions") == 0L
        inc("sessions")
        store.put("last_active", now.toString())
        return SessionInfo(first, if (last == 0L) 0 else ((now - last) / 86_400_000L).toInt())
    }

    fun touch() = store.put("last_active", clock().toString())

    private fun stat(topic: String) = store.topics().firstOrNull { it.topic == topic } ?: TopicStat(topic)

    fun recordMistake(topic: String) {
        store.putTopic(stat(topic).let { it.copy(errors = it.errors + 1, lastSeen = clock(), lastError = clock()) })
        if (num("open_$topic") == 0L) { store.put("open_$topic", clock().toString()); store.put("hsince_$topic", "0") }   // the clock for "time until fixed"
    }

    fun recordSuccess(topic: String) {
        store.putTopic(stat(topic).let { it.copy(successes = it.successes + 1, lastSeen = clock()) })
        val opened = num("open_$topic")
        if (opened > 0L) {   // a mistake in this topic was open: this success is its correction
            inc("fixes_$topic"); inc("fixms_$topic", maxOf(0L, clock() - opened))
            if (num("hsince_$topic") == 0L) inc("indep_$topic") else inc("dep_$topic")
            store.put("open_$topic", "0")
        }
    }

    fun recordHint(topic: String?) {
        inc("hints")
        if (topic != null) { store.putTopic(stat(topic).let { it.copy(hints = it.hints + 1, lastSeen = clock()) }); inc("hsince_$topic") }
    }

    /** Which kind of help was given for the topic and how the student reacted next (see [recordSuccess]/[recordMistake]). */
    fun recordHintKind(topic: String?, kind: String) { if (topic != null) store.put("lasthint_$topic", kind) }

    fun markReviewed(topic: String) = store.put("last_reviewed", topic)
    fun lastReviewed(): String? = store.get("last_reviewed")

    /** What the memory knows about one topic beyond plain counts. */
    data class TopicExt(val fixes: Int, val avgFixSec: Int, val independent: Int, val dependent: Int, val lastHint: String?, val repeats: Int)
    fun ext(topic: String): TopicExt {
        val fixes = num("fixes_$topic").toInt()
        return TopicExt(fixes, if (fixes == 0) 0 else (num("fixms_$topic") / fixes / 1000).toInt(), num("indep_$topic").toInt(), num("dep_$topic").toInt(),
            store.get("lasthint_$topic"), stat(topic).errors)
    }

    /** Level of ONE topic: independent fixes raise it, many errors / dependence on hints lower it. Unknown topic -> [fallback]. */
    fun topicLevel(topic: String, fallback: Level): Level {
        val s = store.topics().firstOrNull { it.topic == topic } ?: return fallback
        val x = ext(topic)
        return when {
            s.errors >= 2 && s.errors > s.successes + x.independent -> Level.BASIC
            x.independent >= 3 && x.independent >= x.dependent * 2 && s.errors <= s.successes -> Level.ADVANCED
            s.successes + s.errors == 0 -> fallback
            x.independent >= 1 || s.successes >= 2 -> if (fallback == Level.BASIC) Level.MID else fallback
            else -> fallback
        }
    }

    /** [lesson] = lesson id or "free"; [unaided] = completed without any hint. */
    fun recordCompletion(lesson: String, ok: Boolean, unaided: Boolean, score: Int = 0) {
        if (ok) { inc("completed"); if (unaided) inc("completed_unaided"); store.put("done_$lesson", "1"); store.put("score_$lesson", maxOf(score.toLong(), num("score_$lesson")).toString()) }
        else inc("failed")
        touch()
    }

    fun isDone(lesson: String) = store.get("done_$lesson") == "1"
    fun hintsFor(lesson: String) = num("lesson_hints_$lesson").toInt()
    fun addLessonHint(lesson: String) = inc("lesson_hints_$lesson")
    fun resetLessonHints(lesson: String) = store.put("lesson_hints_$lesson", "0")

    fun weakTopics(n: Int = 3) = store.topics().filter { it.weak }.sortedByDescending { it.lastError }.take(n).map { it.topic }

    fun profile(): LearningProfile {
        val topics = store.topics()
        val completed = num("completed").toInt(); val failed = num("failed").toInt(); val sessions = num("sessions").toInt()
        val errors = topics.sumOf { it.errors }; val good = topics.sumOf { it.successes }
        var level = when { completed + sessions / 4 >= 6 -> Level.ADVANCED; completed + sessions / 4 >= 2 -> Level.MID; else -> Level.BASIC }
        // many slips relative to successes: explain at a simpler level, never harder
        if (errors > good * 3 / 2 + 2) level = level.lower()
        return LearningProfile(level, completed, failed, num("hints").toInt(), sessions,
            weakTopics(), topics.filter { it.strong }.map { it.topic }, num("last_active"))
    }

    fun clear() = store.clearAll()
}
