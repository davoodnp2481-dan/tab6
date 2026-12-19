package com.industrial.simulator.editor

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import com.industrial.simulator.components.*
import com.industrial.simulator.model.DesignMode
import com.industrial.simulator.model.TerminalRef

private val Ink = Color(0xFF263238)
private val Sel = Color(0xFF1976D2)
private val WireCol = Color(0xFF1B1B1B)
private val ActiveCol = Color(0xFF2E7D32)
private val LivePhases = setOf("L", "L1", "L2", "L3", "DC+", "+24V")

/** Color of a wire while simulating, or null when it carries no voltage. */
private fun wireColor(labels: Set<String>?): Color? {
    if (labels.isNullOrEmpty()) return null
    val l = labels - "PE"
    return when {
        l.isEmpty() -> Color(0xFF9E9D24)
        l.any { it in LivePhases } -> Color(0xFFE53935)
        else -> Color(0xFF1E88E5)
    }
}

/** White, grid-less, zoomable/pannable canvas. All symbols are drawn from ComponentDefinition data. */
@Composable
fun EditorCanvas(vm: EditorViewModel, state: EditorState, modifier: Modifier = Modifier) {
    val project = state.project
    val routes = remember(project.components, project.wires) { Wiring.routes(project) }
    val textPaint = remember {
        Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER; color = 0xFF37474F.toInt() }
    }
    val slop = LocalViewConfiguration.current.touchSlop
    // Rotor angles are integrated per frame from each motor's simulated speed (accelerate / coast / brake).
    val spinning = state.sim?.speed?.values?.any { it > 0.005f } == true
    val frame = remember { mutableLongStateOf(0L) }
    val angles = remember { HashMap<String, Float>() }
    val clock = remember { longArrayOf(0L) }
    LaunchedEffect(spinning) {
        if (spinning) { while (true) { withFrameNanos { frame.longValue = it } } } else clock[0] = 0L
    }

    Canvas(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.White)
            .onSizeChanged { vm.viewW = it.width.toFloat(); vm.viewH = it.height.toFloat() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    val hit = vm.hitComponent(start.x, start.y)
                    val pbId = if (hit != null && vm.beginPress(hit)) hit else null
                    var moved = false
                    var multi = false
                    do {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pbId != null) {
                            event.changes.forEach { it.consume() }
                        } else if (pressed.size >= 2) {
                            multi = true
                            val z = event.calculateZoom(); val p = event.calculatePan(); val c = event.calculateCentroid()
                            vm.transform(c.x, c.y, z, p.x, p.y)
                            event.changes.forEach { it.consume() }
                        } else if (!multi && pressed.size == 1) {
                            val ch = pressed[0]
                            if (!moved && (ch.position - start).getDistance() > slop) {
                                moved = true; vm.beginDrag(hit)
                            }
                            if (moved) {
                                val d = ch.position - ch.previousPosition
                                vm.dragBy(d.x, d.y); ch.consume()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (pbId != null) vm.endPress(pbId)
                    else if (moved) vm.endDrag()
                    else if (!multi) vm.tap(start.x, start.y)
                }
            }
    ) {
        val nowNs = frame.longValue
        val sm = state.sim
        if (sm != null) {
            val dts = if (clock[0] == 0L) 0f else ((nowNs - clock[0]) / 1_000_000_000f).coerceIn(0f, 0.1f)
            clock[0] = nowNs
            for ((id, sp) in sm.speed) angles[id] = ((angles[id] ?: 0f) + sp * (sm.motorDir[id] ?: 1) * 540f * dts) % 360f
        }
        withTransform({
            translate(state.offsetX, state.offsetY)
            scale(state.zoom, state.zoom, Offset.Zero)
        }) {
            drawWires(state, routes)
            drawComponents(state, textPaint, angles)
            drawTerminals(state)
        }
    }
}

