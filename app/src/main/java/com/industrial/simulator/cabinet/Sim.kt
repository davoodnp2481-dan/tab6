package com.industrial.simulator.cabinet

import com.industrial.simulator.model.Component
import com.industrial.simulator.model.Project
import com.industrial.simulator.model.TerminalRef
import com.industrial.simulator.model.Wire

/** Builds the circuit that the existing simulation engine solves. Wire ids are "w<index in allWires>". */
fun Cabinet.toProject(stopped: Set<Int> = emptySet()): Project {
    val comps = LinkedHashMap<String, Component>()
    fun comp(cid: String, ref: String, type: String, props: Map<String, String> = emptyMap()) =
        comps.getOrPut(cid) { Component(cid, ref, type, 0f, 0f, properties = props) }.id
    fun end(id: Int, n: String): TerminalRef? = resolveEnd(id, n, stopped) { cid, ref, type, props -> comp(cid, ref, type, props) }
    val wires = allWires().mapIndexedNotNull { n, l ->
        if (l.broken || item(l.a)?.dead == true || item(l.b)?.dead == true) return@mapIndexedNotNull null
        Wire("w$n", end(l.a, l.at) ?: return@mapIndexedNotNull null, end(l.b, l.bt) ?: return@mapIndexedNotNull null)
    }.toMutableList()
    // the thermal relay's blades sit inside contactor terminals 2, 4, 6
    for (t in items.filter { it.kind == Kind.THERMAL && it.host != null }) for ((a, b) in listOf("2" to "1", "4" to "3", "6" to "5"))
        wires += Wire("p${t.id}$a", end(t.host!!, a)!!, end(t.id, b)!!)
    // a contactor needs its coil even before the coil is wired
    items.filter { it.kind == Kind.CONTACTOR }.forEach { comp("${it.id}c", "K${it.id}", "coil") }
    return Project(components = comps.values.toList(), wires = wires)
}

/** SELECT tied to PH switches the timer dial from seconds to minutes. */
fun Cabinet.minutes(id: Int) = wires.any { it.a == id && it.b == id && setOf(it.at, it.bt) == setOf("SEL", "PH") }

/** Voltmeter modes: 0 R-S, 1 S-T, 2 T-R, 3 R-N, 4 S-N, 5 T-N. */
val VOLT_MODES = listOf("R-S", "S-T", "T-R", "R-N", "S-N", "T-N")

/** Instantaneous voltage between the two terminals chosen by [mode]; 0 unless both terminals carry a supply label. */
fun Cabinet.voltmeterReading(id: Int, termLabels: Map<String, Set<String>>?, mode: Int = 0): Float {
    if (termLabels == null) return 0f
    fun pot(l: String): Pair<Double, Double> = when (l) {
        "L", "L1" -> 220.0 to 0.0
        "L2" -> -110.0 to -190.526
        "L3" -> -110.0 to 190.526
        else -> 0.0 to 0.0
    }
    fun at(t: String): Pair<Double, Double>? {
        val labels = simTerminal(id, t)?.let { termLabels[it] }.orEmpty()
        if (labels.isEmpty()) return null
        return labels.map { pot(it) }.maxByOrNull { Math.hypot(it.first, it.second) }
    }
    val (x, y) = when (mode.coerceIn(0, 5)) {
        0 -> "R" to "S"; 1 -> "S" to "T"; 2 -> "T" to "R"; 3 -> "R" to "N"; 4 -> "S" to "N"; else -> "T" to "N"
    }
    val a = at(x) ?: return 0f
    val b = at(y) ?: return 0f
    return Math.hypot(a.first - b.first, a.second - b.second).toFloat()
}

