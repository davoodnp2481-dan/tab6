package com.industrial.simulator.simulation

import com.industrial.simulator.components.Category
import com.industrial.simulator.components.CoilTypes
import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.model.Component
import com.industrial.simulator.model.Project
import com.industrial.simulator.model.TerminalRef

data class Fault(val message: String, val fatal: Boolean)

data class TimerState(val elapsed: Float = 0f, val out: Boolean = false, val prevIn: Boolean = false)

/** Immutable result of one simulation evaluation. The UI only displays this. */
data class SimResult(
    /** Coil-like components (coil, relay, timer output, complete units) that are ON. */
    val coilsOn: Set<String> = emptySet(),
    /** Component ids that are "on": coil energized, lamp lit, motor running, switch closed. */
    val active: Set<String> = emptySet(),
    /** Components drawn in their operated state (button pressed, contact pulled in, relay tripped). */
    val operated: Set<String> = emptySet(),
    val motorDir: Map<String, Int> = emptyMap(),
    /** Wire id -> supply labels (L, N, L1 ...) present on that wire. Empty = no voltage. */
    val wireLabels: Map<String, Set<String>> = emptyMap(),
    /** "componentId|terminal" -> supply labels present on that terminal (also for terminals without a wire). */
    val termLabels: Map<String, Set<String>> = emptyMap(),
    val timers: Map<String, TimerState> = emptyMap(),
    /** Current position of multi-position selectors. */
    val positions: Map<String, Int> = emptyMap(),
    val faults: List<Fault> = emptyList(),
    // ---- physics ----
    /** Motor speed as a fraction of rated speed (0..1), with acceleration / coasting / braking. */
    val speed: Map<String, Float> = emptyMap(),
    /** Motors that are being braked with DC injection. */
    val brake: Set<String> = emptySet(),
    /** Lamp brightness (0..1.3) following the applied voltage, with filament inertia. */
    val level: Map<String, Float> = emptyMap(),
    /** Accumulated I²t heat of fuses, breakers and thermal relays. */
    val heat: Map<String, Float> = emptyMap(),
    /** Current (A) carried by each protective device. */
    val currents: Map<String, Float> = emptyMap(),
    /** Burnt parts (fuses, lamps, coils): they stay burnt until the simulation is restarted. */
    val burnt: Set<String> = emptySet(),
    /** Latched switches incl. breakers / thermal relays that tripped during the run. */
    val latched: Set<String> = emptySet(),
    val events: List<String> = emptyList(),
)

class SimContext(
    val pressed: Set<String>,
    val latched: Set<String>,
    val latchedRefs: Set<String>,
    val positions: Map<String, Int>,
    val coilRefsOn: Set<String>,
    val burnt: Set<String> = emptySet(),
)

/** Describes which terminal pairs of a component are electrically joined right now. */
interface ComponentBehavior {
    val indicatesState: Boolean get() = true
    fun conducts(c: Component, ctx: SimContext): List<Pair<String, String>>
    fun operated(c: Component, ctx: SimContext): Boolean = false
}

/** Fuse: conducts until it burns out. */
private class FuseBehavior(private vararg val pairs: Pair<String, String>) : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = if (c.id in ctx.burnt) emptyList() else pairs.toList()
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.burnt
}

private class Always(private vararg val pairs: Pair<String, String>) : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = pairs.toList()
}

private class ByButton(private val a: String, private val b: String, private val nc: Boolean) : ComponentBehavior {
    override fun conducts(c: Component, ctx: SimContext) =
        if ((c.id in ctx.pressed) != nc) listOf(a to b) else emptyList()
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.pressed
}

/** One button with an NC pair and an NO pair (double start/stop button). */
private class ByButtonDual(private val ncPair: Pair<String, String>, private val noPair: Pair<String, String>) : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = if (c.id in ctx.pressed) listOf(noPair) else listOf(ncPair)
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.pressed
}

private class ByLatch(private val a: String, private val b: String, private val nc: Boolean) : ComponentBehavior {
    override fun conducts(c: Component, ctx: SimContext) =
        if ((c.id in ctx.latched) != nc) listOf(a to b) else emptyList()
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.latched
}

/** Multi-position selector: position -> terminal pair that is closed. */
private class ByPosition(private val map: Map<Int, Pair<String, String>>) : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext): List<Pair<String, String>> =
        listOfNotNull(map[ctx.positions[c.id] ?: 0])
    override fun operated(c: Component, ctx: SimContext) = (ctx.positions[c.id] ?: 0) != 0
}

private class ByCoil(private val pairs: List<Pair<String, String>>, private val nc: Boolean) : ComponentBehavior {
    override fun conducts(c: Component, ctx: SimContext) =
        if ((c.reference in ctx.coilRefsOn) != nc) pairs else emptyList()
    override fun operated(c: Component, ctx: SimContext) = c.reference in ctx.coilRefsOn
}

/** Contacts that switch with the coil of the same reference: NO pairs when pulled in, NC pairs when released. */
private class CoilUnit(private val no: List<Pair<String, String>>, private val nc: List<Pair<String, String>>) : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = if (c.reference in ctx.coilRefsOn) no else nc
    override fun operated(c: Component, ctx: SimContext) = c.reference in ctx.coilRefsOn
}

