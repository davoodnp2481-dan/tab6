package com.industrial.simulator.cabinet

import kotlinx.serialization.Serializable

/** Sizes in mm. [px] is the picture's crop box and [pins] the screw positions inside the source picture. */
enum class Kind(val title: String, val w: Int, val h: Int, private val px: String = "0,0,1,1", private val pins: String = "") {
    RAIL("ریل DIN", 300, 35), DUCT("داکت", 300, 40),
    MCB1("مینیاتوری ۱پل", 18, 85, "0,0,100,100", "1:50,9 2:50,91"),
    MCB3("مینیاتوری ۳پل", 54, 85, "0,0,100,100", "1:19,9 3:50,9 5:79,9 2:19,90 4:50,90 6:79,90"),
    CONTACTOR("کنتاکتور", 52, 80, "188,36,1010,1250", "1:367,293 3:597,293 5:830,293 A1:296,464 13:903,464 A2:294,922 14:904,922 2:367,1115 4:598,1115 6:830,1115"),
    AUX("کنتاکت کمکی", 32, 36, "172,62,1142,1122", "13:317,368 21:543,368 33:769,368 41:1000,368 14:317,885 22:543,885 34:769,885 42:1000,885"),
    THERMAL("بی‌متال", 49, 66, "188,18,1090,1190", "97:330,835 98:540,835 95:750,835 96:955,835 2:385,1000 4:637,1000 6:890,1000"),
    TIMER("تایمر", 36, 82, "278,32,845,1330", "N:393,128 PH:505,128 SEL:616,128 18:393,1210 15:505,1210 16:616,1210"),
    BLAMP("چراغ سیگنال", 100, 70, "155,62,1385,935", "L1:373,272 N1:500,272 L2:710,272 N2:835,272 L3:1050,272 N3:1170,272"),
    BSS("شستی‌های دوبل", 130, 70, "20,98,1515,890", "11:160,315 12:226,315 13:303,315 14:371,315 21:497,315 22:562,315 23:640,315 24:707,315 31:833,315 32:897,315 33:975,315 34:1041,315 41:1170,315 42:1235,315 43:1312,315 44:1378,315"),
    BSTART("شستی‌های استارت", 120, 68, "20,58,1515,905", "13:223,283 14:353,283 23:541,283 24:675,283 33:862,283 34:994,283 43:1182,283 44:1313,283"),
    BSTOP("شستی‌های استپ", 120, 68, "20,58,1520,905", "11:222,283 12:355,283 21:540,283 22:676,283 31:862,283 32:996,283 41:1182,283 42:1316,283"),
    MOTOR("موتور سه‌فاز", 200, 210, "0,0,420,440", "U1:170,49 V1:198,49 W1:226,49 W2:170,76 U2:198,76 V2:226,76 PE:273,48"),
    PROBE("فازمتر", 10, 10),
    TERMINAL("ترمینال", 11, 50, "240,12,787,1520", "a:512,345 b:512,1145"),
    NBAR("شینه نول", 150, 25, "50,183,2122,531", "N1:333,330 N2:545,330 N3:761,330 N4:976,330 N5:1192,330 N6:1408,330 N7:1624,330 N8:1838,330"),
    EBAR("شینه ارت", 150, 30, "66,138,2110,545", "PE1:298,336 PE2:492,336 PE3:727,336 PE4:973,336 PE5:1204,336 PE6:1445,336 PE7:1678,336 PE8:1878,336"),
    GLAND("منبع ورودی", 60, 34),
    START("استارت", 30, 30, "0,0,100,100", "13:50,15 14:50,85"),
    STOP("استپ", 30, 30, "0,0,100,100", "11:50,15 12:50,85"),
    MCCB("کلید کمپکت", 105, 160, "190,30,1010,1285", "1:343,105 3:600,105 5:860,105 2:345,1198 4:600,1198 6:860,1198"),
    RCD("محافظ جان", 36, 85, "250,20,975,1260", "1:437,143 N:790,143 2:437,1108 N2:790,1108"),
    LAMP("چراغ روی درب", 30, 30, "0,0,100,100", "x1:28,50 x2:68,50"),
    VOLT("ولت‌متر سه‌فاز", 96, 100, "0,0,100,100", "R:24,61 S:41,61 T:58,61 N:77,61"),
    /** Maintained 0-1 selector on the door (two contacts, closed in position 1). */
    SELECTOR("سلکتور ۰-۱", 48, 56, "0,0,100,100", "x1:26,58 x2:73,58"),
    /** Three-phase monitoring relay: R S T measuring inputs and two change-over contacts. */
    PHASEREL("رله کنترل فاز", 70, 85, "0,0,100,100", "R:58,6 S:73,6 T:86,6 18:14,88 15:29,88 16:43,88 28:58,88 25:72,88 26:85,88"),
    // wall (building) switches and the lamp holder of the workbench, real faceplate sizes in mm
    SW1("کلید تک‌پل", 60, 74, "0,0,100,100", "a:37,9 b:62,9"),
    SW2("کلید دوپل", 64, 76, "0,0,100,100", "L:35,8 1:50,8 2:66,8"),
    SW3("کلید تبدیل", 64, 74, "0,0,100,100", "L:32,8 1:50,8 2:67,8"),
    SWX("کلید صلیبی", 66, 76, "0,0,100,100", "L1a:26,9 L1b:41,9 L2a:57,9 L2b:74,9"),
    BULB("لامپ و سرپیچ", 70, 79, "0,0,100,100", "x1:10,34 x2:89,34"),
    /** Photocell (dusk switch): L, N and the switched load output. */
    PHOTO("فتوسل", 62, 70, "0,0,100,100", "L:35,69 N:49,69 Load:64,69"),
    /** Motor-run capacitor for single-phase operation of a three-phase motor. */
    CAP("خازن", 96, 156, "0,0,100,100", "a:35,93 b:58,93"),
    MOTOR1("موتور تک‌فاز", 200, 210, "0,0,420,440", "L:180,61 N:215,61 PE:249,61"),
    /** Door-bell push: a wall key that only stays closed while it is held. */
    BELL("کلید زنگ", 60, 74, "0,0,100,100", "a:37,9 b:62,9"),
    /** Electric alarm bell (school bell): a 220 V load that rings while it is energised. */
    ALARM("زنگ اخبار", 60, 104, "0,0,100,100", "L:26.2,2.5 N:73.9,2.5"),
    // video door phone set (see Intercom.kt)
    VOUT("پنل بیرونی در بازکن", 100, 106, "0,0,100,100", "1:85.1,18.1 2:85.1,24.8 3:85.1,31.8 4:85.1,38.7 B1:85.1,45.7 B2:85.1,52.3 L1:85.1,60 L2:85.1,67.6 12:85.1,75.4 0:85.1,82.7"),
    VIN("پنل داخلی در بازکن", 130, 95, "0,0,100,100", "VIDEO:7.3,18.9 PIN2:7.3,25.2 GND:7.3,31.6 AUD:7.3,37.9 BELL:7.3,44.1 L:5,71.7 N:5,77.3"),
    VPSU("منبع تغذیه ۱۲ ولت", 72, 65, "0,0,100,100", "L:24.8,10.2 N:41,10.2 V1:59,10.2 V2:75.1,10.2"),
    VLOCK("قفل برقی", 95, 40, "0,0,100,100", "L1:5.9,35.5 L2:5.9,59.3");

