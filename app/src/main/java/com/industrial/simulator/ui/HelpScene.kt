package com.industrial.simulator.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.industrial.simulator.R
import com.industrial.simulator.cabinet.Kind
import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.editor.drawOps
import kotlin.math.roundToInt

val HelpOrange = Color(0xFFFF9800)
val HelpGreen = Color(0xFF00C853)
val HelpNavy = Color(0xFF1A2A5E)

/** Background picture of a scene, placed in scene units. */
class SBg(val res: Int, val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * One drawn part of a scene: a real component picture (kind + drawable) or an IEC symbol of the design editor.
 * Terminal positions come from the real part data of the app ([Kind.terminals] / the component registry).
 */
class SItem(
    val key: String, val x: Float, val y: Float, val w: Float, val h: Float,
    val kind: Kind? = null, val res: Int = 0, val symbol: String? = null,
    val vertical: Boolean = false, val pins: Map<String, Offset>? = null, val stretch: Boolean = true,
) {
    fun pin(name: String): Offset? {
        val custom = pins?.get(name)
        if (custom != null) return custom
        if (symbol != null) {
            val d = ComponentRegistry.get(symbol)?.terminals?.firstOrNull { it.name == name } ?: return null
            return Offset(x + w / 2 + d.dx, y + h / 2 + d.dy)
        }
        val t = kind?.terminals?.firstOrNull { it.first == name } ?: return null
        return Offset(x + t.second.first * w, y + t.second.second * h)
    }
}

sealed class Step {
    class V(val y: Float) : Step()
    class H(val x: Float) : Step()
}

/** A wire between two terminals. [steps] are the corners of its route (vertical / horizontal moves). */
class SWire(
    val tag: String, val a: String, val at: String, val b: String, val bt: String, val color: String,
    val steps: List<Step> = emptyList(), val dashed: Boolean = false,
)

/** A round marker on a terminal, optionally with its name. */
class SMark(val item: String, val term: String, val color: Color, val label: String? = null, val big: Boolean = true)

/** A name tag above (or below) a part. */
class SCallout(val item: String, val text: String, val below: Boolean = false)

internal fun helpInsulation(name: String): Triple<Color, Color, Color> = when (name) {
    "brown" -> Triple(Color(0xFF4A260F), Color(0xFF91501E), Color(0xFFB9773F))
    "black" -> Triple(Color(0xFF000000), Color(0xFF2B2B2F), Color(0xFF606066))
    "grey" -> Triple(Color(0xFF5E6166), Color(0xFFA5A8AC), Color(0xFFD6D8DB))
    "blue" -> Triple(Color(0xFF083A80), Color(0xFF1469E1), Color(0xFF5A9CF5))
    "green" -> Triple(Color(0xFF0B4A1E), Color(0xFF2E9E4A), Color(0xFF7FD695))
    "orange" -> Triple(Color(0xFF8A3B00), Color(0xFFFF8F00), Color(0xFFFFC04D))
    "pe" -> Triple(Color(0xFF1B5A1E), Color(0xFFFAD700), Color(0xFF1E9632))
    else -> Triple(Color(0xFF8A0009), Color(0xFFE60A14), Color(0xFFFF5A60))
}

/**
 * Draws a small scene (real part pictures, real terminals, wires, markers). Units are free;
 * [view] is the visible rectangle in those units. The scene is always drawn left-to-right.
 */
@Composable
fun SceneView(
    view: Rect, items: List<SItem>, modifier: Modifier = Modifier, wires: List<SWire> = emptyList(),
    bg: SBg? = null, marks: List<SMark> = emptyList(), rings: Set<String> = emptySet(),
    callouts: List<SCallout> = emptyList(), background: Color = Color(0xFFEAF0F5),
) {
    val images = HashMap<Int, ImageBitmap>()
    (items.map { it.res } + listOfNotNull(bg?.res)).filter { it != 0 }.distinct().forEach { images[it] = ImageBitmap.imageResource(it) }
    val tm = rememberTextMeasurer()
    val transition = rememberInfiniteTransition(label = "scene")
    val pulse by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(modifier.fillMaxWidth().aspectRatio(view.width / view.height).clip(RoundedCornerShape(12.dp)).background(background)) {
            val s = size.width / view.width
            fun px(p: Offset) = Offset((p.x - view.left) * s, (p.y - view.top) * s)
            fun img(res: Int, x: Float, y: Float, w: Float, h: Float, fit: Boolean = false) {
                val b = images[res] ?: return
                var dx = x; var dy = y; var dw = w; var dh = h
                if (fit) {
                    val k = minOf(w / b.width, h / b.height)
                    dw = b.width * k; dh = b.height * k; dx = x + (w - dw) / 2; dy = y + (h - dh) / 2
                }
                val o = px(Offset(dx, dy))
                drawImage(b, dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()),
                    dstSize = IntSize((dw * s).roundToInt().coerceAtLeast(1), (dh * s).roundToInt().coerceAtLeast(1)),
                    filterQuality = FilterQuality.Medium)
            }
            fun pill(text: String, cx: Float, y: Float, fill: Color) {
                val l = tm.measure(text, TextStyle(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold))
                val w = l.size.width.toFloat(); val h = l.size.height.toFloat()
                val x = minOf(maxOf(cx - w / 2, 8f), maxOf(8f, size.width - w - 8f))
                drawRoundRect(fill, Offset(x - 6f, y - 3f), Size(w + 12f, h + 6f), CornerRadius(12f))
                drawText(l, topLeft = Offset(x, y))
            }
            if (bg != null) img(bg.res, bg.x, bg.y, bg.w, bg.h)
            val byKey = items.associateBy { it.key }
            items.sortedBy { if (it.kind == Kind.DUCT) 0 else if (it.kind == Kind.RAIL) 1 else 2 }.forEach { it0 ->
                if (it0.symbol != null) {
                    val def = ComponentRegistry.get(it0.symbol) ?: return@forEach
                    val c = px(Offset(it0.x + it0.w / 2, it0.y + it0.h / 2))
                    withTransform({ translate(c.x, c.y); scale(s, s, Offset.Zero) }) { drawOps(def.symbol, Color(0xFF263238), 1.4f) }
                } else if (it0.vertical) {
                    val b = images[it0.res] ?: return@forEach
                    val c = px(Offset(it0.x + it0.w / 2, it0.y + it0.h / 2))
                    val bw = it0.h * s; val bh = it0.w * s
                    withTransform({ rotate(90f, c) }) {
                        drawImage(b, dstOffset = IntOffset((c.x - bw / 2).roundToInt(), (c.y - bh / 2).roundToInt()),
                            dstSize = IntSize(bw.roundToInt().coerceAtLeast(1), bh.roundToInt().coerceAtLeast(1)))
                    }
                } else img(it0.res, it0.x, it0.y, it0.w, it0.h, fit = !it0.stretch)
            }
            wires.forEach { w ->
                val a = byKey[w.a]?.pin(w.at) ?: return@forEach
                val b = byKey[w.b]?.pin(w.bt) ?: return@forEach
                val pts = mutableListOf(a)
                var cur = a
                if (w.steps.isEmpty()) {
                    val my = (a.y + b.y) / 2
                    pts += Offset(a.x, my); pts += Offset(b.x, my)
                } else w.steps.forEach { st ->
                    cur = when (st) { is Step.V -> Offset(cur.x, st.y); is Step.H -> Offset(st.x, cur.y) }
                    pts += cur
                }
                pts += b
                val path = Path()
                pts.forEachIndexed { i, p -> val q = px(p); if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y) }
                val (edge, main, shine) = helpInsulation(w.color)
                val dash = if (w.dashed) PathEffect.dashPathEffect(floatArrayOf(14f, 10f)) else null
                fun line(c: Color, wd: Float) = drawPath(path, c, style = Stroke(wd, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash))
                line(edge, maxOf(2.3f * s, 7f)); line(main, maxOf(1.8f * s, 5f)); line(shine, maxOf(0.5f * s, 1.5f))
            }
            marks.forEach { m ->
                val p = byKey[m.item]?.pin(m.term) ?: return@forEach
                val q = px(p)
                val r = (if (m.big) 6.dp else 3.5.dp).toPx()
                drawCircle(m.color.copy(alpha = 0.35f), r * (1.7f + 0.5f * pulse), q)
                drawCircle(m.color, r, q)
                drawCircle(Color.White, r, q, style = Stroke(1.5.dp.toPx()))
                if (m.label != null) {
                    val top = (p.y - (byKey[m.item]?.let { it.y + it.h / 2 } ?: p.y)) < 0
                    pill(m.label, q.x, if (top) q.y - r - 20.dp.toPx() else q.y + r + 4.dp.toPx(), HelpNavy.copy(alpha = 0.9f))
                }
            }
            rings.forEach { k ->
                val i = byKey[k] ?: return@forEach
                val o = px(Offset(i.x, i.y))
                val g = 4.dp.toPx()
                drawRoundRect(HelpOrange.copy(alpha = 0.35f + 0.65f * pulse), Offset(o.x - g, o.y - g),
                    Size(i.w * s + 2 * g, i.h * s + 2 * g), CornerRadius(10.dp.toPx()), style = Stroke(3.dp.toPx()))
            }
            callouts.forEach { c ->
                val i = byKey[c.item] ?: return@forEach
                val o = px(Offset(i.x, i.y))
                val cx = o.x + i.w * s / 2
                if (c.below) pill(c.text, cx, o.y + i.h * s + 10.dp.toPx(), Color(0xFFE65100))
                else pill(c.text, cx, maxOf(4f, o.y - 28.dp.toPx()), Color(0xFFE65100))
            }
        }
    }
}