private fun DrawScope.drawWires(state: EditorState, routes: Map<String, List<com.industrial.simulator.model.Pt>>) {
    val counts = HashMap<TerminalRef, Int>()
    for (w in state.project.wires) {
        val pts = routes[w.id] ?: continue
        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
        }
        val sel = w.id == state.selectedWire
        val live = if (state.sim != null) wireColor(state.sim.wireLabels[w.id]) else null
        // PE (protective earth) wires are dotted
        val pe = w.start.terminal.startsWith("PE") || w.end.terminal.startsWith("PE")
        if (live != null && state.project.mode == DesignMode.REALISTIC)          // glowing live wire in the animated view
            drawPath(path, live.copy(alpha = 0.28f), style = Stroke(9f, cap = StrokeCap.Round))
        drawPath(path, if (sel) Sel else live ?: WireCol,
            style = Stroke(if (sel || live != null) 3.2f else 2f, cap = StrokeCap.Round,
                pathEffect = if (pe) PathEffect.dashPathEffect(floatArrayOf(7f, 5f)) else null))
        counts[w.start] = (counts[w.start] ?: 0) + 1
        counts[w.end] = (counts[w.end] ?: 0) + 1
    }
    // Junction dots: only where 2+ wires meet at a real terminal (crossings never connect).
    val comps = state.project.components.associateBy { it.id }
    for ((ref, n) in counts) if (n >= 2) {
        val c = comps[ref.componentId] ?: continue
        val t = ComponentRegistry.get(c.type)?.terminal(ref.terminal) ?: continue
        val p = Geometry.terminalWorld(c, t)
        drawCircle(WireCol, 4.5f, Offset(p.x, p.y))
    }
}