    val isDevice get() = this in listOf(MCB1, MCB3, CONTACTOR, TIMER, TERMINAL, RCD, PHASEREL)
    val isIntercom get() = this == VOUT || this == VIN || this == VPSU || this == VLOCK
    val isDoor get() = this == LAMP || this == VOLT || this == SELECTOR
    /** Wall switches (touch toggles them). */
    val isWallSwitch get() = this == SW1 || this == SW2 || this == SW3 || this == SWX || this == BELL
    val isAccessory get() = this == AUX || this == THERMAL

    /** Terminal name to position as a fraction of the footprint. */
    val terminals: List<Pair<String, Pair<Float, Float>>> by lazy {
        val b = px.split(",").map { it.toFloat() }
        pins.split(" ").filter { it.isNotEmpty() }.map {
            val (n, p) = it.split(":")
            val (x, y) = p.split(",").map { v -> v.toFloat() }
            n to ((x - b[0]) / (b[2] - b[0]) to (y - b[1]) / (b[3] - b[1]))
        }
    }
}

/** Both motors stand outside the enclosure (or on the bench top) and slide instead of mounting on a rail. */
val Kind.isMotor get() = this == Kind.MOTOR || this == Kind.MOTOR1

@Serializable
data class Item(
    val id: Int, val kind: Kind, val x: Int, val y: Int, val length: Int = kind.w, val vertical: Boolean = false,
    val rail: Int? = null, val flipped: Boolean = false, val host: Int? = null,
    /** Gland only: 0 = empty, 1 = single-phase cable, 3 = three-phase cable. */
    val cable: Int = 0,
    /** Free end of the cable, relative to its hole. */
    val ex: Int = 0, val ey: Int = 120,
    /** Terminal block colour index. */
    val tint: Int = 0,
    /** Timer: the time set on the dial (seconds, or minutes when SELECT is tied to PH). */
    val setting: Int = 10,
    /** Duct on a door is slimmer; the motor on a bench is half size. */
    val slim: Boolean = false,
    /** Faulty part (troubleshooting): behaves as if it were disconnected. */
    val dead: Boolean = false,
    /** Cable only: extra quarter turns. */
    val turn: Int = 0,
) {
    val f get() = if (slim && kind.isMotor) 0.5f else 1f
    private val thick get() = if (kind == Kind.DUCT && slim) 25 else (kind.h * f).toInt()
    private val span get() = if (kind == Kind.RAIL || kind == Kind.DUCT) length else (kind.w * f).toInt()
    val w get() = if (vertical) thick else span
    val h get() = if (vertical) span else thick
    fun near(o: Item, gap: Int) = x < o.x + o.w + gap && o.x < x + w + gap && y < o.y + o.h + gap && o.y < y + h + gap
}

