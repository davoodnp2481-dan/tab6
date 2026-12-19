package com.industrial.simulator.project

import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.model.*

/** [enabled] = false keeps the sample in the list but not openable ("coming soon"). */
class Sample(val title: String, val desc: String, val enabled: Boolean = true, val build: () -> Project)

/** Tiny helper to assemble example circuits in code (components + wires by terminal name). */
private class B(private val name: String) {
    private val comps = ArrayList<Component>()
    private val wires = ArrayList<Wire>()

    fun add(type: String, ref: String, x: Float, y: Float, rot: Int = 0, props: Map<String, String> = emptyMap()): String {
        val def = ComponentRegistry.get(type)
        val id = "c${comps.size + 1}"
        comps += Component(id, ref, type, x, y, rot, properties = (def?.defaultProps ?: emptyMap()) + props)
        return id
    }

    /** Source bus line (single horizontal line). Taps are named "<label>:<dx>" with dx = -160..160 step 10. */
    fun bus(label: String, x: Float, y: Float, rot: Int = 0): String {
        // a source at the bottom (rot = 180) keeps its solid handle on the LEFT: use the "taps face up" variant
        if (rot == 180 && label == "N") return add("src_n_up", "SRC", x, y, 0)
        val type = when (label) {
            "L" -> "src_l"; "N" -> "src_n"; "L1" -> "src_l1"; "L2" -> "src_l2"; "L3" -> "src_l3"
            "PE" -> "src_pe"; "DC+" -> "src_dcp"; "DC-" -> "src_dcn"; else -> "src_l"
        }
        return add(type, "SRC", x, y, rot)
    }

    /** Complete 3-phase source: lines L1 L2 L3 N PE (y = -60,-30,0,30,60). Taps "<line>:<dx>". */
    fun ac3(x: Float, y: Float): String = add("ac3", "SRC", x, y)

    fun w(a: String, ta: String, b: String, tb: String) {
        wires += Wire("w${wires.size + 1}", TerminalRef(a, ta), TerminalRef(b, tb))
    }

    fun build() = Project(name, name, 1, DesignMode.STANDARD, comps.toList(), wires.toList())
}

/** One part of a parallel group. */
private class Part(val type: String, val ref: String, val inT: String, val outT: String, val props: Map<String, String> = emptyMap())

/** Vertical wiring column: parts are placed one below the other and wired in series (straight vertical wires). */
private class Col(private val b: B, val x: Float, var y: Float, var prev: String, var prevT: String) {
    /** The component this column started from (the L bus of a control circuit). */
    val root: String = prev

    fun next(type: String, ref: String, inT: String, outT: String, props: Map<String, String> = emptyMap()): String {
        val id = b.add(type, ref, x, y, props = props)
        b.w(prev, prevT, id, inT)
        prev = id; prevT = outT; y += 100f
        return id
    }

    /** Junction point after the current part (a node several branches can start from). */
    fun junction(): String {
        val id = b.add("junction", "J", x, y - 35f)
        b.w(prev, prevT, id, "1")
        prev = id; prevT = "1"; y += 30f
        return id
    }

    /** Parallel group (e.g. start button + seal-in contact): junction, parts side by side, junction. */
    fun parallel(parts: List<Part>) {
        val top = junction()
        val py = y
        val offs = if (parts.size == 2) listOf(-45f, 45f) else listOf(-80f, 0f, 80f)
        val ids = parts.mapIndexed { i, p -> b.add(p.type, p.ref, x + offs[i], py, props = p.props) }
        parts.forEachIndexed { i, p -> b.w(top, "1", ids[i], p.inT) }
        val bottom = b.add("junction", "J", x, py + 65f)
        parts.forEachIndexed { i, p -> b.w(ids[i], p.outT, bottom, "1") }
        prev = bottom; prevT = "1"; y = py + 130f
    }
}

/** The power circuit sits far to the right of the control circuit (clear gap between them). */
private const val PX = 220f
private const val SRC_X = 380f + PX

private class Dol(val contactor: String, val thermal: String, val motor: String)

/**
 * One motor branch of the power circuit: [MCB] -> contactor -> thermal element -> motor, fed from the 3-phase source.
 * Every part of a branch is centred on the same x, so the wires between them are straight vertical lines.
 */
