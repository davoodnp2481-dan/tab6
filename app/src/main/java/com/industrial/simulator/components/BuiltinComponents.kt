package com.industrial.simulator.components

import com.industrial.simulator.components.Category.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private fun L(x1: Float, y1: Float, x2: Float, y2: Float) = LineOp(x1, y1, x2, y2)
private fun D(x1: Float, y1: Float, x2: Float, y2: Float) = LineOp(x1, y1, x2, y2, dash = true)
private fun T(n: String, x: Float, y: Float) = TerminalDef(n, x, y)

// ---- IEC contact shapes (terminal half-length ty): open blade leans LEFT, closed blade rests on the hook at the RIGHT ----
private fun noOpen(x: Float = 0f, ty: Float = 40f): List<DrawOp> =
    listOf(L(x, -ty, x, -15f), L(x, 15f, x, ty), L(x, 15f, x - 12f, -10f))
private fun noClosed(x: Float = 0f, ty: Float = 40f): List<DrawOp> =
    listOf(L(x, -ty, x, -15f), L(x, 15f, x, ty), L(x, 15f, x, -15f))
private fun ncClosed(x: Float = 0f, ty: Float = 40f): List<DrawOp> =
    listOf(L(x, -ty, x, -15f), L(x, -15f, x + 8f, -15f), L(x, 15f, x, ty), L(x, 15f, x + 8f, -15f))
private fun ncOpen(x: Float = 0f, ty: Float = 40f): List<DrawOp> =
    listOf(L(x, -ty, x, -15f), L(x, -15f, x + 8f, -15f), L(x, 15f, x, ty), L(x, 15f, x - 12f, -10f))

/** Semicircle polyline: dir 0 = bulges left "(", 1 = right ")", 2 = up, 3 = down. */
private fun semi(cx: Float, cy: Float, r: Float, dir: Int): List<DrawOp> {
    val start = when (dir) { 0 -> PI / 2; 1 -> -PI / 2; 2 -> PI; else -> 0.0 }
    val pts = (0..4).map { i ->
        val th = start + PI * i / 4.0
        Pair(cx + r * cos(th).toFloat(), cy + r * sin(th).toFloat())
    }
    return pts.zipWithNext { p, q -> L(p.first, p.second, q.first, q.second) }
}

// ---- Actuator glyphs from the standard symbol table (hand, push "E", key, roller, emergency ...) ----
private fun hand(hx: Float): List<DrawOp> = listOf(L(hx, -7f, hx, 11f), L(hx, 2f, hx + 4f, 2f))
private fun pushE(hx: Float): List<DrawOp> = listOf(L(hx, -7f, hx, 11f), L(hx, -7f, hx + 5f, -7f), L(hx, 11f, hx + 5f, 11f))
private fun keyHead(hx: Float): List<DrawOp> = listOf(CircleOp(hx, -1f, 5f), CircleOp(hx, 8f, 2.5f))
private fun ringHead(hx: Float): List<DrawOp> = listOf(CircleOp(hx, 2f, 4f))
private fun estopHead(hx: Float): List<DrawOp> = semi(hx, 2f, 7f, 0) + L(hx, -5f, hx, 9f)
private fun rotHead(hx: Float): List<DrawOp> = listOf(L(hx, -7f, hx, 11f), L(hx, 2f, hx + 4f, 2f), L(hx - 3f, -7f, hx + 3f, -7f))

/** Contact + actuator head + dashed mechanical link. */
private fun actuated(contact: List<DrawOp>, head: List<DrawOp>, hx: Float, hw: Float = 5f, x: Float = 0f): List<DrawOp> =
    contact + head + D(hx + hw, 2f, x - 4f, 2f)

private fun vMark(hx: Float): List<DrawOp> = listOf(L(hx, -2f, hx + 3f, 6f), L(hx + 3f, 6f, hx + 6f, -2f))

/** Breaker/switch poles with hand actuator and release mark "v" (symbol-table "کلید"). */
private fun breakerPoles(xs: List<Float>, closed: Boolean): List<DrawOp> {
    val first = xs.first()
    val hx = first - 34f
    val poles = xs.flatMap { if (closed) noClosed(it) else noOpen(it) }
    val link = if (xs.size > 1) listOf(D(first - 6f, 2f, xs.last() - 6f, 2f)) else emptyList()
    return hand(hx) + vMark(hx + 7f) + D(hx + 15f, 2f, first - 5f, 2f) + poles + link
}