private fun Cabinet.resolveEnd(id: Int, n: String, stopped: Set<Int>, mk: (String, String, String, Map<String, String>) -> String): TerminalRef? {
    fun comp(cid: String, ref: String, type: String) = mk(cid, ref, type, emptyMap())
    fun timer(i: Item) = mapOf("preset" to (i.setting * (if (minutes(i.id)) 60 else 1)).toString())
    val i = item(id) ?: return null
    val k = "K$id"
    return when (i.kind) {
        Kind.CONTACTOR -> when (n) {
            "A1", "A2" -> TerminalRef(comp("${id}c", k, "coil"), n)
            "13", "14" -> TerminalRef(comp("${id}n", k, "contact_no"), n)
            else -> TerminalRef(comp("${id}p", k, "contactor3"), n)
        }
        Kind.AUX -> {
            val pole = n.take(1)
            val no = n.take(1) == "1" || n.take(1) == "3"
            val first = n.endsWith("3") && pole == "1" || n.endsWith("1") || n == "33"
            TerminalRef(comp("${id}a$pole", "K${i.host}", if (no) "contact_no" else "contact_nc"),
                if (no) (if (first) "13" else "14") else (if (first) "21" else "22"))
        }
        // a held STOP button separates terminal 96 from the relay's closed contact
        Kind.THERMAL -> if (n == "96" && id in stopped) TerminalRef(comp("x$id", "X$id", "terminal"), "1") else TerminalRef(comp("$id", "F$id", "thermal_unit"), n)
        // the three-phase motor has the real six-terminal box (star / delta); the single-phase one has L, N and PE
        Kind.MOTOR -> TerminalRef(comp("$id", "M$id", "motor3_6"), n)
        Kind.MOTOR1 -> TerminalRef(comp("$id", "M$id", "motor1"), when (n) { "L" -> "U1"; "N" -> "U2"; else -> n })
        Kind.TIMER -> when (n) {
            "N" -> TerminalRef(mk("$id", "T$id", "timer_unit", timer(i)), "A2")
            "PH" -> TerminalRef(mk("$id", "T$id", "timer_unit", timer(i)), "A1")
            "SEL" -> TerminalRef(comp("${id}s", "TS$id", "terminal"), "1")
            else -> TerminalRef(mk("$id", "T$id", "timer_unit", timer(i)), n)
        }
        Kind.BLAMP -> TerminalRef(comp("${id}l${n.drop(1)}", "H$id", "coil"), if (n.startsWith("L")) "A1" else "A2")
        Kind.BSTOP, Kind.BSS, Kind.BSTART -> {
            val st = n.take(1).toInt() - 1
            val stop = i.kind == Kind.BSTOP || (i.kind == Kind.BSS && n.takeLast(1).toInt() <= 2)
            if (stop) TerminalRef(comp("${id}s$st", "S$id.$st", "pb_nc"), "1${n.takeLast(1)}")
            else TerminalRef(comp("${id}g$st", "S$id.$st", "pb_no"), "1${n.takeLast(1)}")
        }
        Kind.MCB1 -> TerminalRef(comp("$id", "Q$id", "mcb1"), n)
        Kind.MCB3 -> TerminalRef(comp("$id", "Q$id", "mcb3"), n)
        Kind.MCCB -> TerminalRef(comp("$id", "Q$id", "mcb3"), n)
        Kind.RCD -> TerminalRef(comp("$id", "Q$id", "rcd"), n)
        Kind.PHOTO -> TerminalRef(comp("$id", "B$id", "photo_sw"), n)
        Kind.CAP -> TerminalRef(comp("$id", "C$id", "cap_run"), if (n == "a") "1" else "2")
        // lamp and voltmeter load the circuit like a 220 V coil
        Kind.LAMP -> TerminalRef(comp("$id", "H$id", "coil"), if (n == "x1") "A1" else "A2")
        // the three-phase voltmeter is an ideal meter: its terminals only expose the voltage to the display
        Kind.VOLT -> TerminalRef(comp("$id$n", "V$id", "terminal"), "1")
        Kind.SELECTOR -> TerminalRef(comp("$id", "S$id", "selector"), if (n == "x1") "13" else "14")
        Kind.BELL -> TerminalRef(comp("$id", "S$id", "pb_no"), if (n == "a") "13" else "14")
        Kind.SW1 -> TerminalRef(comp("$id", "S$id", "selector"), if (n == "a") "13" else "14")
        Kind.SW2 -> TerminalRef(comp("$id", "S$id", "sw_double"), n)
        Kind.SW3 -> TerminalRef(comp("$id", "S$id", "sw_two_way"), n)
        Kind.SWX -> TerminalRef(comp("$id", "S$id", "sw_cross"), n)
        Kind.BULB -> TerminalRef(comp("$id", "H$id", "coil"), if (n == "x1") "A1" else "A2")
        // the supply and the indoor panels take 220 V on L and N like a small load; their low-voltage terminals are judged in Intercom.kt
        Kind.VPSU, Kind.VIN -> if (n == "L" || n == "N") TerminalRef(comp("$id", "P$id", "coil"), if (n == "L") "A1" else "A2") else null
        Kind.ALARM -> TerminalRef(comp("$id", "H$id", "coil"), if (n == "L") "A1" else "A2")
        Kind.PHASEREL -> TerminalRef(comp("$id", "KF$id", "phase_mon"), n)
        Kind.TERMINAL -> TerminalRef(comp("$id", "X$id", "terminal"), if (n == "a") "1" else "2")
        Kind.NBAR, Kind.EBAR -> TerminalRef(comp("$id", "B$id", "terminal"), "1")
        Kind.START -> TerminalRef(comp("$id", "S$id", "pb_no"), n)
        Kind.STOP -> TerminalRef(comp("$id", "S$id", "pb_nc"), n)
        Kind.GLAND -> TerminalRef(comp("$id", "G$id", if (i.cable == 3) "ac3" else "ac1"), "$n:0")
        else -> null
    }
}

/** Engine terminal (component id + terminal name) behind a cabinet terminal; used to read supply labels of unwired screws. */
fun Cabinet.simTerminal(id: Int, n: String): String? =
    resolveEnd(id, n, emptySet()) { cid, _, _, _ -> cid }?.let { "${it.componentId}|${it.terminal}" }
