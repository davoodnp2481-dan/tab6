package com.industrial.simulator.cabinet.teacher

import com.industrial.simulator.cabinet.Cabinet
import com.industrial.simulator.cabinet.Check
import com.industrial.simulator.cabinet.assess
import com.industrial.simulator.cabinet.Kind
import com.industrial.simulator.cabinet.Lesson
import com.industrial.simulator.simulation.SimResult

/*
 * The only place where the teacher touches the real app types. It copies what the teacher is allowed to see
 * (Cabinet, SimulationEngine result, Lesson) into the plain snapshot classes. Read-only: nothing here can
 * change the cabinet or the simulation.
 */

fun Cabinet.toTeacherParts(): List<PartSnap> = items.filter { it.kind != Kind.PROBE }.map {
    PartSnap(it.id, it.kind.name, it.kind.title, names(it), it.dead, it.host, it.x, it.y, it.vertical, it.flipped)
}

fun Cabinet.toTeacherWires(): List<WireSnap> = allWires().map { WireSnap(it.a, it.at, it.b, it.bt, it.broken, auto = it !in wires) }

fun SimResult.toTeacherSim(running: Boolean, pressed: Set<String>) = SimSnap(
    running = running, coilsOn = coilsOn, active = active, latched = latched, burnt = burnt, pressed = pressed,
    faults = faults.map { FaultSnap(it.message, it.fatal) }, wireLabels = wireLabels,
)

fun Cabinet.toTeacherSnapshot(lesson: Lesson?, result: SimResult?, running: Boolean, pressed: Set<String>) = CircuitSnapshot(
    parts = toTeacherParts(), wires = toTeacherWires(),
    checks = if (lesson != null) assess(lesson).toTeacherChecks() else emptyList(),
    sim = if (running && result != null) result.toTeacherSim(true, pressed) else if (running) SimSnap(true, pressed = pressed) else null,
    lessonId = lesson?.name, troubleshooting = wires.any { it.broken } || items.any { it.dead },
)

fun List<Check>.toTeacherChecks() = map { CheckSnap(it.title, it.passed) }

/**
 * One teaching profile per existing lesson; the free design has none and is never judged against steps.
 * Every lesson is laid out on an imaginary squared sheet (one part per square). Steps are ordered by the column
 * where the wire ends (left to right) and, inside a column, from top to bottom.
 */
object LessonProfiles {
    private fun link(ak: String, at: String, bk: String, bt: String, topic: String, ai: Int = 0, bi: Int = 0) = ExpectedLink(PartRef(ak, ai), at, PartRef(bk, bi), bt, topic)
    private fun c(col: Int, row: Int) = Cell(col, row)

    /** Squared-sheet order: by the right-most column of the two ends, then by the upper row, then the lower row. */
    fun sheetOrder(links: List<ExpectedLink>, grid: Map<String, Cell>): List<ExpectedLink> {
        fun cell(r: PartRef, t: String) = grid["${r.kind}:${r.index}:$t"] ?: grid["${r.kind}:${r.index}"] ?: Cell(99, 99)
        return links.withIndex().sortedWith(compareBy<IndexedValue<ExpectedLink>>(
            { maxOf(cell(it.value.a, it.value.at).col, cell(it.value.b, it.value.bt).col) },
            { minOf(cell(it.value.a, it.value.at).row, cell(it.value.b, it.value.bt).row) },
            { maxOf(cell(it.value.a, it.value.at).row, cell(it.value.b, it.value.bt).row) },
            { it.index },
        )).map { it.value }
    }