/** The real layout of the first circuit (same millimetre positions as the workshop lessons). */
object HelpBoard {
    private val plate = floatArrayOf(100f / 1498, 108f / 970, 625f / 1498, 742f / 970)
    private val picW = 400f / plate[2]
    private val picH = 500f / plate[3]
    val bg = SBg(R.drawable.cab_open, -plate[0] * picW, -plate[1] * picH, picW, picH)
    val full = Rect(-290f, -20f, 420f, 560f)
    val inside = Rect(-10f, -5f, 410f, 520f)
    val motorSide = Rect(-290f, 240f, 220f, 520f)

    private fun part(key: String, kind: Kind, res: Int, x: Float, y: Float, stretch: Boolean = true) =
        SItem(key, x, y, kind.w.toFloat(), kind.h.toFloat(), kind = kind, res = res, stretch = stretch)

    private val mcb = part("mcb", Kind.MCB3, R.drawable.cab_mcb3on, 60f, 75f)
    private val k = part("k", Kind.CONTACTOR, R.drawable.cab_contactor, 60f, 277f)
    private val stop = part("stop", Kind.BSTOP, R.drawable.cab_bxstop, 270f, 215f, stretch = false)
    private val start = part("start", Kind.BSTART, R.drawable.cab_bxstart, 270f, 300f, stretch = false)
    private val nbar = part("nbar", Kind.NBAR, R.drawable.cab_nbar, 100f, 465f)
    private val gland = SItem("gland", 320f, 466f, 60f, 34f, kind = Kind.GLAND, res = R.drawable.cab_gland,
        pins = mapOf("L1" to Offset(330f, 466f), "L2" to Offset(340f, 466f), "L3" to Offset(350f, 466f)))
    private val motor = part("motor", Kind.MOTOR, R.drawable.motor_3ph, -260f, 334f)

