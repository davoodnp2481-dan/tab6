package com.industrial.simulator.cabinet.teacher

import kotlin.random.Random

/**
 * Builds the teacher's sentences from verified facts (diagnoses, knowledge) and the personality's phrase bank.
 * It never invents a technical claim: every technical sentence comes from a [Diagnosis] or a [KnowledgeEntry].
 */
class TeacherDialogue(private val personality: Personality, private val knowledge: KnowledgeBase, seed: Long = 7L) {
    private val rnd = Random(seed)
    private val last = HashMap<String, Int>()

    /** One variant of [key], different from the one used last time when possible. */
    fun say(key: String, vars: Map<String, String> = emptyMap()): String {
        val v = personality.bank.variants(key)
        if (v.isEmpty()) return ""
        var i = rnd.nextInt(v.size)
        if (v.size > 1 && i == last[key]) i = (i + 1) % v.size
        last[key] = i
        return fill(v[i], vars)
    }

    private fun fill(t: String, vars: Map<String, String>): String = vars.entries.fold(t) { s, (k, x) -> s.replace("{$k}", x) }

    fun greeting(p: LearningProfile, daysAway: Int): String {
        if (p.isNew) return say("greet_new")
        val base = if (daysAway >= 2) say("greet_back_days", mapOf("days" to "$daysAway")) else say("greet_back")
        val weak = p.weakTopics.firstOrNull()
        return if (weak != null) base + " " + say("greet_review", mapOf("topic" to knowledge.title(weak))) else base
    }

    private fun hedge(d: Diagnosis) = when {
        d.confidence >= 0.85f -> say("hint_certain")
        d.confidence >= 0.6f -> say("hint_likely")
        else -> say("hint_maybe")
    }

    private fun firstSentences(t: String, n: Int): String {
        val parts = t.split(Regex("(?<=[.!؟?])\\s+"))
        return parts.take(n).joinToString(" ")
    }

    /** The finding explained in one of the three tutoring styles, at the student's level. */
    fun forDiagnosis(d: Diagnosis, mode: TeachMode, level: Level): String {
        val sb = StringBuilder()
        if (d.safetyFirst && mode != TeachMode.HINT) sb.append(say("safety_first")).append(' ')
        when (mode) {
            TeachMode.HINT -> sb.append(if (d.confidence < 0.6f) "ابتدا این قسمت را بررسی کن: " else "").append(d.hint)
            TeachMode.TEACH -> {
                sb.append(hedge(d)).append(' ').append(d.cause).append(' ')
                val k = if (level == Level.BASIC) null else knowledge.explain(d.topic, level)
                sb.append(if (k != null) firstSentences(k.text, 2) else d.lesson)
            }
            TeachMode.SOLVE -> {
                sb.append(hedge(d)).append(' ').append(d.cause).append(" محل مشکل: ").append(d.location).append(". راه‌حل: ").append(d.fix)
                if (d.confidence < 0.6f) sb.append(" اگر بعد از این هم درست نشد، مسیر برق را دوباره از ابتدا بررسی کن.")
            }
        }
        return sb.toString().replace("  ", " ").trim()
    }

    fun topicExplanation(topic: String, level: Level, withExample: Boolean = true): String? {
        val k = knowledge.explain(topic, level) ?: return null
        return if (withExample && k.example.isNotBlank()) k.text + " " + k.example else k.text
    }

    fun example(topic: String, level: Level): String? = knowledge.explain(topic, level)?.example?.takeIf { it.isNotBlank() }

    fun partFunction(kind: String, title: String, level: Level): String? {
        val k = knowledge.explain(KnowledgeBase.topicOfPart(kind), level) ?: return null
        return "$title: " + firstSentences(k.text, if (level == Level.BASIC) 2 else 3)
    }

    /** "می‌دونی که …؟" built from the first sentence of the topic's explanation. */
    fun didYouKnow(topic: String, level: Level): String? {
        val k = knowledge.explain(topic, level) ?: return null
        val s1 = firstSentences(k.text, 1).trim().trimEnd('.', '؟', '!', '?')
        return if (s1.length < 12) null else "می‌دونی که $s1؟"
    }

    fun question(topic: String, level: Level): Pair<String, String>? {
        val k = knowledge.question(topic, level) ?: return null
        return (say("ask_intro") + " " + k.question) to k.answer
    }
}
