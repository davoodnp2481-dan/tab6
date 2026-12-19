package com.industrial.simulator.project

import com.industrial.simulator.model.Project
import com.industrial.simulator.model.TerminalRef
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Structured JSON (.industrial files). Unknown keys are ignored for forward compatibility. */
object ProjectSerializer {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(p: Project): String = json.encodeToString(p)
    /** Parts removed from the library are replaced by the closest remaining part, or dropped together with their wires. */
    private val legacy = mapOf("cb1" to "mcb1", "mpcb3" to "mcb3", "bell" to "buzzer", "siren" to "buzzer")
    private val ncToNo = mapOf("limit_nc" to "limit_no", "prox_nc" to "prox_no", "press_nc" to "press_no", "float_nc" to "float_no")
    private val removed = setOf("motordc", "src_dcp", "src_dcn", "src_24v", "src_0v")

    fun decode(text: String): Project {
        val p: Project = json.decodeFromString(text)
        if (p.components.none { it.type in legacy || it.type in ncToNo || it.type in removed }) return p
        val gone = p.components.filter { it.type in removed }.map { it.id }.toSet()
        val ncIds = p.components.filter { it.type in ncToNo }.map { it.id }.toSet()
        fun fix(r: TerminalRef) = if (r.componentId in ncIds)
            r.copy(terminal = when (r.terminal) { "11" -> "13"; "12" -> "14"; else -> r.terminal }) else r
        val comps = p.components.filter { it.id !in gone }
            .map { c -> (legacy[c.type] ?: ncToNo[c.type])?.let { c.copy(type = it) } ?: c }
        val wires = p.wires.filter { it.start.componentId !in gone && it.end.componentId !in gone }
            .map { it.copy(start = fix(it.start), end = fix(it.end)) }
        return p.copy(components = comps, wires = wires)
    }
}