/** Double wall switch: two independent keys, common terminal L to 1 (key a) and to 2 (key b). */
private class DoubleSwitch : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = listOfNotNull(
        if ("${c.id}a" in ctx.latched) "L" to "1" else null,
        if ("${c.id}b" in ctx.latched) "L" to "2" else null)
    override fun operated(c: Component, ctx: SimContext) = "${c.id}a" in ctx.latched || "${c.id}b" in ctx.latched
}

/** Two-way wall switch: the common terminal L always touches 1 or 2. */
private class TwoWaySwitch : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = listOf("L" to (if (c.id in ctx.latched) "2" else "1"))
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.latched
}

/** Cross (intermediate) switch: straight or crossed connection between two input and two output terminals. */
private class CrossSwitch : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) =
        if (c.id in ctx.latched) listOf("L1a" to "L2b", "L1b" to "L2a") else listOf("L1a" to "L2a", "L1b" to "L2b")
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.latched
}

/** Residual-current device: works only while it is supplied with phase and neutral, and not switched off or tripped. */
private class RcdBehavior : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) =
        if (c.reference in ctx.coilRefsOn && c.id !in ctx.latched) listOf("1" to "2", "N" to "N2") else emptyList()
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.latched
}

/** Multi-pole breaker: all poles conduct unless switched off (latched). */
private class ByLatchPoles(private val pairs: List<Pair<String, String>>) : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = if (c.id !in ctx.latched) pairs else emptyList()
    override fun operated(c: Component, ctx: SimContext) = c.id in ctx.latched
}

/** Complete thermal overload relay: poles always conduct, 95-96 NC opens and 97-98 NO closes when tripped. */
private class ThermalUnit : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext): List<Pair<String, String>> {
        val poles = listOf("1" to "2", "3" to "4", "5" to "6")
        return if (c.reference in ctx.latchedRefs) poles + ("97" to "98") else poles + ("95" to "96")
    }
    override fun operated(c: Component, ctx: SimContext) = c.reference in ctx.latchedRefs
}

/** Thermal overload power element: always conducts; "tripped" is shared by reference with its 95-96 contact. */
private class ThermalElement : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) = listOf("1" to "2", "3" to "4", "5" to "6")
    override fun operated(c: Component, ctx: SimContext) = c.reference in ctx.latchedRefs
}

/** Thermal overload control contact 95-96 (NC): opens when the element with the same reference trips. */
private class ThermalContact : ComponentBehavior {
    override val indicatesState get() = false
    override fun conducts(c: Component, ctx: SimContext) =
        if (c.reference in ctx.latchedRefs) emptyList() else listOf("95" to "96")
    override fun operated(c: Component, ctx: SimContext) = c.reference in ctx.latchedRefs
}

object BehaviorRegistry {
    private val map = HashMap<String, ComponentBehavior>()
    fun register(type: String, b: ComponentBehavior) { map[type] = b }
    fun get(type: String): ComponentBehavior? = map[type]

    init {
        val three = listOf("1" to "2", "3" to "4", "5" to "6")
        register("fuse", FuseBehavior("1" to "2"))
        register("fuse3", FuseBehavior("1" to "2", "3" to "4", "5" to "6"))
        register("terminal", Always("1" to "2"))
        listOf("pb_no", "limit_no").forEach { register(it, ByButton("13", "14", nc = false)) }
        register("pb_nc", ByButton("11", "12", nc = true))
        register("pb_dual", ByButtonDual("11" to "12", "13" to "14"))
        listOf("selector", "rotary", "key_sw", "prox_no", "press_no", "float_no").forEach { register(it, ByLatch("13", "14", nc = false)) }
        register("estop", ByLatch("11", "12", nc = true))
        listOf("sel3_fr", "sel3_2speed").forEach { register(it, ByPosition(mapOf(1 to ("13" to "14"), 2 to ("23" to "24")))) }
        register("contact_no", ByCoil(listOf("13" to "14"), nc = false))
        register("contact_nc", ByCoil(listOf("21" to "22"), nc = true))
        register("contactor3", ByCoil(three, nc = false))
        register("contact_co", CoilUnit(listOf("11" to "14"), listOf("11" to "12")))
        register("contact_ton_no", ByCoil(listOf("17" to "18"), nc = false))
        register("contact_ton_nc", ByCoil(listOf("15" to "16"), nc = true))
        register("contact_tof_no", ByCoil(listOf("17" to "18"), nc = false))
        register("contact_tof_nc", ByCoil(listOf("15" to "16"), nc = true))
        // complete devices (coil + contacts in one body)
        register("contactor", CoilUnit(three + listOf("13" to "14"), listOf("21" to "22")))
        register("relay_unit", CoilUnit(listOf("11" to "14"), listOf("11" to "12")))
        register("timer_unit", CoilUnit(listOf("15" to "18"), listOf("15" to "16")))
        register("sw_double", DoubleSwitch())
        register("sw_two_way", TwoWaySwitch())
        register("sw_cross", CrossSwitch())
        register("rcd", RcdBehavior())
        register("photo_sw", CoilUnit(listOf("L" to "Load"), emptyList()))
        register("cap_run", Always("1" to "2"))
        register("phase_mon", CoilUnit(listOf("15" to "18", "25" to "28"), listOf("15" to "16", "25" to "26")))
        register("mcb1", ByLatchPoles(listOf("1" to "2")))
        listOf("mcb3", "mccb3").forEach { register(it, ByLatchPoles(three)) }
        register("thermal3", ThermalElement())
        register("thermal_nc", ThermalContact())
        register("thermal_unit", ThermalUnit())
        listOf("contact_ton_co", "contact_tof_co").forEach { register(it, CoilUnit(listOf("15" to "18"), listOf("15" to "16"))) }
    }
}

