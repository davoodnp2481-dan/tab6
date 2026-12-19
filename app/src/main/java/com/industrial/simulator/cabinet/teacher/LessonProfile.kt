package com.industrial.simulator.cabinet.teacher

/** "The n-th part of this kind" (by id), so a profile works for any cabinet the student builds. */
data class PartRef(val kind: String, val index: Int = 0)

/** [bt] = "*" matches any terminal of that part (bus bars). */
data class ExpectedLink(val a: PartRef, val at: String, val b: PartRef, val bt: String, val topic: String)

/** A cell of the imaginary squared sheet the standard diagram is drawn on (column 0 = leftmost, row 0 = top). */
data class Cell(val col: Int, val row: Int)

/**
 * What the teacher knows about one lesson: goal, required parts, the order of the wiring steps and the usual
 * mistakes. Built from the existing Lesson enum by [TeacherBridge]; the free design has an empty profile.
 *
 * [expected] is the standard wiring, already sorted in "squared sheet" order: every part sits in one square of an
 * imaginary sheet; the steps start at the top-left, go down the first column, then continue in the next column to the right.
 * [alternatives] are other equally valid wirings (e.g. the bimetal contact in another place of the series chain);
 * the teacher follows the one the learner is closest to.
 */
data class LessonProfile(
    val id: String,
    val title: String,
    val problem: String,
    val goal: String,
    val requiredKinds: Set<String>,
    val expected: List<ExpectedLink>,
    val topics: List<String>,
    /** Only strict profiles judge a wire against the expected steps (the others have many valid wirings). */
    val strict: Boolean = false,
    val alternatives: List<List<ExpectedLink>> = emptyList(),
    /** Squares of the standard diagram: key "KIND:index" or "KIND:index:terminal". */
    val grid: Map<String, Cell> = emptyMap(),
    /** Parts the lesson needs, as words for the teacher ("مینیاتوری، شستی استپ ..."). */
    val neededParts: String = "",
) {
    private val all: List<List<ExpectedLink>> get() = listOf(expected) + alternatives
    private fun id(s: CircuitSnapshot, r: PartRef) = s.partsOf(r.kind).getOrNull(r.index)?.id

    private fun satisfied(s: CircuitSnapshot, n: Nets, l: ExpectedLink): Boolean {
        val a = id(s, l.a) ?: return false
        val b = id(s, l.b) ?: return false
        if (l.bt == "*") return s.part(b)!!.terminals.any { n.same(a, l.at, b, it) }
        return n.same(a, l.at, b, l.bt)
    }

    private fun doneIn(s: CircuitSnapshot, list: List<ExpectedLink>): Set<Int> {
        val n = s.nets()
        return list.indices.filter { i -> val l = list[i]; satisfied(s, n, l) && id(s, l.a)?.let { n.wired(it, l.at) } == true }.toSet()
    }

    /** The wiring (standard or alternative) the learner is closest to; the standard one when equal. */
    fun active(s: CircuitSnapshot): List<ExpectedLink> = all.maxByOrNull { doneIn(s, it).size } ?: expected

    /** Indexes (into [active]) of the steps that already hold electrically (via wires, bars or terminal blocks). */
    fun done(s: CircuitSnapshot): Set<Int> = doneIn(s, active(s))

    fun doneLinks(s: CircuitSnapshot): Set<ExpectedLink> { val a = active(s); return doneIn(s, a).map { a[it] }.toSet() }

    /** First step not done yet, in squared-sheet order. */
    fun next(s: CircuitSnapshot): ExpectedLink? { val a = active(s); val d = doneIn(s, a); return a.withIndex().firstOrNull { it.index !in d }?.value }

    /** The square (column, row) of a terminal of a part in the standard diagram. */
    fun cellOf(r: PartRef, terminal: String): Cell? = grid["${r.kind}:${r.index}:$terminal"] ?: grid["${r.kind}:${r.index}"]

    /** The expected steps a wire is about: both ends belong to the same step (in any valid wiring). */
    fun stepsOf(s: CircuitSnapshot, w: WireSnap): List<ExpectedLink> = all.flatten().filter { l ->
        val a = id(s, l.a); val b = id(s, l.b)
        a != null && b != null && ((w.a == a && w.at == l.at && w.b == b && (l.bt == "*" || w.bt == l.bt)) || (w.b == a && w.bt == l.at && w.a == b && (l.bt == "*" || w.at == l.bt)))
    }

    /** Terminals that belong to some expected step, with the part each one is expected to reach. */
    fun partnersOf(s: CircuitSnapshot, partId: Int, terminal: String): List<Pair<Int, String>> = all.flatten().mapNotNull { l ->
        val a = id(s, l.a); val b = id(s, l.b)
        when {
            a == null || b == null -> null
            a == partId && l.at == terminal -> b to l.bt
            b == partId && (l.bt == terminal || l.bt == "*") -> a to l.at
            else -> null
        }
    }

    companion object {
        val FREE = LessonProfile("free", "طراحی آزاد", "", "", emptySet(), emptyList(), emptyList())
        /** Parts that are never "the wrong choice": mounting hardware and the tester. */
        val NEUTRAL = setOf("RAIL", "DUCT", "TERMINAL", "NBAR", "EBAR", "GLAND", "PROBE")
    }
}
