package com.industrial.simulator.cabinet.teacher

/** Sentence variants per situation, loaded from the personalities folder of assets/teacher. */
class PhraseBank(private val map: Map<String, List<String>>) {
    fun variants(key: String): List<String> = map[key].orEmpty()
    fun has(key: String) = map.containsKey(key)

    companion object {
        fun parse(src: String): PhraseBank {
            val m = LinkedHashMap<String, MutableList<String>>()
            var key: String? = null
            for (raw in src.lineSequence()) {
                val line = raw.trim()
                when {
                    line.isEmpty() || line.startsWith("//") -> {}
                    line.startsWith("[") && line.endsWith("]") -> { key = line.substring(1, line.length - 1); m.getOrPut(key) { mutableListOf() } }
                    key != null -> m.getValue(key).add(line)
                }
            }
            return PhraseBank(m)
        }
    }
}

/** The teacher's character: a name and the way it phrases things. More personalities = more files, no code change. */
data class Personality(val name: String, val bank: PhraseBank) {
    companion object { const val DEFAULT_NAME = "استاد مدار" }
}