/** Complex phasor (RMS volts). */
private class Cx(val re: Double, val im: Double) {
    operator fun minus(o: Cx) = Cx(re - o.re, im - o.im)
    fun abs(): Double = Math.hypot(re, im)
}

private val ZERO = Cx(0.0, 0.0)

/** Source potential of a supply label: the phases are 120 degrees apart, N / PE / 0V / DC- are the reference. */
private fun sourcePotential(label: String): Cx = when (label) {
    "L", "L1" -> Cx(220.0, 0.0)
    "L2" -> Cx(-110.0, -190.526)
    "L3" -> Cx(-110.0, 190.526)
    "DC+", "+24V" -> Cx(24.0, 0.0)
    else -> ZERO
}

private fun rated(c: Component, key: String, default: Float): Float =
    c.properties[key]?.let { Regex("[0-9]+(\\.[0-9]+)?").find(it)?.value?.toFloatOrNull() } ?: default

private fun coilR(c: Component): Double { val v = rated(c, "coilVoltage", 220f).toDouble(); return v * v / 6.0 }

private fun indicatorR(c: Component): Double {
    val v = rated(c, "voltage", 220f).toDouble()
    val p = if (c.type == "led") 1.0 else if (c.type.startsWith("lamp")) 60.0 else 20.0
    return v * v / p
}

private fun windingP(c: Component): Double = rated(c, "power", 1.5f) * 1000.0 / 3.0 / 0.85

/**
 * Logic + physics simulator, independent of the UI.
 * Logic: Union-Find nets, supply labels, coils updated one at a time until stable (self-holding, interlocks), timers.
 * Physics (time-stepped with dt): lamp brightness follows voltage, motors accelerate / coast / brake,
 * current is estimated per protective device (series loads), fuses / breakers / thermal relays integrate I²t
 * and open when overloaded, short circuits blow the protective device in the fault path.
 */
object SimulationEngine {
    private val ph3 = setOf("L1", "L2", "L3")
    private val phases = setOf("L", "L1", "L2", "L3")
    private val forward = setOf(Triple("L1", "L2", "L3"), Triple("L2", "L3", "L1"), Triple("L3", "L1", "L2"))
    private val fuses = setOf("fuse", "fuse3")
    private val breakers = setOf("mcb1", "mcb3", "mccb3")
    private val thermals = setOf("thermal3", "thermal_unit")

    private class Nets(val project: Project, private val ctx: SimContext, blocked: Set<String> = emptySet()) {
        private val parent = HashMap<TerminalRef, TerminalRef>()
        private val labels = HashMap<TerminalRef, MutableSet<String>>()

        fun find(t: TerminalRef): TerminalRef {
            var r = t
            while (true) { val p = parent[r] ?: return r; if (p == r) return r; r = p }
        }
        private fun union(a: TerminalRef, b: TerminalRef) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[ra] = rb
        }

        init {
            project.wires.forEach { union(it.start, it.end) }
            for (c in project.components) {
                val def = ComponentRegistry.get(c.type) ?: continue
                if (def.category == Category.POWER) {
                    // every tap of one source line is the same conductor
                    def.terminals.groupBy { it.name.substringBefore(':') }.values.forEach { g ->
                        val first = TerminalRef(c.id, g[0].name)
                        for (t in g.drop(1)) union(first, TerminalRef(c.id, t.name))
                    }
                }
                if (c.id in blocked) continue          // a blocked device is treated as open
                BehaviorRegistry.get(c.type)?.conducts(c, ctx)?.forEach { (a, b) ->
                    union(TerminalRef(c.id, a), TerminalRef(c.id, b))
                }
            }
            for (c in project.components) {
                val def = ComponentRegistry.get(c.type) ?: continue
                if (def.category != Category.POWER && c.type != "ground") continue
                for (t in def.terminals) {
                    val label = if (c.type == "ground") "PE" else t.name.substringBefore(':')
                    labels.getOrPut(find(TerminalRef(c.id, t.name))) { mutableSetOf() }.add(label)
                }
            }
        }

        private var solved: Map<TerminalRef, Cx>? = null

        /** Potential (phasor) of a terminal: fixed by a source label, otherwise solved from the resistive network. */
        fun volt(c: String, t: String): Cx {
            val root = find(TerminalRef(c, t))
            fixedPotential(root)?.let { return it }
            return (solved ?: solve().also { solved = it })[root] ?: ZERO
        }

        private fun fixedPotential(root: TerminalRef): Cx? =
            labels[root]?.map { sourcePotential(it) }?.maxByOrNull { it.abs() }

