package com.industrial.simulator.cabinet.teacher

data class KnowledgeEntry(
    val topic: String, val level: Level, val title: String, val keywords: List<String>,
    val text: String, val example: String = "", val question: String = "", val answer: String = "",
)

/** Persian industrial-electricity knowledge, three levels per topic, searchable. Loaded from assets/teacher/knowledge. */
class KnowledgeBase(val entries: List<KnowledgeEntry>) {
    private val byTopic = entries.groupBy { it.topic }

    fun topics(): List<String> = byTopic.keys.toList()
    fun has(topic: String) = topic in byTopic
    fun title(topic: String): String = byTopic[topic]?.firstOrNull()?.title ?: topic

    /** The entry for [level]; when that level is missing the closest one is used. */
    fun explain(topic: String, level: Level): KnowledgeEntry? {
        val list = byTopic[topic] ?: return null
        return list.firstOrNull { it.level == level }
            ?: list.minByOrNull { kotlin.math.abs(it.level.ordinal - level.ordinal) }
    }

    fun search(query: String, level: Level? = null, limit: Int = 3): List<KnowledgeEntry> {
        val words = normalize(query).split(' ').filter { it.length >= 2 }.toSet()
        if (words.isEmpty()) return emptyList()
        return entries.filter { level == null || it.level == level }.map { e ->
            val kw = e.keywords.map { normalize(it) }
            val title = normalize(e.title)
            val body = normalize(e.text)
            var score = 0
            for (w in words) {
                if (kw.any { it == w }) score += 4 else if (kw.any { it.contains(w) }) score += 2
                if (title.contains(w)) score += 2
                if (body.contains(w)) score += 1
            }
            e to score
        }.filter { it.second > 0 }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    /** Teaching question for a topic at a level; null when the topic has none. */
    fun question(topic: String, level: Level): KnowledgeEntry? {
        val list = byTopic[topic].orEmpty().filter { it.question.isNotBlank() }
        return list.firstOrNull { it.level == level } ?: list.minByOrNull { kotlin.math.abs(it.level.ordinal - level.ordinal) }
    }

    fun topicsWithQuestions() = byTopic.filterValues { l -> l.any { it.question.isNotBlank() } }.keys.toList()

    companion object {
        /** Which topic explains a part (cabinet Kind name). */
        fun topicOfPart(kind: String) = when (kind) {
            "CONTACTOR" -> "contactor"; "AUX" -> "aux_relay"; "THERMAL" -> "thermal"; "TIMER" -> "timer"
            "MCB1", "MCB3" -> "fuse_mcb"; "MCCB" -> "mccb"; "RCD", "EBAR" -> "earth_protection"
            "START", "STOP", "BSS", "BSTART", "BSTOP" -> "start_stop"; "MOTOR" -> "motor_start"
            "GLAND", "NBAR" -> "phase_neutral"; "TERMINAL" -> "wiring_method"; "RAIL", "DUCT" -> "installation"
            "PROBE" -> "testing_commissioning"; "VOLT" -> "electrical_basics"; else -> "basics"
        }

        fun normalize(s: String): String {
            val b = StringBuilder()
            for (ch in s) b.append(when (ch) {
                'ي' -> 'ی'; 'ك' -> 'ک'; '‌' -> ' '; '،', '.', ',', '؟', '?', '!', ':', '؛', '-', '(', ')', '«', '»' -> ' '
                in '۰'..'۹' -> '0' + (ch - '۰'); in '٠'..'٩' -> '0' + (ch - '٠')
                else -> ch.lowercaseChar()
            })
            return b.toString().split(' ').filter { it.isNotEmpty() }.joinToString(" ")
        }

        /**
         * Text format (easy to extend by hand):
         *   # topic: contactor
         *   title: کنتاکتور
         *   keywords: کنتاکتور, بوبین
         *   [basic] / [mid] / [advanced]
         *   free text lines, then optional  مثال: / سؤال: / پاسخ:  lines
         */
        fun parse(src: String): KnowledgeBase {
            val out = ArrayList<KnowledgeEntry>()
            var topic: String? = null; var title = ""; var keys = emptyList<String>()
            var level: Level? = null
            val text = StringBuilder(); var ex = ""; var q = ""; var a = ""
            fun flush() {
                val t = topic; val l = level
                if (t != null && l != null && text.isNotBlank()) out += KnowledgeEntry(t, l, title, keys, text.toString().trim(), ex.trim(), q.trim(), a.trim())
                text.clear(); ex = ""; q = ""; a = ""
            }
            for (raw in src.lineSequence()) {
                val line = raw.trim()
                when {
                    line.isEmpty() || line.startsWith("//") -> {}
                    line.startsWith("# topic:") -> { flush(); level = null; topic = line.removePrefix("# topic:").trim(); title = ""; keys = emptyList() }
                    line.startsWith("title:") && level == null -> title = line.removePrefix("title:").trim()
                    line.startsWith("keywords:") && level == null -> keys = line.removePrefix("keywords:").split(',', '،').map { it.trim() }.filter { it.isNotEmpty() }
                    line == "[basic]" || line == "[mid]" || line == "[advanced]" -> {
                        flush(); level = when (line) { "[basic]" -> Level.BASIC; "[mid]" -> Level.MID; else -> Level.ADVANCED }
                    }
                    line.startsWith("مثال:") -> ex = line.removePrefix("مثال:")
                    line.startsWith("سؤال:") -> q = line.removePrefix("سؤال:")
                    line.startsWith("پاسخ:") -> a = line.removePrefix("پاسخ:")
                    else -> text.append(if (text.isEmpty()) "" else " ").append(line)
                }
            }
            flush()
            return KnowledgeBase(out)
        }
    }
}