@Serializable
data class Link(val a: Int, val at: String, val b: Int, val bt: String, val color: String? = null, val broken: Boolean = false)

@Serializable
data class Cabinet(
    val width: Int = 400, val height: Int = 500, val deviceGap: Int = 0,
    val items: List<Item> = emptyList(), val wires: List<Link> = emptyList(),
    val panels: Int = 1, val removed: Set<String> = emptySet(),
    /** Open work bench instead of an enclosure: rails only, no ducts. */
    val bench: Boolean = false,
) {
    fun onDoor(cx: Float) = cx - panelOf(cx) * step > width * 1.13f
    fun item(id: Int?) = items.firstOrNull { it.id == id }
    /** Panels stand side by side; items use one shared millimetre coordinate system. */
    val step get() = width * 11 / 5
    fun panelOf(x: Float) = ((x + width / 8) / step).toInt().coerceIn(0, panels - 1)
    private fun panelOf(i: Item) = panelOf(i.x + i.w / 2f)

    fun addPanel() = copy(panels = panels + 1)

    fun removeLastPanel(): Cabinet {
        if (panels == 1) return this
        val gone = items.filter { panelOf(it) == panels - 1 }.fold(this) { c, i -> c.remove(i.id) }
        return gone.copy(panels = panels - 1)
    }

    fun removeWire(l: Link) = copy(wires = wires - l, removed = if (l in wires) removed else removed + "${l.a}:${l.at}")

    fun paint(l: Link, color: String) = copy(wires = wires.map { if (it == l) it.copy(color = color) else it })

    private val solid get() = items.filter { it.kind != Kind.RAIL && it.kind != Kind.GLAND && it.kind != Kind.AUX && !it.kind.isMotor && !it.kind.isDoor }

    fun outside() = items.filter { it.kind != Kind.GLAND && !it.kind.isMotor && !it.kind.isDoor && (it.x < panelOf(it) * step || it.y < 0 || it.x + it.w > panelOf(it) * step + width || it.y + it.h > height) }.map { it.id }.toSet()

    fun conflicts(): Set<Int> {
        val bad = mutableSetOf<Int>()
        for (a in solid.filter { it.kind != Kind.DUCT }) for (b in solid) {
            if (a.id == b.id || a.host == b.id || b.host == a.id) continue
            if (a.near(b, if (b.kind == Kind.DUCT) 0 else deviceGap)) { bad += a.id; bad += b.id }
        }
        return bad
    }

    fun occupancy() = solid.sumOf { it.w * it.h } * 100 / (width * height * panels)

    /** Screw position in mm, following the part's rotation. */
    fun point(id: Int, name: String): P? {
        val i = item(id) ?: return null
        if (i.kind == Kind.GLAND) {
            val cx = i.x + i.w / 2f
            val cy = i.y + i.h / 2f
            if (name == "link") return P(cx, cy)
            val k = cores(i).indexOf(name)
            if (k < 0) return null
            var dx = i.w * (k + 1f) / (cores(i).size + 1) - i.w / 2f
            var dy = -i.h / 2f
            repeat(quarter(i)) { val t = dx; dx = -dy; dy = t }
            return P(cx + dx, cy + dy)
        }
        var (fx, fy) = i.kind.terminals.firstOrNull { it.first == name }?.second ?: return null
        if (i.flipped) { fx = 1 - fx; fy = 1 - fy }
        if (i.vertical) { val t = fx; fx = 1 - fy; fy = t }
        return P(i.x + fx * i.w, i.y + fy * i.h)
    }

    /** Cable direction: tips point into the board, plus the turns the user added. */
    fun quarter(g: Item) = ((if (g.y > height / 2) 0 else 2) + g.turn) % 4

    fun cores(g: Item) = when (g.cable) { 3 -> listOf("L1", "L2", "L3", "N", "PE"); 1 -> listOf("L", "N", "PE"); else -> emptyList() }

    /** Terminals that can take a wire (contactor outputs are taken when a thermal relay is plugged in). */
    fun names(i: Item): List<String> {
        if (i.kind == Kind.GLAND) return cores(i)
        val plugged = i.kind == Kind.CONTACTOR && items.any { it.host == i.id && it.kind == Kind.THERMAL }
        return i.kind.terminals.map { it.first }.filter { !(plugged && it in listOf("2", "4", "6")) }
    }

    /** The user's wires plus neutral and earth cores of every cable, run to the first free bar screw. */
    fun allWires(): List<Link> {
        val out = wires.toMutableList()
        for (g in items.filter { it.kind == Kind.GLAND }) for ((core, bar) in listOf("N" to Kind.NBAR, "PE" to Kind.EBAR)) {
            if (core !in cores(g) || "${g.id}:$core" in removed || out.any { (it.a == g.id && it.at == core) || (it.b == g.id && it.bt == core) }) continue
            val free = items.filter { it.kind == bar && panelOf(it) == panelOf(g) }.flatMap { b -> names(b).map { b.id to it } }
                .firstOrNull { (id, n) -> out.none { (it.a == id && it.at == n) || (it.b == id && it.bt == n) } } ?: continue
            out += Link(g.id, core, free.first, free.second)
        }
        return out
    }

    fun connect(a: Int, at: String, b: Int, bt: String) =
        if (a == b && at == bt) this else copy(wires = wires + Link(a, at, b, bt))

    /** Fixes a dragged accessory on the nearest free contactor; null when none is close enough. */
    fun drop(id: Int): Cabinet? {
        val a = item(id) ?: return null
        fun far(c: Item) = kotlin.math.hypot((c.x + c.w / 2 - a.x - a.w / 2).toFloat(), (c.y + c.h / 2 - a.y - a.h / 2).toFloat())
        val c = items.filter { c -> c.kind == Kind.CONTACTOR && !c.vertical && !c.flipped && items.none { it.id != id && it.host == c.id && it.kind == a.kind } }
            .minByOrNull { far(it) }?.takeIf { far(it) < 90f } ?: return null
        val blades = listOf("2", "4", "6")
        val kept = if (a.kind != Kind.THERMAL) wires else wires.filterNot { (it.a == c.id && it.at in blades) || (it.b == c.id && it.bt in blades) }
        return copy(items = items.map { if (it.id == id) it.copy(host = c.id) else it }, wires = kept).follow()
    }

    fun cableEnd(id: Int, x: Int, y: Int) = copy(items = items.map { if (it.id == id) it.copy(ex = x - it.x - it.w / 2, ey = y - it.y - it.h / 2) else it })

    fun removePanel(k: Int): Cabinet {
        if (panels == 1) return this
        val gone = items.filter { panelOf(it) == k }.fold(this) { c, i -> c.remove(i.id) }
        return gone.copy(panels = panels - 1, items = gone.items.map { if (panelOf(it) > k) it.copy(x = it.x - step) else it })
    }

    /** Swaps a panel (with everything in it) with its neighbour. */
    fun movePanel(k: Int, by: Int): Cabinet {
        val o = k + by
        if (o !in 0 until panels) return this
        return copy(items = items.map {
            when (panelOf(it)) { k -> it.copy(x = it.x + by * step); o -> it.copy(x = it.x - by * step); else -> it }
        })
    }

    private fun mount(d: Item, r: Item, along: Int): Item {
        val m = d.copy(vertical = r.vertical, rail = r.id)
        return if (r.vertical) m.copy(x = r.x + r.w / 2 - m.w / 2, y = along.coerceIn(r.y, maxOf(r.y, r.y + r.h - m.h)))
        else m.copy(x = along.coerceIn(r.x, maxOf(r.x, r.x + r.w - m.w)), y = r.y + r.h / 2 - m.h / 2)
    }

    /** Keeps plugged-in accessories on their contactor. */
    private fun follow() = copy(items = items.map {
        val c = item(it.host) ?: return@map it
        val top = if (it.kind == Kind.THERMAL) 64 else 23
        it.copy(x = c.x + (c.w - it.kind.w) / 2, y = c.y + top, vertical = false)
    })

    fun add(kind: Kind, preferred: Int? = null, panel: Int = 0): Cabinet {
        val left = panel * step
        val id = (items.maxOfOrNull { it.id } ?: 0) + 1
        val n = items.count { it.kind == kind }
        if (kind.isAccessory) {
            val c = items.filter { c -> c.kind == Kind.CONTACTOR && !c.vertical && !c.flipped && items.none { it.host == c.id && it.kind == kind } }
                .minByOrNull { if (it.id == preferred) 0 else 1 } ?: return this
            return copy(items = items + Item(id, kind, 0, 0, host = c.id), wires = if (kind != Kind.THERMAL) wires else
                wires.filterNot { (it.a == c.id && it.at in listOf("2", "4", "6")) || (it.b == c.id && it.bt in listOf("2", "4", "6")) }).follow()
        }
        if (kind == Kind.GLAND) return copy(items = items + Item(id, kind, left + 60 + 40 * (n % 7), height - 40, cable = 1))
        // the motor stands on the floor beside the enclosure, or on the bench top
        if (kind.isMotor) return copy(items = items + Item(id, kind,
            if (bench) left + 60 + 120 * n else -260 - 250 * n,
            if (bench) height + 50 - kind.h / 2 else (height * 1.1f).toInt() + 20 - kind.h, slim = bench))
        // lamps and meters start on the inner face of the open door
        if (kind.isDoor) {
            val spot = freeSpot(Item(id, kind, 0, 0), left + width * 12 / 10, left + width * 2 - kind.w, 40, height - kind.h - 40)
            return copy(items = items + Item(id, kind, spot?.first ?: (left + width * 13 / 10 + 100 * (n % 2)), spot?.second ?: (60 + 110 * (n / 2))))
        }
        if (!kind.isDevice) {
            val one = Item(id, kind, left + 30, 40, minOf(kind.w, width - 60))
            val xMin = left + 20; val xMax = left + width - one.w - 20
            val centre = left + (width - one.w) / 2
            val xs = (xMin..maxOf(xMin, xMax) step 10).toList()
            val spot = when {
                kind == Kind.RAIL || kind == Kind.DUCT -> null
                // lamps fill the top of the work area from the middle outwards, nearest free place first
                bench && kind == Kind.BULB -> freeSpotIn(one, xs.sortedWith(compareBy({ kotlin.math.abs(it - centre) }, { it })), 20, height - one.h - 10)
                // the photocell goes to the top, to the right of the lamps
                bench && kind == Kind.PHOTO -> {
                    val from = (items.filter { it.kind == Kind.BULB }.maxOfOrNull { it.x + it.w } ?: centre) + 10
                    freeSpotIn(one, xs.filter { it >= from } + xs.filter { it < from }.sortedDescending(), 20, height - one.h - 10)
                }
                else -> freeSpot(one, xMin, xMax, 20, height - one.h - 10)
            }
            return copy(items = items + (if (spot != null) one.copy(x = spot.first, y = spot.second)
                else one.copy(y = 40 + 120 * items.count { it.kind == kind && panelOf(it) == panel })))
        }
        for (r in items.filter { it.kind == Kind.RAIL }.filter { panelOf(it) == panel || it.id == preferred }.sortedBy { it.id != preferred }) {
            val start = if (r.vertical) r.y else r.x
            for (p in start..(start + r.length - kind.w)) {
                val d = mount(Item(id, kind, 0, 0), r, p)
                if (items.none { it.rail == r.id && d.near(it, deviceGap) }) return copy(items = items + d)
            }
        }
        return this
    }

    /** Like [freeSpot], but tries the given columns in the given order on every row. */
    private fun freeSpotIn(n: Item, xs: List<Int>, y0: Int, y1: Int): Pair<Int, Int>? {
        val others = items.filter { it.kind != Kind.DUCT && !it.kind.isAccessory && it.kind != Kind.GLAND && !it.kind.isMotor && it.kind.isDoor == n.kind.isDoor }
        var y = y0
        while (y <= y1) {
            for (x in xs) if (others.none { n.copy(x = x, y = y).near(it, 6) }) return x to y
            y += 10
        }
        return null
    }

    /** First free place (scanning rows, then columns) where a new part does not touch any other part. */
    private fun freeSpot(n: Item, x0: Int, x1: Int, y0: Int, y1: Int): Pair<Int, Int>? {
        val others = items.filter { it.kind != Kind.DUCT && !it.kind.isAccessory && it.kind != Kind.GLAND && !it.kind.isMotor && it.kind.isDoor == n.kind.isDoor }
        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                if (others.none { n.copy(x = x, y = y).near(it, 6) }) return x to y
                x += 10
            }
            y += 10
        }
        return null
    }

    fun move(id: Int, x: Int, y: Int): Cabinet {
        val i = item(id) ?: return this
        if (i.kind.isAccessory) return copy(items = items.map { if (it.id == id) it.copy(x = x, y = y, host = null) else it })
        // on the bench the motor only slides left and right along the wooden top and keeps its size
        if (i.kind.isMotor && bench) return replace(i.copy(x = x.coerceIn(0, maxOf(0, width * panels - i.w)), y = i.y))
        if (!i.kind.isDevice) return replace(i.copy(x = x, y = y, slim = if (i.kind.isMotor) i.slim else i.kind == Kind.DUCT && onDoor(x + i.w / 2f)))
        val cx = x + i.w / 2
        val cy = y + i.h / 2
        val r = items.firstOrNull {
            it.kind == Kind.RAIL && it.id != i.rail && cx in it.x - 30..it.x + it.w + 30 && cy in it.y - 12..it.y + it.h + 12
        } ?: item(i.rail) ?: return this
        val m = mount(i, r, if (r.vertical) y else x)
        return copy(items = items.map { if (it.id == id) m else it }).follow()
    }

    private fun replace(n: Item): Cabinet {
        val old = item(n.id) ?: return this
        return copy(items = items.map {
            when {
                it.id == n.id -> n
                it.rail == n.id -> {
                    val off = if (old.vertical) it.y - old.y else it.x - old.x
                    mount(it, n, (if (n.vertical) n.y else n.x) + off)
                }
                else -> it
            }
        }).follow()
    }

    fun rotate(id: Int): Cabinet {
        val i = item(id) ?: return this
        if (i.kind == Kind.GLAND) return replace(i.copy(turn = (i.turn + 1) % 4))
        return if (i.kind.isDevice) copy(items = items.map { if (it.id == id) it.copy(flipped = !it.flipped) else it })
        else replace(i.copy(vertical = !i.vertical))
    }

    fun resize(id: Int, delta: Int): Cabinet {
        val i = item(id) ?: return this
        return replace(i.copy(length = (i.length + delta).coerceIn(50, 2000)))
    }

    fun cable(id: Int, phases: Int) = copy(items = items.map { if (it.id == id) it.copy(cable = phases) else it }, wires = cut(id).wires)

    fun cut(id: Int) = copy(wires = wires.filter { it.a != id && it.b != id })

    fun remove(id: Int): Cabinet {
        val gone = items.filter { it.id == id || it.rail == id }.map { it.id }.toSet()
        val all = gone + items.filter { it.host in gone }.map { it.id }
        return copy(items = items.filter { it.id !in all }, wires = wires.filter { it.a !in all && it.b !in all })
    }

    /** Insulation colour of each wire: blue neutral, green-yellow earth, phase colours, red for control. */
    /** Low-voltage (door phone) wire: a pin of the outdoor panel, a signal pin of an indoor panel, the lock, or a supply output. */
    fun isLowVoltage(l: Link) = listOf(l.a to l.at, l.b to l.bt).any { (id, t) ->
        when (item(id)?.kind) {
            Kind.VOUT, Kind.VLOCK -> true
            Kind.VIN -> t != "L" && t != "N"
            Kind.VPSU -> t == "V1" || t == "V2"
            else -> false
        }
    }

    /** Colour of a door phone wire, matching the coloured leads drawn on the outdoor panel. */
    fun lowVoltageColor(l: Link): String? {
        if (!isLowVoltage(l)) return null
        val ends = listOf(l.a to l.at, l.b to l.bt)
        val outdoor = mapOf("1" to "yellow", "2" to "red", "3" to "black", "4" to "white", "B1" to "blue", "B2" to "green",
            "L1" to "brown", "L2" to "orange", "12" to "purple", "0" to "grey")
        val indoor = mapOf("VIDEO" to "yellow", "PIN2" to "red", "GND" to "black", "AUD" to "white", "BELL" to "blue")
        for ((id, t) in ends) if (item(id)?.kind == Kind.VOUT) outdoor[t]?.let { return it }
        for ((id, t) in ends) when (item(id)?.kind) {
            Kind.VIN -> indoor[t]?.let { return it }
            Kind.VLOCK -> return if (t == "L1") "brown" else "orange"
            Kind.VPSU -> return "purple"
            else -> {}
        }
        return "grey"
    }

    fun colors(links: List<Link>): List<String> {
        val parent = HashMap<String, String>()
        fun find(k: String): String = parent[k]?.let { find(it) } ?: k
        fun join(a: String, b: String) { val x = find(a); val y = find(b); if (x != y) parent[x] = y }
        links.forEach { join("${it.a}:${it.at}", "${it.b}:${it.bt}") }
        items.filter { it.kind == Kind.TERMINAL }.forEach { join("${it.id}:a", "${it.id}:b") }
        val net = HashMap<String, MutableSet<String>>()
        links.forEach { l ->
            for ((id, n) in listOf(l.a to l.at, l.b to l.bt)) {
                val k = item(id)?.kind ?: continue
                val tag = when {
                    k == Kind.NBAR || (k == Kind.GLAND && n == "N") -> "blue"
                    k == Kind.EBAR || (k == Kind.GLAND && n == "PE") -> "pe"
                    k == Kind.GLAND -> mapOf("L" to "brown", "L1" to "brown", "L2" to "black", "L3" to "grey")[n]
                    k == Kind.RCD && n.startsWith("N") -> "blue"
                    k in listOf(Kind.MCCB, Kind.RCD, Kind.MCB1, Kind.MCB3, Kind.CONTACTOR, Kind.THERMAL) -> mapOf("1" to "brown", "2" to "brown", "3" to "black", "4" to "black", "5" to "grey", "6" to "grey")[n]
                    else -> null
                } ?: continue
                net.getOrPut(find("$id:$n")) { mutableSetOf() }.add(tag)
            }
        }
        return links.map { l ->
            // door phone wires take the colour printed on the outdoor panel (unless the user repainted them)
            lowVoltageColor(l)?.let { return@map l.color ?: it }
            val tags = net[find("${l.a}:${l.at}")].orEmpty()
            // neutral and earth colours are fixed; the user may repaint phase and control wires
            listOf("pe", "blue").firstOrNull { it in tags } ?: l.color
                ?: listOf("brown", "black", "grey").firstOrNull { it in tags }
                ?: (if (item(l.a)?.kind == Kind.AUX || item(l.b)?.kind == Kind.AUX) "orange" else "red")
        }
    }
}