private fun dolMain(
    b: B, src: String, idx: Int, motorRef: String, kRef: String, olRef: String,
    power: String = "1.5kW", mcbRef: String? = null,
): Dol {
    val x0 = 300f + PX + 180f * idx
    val lines = listOf("L1", "L2", "L3")
    val pin = listOf("1", "3", "5"); val pout = listOf("2", "4", "6")
    fun tap(i: Int) = "${lines[i]}:${(x0 + (i - 1) * 20f - SRC_X).toInt()}"
    var yK = 270f
    var from: String? = null
    if (mcbRef != null) {
        from = b.add("mcb3", mcbRef, x0, 270f)
        for (i in 0..2) b.w(src, tap(i), from, pin[i])
        yK = 390f
    }
    val k = b.add("contactor3", kRef, x0, yK)
    val t = b.add("thermal3", olRef, x0, yK + 120f, props = mapOf("current" to "3A"))
    val m = b.add("motor3", motorRef, x0, yK + 260f, props = mapOf("power" to power))
    for (i in 0..2) {
        if (from != null) b.w(from, pout[i], k, pin[i]) else b.w(src, tap(i), k, pin[i])
        b.w(k, pout[i], t, pin[i]); b.w(t, pout[i], m, listOf("U", "V", "W")[i])
    }
    b.w(src, "PE:${(x0 + 60f - SRC_X).toInt()}", m, "PE")     // straight down, then into the PE terminal
    return Dol(k, t, m)
}

/** Control circuit head: L bus -> fuse F1 -> thermal contacts 95-96 (right after the fuse). */
private fun ctlHead(b: B, x: Float, ols: List<String>): Col {
    val lbus = b.bus("L", x, -60f)
    val col = Col(b, x, 40f, lbus, "L:0")
    col.next("fuse", "F1", "1", "2")
    ols.forEach { col.next("thermal_nc", it, "95", "96") }
    return col
}

object SampleProjects {
    val all = listOf(
        Sample("1) Start / Stop", "راه‌اندازی و توقف موتور با شستی و خودنگهدار (با کلید و رله حرارتی)") { startStop() },
        Sample("2) Forward / Reverse", "چپ‌گرد/راست‌گرد با اینترلاک الکتریکی") { forwardReverse() },
        Sample("3) Star / Delta", "راه‌اندازی ستاره/مثلث با تایمر (K1 اصلی، K2 ستاره، K3 مثلث)") { starDelta() },
        Sample("4) Sequential Starting", "راه‌اندازی یکی پس از دیگری: M2 فقط وقتی M1 روشن است") { sequential() },
        Sample("5) Two-Station Control", "کنترل یک موتور از دو محل (دو استارت موازی، دو استپ سری)") { twoStation() },
        Sample("6) Timer Control", "موتور بعد از استارت ۵ ثانیه کار می‌کند و خودکار خاموش می‌شود") { timerRun() },
    )

    /** Green run lamp fed from the L bus through an auxiliary contact of K1 (column x). */
    private fun runLamp(b: B, lbus: String, tapDx: Int, x: Float, nBus: String, nTap: Int) {
        val kc = b.add("contact_no", "K1", x, 140f)
        val h = b.add("lamp_green", "H1", x, 240f)
        b.w(lbus, "L:$tapDx", kc, "13"); b.w(kc, "14", h, "X1"); b.w(h, "X2", nBus, "N:$nTap")
    }

    private fun startStop(): Project {
        val b = B("Start/Stop")
        val src = b.ac3(SRC_X, 80f)
        dolMain(b, src, 0, "M1", "K1", "F2", mcbRef = "QF1")
        val col = ctlHead(b, 40f, listOf("F2"))
        col.next("pb_nc", "S1", "11", "12")
        col.parallel(listOf(Part("pb_no", "S2", "13", "14"), Part("contact_no", "K1", "13", "14")))
        val k = col.next("coil", "K1", "A1", "A2")
        val n = b.bus("N", 40f, col.y + 10f, rot = 180)
        b.w(k, "A2", n, "N:0")
        return b.build()
    }