private fun DrawScope.drawComponents(state: EditorState, paint: Paint, angles: Map<String, Float>) {
    val sim = state.sim
    for (c in state.project.components) {
        val def = ComponentRegistry.get(c.type) ?: continue
        val realistic = state.project.mode == DesignMode.REALISTIC
        val selected = c.id in state.selected
        val active = sim?.active?.contains(c.id) == true
        val operated = sim?.operated?.contains(c.id) == true
        val col = if (selected) Sel else if (active) ActiveCol else Ink
        // Contacts/buttons are drawn open or closed according to their simulated state.
        val pos = sim?.positions?.get(c.id) ?: 0
        val posSyms = def.positionSymbols
        val ops = when {
            posSyms != null -> posSyms[pos.coerceIn(0, posSyms.size - 1)]
            operated && def.operatedSymbol != null -> def.operatedSymbol
            else -> def.symbol
        }
        val spin = angles[c.id] ?: 0f
        val burntNow = sim?.burnt?.contains(c.id) == true
        withTransform({
            translate(c.x, c.y); rotate(c.rotation.toFloat(), Offset.Zero); scale(c.scale, c.scale, Offset.Zero)
        }) {
            if (!realistic && active && def.activeFillArgb != null) {
                val lvl = (sim?.level?.get(c.id) ?: 1f).coerceIn(0.1f, 1f)   // lamp brightness follows voltage
                val fill = Color(def.activeFillArgb).copy(alpha = lvl)
                when (val op = def.symbol.firstOrNull { it is RectOp || it is CircleOp }) {
                    is RectOp -> drawRect(fill, Offset(op.x, op.y), Size(op.w, op.h))
                    is CircleOp -> drawCircle(fill, op.r, Offset(op.cx, op.cy))
                    else -> {}
                }
            }
            if (realistic) {
                val tl = if (c.properties.keys.any { it.startsWith("tn:") })
                    c.properties.filterKeys { it.startsWith("tn:") }.mapKeys { it.key.removePrefix("tn:") } else emptyMap()
                drawRealistic(def, active, operated, spin, pos, sim?.level?.get(c.id) ?: (if (active) 1f else 0f), burntNow, tl)
            } else drawOps(ops, col)
            if (!realistic && active && def.rotor) {
                rotate(spin, Offset(0f, 10f)) {
                    drawLine(ActiveCol, Offset(0f, 10f), Offset(0f, -14f), 3.5f, StrokeCap.Round)
                    drawCircle(ActiveCol, 4f, Offset(0f, -14f))
                }
            }
            if (burntNow) {
                drawLine(Color(0xFFD32F2F), Offset(-12f, -12f), Offset(12f, 12f), 3f, StrokeCap.Round)
                drawLine(Color(0xFFD32F2F), Offset(-12f, 12f), Offset(12f, -12f), 3f, StrokeCap.Round)
            }
            if (selected) drawRect(
                Sel.copy(alpha = 0.7f), Offset(-def.halfW, -def.halfH), Size(def.halfW * 2, def.halfH * 2),
                style = Stroke(1.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
            )
        }
        val nc = drawContext.canvas.nativeCanvas
        if (def.caption.isNotEmpty()) {
            paint.textSize = 13f; paint.isFakeBoldText = true
            paint.color = if (realistic && (def.category == Category.MOTORS || def.type == "coil" || def.type == "contactor")) 0xFFFFFFFF.toInt() else 0xFF37474F.toInt()
            val co = Geometry.rotate(def.captionX * c.scale, 0f, c.rotation)
            nc.drawText(def.caption, c.x + co.x, c.y + co.y + def.captionY, paint)
        }
        paint.textSize = 12f; paint.isFakeBoldText = false
        paint.color = 0xFF37474F.toInt()
        def.labels.forEach { l ->
            val lp = Geometry.rotate(l.x * c.scale, l.y * c.scale, c.rotation)
            nc.drawText(l.text, c.x + lp.x, c.y + lp.y, paint)
        }
        // Labels follow the ROTATED bounds so a rotated device never covers its own name.
        val bb = Geometry.bounds(c)
        if (def.category != Category.POWER) {
            paint.textAlign = Paint.Align.LEFT
            nc.drawText(c.reference, bb.r + 4f, c.y - 4f, paint)
            paint.textAlign = Paint.Align.CENTER
        }
        sim?.timers?.get(c.id)?.let { t ->
            val preset = c.properties["preset"] ?: "5"
            nc.drawText("%.1f / %s s".format(t.elapsed, preset), c.x, bb.b + 14f, paint)
        }
        // live physical values while simulating: motor speed, current through fuses / breakers / thermal relays
        if (def.category == Category.MOTORS) sim?.speed?.get(c.id)?.let { sp ->
            nc.drawText("%d%%".format((sp * 100).toInt()), c.x, bb.b + 14f, paint)
        }
        sim?.currents?.get(c.id)?.let { i -> if (i > 0.05f) nc.drawText("%.1fA".format(i), c.x, bb.b + 14f, paint) }
    }
}

private val termPaint = Paint().apply { isAntiAlias = true; typeface = Typeface.DEFAULT_BOLD }
private val termHalo = Paint().apply {
    isAntiAlias = true; typeface = Typeface.DEFAULT_BOLD; style = Paint.Style.STROKE
    strokeJoin = Paint.Join.ROUND; color = 0xFFFFFFFF.toInt()
}

/**
 * Terminal markers. In the animated view (and while a wire is being drawn) every terminal gets a big, easy touch pad
 * (about 11 dp radius, never overlapping its neighbours) and a readable number; the number can be edited per component.
 */
private fun DrawScope.drawTerminals(state: EditorState) {
    val wiring = state.wireStart != null
    val realistic = state.project.mode == DesignMode.REALISTIC
    val running = state.sim != null
    val k = 1f / state.zoom
    val used = HashSet<TerminalRef>()
    state.project.wires.forEach { used += it.start; used += it.end }
    for (c in state.project.components) {
        val def = ComponentRegistry.get(c.type) ?: continue
        val pts = def.terminals.map { Geometry.terminalWorld(c, it) }
        val picLabels = realistic && hasPicLabels(c.type)
        for ((i, t) in def.terminals.withIndex()) {
            val p = pts[i]
            val o = Offset(p.x, p.y)
            val ref = TerminalRef(c.id, t.name)
            if (def.bus && !wiring && ref != state.wireStart) continue   // bus taps only show while wiring
            var nn = Float.MAX_VALUE
            for (j in pts.indices) if (j != i) nn = minOf(nn, hypot(pts[j].x - p.x, pts[j].y - p.y))
            val padR = minOf(11.dp.toPx() * k, nn * 0.45f).coerceAtLeast(3f)
            when {
                ref == state.wireStart -> {
                    if (!def.bus) drawCircle(Color(0x55FF9800), padR, o)
                    drawCircle(Color(0xFFFF9800), maxOf(7f, padR * 0.55f), o)
                }
                def.bus -> drawCircle(Color(0xFF00A152), 2.5f, o)
                wiring -> {
                    drawCircle(Color(0x3300C853), padR, o)
                    drawCircle(Color(0xFF00A152), maxOf(4.5f, padR * 0.38f), o)
                }
                realistic && !running -> {
                    drawCircle(Color(0x2800897B), padR, o)
                    drawCircle(if (ref in used) WireCol else Color(0xFFD32F2F), maxOf(3.2f, padR * 0.3f), o)
                }
                ref in used -> drawCircle(WireCol, 3f, o)
                else -> drawCircle(Color(0xFFD32F2F), 3f, o)
            }
            if (!def.bus && !picLabels && (wiring || state.zoom > 0.9f)) {
                val txt = c.properties["tn:${t.name}"] ?: t.name
                val size = if (realistic || wiring) 11f else 9f
                val d = Geometry.exitDir(c, def, t)
                val tx = p.x + d.dx * 7f + 3f
                val ty = p.y + d.dy * 9f - 3f
                val nc = drawContext.canvas.nativeCanvas
                termPaint.textSize = size; termPaint.color = 0xFF455A64.toInt()
                if (realistic || wiring) {
                    termHalo.textSize = size; termHalo.strokeWidth = 3f
                    nc.drawText(txt, tx, ty, termHalo)
                }
                nc.drawText(txt, tx, ty, termPaint)
            }
        }
    }
}