    /** Parts to show: "ducts", "rails", "mcb", "k", "stop", "start", "nbar", "gland", "motor". */
    fun items(show: Set<String>): List<SItem> = buildList {
        if ("ducts" in show) {
            listOf(20f, 200f, 420f).forEachIndexed { i, y -> add(SItem("duct$i", 10f, y, 380f, 40f, Kind.DUCT, R.drawable.cab_duct)) }
            add(SItem("ductv", 0f, 20f, 40f, 440f, Kind.DUCT, R.drawable.cab_duct, vertical = true))
        }
        if ("rails" in show) {
            add(SItem("rail1", 50f, 100f, 340f, 35f, Kind.RAIL, R.drawable.cab_rail))
            add(SItem("rail2", 50f, 300f, 190f, 35f, Kind.RAIL, R.drawable.cab_rail))
        }
        if ("mcb" in show) add(mcb)
        if ("k" in show) add(k)
        if ("stop" in show) add(stop)
        if ("start" in show) add(start)
        if ("nbar" in show) add(nbar)
        if ("gland" in show) add(gland)
        if ("motor" in show) add(motor)
    }

    private fun x(i: SItem, t: String) = i.pin(t)?.x ?: 0f
    private fun y(i: SItem, t: String) = i.pin(t)?.y ?: 0f
    private fun w(tag: String, a: String, at: String, b: String, bt: String, color: String, vararg st: Step) =
        SWire(tag, a, at, b, bt, color, st.toList())

