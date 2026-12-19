package com.industrial.simulator.simulation

import com.industrial.simulator.model.Project
import com.industrial.simulator.model.TerminalRef

/**
 * Independent of the UI. Groups terminals that are joined by wires into
 * equipotential nets (Union-Find). Wires only connect at terminals, so two
 * wires merely crossing on the canvas never create an electrical connection.
 * Phase 3 builds the circuit solver and component behaviours on top of this.
 */
class ElectricalNetwork(project: Project) {
    private val parent = HashMap<TerminalRef, TerminalRef>()

    private fun find(t: TerminalRef): TerminalRef {
        var r = parent.getOrPut(t) { t }
        while (parent[r] != r) r = parent[r]!!
        parent[t] = r
        return r
    }

    init {
        project.wires.forEach { w ->
            val a = find(w.start); val b = find(w.end)
            if (a != b) parent[a] = b
        }
    }

    fun netOf(t: TerminalRef): TerminalRef = find(t)
    fun connected(a: TerminalRef, b: TerminalRef) = find(a) == find(b)
}