    private fun forwardReverse(): Project {
        val b = B("Forward/Reverse")
        val src = b.ac3(SRC_X, 80f)
        val k1 = b.add("contactor3", "K1", SRC_X - 90f, 390f)
        val k2 = b.add("contactor3", "K2", SRC_X + 90f, 390f)
        val ol = b.add("thermal3", "F2", SRC_X, 530f, props = mapOf("current" to "3A"))
        val m = b.add("motor3", "M1", SRC_X, 670f)
        val lines = listOf("L1", "L2", "L3"); val pin = listOf("1", "3", "5"); val pout = listOf("2", "4", "6")
        for (i in 0..2) {
            b.w(src, "${lines[i]}:${-110 + 20 * i}", k1, pin[i])          // straight down onto K1
            b.w(src, "${lines[i]}:${70 + 20 * i}", k2, pin[i])            // straight down onto K2
            b.w(k1, pout[i], ol, pin[i])
            b.w(k2, pout[i], ol, pin[2 - i])                              // K2 swaps L1 <-> L3 => reverse rotation
            b.w(ol, pout[i], m, listOf("U", "V", "W")[i])
        }
        b.w(src, "PE:140", m, "PE")
        // control: two branch columns, forward (left) and reverse (right)
        val col = ctlHead(b, 40f, listOf("F2"))
        col.next("pb_nc", "S1", "11", "12")
        val j1 = col.junction()
        val colB = Col(b, 200f, col.y, j1, "1")
        col.parallel(listOf(Part("pb_no", "S2", "13", "14"), Part("contact_no", "K1", "13", "14")))
        col.next("contact_nc", "K2", "21", "22")
        val c1 = col.next("coil", "K1", "A1", "A2")
        colB.parallel(listOf(Part("pb_no", "S3", "13", "14"), Part("contact_no", "K2", "13", "14")))
        colB.next("contact_nc", "K1", "21", "22")
        val c2 = colB.next("coil", "K2", "A1", "A2")
        val n = b.bus("N", 120f, col.y + 10f, rot = 180)
        b.w(c1, "A2", n, "N:-80"); b.w(c2, "A2", n, "N:80")
        return b.build()
    }

    /** Star/Delta: K1 main, K2 star (shorts U2 V2 W2), K3 delta; timer KT1 swaps K2 -> K3 after 5 s. */
    private fun starDelta(): Project {
        val b = B("Star/Delta")
        val src = b.ac3(SRC_X, 80f)
        val x = SRC_X
        val q = b.add("mcb3", "QF1", x, 270f)
        val k1 = b.add("contactor3", "K1", x, 390f)
        val ol = b.add("thermal3", "F2", x, 530f, props = mapOf("current" to "8A"))
        val m = b.add("motor3_6", "M1", x, 720f)
        val k3 = b.add("contactor3", "K3", x + 140f, 730f)
        val k2 = b.add("contactor3", "K2", x + 260f, 730f)
        val j5 = b.add("junction", "J5", x + 260f, 830f)
        val lines = listOf("L1", "L2", "L3"); val pin = listOf("1", "3", "5"); val pout = listOf("2", "4", "6")
        val mTop = listOf("U1", "V1", "W1")
        for (i in 0..2) {
            b.w(src, "${lines[i]}:${-20 + 20 * i}", q, pin[i]); b.w(q, pout[i], k1, pin[i])
            b.w(k1, pout[i], ol, pin[i]); b.w(ol, pout[i], m, mTop[i])
            b.w(k3, pin[i], m, mTop[i])                     // delta: U1-W2, V1-U2, W1-V2
        }
        b.w(k3, "2", m, "W2"); b.w(k3, "4", m, "U2"); b.w(k3, "6", m, "V2")
        b.w(k2, "1", m, "W2"); b.w(k2, "3", m, "U2"); b.w(k2, "5", m, "V2")   // star point
        b.w(k2, "2", j5, "1"); b.w(k2, "4", j5, "1"); b.w(k2, "6", j5, "1")
        b.w(src, "PE:80", m, "PE")
        // control: start / stop / seal-in, then KT1 and the K2 (star) and K3 (delta) branches
        val col = ctlHead(b, 40f, listOf("F2"))
        col.next("pb_nc", "S1", "11", "12")
        col.parallel(listOf(Part("pb_no", "S2", "13", "14"), Part("contact_no", "K1", "13", "14")))
        val node = col.prev
        val yb = col.y
        val kt = b.add("timer_ton", "KT1", 150f, yb, props = mapOf("preset" to "5"))
        b.w(node, "1", kt, "A1")
        val c1 = col.next("coil", "K1", "A1", "A2")
        val cs = Col(b, 250f, yb, node, "1")
        cs.next("contact_ton_nc", "KT1", "15", "16"); cs.next("contact_nc", "K3", "21", "22")
        val c2 = cs.next("coil", "K2", "A1", "A2")
        val cd = Col(b, 350f, yb, node, "1")
        cd.next("contact_ton_no", "KT1", "17", "18"); cd.next("contact_nc", "K2", "21", "22")
        val c3 = cd.next("coil", "K3", "A1", "A2")
        val n = b.bus("N", 200f, cs.y + 10f, rot = 180)
        b.w(c1, "A2", n, "N:-160"); b.w(kt, "A2", n, "N:-50"); b.w(c2, "A2", n, "N:50"); b.w(c3, "A2", n, "N:150")
        return b.build()
    }