    private val jogGrid = mapOf("GLAND:0" to c(0, 0), "MCB1:0" to c(0, 1), "START:0" to c(0, 2), "CONTACTOR:0" to c(0, 3), "NBAR:0" to c(0, 4))
    private val jog = listOf(
        link("GLAND", "L", "MCB1", "1", "phase_neutral"), link("MCB1", "2", "START", "13", "start_stop"),
        link("START", "14", "CONTACTOR", "A1", "contactor"), link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral"))

    private val holdGrid = mapOf("GLAND:0" to c(0, 0), "MCB1:0" to c(0, 1), "STOP:0" to c(0, 2), "START:0" to c(0, 3), "CONTACTOR:0" to c(0, 4),
        "CONTACTOR:0:13" to c(1, 3), "CONTACTOR:0:14" to c(1, 3), "NBAR:0" to c(0, 5))
    private val hold = listOf(
        link("GLAND", "L", "MCB1", "1", "phase_neutral"), link("MCB1", "2", "STOP", "11", "start_stop"),
        link("STOP", "12", "START", "13", "start_stop"), link("START", "14", "CONTACTOR", "A1", "contactor"),
        link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral"),
        link("CONTACTOR", "13", "STOP", "12", "self_hold"), link("CONTACTOR", "14", "START", "14", "self_hold"))
    private val holdAlt = hold.dropLast(1) + link("CONTACTOR", "14", "CONTACTOR", "A1", "self_hold")

    /** Bimetal 95-96 in series with the control path: just before the coil (standard), after the breaker, or after the stop. */
    private val thGrid = mapOf("GLAND:0" to c(0, 0), "MCB1:0" to c(0, 1), "STOP:0" to c(0, 2), "START:0" to c(0, 3), "THERMAL:0" to c(0, 4),
        "CONTACTOR:0" to c(0, 5), "CONTACTOR:0:13" to c(1, 3), "CONTACTOR:0:14" to c(1, 3), "NBAR:0" to c(0, 6))
    private val thBefore = listOf(
        link("GLAND", "L", "MCB1", "1", "phase_neutral"), link("MCB1", "2", "STOP", "11", "start_stop"),
        link("STOP", "12", "START", "13", "start_stop"), link("START", "14", "THERMAL", "95", "thermal"),
        link("THERMAL", "96", "CONTACTOR", "A1", "thermal"), link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral"),
        link("CONTACTOR", "13", "STOP", "12", "self_hold"), link("CONTACTOR", "14", "THERMAL", "95", "self_hold"))
    private val thBreaker = listOf(
        link("GLAND", "L", "MCB1", "1", "phase_neutral"), link("MCB1", "2", "THERMAL", "95", "thermal"),
        link("THERMAL", "96", "STOP", "11", "thermal"), link("STOP", "12", "START", "13", "start_stop"),
        link("START", "14", "CONTACTOR", "A1", "contactor"), link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral"),
        link("CONTACTOR", "13", "STOP", "12", "self_hold"), link("CONTACTOR", "14", "START", "14", "self_hold"))
    private val thStop = listOf(
        link("GLAND", "L", "MCB1", "1", "phase_neutral"), link("MCB1", "2", "STOP", "11", "start_stop"),
        link("STOP", "12", "THERMAL", "95", "thermal"), link("THERMAL", "96", "START", "13", "thermal"),
        link("START", "14", "CONTACTOR", "A1", "contactor"), link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral"),
        link("CONTACTOR", "13", "THERMAL", "96", "self_hold"), link("CONTACTOR", "14", "START", "14", "self_hold"))

    /** Two stops in series, two starts in parallel, one self-holding contact. */
    private val stGrid = mapOf("GLAND:0" to c(0, 0), "MCB1:0" to c(0, 1), "STOP:0" to c(0, 2), "STOP:1" to c(0, 3), "START:0" to c(0, 4),
        "CONTACTOR:0" to c(0, 5), "NBAR:0" to c(0, 6), "START:1" to c(1, 4), "CONTACTOR:0:13" to c(2, 4), "CONTACTOR:0:14" to c(2, 4))
    private fun stations(swapStops: Boolean, swapStarts: Boolean): List<ExpectedLink> {
        val a = if (swapStops) 1 else 0; val b = 1 - a; val x = if (swapStarts) 1 else 0; val y = 1 - x
        return listOf(
            link("GLAND", "L", "MCB1", "1", "phase_neutral"), link("MCB1", "2", "STOP", "11", "start_stop", 0, a),
            link("STOP", "12", "STOP", "11", "stations", a, b), link("STOP", "12", "START", "13", "start_stop", b, x),
            link("START", "14", "CONTACTOR", "A1", "contactor", x, 0), link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral"),
            link("START", "13", "START", "13", "stations", y, x), link("START", "14", "START", "14", "stations", y, x),
            link("CONTACTOR", "13", "START", "13", "self_hold", 0, x), link("CONTACTOR", "14", "START", "14", "self_hold", 0, x))
    }

    /** Forward / reverse: shared stop, own start and hold contact per contactor, the NC 21-22 of the OTHER contactor's block in the coil path. */
    private val ilGrid = mapOf("GLAND:0" to c(0, 0), "MCB1:0" to c(0, 1), "STOP:0" to c(0, 2), "START:0" to c(0, 3), "AUX:1" to c(0, 4),
        "CONTACTOR:0" to c(0, 5), "NBAR:0" to c(0, 6), "CONTACTOR:0:13" to c(1, 3), "CONTACTOR:0:14" to c(1, 3),
        "START:1" to c(2, 3), "AUX:0" to c(2, 4), "CONTACTOR:1" to c(2, 5), "CONTACTOR:1:13" to c(3, 3), "CONTACTOR:1:14" to c(3, 3))
    private val interlock = listOf(
        link("GLAND", "L", "MCB1", "1", "phase_neutral"), link("MCB1", "2", "STOP", "11", "start_stop"),
        link("STOP", "12", "START", "13", "start_stop", 0, 0), link("STOP", "12", "START", "13", "start_stop", 0, 1),
        link("START", "14", "AUX", "21", "interlock", 0, 1), link("AUX", "22", "CONTACTOR", "A1", "interlock", 1, 0),
        link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral", 0, 0), link("CONTACTOR", "A2", "NBAR", "*", "phase_neutral", 1, 0),
        link("CONTACTOR", "13", "STOP", "12", "self_hold", 0, 0), link("CONTACTOR", "14", "START", "14", "self_hold", 0, 0),
        link("START", "14", "AUX", "21", "interlock", 1, 0), link("AUX", "22", "CONTACTOR", "A1", "interlock", 0, 1),
        link("CONTACTOR", "13", "STOP", "12", "self_hold", 1, 0), link("CONTACTOR", "14", "START", "14", "self_hold", 1, 1))

    private val names = mapOf("MCB1" to "مینیاتوری", "START" to "شستی استارت", "STOP" to "شستی استپ", "CONTACTOR" to "کنتاکتور", "THERMAL" to "بی‌متال", "AUX" to "کنتاکت کمکی")

    fun of(lesson: Lesson?): LessonProfile? {
        if (lesson == null) return null
        val start = lesson.start()
        val kinds = start.items.map { it.kind.name }.toSet()
        val needed = start.items.filter { it.kind.name in names }.groupBy { it.kind.name }.map { (k, v) -> "${names[k]}" + if (v.size > 1) " × ${v.size}" else "" }.joinToString("، ")
        fun build(std: List<ExpectedLink>, grid: Map<String, Cell>, topics: List<String>, strict: Boolean, alts: List<List<ExpectedLink>> = emptyList()) =
            LessonProfile(lesson.name, lesson.title, lesson.problem, lesson.goal, kinds, sheetOrder(std, grid), topics, strict,
                alts.map { sheetOrder(it, grid) }, grid, needed)
        return when (lesson) {
            Lesson.JOG -> build(jog, jogGrid, listOf("contactor", "start_stop", "no_nc"), true)
            Lesson.HOLD -> build(hold, holdGrid, listOf("self_hold", "start_stop", "no_nc"), true, listOf(holdAlt))
            Lesson.THERMAL -> build(thBefore, thGrid, listOf("thermal", "self_hold", "protection_circuits"), false, listOf(thBreaker, thStop, thBefore.dropLast(1) + link("CONTACTOR", "14", "CONTACTOR", "A1", "self_hold")))
            Lesson.STATIONS -> build(stations(false, false), stGrid, listOf("stations", "start_stop", "self_hold"), false,
                listOf(stations(true, false), stations(false, true), stations(true, true)))
            Lesson.INTERLOCK -> build(interlock, ilGrid, listOf("interlock", "no_nc", "forward_reverse"), false)
        }
    }
}