        /** Every load is a resistor between two nets (series loads share the voltage). */
        private fun elements(): List<Triple<TerminalRef, TerminalRef, Double>> {
            val out = ArrayList<Triple<TerminalRef, TerminalRef, Double>>()
            for (c in project.components) {
                if (c.id in ctx.burnt) continue
                val def = ComponentRegistry.get(c.type) ?: continue
                fun add(a: String, b: String, r: Double) {
                    out += Triple(find(TerminalRef(c.id, a)), find(TerminalRef(c.id, b)), r)
                }
                when {
                    CoilTypes.isCoil(c.type) -> add("A1", "A2", coilR(c))
                    def.category == Category.INDICATORS -> add("X1", "X2", indicatorR(c))
                    c.type == "motor3" -> {
                        val rw = 220.0 * 220.0 / windingP(c)          // star windings, 220 V each
                        val star = TerminalRef(c.id, "*")
                        for (t in listOf("U", "V", "W")) out += Triple(find(TerminalRef(c.id, t)), star, rw)
                    }
                    c.type == "motor3_6" -> {
                        val rw = 380.0 * 380.0 / windingP(c)          // windings rated for delta (380 V each)
                        add("U1", "U2", rw); add("V1", "V2", rw); add("W1", "W2", rw)
                    }
                    c.type == "motor1" -> add("U1", "U2", 220.0 * 220.0 / (rated(c, "power", 0.75f) * 1000.0 / 0.85))
                }
            }
            return out
        }

        /** Nodal analysis: G is real, so real and imaginary parts of the phasors share one elimination. */
        private fun solve(): Map<TerminalRef, Cx> {
            val elems = elements()
            val fixed = HashMap<TerminalRef, Cx>()
            val unknown = LinkedHashSet<TerminalRef>()
            for ((a, b, _) in elems) for (node in listOf(a, b)) {
                val f = fixedPotential(node)
                if (f != null) fixed[node] = f else unknown.add(node)
            }
            val idx = HashMap<TerminalRef, Int>()
            unknown.forEachIndexed { i, node -> idx[node] = i }
            val n = unknown.size
            val g = Array(n) { DoubleArray(n) }
            val rr = DoubleArray(n)
            val ri = DoubleArray(n)
            for ((a, b, r) in elems) {
                val cond = 1.0 / r
                val ia = idx[a]; val ib = idx[b]
                if (ia != null) {
                    g[ia][ia] += cond
                    if (ib != null) g[ia][ib] -= cond
                    else { val vb = fixed[b] ?: ZERO; rr[ia] += cond * vb.re; ri[ia] += cond * vb.im }
                }
                if (ib != null) {
                    g[ib][ib] += cond
                    if (ia != null) g[ib][ia] -= cond
                    else { val va = fixed[a] ?: ZERO; rr[ib] += cond * va.re; ri[ib] += cond * va.im }
                }
            }
            for (i in 0 until n) g[i][i] += 1e-9
            for (col in 0 until n) {
                var piv = col
                for (r in col + 1 until n) if (Math.abs(g[r][col]) > Math.abs(g[piv][col])) piv = r
                if (piv != col) {
                    val t = g[col]; g[col] = g[piv]; g[piv] = t
                    val a1 = rr[col]; rr[col] = rr[piv]; rr[piv] = a1
                    val a2 = ri[col]; ri[col] = ri[piv]; ri[piv] = a2
                }
                val d = g[col][col]
                if (Math.abs(d) < 1e-15) continue
                for (r in col + 1 until n) {
                    val f = g[r][col] / d
                    if (f == 0.0) continue
                    for (k in col until n) g[r][k] -= f * g[col][k]
                    rr[r] -= f * rr[col]; ri[r] -= f * ri[col]
                }
            }
            val xr = DoubleArray(n); val xi = DoubleArray(n)
            for (i in n - 1 downTo 0) {
                var sr = rr[i]; var si = ri[i]
                for (k in i + 1 until n) { sr -= g[i][k] * xr[k]; si -= g[i][k] * xi[k] }
                xr[i] = sr / g[i][i]; xi[i] = si / g[i][i]
            }
            val out = HashMap<TerminalRef, Cx>(fixed)
            unknown.forEachIndexed { i, node -> out[node] = Cx(xr[i], xi[i]) }
            return out
        }