    private fun sequential(): Project {
        val b = B("Sequential Starting")
        val src = b.ac3(SRC_X, 80f)
        dolMain(b, src, 0, "M1", "K1", "F2"); dolMain(b, src, 1, "M2", "K2", "F3")
        val col = ctlHead(b, 40f, listOf("F2", "F3"))
        col.next("pb_nc", "S1", "11", "12")
        val jm = col.junction()
        val c2 = Col(b, 140f, col.y, jm, "1")
        col.parallel(listOf(Part("pb_no", "S2", "13", "14"), Part("contact_no", "K1", "13", "14")))
        val k1 = col.next("coil", "K1", "A1", "A2")
        // M2 may only start while K1 (motor 1) is running
        c2.next("contact_no", "K1", "13", "14")
        c2.parallel(listOf(Part("pb_no", "S3", "13", "14"), Part("contact_no", "K2", "13", "14")))
        val k2 = c2.next("coil", "K2", "A1", "A2")
        val n = b.bus("N", 90f, maxOf(col.y, c2.y) + 10f, rot = 180)
        b.w(k1, "A2", n, "N:-50"); b.w(k2, "A2", n, "N:50")
        return b.build()
    }

    private fun twoStation(): Project {
        val b = B("Two-Station Control")
        val src = b.ac3(SRC_X, 80f)
        dolMain(b, src, 0, "M1", "K1", "F2")
        val col = ctlHead(b, 140f, listOf("F2"))
        col.next("pb_nc", "S1", "11", "12")
        col.next("pb_nc", "S3", "11", "12")
        col.parallel(listOf(Part("pb_no", "S2", "13", "14"), Part("pb_no", "S4", "13", "14"), Part("contact_no", "K1", "13", "14")))
        val k = col.next("coil", "K1", "A1", "A2")
        val n = b.bus("N", 140f, col.y + 10f, rot = 180)
        b.w(k, "A2", n, "N:0")
        return b.build()
    }


    private fun timerRun(): Project {
        val b = B("Timer Control")
        val src = b.ac3(SRC_X, 80f)
        dolMain(b, src, 0, "M1", "K1", "F2")
        val col = ctlHead(b, 140f, listOf("F2"))
        col.next("pb_nc", "S1", "11", "12")
        col.parallel(listOf(Part("pb_no", "S2", "13", "14"), Part("contact_no", "K1", "13", "14")))
        col.next("contact_ton_nc", "KT1", "15", "16")           // opens when the timer has run out
        val jd = col.junction()
        val k = b.add("coil", "K1", 140f, col.y)
        val kt = b.add("timer_ton", "KT1", 240f, col.y, props = mapOf("preset" to "5"))
        b.w(jd, "1", k, "A1"); b.w(jd, "1", kt, "A1")
        val n = b.bus("N", 190f, col.y + 110f, rot = 180)
        b.w(k, "A2", n, "N:-50"); b.w(kt, "A2", n, "N:50")
        runLamp(b, col.root, 100, 240f, n, 50)
        return b.build()
    }


}
