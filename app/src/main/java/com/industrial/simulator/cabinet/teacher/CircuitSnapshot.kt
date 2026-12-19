package com.industrial.simulator.cabinet.teacher

/*
 * Plain, immutable copy of what the teacher may look at. It is built from the real Cabinet and the real
 * SimulationEngine result by TeacherBridge, so the teacher core stays free of Android and Compose and can be
 * tested on a normal JVM. Nothing in here can change the circuit.
 */

data class PartSnap(
    val id: Int, val kind: String, val title: String, val terminals: List<String>,
    val dead: Boolean = false, val host: Int? = null,
    val x: Int = 0, val y: Int = 0, val vertical: Boolean = false, val flipped: Boolean = false,
)

/** [auto] = neutral/earth core run to a bar by the cabinet itself, not drawn by the student. */
data class WireSnap(val a: Int, val at: String, val b: Int, val bt: String, val broken: Boolean = false, val auto: Boolean = false) {
    fun touches(id: Int, t: String) = (a == id && at == t) || (b == id && bt == t)
    val key: String get() = listOf("$a:$at", "$b:$bt").sorted().joinToString("~")
}

data class FaultSnap(val message: String, val fatal: Boolean)

data class SimSnap(
    val running: Boolean,
    val coilsOn: Set<String> = emptySet(),
    val active: Set<String> = emptySet(),
    val latched: Set<String> = emptySet(),
    val burnt: Set<String> = emptySet(),
    val pressed: Set<String> = emptySet(),
    val faults: List<FaultSnap> = emptyList(),
    /** "w<index in wires>" -> supply labels (L1, N ...) the engine found on that wire. */
    val wireLabels: Map<String, Set<String>> = emptyMap(),
) {
    /** Cheap identity of the parts the teacher cares about; used to skip identical frames. */
    val signature: Int get() = listOf(running, coilsOn, active, latched, burnt, pressed, faults).hashCode()
}

data class CircuitSnapshot(
    val parts: List<PartSnap>,
    val wires: List<WireSnap>,
    val sim: SimSnap? = null,
    val lessonId: String? = null,
    /** A hidden fault was injected for the troubleshooting exercise. */
    val troubleshooting: Boolean = false,
    /** The lesson's behaviour tests, run by the real simulation engine on the current wiring (empty for free design). */
    val checks: List<CheckSnap> = emptyList(),
) {
    /** Behaviour tests that failed, without the layout-only ones (placement and duct routing). */
    fun failedChecks() = checks.filter { !it.passed && !it.title.startsWith("جانمایی") && !it.title.startsWith("همهٔ سیم") }
    fun part(id: Int?) = parts.firstOrNull { it.id == id }
    fun partsOf(kind: String) = parts.filter { it.kind == kind }.sortedBy { it.id }
    fun title(id: Int) = part(id)?.title ?: "قطعه"

    /** Supply labels the engine sees on the wires of one terminal ("L1", "N"...). */
    fun labelsAt(id: Int, t: String): Set<String> {
        val s = sim ?: return emptySet()
        val out = HashSet<String>()
        wires.forEachIndexed { n, w -> if (w.touches(id, t)) s.wireLabels["w$n"]?.let { out += it } }
        return out
    }

    fun nets() = Nets(this)
}

/** Electrical nets made only of wires, terminal blocks and bus bars (never through switching devices). */
class Nets(private val snap: CircuitSnapshot) {
    private val parent = HashMap<String, String>()
    private fun k(id: Int, t: String) = "$id:$t"
    private fun find(x: String): String { var r = x; while (true) { r = parent[r] ?: return r.also { compress(x, it) } } }
    private fun compress(x: String, root: String) { var c = x; while (c != root) { val n = parent[c] ?: break; parent[c] = root; c = n } }
    private fun join(a: String, b: String) { val x = find(a); val y = find(b); if (x != y) parent[x] = y }

    init {
        snap.wires.filter { !it.broken }.forEach { join(k(it.a, it.at), k(it.b, it.bt)) }
        for (p in snap.parts) when (p.kind) {
            "TERMINAL" -> if (p.terminals.size >= 2) join(k(p.id, p.terminals[0]), k(p.id, p.terminals[1]))
            "NBAR", "EBAR" -> p.terminals.drop(1).forEach { join(k(p.id, p.terminals[0]), k(p.id, it)) }
        }
    }

    fun same(a: Int, at: String, b: Int, bt: String) = find(k(a, at)) == find(k(b, bt))
    fun wired(id: Int, t: String) = snap.wires.any { !it.broken && it.touches(id, t) }
    fun connectedTo(id: Int, t: String): List<Pair<Int, String>> {
        val root = find(k(id, t))
        return snap.parts.flatMap { p -> p.terminals.map { p.id to it } }.filter { (pid, pt) -> find(k(pid, pt)) == root && !(pid == id && pt == t) }
    }

    /** Which supply cores sit in the same net as the terminal. */
    fun phases(id: Int, t: String) = connectedTo(id, t).plus(id to t).filter { (pid, pt) -> snap.part(pid)?.kind == "GLAND" && pt in PHASES }.map { it.second }.toSet()
    fun hasNeutral(id: Int, t: String) = connectedTo(id, t).plus(id to t).any { (pid, pt) -> val kd = snap.part(pid)?.kind; kd == "NBAR" || (kd == "GLAND" && pt == "N") }
    fun hasEarth(id: Int, t: String) = connectedTo(id, t).plus(id to t).any { (pid, pt) -> val kd = snap.part(pid)?.kind; kd == "EBAR" || (kd == "GLAND" && pt == "PE") }

    companion object { val PHASES = setOf("L", "L1", "L2", "L3") }
}