        fun same(c: String, a: String, b: String) = find(TerminalRef(c, a)) == find(TerminalRef(c, b))
        fun isLatched(id: String) = id in ctx.latched
        fun labelsOf(c: String, t: String): Set<String> = labels[find(TerminalRef(c, t))] ?: emptySet()
        fun allNets(): Collection<Set<String>> = labels.values
        /** The same circuit with every run capacitor taken out (shows which terminal the capacitor really hangs on). */
        fun withoutCaps() = Nets(project, ctx, project.components.filter { it.type == "cap_run" }.map { it.id }.toSet())
        fun find0(t: TerminalRef) = find(t)
    }

    private fun voltageAcross(n: Nets, id: String, a: String, b: String): Float =
        (n.volt(id, a) - n.volt(id, b)).abs().toFloat()

    /** A coil pulls in only with enough voltage (>= 70 % of rated) and only while it is not burnt. */
    private fun coilWant(n: Nets, c: Component, burnt: Set<String>): Boolean {
        if (c.id in burnt) return false
        if (c.type == "rcd") return voltageAcross(n, c.id, "1", "N") >= 154f && "N" in n.labelsOf(c.id, "N")            // needs phase AND neutral
        if (c.type == "photo_sw") return voltageAcross(n, c.id, "L", "N") >= 154f && "N" in n.labelsOf(c.id, "N") && n.isLatched(c.id)   // supplied and in the dark
        if (c.type == "phase_mon") {
            // energised only while all three line voltages are present and balanced (R-S, S-T, T-R)
            val u = listOf(voltageAcross(n, c.id, "R", "S"), voltageAcross(n, c.id, "S", "T"), voltageAcross(n, c.id, "T", "R"))
            return u.all { it in 300f..460f } && (u.max() - u.min()) <= 0.15f * u.max()
        }
        // an electronic timer has polarity: phase on A1 (PH) and neutral on A2 (N); swapped, it does not work
        if (c.type == "timer_unit" && "N" in n.labelsOf(c.id, "A1")) return false
        val v = voltageAcross(n, c.id, "A1", "A2")
        return v > 0f && v / rated(c, "coilVoltage", 220f) >= 0.7f
    }

    private class MM(
        val run: Boolean = false, val dir: Int = 0, val ratio: Float = 1f,
        val brake: Boolean = false, val partial: Boolean = false,
    )

    /** Phase sequence of two line voltages: +1 = L1-L2-L3 (forward), -1 = reverse, 0 = not a three-phase pair. */
    private fun sequence(u: Cx, v: Cx): Int {
        val cross = u.re * v.im - u.im * v.re
        return if (Math.abs(cross) < 1.0) 0 else if (cross < 0) 1 else -1
    }

    /**
     * Three-phase motor on a single-phase supply (delta, run capacitor): the winding corner without L or N is fed through
     * the capacitor. Capacitor between that corner and L turns the motor one way, between it and N the other way.
     * Returns +1 / -1, or null when the motor is not connected this way.
     */
    private fun steinmetz(c: Component, n: Nets): Int? {
        val open = n.withoutCaps()
        fun f(t: String) = open.find0(TerminalRef(c.id, t))
        if (f("U1") != f("W2") || f("V1") != f("U2") || f("W1") != f("V2")) return null           // delta jumpers
        val corner = listOf(f("U1"), f("V1"), f("W1"))
        if (corner.distinct().size != 3) return null
        val lab = listOf("U1", "V1", "W1").map { open.labelsOf(c.id, it) }
        val nc = lab.indexOfFirst { "N" in it }
        val lc = lab.indexOfFirst { l -> l.any { it == "L" || it == "L1" || it == "L2" || it == "L3" } }
        if (nc < 0 || lc < 0 || nc == lc) return null
        val z = (0..2).first { it != nc && it != lc }
        for (k in n.project.components) {
            if (k.type != "cap_run") continue
            val a = corner.indexOf(open.find0(TerminalRef(k.id, "1")))
            val b = corner.indexOf(open.find0(TerminalRef(k.id, "2")))
            if (a < 0 || b < 0 || a == b || (a != z && b != z)) continue
            val other = if (a == z) b else a
            return if (other == lc) 1 else -1
        }
        return null
    }

    /** Motor state from the REAL winding voltages (star/delta, reduced voltage, missing phase, DC braking). */
    private fun motorMode(c: Component, n: Nets): MM {
        fun v(t: String) = n.volt(c.id, t)
        return when (c.type) {
            "motor1" -> {
                val r = ((v("U1") - v("U2")).abs() / 220.0).toFloat()
                if (r >= 0.6f) MM(run = true, dir = 1, ratio = minOf(r, 1.2f)) else MM(partial = r > 0.3f)
            }
            "motor3" -> {
                val s = v("*")
                // single-phase supply with a run capacitor: L and N on two terminals, the capacitor net on a third
                val labs = listOf("U", "V", "W").map { n.labelsOf(c.id, it) }
                val nets = listOf("U", "V", "W").map { n.find(TerminalRef(c.id, it)) }
                val cap = n.project.components.firstOrNull { k -> k.type == "cap_run" && nets.count { it == n.find(TerminalRef(k.id, "1")) } >= 2 }   // the capacitor joins two winding terminals
                if (cap != null && labs.any { "N" in it } && labs.any { l -> l.any { it in setOf("L", "L1", "L2", "L3") } }) return MM(run = true, dir = 1, ratio = 0.9f)
                val r = listOf("U", "V", "W").map { ((v(it) - s).abs() / 220.0).toFloat() }
                val d = sequence(v("U"), v("V"))
                val all = listOf("U", "V", "W").map { n.labelsOf(c.id, it) }
                when {
                    r.all { it >= 0.6f } && d != 0 -> MM(run = true, dir = d, ratio = minOf(r.min(), 1.2f))
                    all.any { "DC+" in it } && all.any { "DC-" in it } -> MM(brake = true)   // DC injection braking
                    r.any { it > 0.3f } -> MM(partial = true)
                    else -> MM()
                }
            }
            "motor3_6" -> {
                steinmetz(c, n)?.let { return MM(run = true, dir = it, ratio = 0.9f) }
                val r = listOf("U", "V", "W").map { ((v("${it}1") - v("${it}2")).abs() / 380.0).toFloat() }
                val d = sequence(v("U1"), v("V1"))
                when {
                    r.all { it >= 0.5f } && d != 0 -> MM(run = true, dir = d, ratio = minOf(r.min(), 1.2f))
                    r.any { it > 0.3f } -> MM(partial = true)
                    else -> MM()
                }
            }
            else -> MM()
        }
    }

    /** Current (A) of every powered load: I = V / R for lamps and coils, motors draw a starting current. */
    private fun loadAmps(project: Project, nets: Nets, speed: Map<String, Float>, burnt: Set<String>): Map<String, Float> {
        val out = HashMap<String, Float>()
        for (c in project.components) {
            val def = ComponentRegistry.get(c.type) ?: continue
            if (c.id in burnt) continue
            when {
                CoilTypes.isCoil(c.type) -> {
                    val v = voltageAcross(nets, c.id, "A1", "A2")
                    if (v > 1f) out[c.id] = (v / coilR(c)).toFloat()
                }
                def.category == Category.INDICATORS -> {
                    val v = voltageAcross(nets, c.id, "X1", "X2")
                    if (v > 1f) out[c.id] = (v / indicatorR(c)).toFloat()
                }
                def.category == Category.MOTORS -> {
                    val mm = motorMode(c, nets)
                    val inA = rated(c, "power", 1.5f) * 1.9f * rated(c, "load", 100f) / 100f
                    val s = (speed[c.id] ?: 0f).coerceIn(0f, 1f)
                    if (mm.run) out[c.id] = inA * mm.ratio * (1f + 3.5f * mm.ratio * mm.ratio * (1f - s))
                    else if (mm.brake) out[c.id] = inA * 0.4f
                }
            }
        }
        return out
    }

    private fun shortSets(n: Nets): List<Set<String>> = n.allNets().filter { set ->
        val supply = set - "PE"
        supply.size >= 2 || ("PE" in set && supply.any { it != "N" })
    }

    private val unstable = SimResult(faults = listOf(Fault("⚠ مدار ناپایدار است (نوسان کنتاکتورها)", true)))

    private class Eval(val result: SimResult, val blow: Set<String>, val trip: Set<String>, val msgs: List<String>)

    /** One simulation step of [dt] seconds. Protection events (blown fuse, trip) re-evaluate the circuit. */
    fun step(
        project: Project, pressed: Set<String>, latched0: Set<String>, positions: Map<String, Int>,
        burnt0: Set<String>, prev: SimResult?, dt: Float,
    ): SimResult {
        var latched = latched0
        var burnt = burnt0
        var prevR = prev
        var dtLeft = dt
        val events = ArrayList<String>()
        var last = SimResult()
        for (iter in 0 until 8) {
            val e = evaluate(project, pressed, latched, positions, burnt, prevR, dtLeft)
            last = e.result
            events += e.msgs
            if (e.blow.isEmpty() && e.trip.isEmpty()) break
            burnt = burnt + e.blow
            latched = latched + e.trip
            prevR = e.result
            dtLeft = 0f
        }
        return last.copy(burnt = burnt, latched = latched, events = events)
    }

    private fun evaluate(
        project: Project, pressed: Set<String>, latched: Set<String>, positions: Map<String, Int>,
        burnt: Set<String>, prev: SimResult?, dt: Float,
    ): Eval {
        val comps = project.components
        val faults = ArrayList<Fault>()
        val msgs = ArrayList<String>()
        if (comps.none { ComponentRegistry.get(it.type)?.category == Category.POWER || it.type == "ground" }) {
            return Eval(SimResult(faults = listOf(Fault("⚠ هیچ منبع تغذیه‌ای در مدار نیست", true)),
                burnt = burnt, latched = latched), emptySet(), emptySet(), emptyList())
        }
        val coils = comps.filter { CoilTypes.isCoil(it.type) }
        val plain = coils.filter { !CoilTypes.isTimer(it.type) }
        val timerCoils = coils.filter { CoilTypes.isTimer(it.type) }
        val coilIds = coils.map { it.id }.toSet()
        val on = (prev?.coilsOn ?: emptySet()).filter { it in coilIds }.toMutableSet()
        val timers = HashMap<String, TimerState>()
        prev?.timers?.forEach { (k, v) -> if (k in coilIds) timers[k] = v }
        val latchedRefs = latched.mapNotNull { id -> comps.firstOrNull { it.id == id }?.reference }.toSet()

        fun ctx() = SimContext(pressed, latched, latchedRefs, positions,
            coils.filter { it.id in on }.map { it.reference }.toSet(), burnt)

        var dtLeft = dt
        var outer = 0
        var settled = false
        while (!settled && outer++ < 60) {
            var stable = false
            var guard = 0
            while (!stable && guard++ < 100) {
                stable = true
                val nets = Nets(project, ctx())
                for (coil in plain) {
                    val want = coilWant(nets, coil, burnt)
                    if (want != (coil.id in on)) {
                        if (want) on += coil.id else on -= coil.id
                        stable = false; break
                    }
                }
            }
            if (!stable) return Eval(unstable.copy(coilsOn = on, burnt = burnt, latched = latched), emptySet(), emptySet(), emptyList())

            var changed = false
            if (timerCoils.isNotEmpty()) {
                val nets = Nets(project, ctx())
                for (t in timerCoils) {
                    val input = coilWant(nets, t, burnt)
                    val st = timers[t.id] ?: TimerState()
                    val preset = t.properties["preset"]?.toFloatOrNull() ?: 5f
                    val ns = when {
                        t.type == "timer_tonf" -> if (input) {
                            if (st.out) TimerState(0f, true, true) else {
                                val el = (if (st.prevIn) st.elapsed else 0f) + dtLeft
                                TimerState(el.coerceAtMost(preset), el >= preset, true)
                            }
                        } else {
                            if (!st.out) TimerState(0f, false, false) else {
                                val el = (if (!st.prevIn) st.elapsed else 0f) + dtLeft
                                TimerState(el.coerceAtMost(preset), el < preset, false)
                            }
                        }
                        CoilTypes.isOnDelay(t.type) -> {
                            val el = if (input) st.elapsed + dtLeft else 0f
                            TimerState(el.coerceAtMost(preset), input && el >= preset, input)
                        }
                        else -> when {
                            input -> TimerState(0f, true, true)
                            st.out -> { val el = st.elapsed + dtLeft; TimerState(el.coerceAtMost(preset), el < preset, false) }
                            else -> TimerState(0f, false, false)
                        }
                    }
                    timers[t.id] = ns
                    if (ns.out != st.out) { changed = true; if (ns.out) on += t.id else on -= t.id }
                }
            }
            dtLeft = 0f
            settled = !changed
        }
        if (!settled) return Eval(unstable.copy(coilsOn = on, burnt = burnt, latched = latched), emptySet(), emptySet(), emptyList())

        val context = ctx()
        val nets = Nets(project, context)
        val active = HashSet<String>(on)
        val operated = HashSet<String>()
        val blow = HashSet<String>()
        val trip = HashSet<String>()

        for (c in comps) {
            val beh = BehaviorRegistry.get(c.type)
            if (beh != null) {
                if (beh.indicatesState && beh.conducts(c, context).isNotEmpty()) active += c.id
                if (beh.operated(c, context)) operated += c.id
            }
        }

        // ---------------- physics: lamps, coils (burn-out), motors ----------------
        val level = HashMap<String, Float>()
        for (c in comps) {
            val def = ComponentRegistry.get(c.type) ?: continue
            if (def.category == Category.INDICATORS) {
                val v = voltageAcross(nets, c.id, "X1", "X2")
                val ratedV = rated(c, "voltage", 220f)
                val ratio = if (c.id in burnt || v <= 1f) 0f else v / ratedV
                if (ratio > 1.35f) { blow += c.id; msgs += "⚠ ${c.reference}: سوخت (ولتاژ بیش از حد)" }
                val target = if (ratio <= 0f) 0f else minOf(ratio, 1.5f).let { Math.pow(it.toDouble(), 1.7).toFloat() }.coerceAtMost(1.3f)
                val old = prev?.level?.get(c.id) ?: 0f
                val nl = if (dt <= 0f) old else old + (target - old) * minOf(1f, dt / 0.25f)
                level[c.id] = nl
                if (nl > 0.02f) active += c.id
            }
            if (CoilTypes.isCoil(c.type) && c.id !in burnt) {
                val v = voltageAcross(nets, c.id, "A1", "A2")
                if (v > 0f && v / rated(c, "coilVoltage", 220f) > 1.35f) { blow += c.id; msgs += "⚠ بوبین ${c.reference} سوخت (ولتاژ بیش از حد)" }
            }
        }

        val speedNow = HashMap<String, Float>()
        val dirNow = HashMap<String, Int>()
        val brakeSet = HashSet<String>()
        for (c in comps) {
            val def = ComponentRegistry.get(c.type) ?: continue
            if (def.category != Category.MOTORS) continue
            val mm = motorMode(c, nets)
            var s = prev?.speed?.get(c.id) ?: 0f
            var d = prev?.motorDir?.get(c.id) ?: 0
            if (mm.run) {
                val target = if (mm.ratio >= 1f) 1f else 1f - (1f - mm.ratio) * 0.43f   // reduced voltage (star) -> lower speed
                if (d == 0 || d == mm.dir || s < 0.03f) { d = mm.dir; s += (target - s) * minOf(1f, dt / 1.2f) }
                else s = maxOf(0f, s - dt / 0.7f)                      // plugging: decelerate before reversing
            } else if (mm.brake) {
                s = maxOf(0f, s - s * minOf(1f, dt / 0.5f) - dt * 0.05f); brakeSet += c.id
            } else s = maxOf(0f, s - s * minOf(1f, dt / 3f) - dt * 0.01f)
            if (s < 0.01f && !mm.run) { s = 0f; d = 0 }
            speedNow[c.id] = s
            dirNow[c.id] = d
            if (s > 0.02f || mm.run) active += c.id
            if (mm.partial) faults += Fault("⚠ ${c.reference}: فازهای موتور ناقص یا اشتباه است", false)
        }

        // ---------------- protection: currents, I²t heat, short circuits ----------------
        val protective = comps.filter { it.id !in burnt && (it.type in fuses || it.type in breakers || it.type in thermals) }
        val amps = loadAmps(project, nets, speedNow, burnt)
        val heat = HashMap<String, Float>()
        val currents = HashMap<String, Float>()
        for (d in protective) {
            val old = prev?.heat?.get(d.id) ?: 0f
            // realistic behaviour: no heating near the rated current (dead band), slow cooling, inverse-time trip
            val isFuse = d.type in fuses
            val isBreaker = d.type in breakers
            val cool = if (isFuse) 20f else if (isBreaker) 30f else 60f
            val dead = if (isFuse) 1.1f else if (isBreaker) 1.13f else 1.05f
            val limit = if (isFuse) 12f else if (isBreaker) 8f else 51f
            if (d.id in latched) { heat[d.id] = maxOf(0f, old - old * minOf(1f, dt / cool)); continue }
            val blockedAmps = loadAmps(project, Nets(project, context, setOf(d.id)), speedNow, burnt)
            var i = 0f
            amps.forEach { (id, a) -> if (id !in blockedAmps) i += a }
            currents[d.id] = i
            val ir = rated(d, "current", if (d.type in fuses) 10f else if (d.type in breakers) 16f else 3f)
            val ratio = i / ir
            var h = old
            // thermal relay class 10A (time compressed): 1.5 x In ~ 40 s, 2 x In ~ 17 s, start-up current never trips
            if (dt > 0f) h = if (ratio >= dead) old + (ratio * ratio - 1f) * dt
                else if (ratio < 1f) maxOf(0f, old - old * dt / cool) else old
            heat[d.id] = h
            if (h >= limit) when {
                d.type in fuses -> { blow += d.id; msgs += "⚠ فیوز ${d.reference} سوخت (اضافه‌جریان ${"%.1f".format(i)}A)" }
                d.type in breakers -> { trip += d.id; msgs += "⚠ کلید ${d.reference} قطع شد (اضافه‌جریان ${"%.1f".format(i)}A)" }
                else -> { trip += d.id; msgs += "⚠ رله حرارتی ${d.reference} تریپ کرد (اضافه‌بار ${"%.1f".format(i)}A)" }
            }
        }

        val shorts = shortSets(nets)
        if (shorts.isNotEmpty()) {
            // The first fuse/breaker whose removal clears the short opens instantly; otherwise the short is fatal.
            val culprit = protective.firstOrNull { d ->
                (d.type in fuses || d.type in breakers) && d.id !in latched && d.id !in blow && d.id !in trip &&
                    shortSets(Nets(project, context, setOf(d.id))).size < shorts.size
            }
            if (culprit != null) {
                if (culprit.type in fuses) { blow += culprit.id; msgs += "⚠ اتصال کوتاه: فیوز ${culprit.reference} سوخت" }
                else { trip += culprit.id; msgs += "⚠ اتصال کوتاه: کلید ${culprit.reference} قطع شد" }
            } else {
                shorts.map { it - "PE" }.forEach { sup ->
                    faults += if (sup.size >= 2) Fault("⚠ اتصال کوتاه بین ${sup.sorted().joinToString(" و ")} (بدون حفاظت)", true)
                    else Fault("⚠ اتصال فاز/منبع به ارت (PE)", true)
                }
            }
        }

        // ---------------- wiring warnings ----------------
        val wireCount = HashMap<TerminalRef, Int>()
        project.wires.forEach {
            wireCount[it.start] = (wireCount[it.start] ?: 0) + 1
            wireCount[it.end] = (wireCount[it.end] ?: 0) + 1
        }
        for (c in comps) {
            val def = ComponentRegistry.get(c.type) ?: continue
            val coilLike = CoilTypes.isCoil(c.type)
            if (!coilLike && def.category != Category.INDICATORS && def.category != Category.MOTORS) continue
            for (t in def.terminals) {
                if (coilLike && t.name != "A1" && t.name != "A2") continue
                if (t.name != "PE" && (wireCount[TerminalRef(c.id, t.name)] ?: 0) == 0)
                    faults += Fault("⚠ ${c.reference}: ترمینال ${t.name} سیم‌کشی نشده", false)
            }
        }

        val wireLabels = project.wires.associate { it.id to nets.labelsOf(it.start.componentId, it.start.terminal) }
        val termLabels = HashMap<String, Set<String>>()
        for (c in project.components) {
            val def = ComponentRegistry.get(c.type) ?: continue
            for (t in def.terminals) { val l = nets.labelsOf(c.id, t.name); if (l.isNotEmpty()) termLabels["${c.id}|${t.name}"] = l }
        }
        val result = SimResult(
            coilsOn = on, active = active, operated = operated, motorDir = dirNow, wireLabels = wireLabels, termLabels = termLabels,
            timers = timers, positions = positions, faults = faults.distinctBy { it.message },
            speed = speedNow, brake = brakeSet, level = level, heat = heat, currents = currents,
            burnt = burnt, latched = latched,
        )
        return Eval(result, blow, trip, msgs)
    }
}