/** Time-delay contact marks: on-delay "(" , off-delay ")" joined to the blade by a double line. */
private fun delayContact(nc: Boolean, onDelay: Boolean, closed: Boolean): List<DrawOp> {
    val base = if (nc) (if (closed) ncClosed() else ncOpen()) else (if (closed) noClosed() else noOpen())
    val cx = if (closed) (if (nc) 4f else 0f) else -6f
    val cy = if (closed) 0f else 2f
    return base + semi(cx - 11f, cy, 5f, if (onDelay) 0 else 1) +
        listOf(L(cx - 11f, cy - 2f, cx - 1f, cy - 2f), L(cx - 11f, cy + 2f, cx - 1f, cy + 2f))
}

private fun onSq(x0: Float, w: Float): List<DrawOp> =
    listOf(RectOp(x0, -14f, w, 28f), L(x0, -14f, x0 + w, 14f), L(x0, 14f, x0 + w, -14f))
private fun offSq(x0: Float, w: Float): List<DrawOp> = listOf(RectOp(x0, -14f, w, 28f, true))

/** Thermal overload element (symbol from the supplied picture): one box split into 3 cells, each pole line crosses it and carries the bimetal hook. */
private fun thermalElement(tripped: Boolean, ty: Float = 40f): List<DrawOp> {
    val ops = ArrayList<DrawOp>()
    ops += RectOp(-31.5f, -11f, 63f, 22f)
    ops += L(-10f, -11f, -10f, 11f)
    ops += L(10f, -11f, 10f, 11f)
    for (x in listOf(-20f, 0f, 20f)) {
        ops += L(x, -ty, x, ty)
        ops += L(x, -3f, x - 6f, -3f); ops += L(x - 6f, -3f, x - 6f, 3f); ops += L(x - 6f, 3f, x, 3f)
    }
    if (tripped) { ops += L(-31.5f, -11f, 31.5f, 11f); ops += L(-31.5f, 11f, 31.5f, -11f) }
    return ops
}

/** Old stair-shaped mark (used by the bimetal-driven relay coil). */
private fun bimetalMarkOld(hx: Float): List<DrawOp> =
    listOf(L(hx, -6f, hx + 8f, -6f), L(hx + 8f, -6f, hx + 8f, 2f), L(hx + 8f, 2f, hx + 3f, 2f), L(hx + 3f, 2f, hx + 3f, 8f))

/** Bimetal actuator mark of the thermal relay contact 95-96 (symbol from the supplied picture): a bracket with outward tabs. */
private fun bimetalMark(hx: Float): List<DrawOp> =
    listOf(L(hx, -17.5f, hx, -10.5f), L(hx, -10.5f, hx + 7f, -10.5f), L(hx + 7f, -10.5f, hx + 7f, 10.5f),
        L(hx + 7f, 10.5f, hx, 10.5f), L(hx, 10.5f, hx, 17.5f))

private fun contactorOpsOld(op: Boolean): List<DrawOp> {
    val poles = listOf(-15f, 5f, 25f).flatMap { if (op) noClosed(it, 60f) else noOpen(it, 60f) }
    val aux = (if (op) noClosed(50f, 60f) else noOpen(50f, 60f)) + (if (op) ncOpen(70f, 60f) else ncClosed(70f, 60f))
    return listOf<DrawOp>(RectOp(-70f, -14f, 40f, 28f), L(-50f, -60f, -50f, -14f), L(-50f, 14f, -50f, 60f)) +
        poles + aux + D(-30f, 2f, 66f, 2f)
}

/** Change-over contact: common pivot on top, NO leg (left) and NC leg (right) at the bottom. */
private fun coSym(op: Boolean, ty: Float = 40f, cx: Float = 0f, left: Float = -20f, right: Float = 20f): List<DrawOp> =
    listOf(L(cx, -ty, cx, -15f), L(left, 15f, left, ty), L(right, 15f, right, ty),
        L(cx, -15f, if (op) left else right, 15f))

/** Main (power) contacts of a contactor — symbol from the supplied picture: coil box, dashed link, 3 blades. */
private fun power3Ops(op: Boolean): List<DrawOp> {
    val poles = listOf(-20f, 0f, 20f).flatMap { if (op) noClosed(it, 29f) else noOpen(it, 29f) }
    return listOf<DrawOp>(RectOp(-58f, -8f, 22f, 18f)) + poles + D(-36f, 1f, if (op) 20f else 14f, 1f)
}

/** Complete contactor (laid out like the 4-part contactor picture): coil, 3 power poles, aux NO and aux NC. */
private fun contactorOps(op: Boolean): List<DrawOp> {
    val poles = listOf(-33f, -13f, 7f).flatMap { if (op) noClosed(it, 29f) else noOpen(it, 29f) }
    val no = listOf(L(51f, -36f, 51f, -15f), L(51f, 15f, 51f, 34f), if (op) L(51f, 15f, 51f, -15f) else L(51f, 15f, 39f, -10f))
    val nc = listOf(L(89f, -36f, 89f, -15f), L(89f, -15f, 97f, -15f), L(89f, 15f, 89f, 34f),
        if (op) L(89f, 15f, 77f, -10f) else L(89f, 15f, 97f, -15f))
    return listOf<DrawOp>(RectOp(-93f, -12f, 24f, 24f), L(-81f, -38f, -81f, -12f), L(-81f, 12f, -81f, 36f)) +
        poles + no + nc + D(-69f, 1f, 92f, 1f)
}