    /** Wire groups: p1 supply, p2 breaker to contactor, p3 contactor to motor, c1..c6 control circuit. */
    fun wires(show: Set<String>): List<SWire> = buildList {
        if ("p1" in show) {
            add(w("p1", "gland", "L1", "mcb", "1", "brown", Step.V(456f), Step.H(3f), Step.V(28f), Step.H(x(mcb, "1"))))
            add(w("p1", "gland", "L2", "mcb", "3", "black", Step.V(450f), Step.H(9f), Step.V(34f), Step.H(x(mcb, "3"))))
            add(w("p1", "gland", "L3", "mcb", "5", "grey", Step.V(444f), Step.H(15f), Step.V(40f), Step.H(x(mcb, "5"))))
        }
        if ("p2" in show) {
            add(w("p2", "mcb", "2", "k", "1", "brown", Step.V(214f), Step.H(x(k, "1"))))
            add(w("p2", "mcb", "4", "k", "3", "black", Step.V(220f), Step.H(x(k, "3"))))
            add(w("p2", "mcb", "6", "k", "5", "grey", Step.V(226f), Step.H(x(k, "5"))))
        }
        if ("p3" in show) {
            add(w("p3", "k", "2", "motor", "U1", "brown", Step.V(424f), Step.H(33f), Step.V(304f), Step.H(x(motor, "U1"))))
            add(w("p3", "k", "4", "motor", "V1", "black", Step.V(430f), Step.H(27f), Step.V(311f), Step.H(x(motor, "V1"))))
            add(w("p3", "k", "6", "motor", "W1", "grey", Step.V(436f), Step.H(21f), Step.V(318f), Step.H(x(motor, "W1"))))
        }
        if ("p3" in show) {
            add(w("d", "motor", "U1", "motor", "W2", "green", Step.V(y(motor, "U1") - 16f), Step.H(x(motor, "W2") - 10f), Step.V(y(motor, "W2"))))
            add(w("d", "motor", "V1", "motor", "U2", "green", Step.V(y(motor, "V1") - 12f), Step.H(x(motor, "U2") - 6f), Step.V(y(motor, "U2"))))
            add(w("d", "motor", "W1", "motor", "V2", "green", Step.V(y(motor, "W1") - 8f), Step.H(x(motor, "V2") + 6f), Step.V(y(motor, "V2"))))
        }
        if ("c1" in show) add(w("c1", "mcb", "2", "stop", "11", "brown", Step.V(206f), Step.H(x(stop, "11"))))
        if ("c2" in show) add(w("c2", "stop", "12", "start", "13", "red", Step.V(276f), Step.H(x(start, "13"))))
        if ("c3" in show) add(w("c3", "start", "14", "k", "A1", "red", Step.V(374f), Step.H(48f), Step.V(y(k, "A1"))))
        if ("c4" in show) add(w("c4", "stop", "12", "k", "13", "red", Step.V(290f), Step.H(122f), Step.V(y(k, "13"))))
        if ("c5" in show) add(w("c5", "k", "14", "start", "14", "red", Step.H(120f), Step.V(388f), Step.H(x(start, "14"))))
        if ("c6" in show) add(w("c6", "k", "A2", "nbar", "N1", "blue", Step.V(392f), Step.H(x(nbar, "N1"))))
    }
}