private fun coUnitOps(op: Boolean, squares: List<DrawOp>): List<DrawOp> =
    listOf<DrawOp>(RectOp(-50f, -14f, 40f, 28f), L(-30f, -60f, -30f, -14f), L(-30f, 14f, -30f, 60f)) + squares +
        coSym(op, 60f, 35f, 20f, 50f) + D(-10f, 2f, 30f, 2f)

/** Time-delay change-over contact (common on top). */
private fun delayCo(op: Boolean, onDelay: Boolean): List<DrawOp> {
    val mx = if (op) -10f else 10f
    return coSym(op) + semi(mx - 11f, 0f, 5f, if (onDelay) 0 else 1) +
        listOf(L(mx - 11f, -2f, mx - 1f, -2f), L(mx - 11f, 2f, mx - 1f, 2f))
}

private fun thermalUnitOps(op: Boolean): List<DrawOp> =
    thermalElement(op, 60f) + (if (op) ncOpen(55f, 60f) else ncClosed(55f, 60f)) + bimetalMark(36f) +
        D(43f, 0f, 55f, 0f) + (if (op) noClosed(80f, 60f) else noOpen(80f, 60f)) + D(58f, 2f, 76f, 2f)

object BuiltinComponents {

    /** IEC supply: ONE horizontal line; a wire can branch from any point of it. */
    private fun bus(type: String, title: String, label: String, up: Boolean = false) = ComponentDefinition(
        type, title, POWER, "SRC", 200f, 14f,
        (-16..16).map { TerminalDef("$label:${it * 10}", it * 10f, 0f, dirY = if (up) -1 else 1) },
        listOf(LineOp(-160f, 0f, 160f, 0f, w = 3.5f, dash = label == "PE"), CircleOp(-178f, 0f, 11f, true)),
        caption = label, captionX = -135f, captionY = -8f, bus = true,
        handles = listOf(SymLabel("", -178f, 0f)), hidden = up,
    )

    /** Complete source: several horizontal lines (e.g. L1 L2 L3 N PE) in one component; the PE line is dotted. */
    private fun multiBus(type: String, title: String, names: List<String>): ComponentDefinition {
        val n = names.size
        val ys = names.indices.map { (it - (n - 1) / 2f) * 40f }
        val terms = names.indices.flatMap { i ->
            (-16..16).map { TerminalDef("${names[i]}:${it * 10}", it * 10f, ys[i], dirY = 1) }
        }
        val ops = names.indices.flatMap { i ->
            listOf<DrawOp>(LineOp(-160f, ys[i], 160f, ys[i], w = 3.5f, dash = names[i] == "PE"), CircleOp(-178f, ys[i], 11f, true))
        }
        return ComponentDefinition(
            type, title, POWER, "SRC", 200f, 20f * n + 3f, terms, ops,
            bus = true, labels = names.indices.map { SymLabel(names[it], -135f, ys[it] - 6f) },
            handles = names.indices.map { SymLabel("", -178f, ys[it]) },
        )
    }

    private fun sw(
        type: String, title: String, cat: Category, prefix: String, a: String, b: String,
        sym: List<DrawOp>, op: List<DrawOp>, hw: Float = 40f, input: InputKind = InputKind.NONE,
        caption: String = "", capX: Float = 0f, capY: Float = 5f, shares: Boolean = false,
        ty: Float = 40f, hh: Float = 45f,
    ) = ComponentDefinition(
        type, title, cat, prefix, hw, hh, listOf(T(a, 0f, -ty), T(b, 0f, ty)), sym,
        caption = caption, captionX = capX, captionY = capY, sharesReference = shares,
        operatedSymbol = op, input = input,
    )

    private fun coilLike(
        type: String, title: String, cat: Category, prefix: String, extra: List<DrawOp>,
        caption: String = "", capX: Float = 0f, capY: Float = 5f, props: Map<String, String> = emptyMap(),
        hw: Float = 36f, body: RectOp = RectOp(-30f, -14f, 60f, 28f), ty: Float = 40f, hh: Float = 45f,
    ) = ComponentDefinition(
        type, title, cat, prefix, hw, hh, listOf(T("A1", 0f, -ty), T("A2", 0f, ty)),
        listOf<DrawOp>(body, L(0f, -ty, 0f, body.y), L(0f, body.y + body.h, 0f, ty)) + extra,
        caption = caption, captionX = capX, captionY = capY, defaultProps = props, activeFillArgb = 0xFF81C784,
    )

    private fun lamp(type: String, title: String, fill: Long) = ComponentDefinition(
        type, title, INDICATORS, "H", 36f, 50f,
        listOf(T("X1", 0f, -40f), T("X2", 0f, 40f)),
        listOf(L(0f, -40f, 0f, -15f), L(0f, 15f, 0f, 40f), CircleOp(0f, 0f, 15f),
            L(-10f, -10f, 10f, 10f), L(-10f, 10f, 10f, -10f)),
        activeFillArgb = fill, defaultProps = mapOf("voltage" to "220V"),
    )

    private fun breaker(type: String, title: String, poles: List<Float>, extra: List<DrawOp> = emptyList()): ComponentDefinition {
        val terms = poles.mapIndexed { i, x -> T("${2 * i + 1}", x, -40f) } + poles.mapIndexed { i, x -> T("${2 * i + 2}", x, 40f) }
        return ComponentDefinition(
            type, title, PROTECTION, "QF", if (poles.size > 1) 56f else 38f, 45f, terms,
            breakerPoles(poles, true) + extra, operatedSymbol = breakerPoles(poles, false) + extra,
            input = InputKind.LATCH, defaultProps = mapOf("current" to "16A"),
        )
    }

    fun registerAll(r: ComponentRegistry) {
        // ================= Power sources (single horizontal line) =================
        listOf(
            Triple("src_l", "فاز (L)", "L"), Triple("src_n", "نول (N)", "N"),
            Triple("src_l1", "فاز L1", "L1"), Triple("src_l2", "فاز L2", "L2"),
            Triple("src_l3", "فاز L3", "L3"), Triple("src_pe", "ارت (PE)", "PE"),
        ).forEach { (t, title, label) -> r.register(bus(t, title, label)) }
        r.register(bus("src_n_up", "نول (انشعاب به بالا)", "N", up = true))
        r.register(multiBus("ac3", "منبع سه‌فاز", listOf("L1", "L2", "L3", "N", "PE")))
        r.register(multiBus("ac1", "منبع تک‌فاز", listOf("L", "N", "PE")))

        // ================= Protection =================
        r.register(ComponentDefinition(
            "fuse", "فیوز", PROTECTION, "F", 15f, 45f,
            listOf(T("1", 0f, -40f), T("2", 0f, 40f)),
            listOf(L(0f, -40f, 0f, -15f), RectOp(-8f, -15f, 16f, 30f), L(0f, -15f, 0f, 15f), L(0f, 15f, 0f, 40f)),
            defaultProps = mapOf("current" to "10A"),
        ))
        r.register(ComponentDefinition(
            "fuse3", "فیوز سه‌فاز (۳ پل)", PROTECTION, "F", 35f, 45f,
            listOf(T("1", -20f, -40f), T("3", 0f, -40f), T("5", 20f, -40f),
                T("2", -20f, 40f), T("4", 0f, 40f), T("6", 20f, 40f)),
            listOf(-20f, 0f, 20f).flatMap { x ->
                listOf(L(x, -40f, x, -15f), RectOp(x - 8f, -15f, 16f, 30f), L(x, -15f, x, 15f), L(x, 15f, x, 40f))
            },
            defaultProps = mapOf("current" to "16A"),
        ))
        r.register(breaker("mcb1", "MCB تک‌پل", listOf(0f)))
        r.register(breaker("mcb3", "کلید سه‌فاز / MCB سه‌پل", listOf(-20f, 0f, 20f)))
        r.register(breaker("mccb3", "MCCB سه‌پل", listOf(-20f, 0f, 20f), listOf(RectOp(-34f, -33f, 68f, 66f))))
        // Thermal overload relay = power element (bimetal) + SEPARATE control contact 95-96 with the bimetal mark.
        r.register(ComponentDefinition(
            "thermal3", "عنصر حرارتی رله اضافه‌بار F (مدار قدرت)", PROTECTION, "F", 35f, 45f,
            listOf(T("1", -20f, -40f), T("3", 0f, -40f), T("5", 20f, -40f),
                T("2", -20f, 40f), T("4", 0f, 40f), T("6", 20f, 40f)),
            thermalElement(false), operatedSymbol = thermalElement(true),
            defaultProps = mapOf("current" to "3A"), input = InputKind.LATCH,
        ))
        r.register(sw("thermal_nc", "کنتاکت بسته بی‌متال F (95-96) مدار فرمان", PROTECTION, "F", "95", "96",
            ncClosed() + bimetalMark(-34f) + D(-27f, 0f, 2f, 0f),
            ncOpen() + bimetalMark(-34f) + D(-27f, 0f, -4f, 0f),
            hw = 42f, input = InputKind.LATCH, shares = true))
        // Complete thermal overload relay: power element + NC 95-96 + NO 97-98 in one device.
        r.register(ComponentDefinition(
            "thermal_unit", "رله حرارتی کامل F (قدرت + 95-96 + 97-98)", PROTECTION, "F", 92f, 65f,
            listOf(T("1", -20f, -60f), T("3", 0f, -60f), T("5", 20f, -60f),
                T("2", -20f, 60f), T("4", 0f, 60f), T("6", 20f, 60f),
                T("95", 55f, -60f), T("96", 55f, 60f), T("97", 80f, -60f), T("98", 80f, 60f)),
            thermalUnitOps(false), operatedSymbol = thermalUnitOps(true),
            defaultProps = mapOf("current" to "3A"), input = InputKind.LATCH,
        ))

        // ================= Control devices =================
        r.register(sw("pb_no", "شستی وصل (استارت)", CONTROL, "S", "13", "14",
            actuated(noOpen(), pushE(-30f), -30f), actuated(noClosed(), pushE(-30f), -30f), input = InputKind.MOMENTARY))
        r.register(sw("pb_nc", "شستی قطع (استپ)", CONTROL, "S", "11", "12",
            actuated(ncClosed(), pushE(-30f), -30f), actuated(ncOpen(), pushE(-30f), -30f), input = InputKind.MOMENTARY))
        r.register(ComponentDefinition(
            "pb_dual", "شستی وصل و قطع (استپ/استارت دوبل)", CONTROL, "S", 52f, 68f,
            listOf(T("11", -13f, -51f), T("12", -13f, 51f), T("13", 13f, -51f), T("14", 13f, 51f)),
            ncClosed(-13f, 51f) + noOpen(13f, 51f) + pushE(-44f) + D(-39f, 2f, -17f, 2f) + D(-9f, 2f, 9f, 2f),
            operatedSymbol = ncOpen(-13f, 51f) + noClosed(13f, 51f) + pushE(-44f) + D(-39f, 2f, -17f, 2f) + D(-9f, 2f, 9f, 2f),
            input = InputKind.MOMENTARY,
        ))
        r.register(sw("estop", "شستی اضطراری (E-Stop)", CONTROL, "S", "11", "12",
            actuated(ncClosed(), estopHead(-30f), -30f, 7f), actuated(ncOpen(), estopHead(-30f), -30f, 7f), input = InputKind.LATCH))
        r.register(sw("selector", "کلید دو حالته (دستی)", CONTROL, "S", "13", "14",
            actuated(noOpen(), hand(-30f), -30f), actuated(noClosed(), hand(-30f), -30f), input = InputKind.LATCH))

        // Wall (building) switches and the phase monitoring relay are used by the cabinet workshop only.
        r.register(ComponentDefinition("sw_double", "کلید دوپل", CONTROL, "S", 40f, 45f,
            listOf(T("L", 0f, -40f), T("1", -15f, 40f), T("2", 15f, 40f)), noOpen(), hidden = true))
        r.register(ComponentDefinition("sw_two_way", "کلید تبدیل", CONTROL, "S", 40f, 45f,
            listOf(T("L", 0f, -40f), T("1", -15f, 40f), T("2", 15f, 40f)), noOpen(), hidden = true))
        r.register(ComponentDefinition("sw_cross", "کلید صلیبی", CONTROL, "S", 40f, 45f,
            listOf(T("L1a", -15f, -40f), T("L1b", 15f, -40f), T("L2a", -15f, 40f), T("L2b", 15f, 40f)), noOpen(), hidden = true))
        r.register(ComponentDefinition("phase_mon", "رله کنترل فاز", RELAYS, "KF", 60f, 50f,
            listOf(T("R", -30f, -45f), T("S", 0f, -45f), T("T", 30f, -45f), T("A1", -45f, 0f), T("A2", 45f, 0f),
                T("15", -30f, 45f), T("16", 0f, 45f), T("18", 30f, 45f), T("25", 50f, 45f), T("26", 60f, 45f), T("28", 70f, 45f)),
            noOpen(), hidden = true))

        r.register(ComponentDefinition("rcd", "محافظ جان (RCD)", PROTECTION, "Q", 40f, 45f,
            listOf(T("1", -15f, -40f), T("N", 15f, -40f), T("2", -15f, 40f), T("N2", 15f, 40f), T("A1", -30f, 0f), T("A2", 30f, 0f)), noOpen(), hidden = true))
        r.register(ComponentDefinition("photo_sw", "فتوسل", CONTROL, "B", 40f, 45f,
            listOf(T("L", -15f, -40f), T("N", 0f, -40f), T("Load", 15f, -40f), T("A1", -30f, 0f), T("A2", 30f, 0f)), noOpen(), hidden = true))
        r.register(ComponentDefinition("cap_run", "خازن راه‌انداز", TERMINALS, "C", 30f, 40f,
            listOf(T("1", -10f, 35f), T("2", 10f, 35f)), noOpen(), hidden = true))
        // ================= Contactor / contacts =================
        r.register(coilLike("coil", "بوبین کنتاکتور", CONTACTORS, "K", emptyList(), caption = "K",
            props = mapOf("coilVoltage" to "220V AC"), ty = 37.5f, hh = 54f))
        r.register(sw("contact_no", "کنتاکت باز (13-14)", CONTACTORS, "K", "13", "14", noOpen(0f, 35f), noClosed(0f, 35f),
            hw = 25f, shares = true, ty = 35f, hh = 52f))
        r.register(sw("contact_nc", "کنتاکت بسته (21-22)", CONTACTORS, "K", "21", "22", ncClosed(0f, 35f), ncOpen(0f, 35f),
            hw = 25f, shares = true, ty = 35f, hh = 52f))
        r.register(ComponentDefinition(
            "contactor3", "کنتاکت‌های اصلی (۳ پل)", CONTACTORS, "K", 62f, 54f,
            listOf(T("1", -20f, -29f), T("3", 0f, -29f), T("5", 20f, -29f),
                T("2", -20f, 29f), T("4", 0f, 29f), T("6", 20f, 29f)),
            power3Ops(false), operatedSymbol = power3Ops(true),
            sharesReference = true,
        ))
        // Complete contactor: coil + 3 power poles + aux NO + aux NC in ONE device.

        // Complete contactor: coil + 3 power poles + aux NO + aux NC in ONE device (terminals follow the picture).
        r.register(ComponentDefinition(
            "contactor", "کنتاکتور کامل (بوبین + قدرت + کمکی)", CONTACTORS, "K", 106f, 56f,
            listOf(TerminalDef("A1", -81f, -38f, 0, -1), TerminalDef("A2", -81f, 36f, 0, 1),
                TerminalDef("1", -33f, -29f, 0, -1), TerminalDef("3", -13f, -29f, 0, -1), TerminalDef("5", 7f, -29f, 0, -1),
                TerminalDef("2", -33f, 29f, 0, 1), TerminalDef("4", -13f, 29f, 0, 1), TerminalDef("6", 7f, 29f, 0, 1),
                TerminalDef("13", 51f, -36f, 0, -1), TerminalDef("14", 51f, 34f, 0, 1),
                TerminalDef("21", 89f, -36f, 0, -1), TerminalDef("22", 89f, 34f, 0, 1)),
            contactorOps(false), operatedSymbol = contactorOps(true),
            caption = "K", captionX = -81f, defaultProps = mapOf("coilVoltage" to "220V AC"),
            activeFillArgb = 0xFF81C784,
        ))

        // ================= Relays (symbols from the standard table) =================
        r.register(coilLike("relay_coil", "بوبین رله", RELAYS, "KA", emptyList(), caption = "KA",
            props = mapOf("coilVoltage" to "24V DC")))
        r.register(coilLike("relay_bimetal", "رله با تحریک حرارتی (بی‌متال)", RELAYS, "KA", bimetalMarkOld(-12f)))
        r.register(ComponentDefinition(
            "contact_co", "کنتاکت تبدیل (11-12-14)", RELAYS, "K", 35f, 45f,
            listOf(T("11", 0f, -40f), T("14", -20f, 40f), T("12", 20f, 40f)),
            coSym(false), operatedSymbol = coSym(true),
            sharesReference = true,
        ))
        r.register(ComponentDefinition(
            "relay_unit", "رله کامل (بوبین + کنتاکت تبدیل)", RELAYS, "KA", 56f, 65f,
            listOf(T("A1", -30f, -60f), T("A2", -30f, 60f), T("11", 35f, -60f), T("14", 20f, 60f), T("12", 50f, 60f)),
            coUnitOps(false, emptyList()), operatedSymbol = coUnitOps(true, emptyList()),
            caption = "KA", captionX = -30f, defaultProps = mapOf("coilVoltage" to "24V DC"),
            activeFillArgb = 0xFF81C784,
        ))

        // ================= Timers =================
        fun timer(type: String, title: String, sq: List<DrawOp>, cap: String, capX: Float) = coilLike(
            type, title, TIMERS, "KT", sq, caption = cap, capX = capX, props = mapOf("preset" to "5"),
            hw = 38f, body = RectOp(-34f, -14f, 68f, 28f),
        )
        r.register(timer("timer_ton", "رله با تأخیر در وصل (TON)", onSq(-34f, 20f), "TON", 10f))
        r.register(timer("timer_tof", "رله با تأخیر در قطع (TOF)", offSq(-34f, 20f), "TOF", 10f))
        r.register(timer("timer_tonf", "رله با تأخیر در قطع و وصل", offSq(-34f, 20f) + onSq(-14f, 20f), "", 20f))
        r.register(ComponentDefinition(
            "timer_unit", "تایمر کامل TON (بوبین + کنتاکت تبدیل)", TIMERS, "KT", 76f, 90f,
            listOf(T("A1", -30f, -60f), T("A2", -30f, 60f), T("15", 35f, -60f), T("18", 20f, 60f), T("16", 50f, 60f)),
            coUnitOps(false, onSq(-50f, 18f)), operatedSymbol = coUnitOps(true, onSq(-50f, 18f)),
            caption = "TON", captionX = -22f, defaultProps = mapOf("preset" to "5"),
            activeFillArgb = 0xFF81C784,
        ))
        fun delayC(type: String, title: String, nc: Boolean, on: Boolean) = sw(
            type, title, TIMERS, "K", if (nc) "15" else "17", if (nc) "16" else "18",
            delayContact(nc, on, closed = nc), delayContact(nc, on, closed = !nc), hw = 30f, shares = true,
        )
        r.register(delayC("contact_ton_no", "کنتاکت باز تایمر با تأخیر در وصل", nc = false, on = true))
        r.register(delayC("contact_ton_nc", "کنتاکت بسته تایمر با قطع سریع", nc = true, on = true))
        r.register(delayC("contact_tof_no", "کنتاکت باز تایمر با وصل سریع", nc = false, on = false))
        r.register(delayC("contact_tof_nc", "کنتاکت بسته تایمر با تأخیر در قطع", nc = true, on = false))
        r.register(ComponentDefinition(
            "contact_ton_co", "کنتاکت تبدیل تایمر TON (15-16-18)", TIMERS, "K", 35f, 45f,
            listOf(T("15", 0f, -40f), T("18", -20f, 40f), T("16", 20f, 40f)),
            delayCo(false, true), operatedSymbol = delayCo(true, true), sharesReference = true,
        ))
        r.register(ComponentDefinition(
            "contact_tof_co", "کنتاکت تبدیل تایمر TOF (15-16-18)", TIMERS, "K", 35f, 45f,
            listOf(T("15", 0f, -40f), T("18", -20f, 40f), T("16", 20f, 40f)),
            delayCo(false, false), operatedSymbol = delayCo(true, false), sharesReference = true,
        ))

        // ================= Sensors / limit switches =================
        r.register(sw("limit_no", "لیمیت‌سوئیچ", SENSORS, "SQ", "13", "14",
            actuated(noOpen(), ringHead(-30f), -30f, 4f), actuated(noClosed(), ringHead(-30f), -30f, 4f), input = InputKind.MOMENTARY))
        fun diamond(hx: Float): List<DrawOp> = listOf(
            L(hx, -8f, hx + 8f, 2f), L(hx + 8f, 2f, hx, 12f), L(hx, 12f, hx - 8f, 2f), L(hx - 8f, 2f, hx, -8f))
        r.register(sw("prox_no", "سنسور القایی", SENSORS, "B", "13", "14",
            actuated(noOpen(), diamond(-34f), -34f, 8f), actuated(noClosed(), diamond(-34f), -34f, 8f),
            hw = 46f, input = InputKind.LATCH, caption = "Fe", capX = -40f, capY = 22f))
        val psq = listOf<DrawOp>(RectOp(-50f, -7f, 18f, 18f))
        r.register(sw("press_no", "کلید تابع فشار", SENSORS, "SP", "13", "14",
            actuated(noOpen(), psq, -50f, 18f), actuated(noClosed(), psq, -50f, 18f),
            hw = 54f, input = InputKind.LATCH, caption = "P>", capX = -41f, capY = 7f))
        r.register(sw("float_no", "فلوتر", SENSORS, "SL", "13", "14",
            actuated(noOpen(), ringHead(-30f), -30f, 4f), actuated(noClosed(), ringHead(-30f), -30f, 4f),
            input = InputKind.LATCH))

        // ================= Indicators / sound =================
        r.register(lamp("lamp_red", "چراغ سیگنال قرمز", 0xFFEF5350))
        r.register(lamp("lamp_green", "چراغ سیگنال سبز", 0xFF66BB6A))
        r.register(lamp("lamp_yellow", "چراغ سیگنال زرد", 0xFFFFEE58))
        r.register(ComponentDefinition(
            "buzzer", "بیزر", INDICATORS, "HA", 20f, 30f,
            listOf(T("X1", -6f, 28f), T("X2", 6f, 28f)),
            listOf(RectOp(-12f, -10f, 24f, 20f), L(-12f, -10f, 12f, -16f), L(-6f, 10f, -6f, 28f), L(6f, 10f, 6f, 28f)),
        ))
        r.register(ComponentDefinition(
            "horn", "بوق", INDICATORS, "HA", 36f, 45f,
            listOf(T("X1", 0f, -40f), T("X2", 0f, 40f)),
            listOf(L(0f, -40f, 0f, -14f), L(0f, 14f, 0f, 40f), RectOp(-24f, -14f, 40f, 28f),
                L(16f, -8f, 30f, -16f), L(30f, -16f, 30f, 16f), L(30f, 16f, 16f, 8f)),
        ))
        r.register(ComponentDefinition(
            "led", "دیود LED", INDICATORS, "HL", 52f, 28f,
            listOf(T("X1", -40f, 0f), T("X2", 40f, 0f)),
            listOf(L(-40f, 0f, -10f, 0f), L(-10f, -10f, -10f, 10f), L(-10f, -10f, 10f, 0f), L(-10f, 10f, 10f, 0f),
                L(10f, -10f, 10f, 10f), L(10f, 0f, 40f, 0f), L(0f, -14f, 8f, -24f), L(8f, -14f, 16f, -24f)),
            defaultProps = mapOf("voltage" to "24V"),
        ))

        // ================= Motors =================
        r.register(ComponentDefinition(
            "motor3", "موتور سه‌فاز", MOTORS, "M", 58f, 80f,
            listOf(T("U", -20f, -50f), T("V", 0f, -50f), T("W", 20f, -50f), T("PE", 40f, 10f)),
            listOf(CircleOp(0f, 10f, 35f), L(-20f, -50f, -20f, -20f), L(0f, -50f, 0f, -25f),
                L(20f, -50f, 20f, -20f), L(35f, 10f, 40f, 10f)),
            caption = "M 3~", defaultProps = mapOf("power" to "1.5kW", "load" to "100"), rotor = true,
        ))
        r.register(ComponentDefinition(
            "motor3_6", "موتور سه‌فاز ۶ ترمینال (ستاره/مثلث)", MOTORS, "M", 66f, 68f,
            listOf(T("U1", -20f, -54f), T("V1", 0f, -54f), T("W1", 20f, -54f),
                T("W2", -18f, 50f), T("U2", 0f, 50f), T("V2", 18f, 50f), T("PE", 60f, 8f)),
            listOf(CircleOp(0f, 10f, 35f), L(-20f, -54f, -20f, -20f), L(0f, -54f, 0f, -25f), L(20f, -54f, 20f, -20f),
                L(-18f, 50f, -18f, 40f), L(0f, 50f, 0f, 45f), L(18f, 50f, 18f, 40f), L(35f, 10f, 60f, 8f)),
            caption = "M 3~", defaultProps = mapOf("power" to "4kW", "load" to "100"), rotor = true,
        ))
        r.register(ComponentDefinition(
            "motor1", "موتور تک‌فاز", MOTORS, "M", 58f, 80f,
            listOf(T("U1", -10f, -50f), T("U2", 10f, -50f), T("PE", 40f, 10f)),
            listOf(CircleOp(0f, 10f, 35f), L(-10f, -50f, -10f, -24f), L(10f, -50f, 10f, -24f), L(35f, 10f, 40f, 10f)),
            caption = "M 1~", defaultProps = mapOf("power" to "0.75kW", "load" to "100"), rotor = true,
        ))

        // ================= Terminals =================
        r.register(ComponentDefinition(
            "terminal", "ترمینال", TERMINALS, "X", 18f, 25f,
            listOf(T("1", 0f, -20f), T("2", 0f, 20f)),
            listOf(L(0f, -20f, 0f, -8f), L(0f, 8f, 0f, 20f), CircleOp(0f, 0f, 8f)),
        ))
        r.register(ComponentDefinition(
            "junction", "نقطه اتصال (Junction)", TERMINALS, "J", 10f, 10f,
            listOf(T("1", 0f, 0f)),
            listOf(CircleOp(0f, 0f, 4f, true)),
        ))
        r.register(ComponentDefinition(
            "ground", "اتصال زمین", TERMINALS, "PE", 20f, 25f,
            listOf(T("PE", 0f, -20f)),
            listOf(L(0f, -20f, 0f, 0f), L(-14f, 0f, 14f, 0f), L(-9f, 6f, 9f, 6f), L(-4f, 12f, 4f, 12f)),
        ))
    }
}
