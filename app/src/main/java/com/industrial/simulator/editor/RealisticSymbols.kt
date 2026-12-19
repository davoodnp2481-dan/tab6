package com.industrial.simulator.editor

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.industrial.simulator.components.Category
import com.industrial.simulator.components.ComponentDefinition
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * "Realistic" look of the components (product-style, not cartoons). Terminal positions are
 * identical to the IEC symbol, so one diagram can be switched between IEC and Realistic.
 * Complete devices (contactor, relay unit, timer unit) are drawn as ONE housing that holds the
 * coil, the power poles and the auxiliary contacts. Unknown types fall back to a plate + IEC symbol.
 */

private const val EDGE: Long = 0xFF263238
private const val SILVER: Long = 0xFFCFD8DC

/** Rounded body with a vertical light-to-dark gradient (plastic / metal look). */
private fun DrawScope.body(x: Float, y: Float, w: Float, h: Float, top: Long, bottom: Long, r: Float = 3f) {
    drawRoundRect(Brush.verticalGradient(listOf(Color(top), Color(bottom)), startY = y, endY = y + h),
        Offset(x, y), Size(w, h), CornerRadius(r, r))
    drawRoundRect(Color(EDGE), Offset(x, y), Size(w, h), CornerRadius(r, r), style = Stroke(1.1f))
}

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, fill: Long, r: Float = 2f) {
    drawRoundRect(Color(fill), Offset(x, y), Size(w, h), CornerRadius(r, r))
    drawRoundRect(Color(EDGE), Offset(x, y), Size(w, h), CornerRadius(r, r), style = Stroke(0.9f))
}

private fun DrawScope.disc(cx: Float, cy: Float, r: Float, fill: Long) {
    drawCircle(Color(fill), r, Offset(cx, cy))
    drawCircle(Color(EDGE), r, Offset(cx, cy), style = Stroke(1f))
}

private fun DrawScope.shaded(cx: Float, cy: Float, r: Float, light: Long, dark: Long) {
    drawCircle(Brush.radialGradient(listOf(Color(light), Color(dark)), Offset(cx - r * 0.3f, cy - r * 0.3f), r * 1.4f),
        r, Offset(cx, cy))
    drawCircle(Color(EDGE), r, Offset(cx, cy), style = Stroke(1f))
}

private fun DrawScope.bar(x1: Float, y1: Float, x2: Float, y2: Float, color: Long, w: Float) =
    drawLine(Color(color), Offset(x1, y1), Offset(x2, y2), w, StrokeCap.Round)

/** Wire/bus color of a supply label (European colour code). */
fun phaseColor(name: String): Long = when (name.substringBefore(':')) {
    "L", "L1" -> 0xFF6D4C41
    "L2" -> 0xFF212121
    "L3" -> 0xFF757575
    "N", "0V" -> 0xFF1E88E5
    "PE" -> 0xFF7CB342
    "DC+", "+24V" -> 0xFFE53935
    "DC-" -> 0xFF1A237E
    else -> 0xFF607D8B
}

/** Screw terminal with a clamp tab. */
private fun DrawScope.screws(def: ComponentDefinition, skipTop: Boolean = false) {
    for (t in def.terminals) {
        if (skipTop && t.dy < -40f) continue          // the picture already shows the wires at the top
        val horizontal = abs(t.dx / def.halfW) > abs(t.dy / def.halfH)
        val ix = if (horizontal) (if (t.dx >= 0) -12f else 12f) else 0f
        val iy = if (horizontal) 0f else (if (t.dy >= 0) -12f else 12f)
        bar(t.dx, t.dy, t.dx + ix, t.dy + iy, 0xFFB0BEC5, 5f)
        shaded(t.dx, t.dy, 4.5f, 0xFFF5F5F5, 0xFF90A4AE)
        bar(t.dx - 3f, t.dy, t.dx + 3f, t.dy, 0xFF37474F, 1.1f)
    }
}

/** Where a product picture is placed (local units) so that its screws sit on the component terminals. */
private class PicLabel(val term: String, val x: Float, val y: Float, val text: String, val size: Float)
private class Pic(val key: String, val x: Float, val y: Float, val w: Float, val h: Float, val labels: List<PicLabel> = emptyList())

private fun labels(size: Float, vararg l: Triple<String, Float, Float>, text: Map<String, String> = emptyMap()) =
    l.map { PicLabel(it.first, it.second, it.third, text[it.first] ?: it.first, size) }

/** Pictures whose printed numbers were removed: the numbers are drawn by the app so they can be edited. */
private val powerTxt = mapOf("1" to "1L1", "3" to "3L2", "5" to "5L3", "2" to "2T1", "4" to "4T2", "6" to "6T3")
private val labelPaint = Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; color = 0xFF1B1B1B.toInt() }

private val PICS = mapOf(
    "mcb1" to Pic("mcb1", -18.7f, -50.7f, 37.3f, 102.6f),
    "mcb3" to Pic("mcb3", -44f, -60f, 88f, 108f),
    "mccb3" to Pic("mccb3", -37f, -60f, 74f, 110f),
    "timer_unit" to Pic("timer", -60.7f, -83f, 127.5f, 168f),
    "pb_nc" to Pic("pb_stop", -28.5f, -50f, 57f, 100f),
    "pb_no" to Pic("pb_start", -27.5f, -50f, 55f, 100f),
    "pb_dual" to Pic("pb_dual", -48.8f, -66.8f, 96.9f, 135.4f,
        labels(11.5f, Triple("11", -13f, -51f), Triple("13", 13f, -51f), Triple("12", -13f, 51f), Triple("14", 13f, 51f))),
    // ---- contactor pictures (4-part picture: coil, power poles, aux NO, aux NC) ----
    "coil" to Pic("k_coil", -21.9f, -52.7f, 43.6f, 104f,
        labels(6.8f, Triple("A1", 0f, -25.6f), Triple("A2", 0f, 26.5f))),
    "contactor3" to Pic("k_power", -40.3f, -53.6f, 80.8f, 104f,
        labels(7.4f, Triple("1", -20f, -37.7f), Triple("3", 0f, -37.7f), Triple("5", 20f, -37.7f),
            Triple("2", -20f, 38.5f), Triple("4", 0f, 38.5f), Triple("6", 20f, 38.5f), text = powerTxt)),
    "contact_no" to Pic("k_no", -18.4f, -50f, 32.8f, 100.4f,
        labels(8f, Triple("13", 0f, -25.4f), Triple("14", 0f, 25.7f))),
    "contact_nc" to Pic("k_nc", -18.4f, -50f, 32.8f, 100.4f,
        labels(8f, Triple("21", 0f, -25.4f), Triple("22", 0f, 25.7f))),
    "estop" to Pic("pb_estop", -31f, -50f, 62f, 100f),
    "lamp_green" to Pic("lamp_green", -34.5f, -48f, 69f, 96f),
    "lamp_yellow" to Pic("lamp_yellow", -34.5f, -48f, 69f, 96f),
    "lamp_red" to Pic("lamp_red", -34.5f, -48f, 69f, 96f),
    "contactor" to Pic("contactor", -103f, -53.6f, 206f, 104f,
        labels(6.8f, Triple("A1", -81.3f, -26.5f), Triple("A2", -81.3f, 25.6f)) +
        labels(7.4f, Triple("1", -33f, -37.7f), Triple("3", -13f, -37.7f), Triple("5", 7f, -37.7f),
            Triple("2", -33f, 38.5f), Triple("4", -13f, 38.5f), Triple("6", 7f, 38.5f), text = powerTxt) +
        labels(8f, Triple("13", 50.6f, -26.6f), Triple("14", 50.6f, 24.5f), Triple("21", 88.6f, -26.6f), Triple("22", 88.6f, 24.5f))),
    "motor3_6" to Pic("motor6", -61.1f, -64.9f, 122.2f, 129.8f),
    "led" to Pic("led", -49.2f, -23.5f, 98.5f, 47.1f),
)

/** True when the picture of [type] shows its terminal numbers itself (so the editor must not draw them twice). */
fun hasPicLabels(type: String): Boolean {
    val p = PICS[type] ?: return false
    return p.labels.isNotEmpty() && RealisticAssets.pic(p.key) != null
}

/** Default text of a terminal as shown on the picture (e.g. "1" -> "1L1" on the contactor power block). */
fun defaultTerminalText(type: String, term: String): String =
    PICS[type]?.labels?.firstOrNull { it.term == term }?.text ?: term

/** Product picture + vivid state effects: lamp brightness and glow, pressed buttons, breaker ON (green) / OFF (red). */
private fun DrawScope.drawPicture(t: String, p: Pic, img: ImageBitmap, active: Boolean, operated: Boolean, level: Float, burnt: Boolean, spin: Float, termLabels: Map<String, String>) {
    var scale = 1f
    var filter: ColorFilter? = null
    val cx = p.x + p.w / 2
    val cy = p.y + p.h / 2
    if (t.startsWith("lamp_") || t == "led") {
        val lv = if (burnt) 0f else level.coerceIn(0f, 1.3f)
        val k = minOf(lv, 1f)
        val glow = when (t) { "lamp_green" -> Color(0xFF00E676); "lamp_yellow" -> Color(0xFFFFD600); else -> Color(0xFFFF1744) }   // red lamp / LED
        if (lv > 0.05f) {
            val r = 30f + 30f * lv
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = (0.6f * lv).coerceAtMost(0.7f)), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
        }
        val m = ColorMatrix().apply { setToSaturation(0.15f + 0.85f * k) }
        val b = 0.25f + 0.75f * k + 0.25f * (lv - k)
        m.timesAssign(ColorMatrix().apply { setToScale(b, b, b, 1f) })
        filter = ColorFilter.colorMatrix(m)
    } else if ((t.startsWith("pb_") || t == "estop") && operated) {
        scale = 0.93f
        val c = when (t) { "pb_no" -> Color(0xFF00E676); "pb_dual" -> Color(0xFFFFD600); else -> Color(0xFFFF1744) }
        val gr = minOf(p.w, p.h) * 0.45f + 8f
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f), Color.Transparent), Offset(cx, cy), gr), gr, Offset(cx, cy))
    }
    val w = p.w * scale
    val h = p.h * scale
    drawImage(img, dstOffset = IntOffset((cx - w / 2).roundToInt(), (cy - h / 2).roundToInt()),
        dstSize = IntSize(w.roundToInt(), h.roundToInt()), colorFilter = filter, filterQuality = FilterQuality.High)

    // breaker handle: bright green when ON, bright red when OFF / tripped
    val hr: List<Float>? = when (t) {
        "mcb1" -> listOf(0.16f, 0.427f, 0.671f, 0.273f)
        "mcb3" -> listOf(0.03f, 0.56f, 0.94f, 0.24f)
        "mccb3" -> listOf(0.38f, 0.33f, 0.24f, 0.36f)
        else -> null
    }
    if (hr != null) {
        val c = Color(if (operated) 0xFFFF1744 else 0xFF00E676)
        val tl = Offset(p.x + p.w * hr[0], p.y + p.h * hr[1])
        val sz = Size(p.w * hr[2], p.h * hr[3])
        drawRoundRect(c.copy(alpha = 0.35f), tl, sz, CornerRadius(4f, 4f))
        drawRoundRect(c, tl, sz, CornerRadius(4f, 4f), style = Stroke(2f))
        drawRoundRect(c.copy(alpha = 0.25f), tl - Offset(3f, 3f), Size(sz.width + 6f, sz.height + 6f), CornerRadius(6f, 6f), style = Stroke(4f))
    }
    // contactor parts: green glow on the windows of the contacts that are closed / on the energised coil
    fun glow(x: Float, y: Float, r: Float) =
        drawCircle(Brush.radialGradient(listOf(Color(0xFF00E676), Color.Transparent), Offset(x, y), r), r, Offset(x, y))
    when (t) {
        "contactor3" -> if (operated) listOf(-20f, 0f, 20f).forEach { glow(it, 0f, 11f) }
        "contactor" -> {
            if (operated) listOf(-33f, -13f, 7f).forEach { glow(it, 0f, 11f) }
            if (operated) glow(51f, 0f, 10f)
            if (!operated) glow(89f, 0f, 10f)
            if (active) glow(-81f, 0f, 16f)
        }
        "contact_no" -> if (operated) glow(0f, 0f, 12f)
        "contact_nc" -> if (!operated) glow(0f, 0f, 12f)
        "coil" -> if (active) glow(0f, 0f, 18f)
    }
    if (p.labels.isNotEmpty()) {                              // terminal numbers (editable)
        val nc = drawContext.canvas.nativeCanvas
        for (l in p.labels) {
            val txt = termLabels[l.term] ?: l.text
            labelPaint.textSize = l.size * (if (txt.length > 3) 3f / txt.length else 1f).coerceAtLeast(0.55f)
            nc.drawText(txt, l.x, l.y + labelPaint.textSize * 0.36f, labelPaint)
        }
    }
    val fanY = when (t) { "motor3_6" -> 7.3f; else -> null }
    if (fanY != null && active) {                            // moving fan blades on the motor pictures
        for (i in 0 until 10) {
            val a = i * 2 * PI / 10 + spin * PI / 180.0
            bar((10 * cos(a)).toFloat(), fanY + (10 * sin(a)).toFloat(), (26 * cos(a)).toFloat(), fanY + (26 * sin(a)).toFloat(), 0x66FFFFFF, 3f)
        }
    }
    if (t == "timer_unit" && active) {                       // running LED
        val lx = p.x + p.w * 0.42f
        val ly = p.y + p.h * 0.262f
        drawCircle(Brush.radialGradient(listOf(Color(0xFF76FF03), Color.Transparent), Offset(lx, ly), 16f), 16f, Offset(lx, ly))
    }
    if (burnt && t.startsWith("lamp_")) {
        bar(cx - 12f, cy - 12f, cx + 12f, cy + 12f, 0xFF000000, 3f)
        bar(cx - 12f, cy + 12f, cx + 12f, cy - 12f, 0xFF000000, 3f)
    }
}

private fun DrawScope.fuseBody(x: Float, burnt: Boolean = false) {
    body(x - 9f, -34f, 18f, 68f, 0xFFB0BEC5, 0xFF78909C)
    body(x - 6f, -17f, 12f, 34f, if (burnt) 0xFF4E342E else 0xFFFFF8E1, if (burnt) 0xFF3E2723 else 0xFFE0D5B8, 6f)
    if (burnt) { bar(x, -17f, x, -5f, 0xFF212121, 1.4f); bar(x, 5f, x, 17f, 0xFF212121, 1.4f) }   // blown element
    else bar(x, -17f, x, 17f, 0xFF9E9E9E, 1.4f)
}

/** One DIN-rail breaker module: white housing, black toggle (up = ON, down = OFF). */
private fun DrawScope.breakerModule(x: Float, on: Boolean, dark: Boolean) {
    body(x - 9f, -34f, 18f, 68f, if (dark) 0xFF546E7A else 0xFFFAFAFA, if (dark) 0xFF263238 else 0xFFCFD8DC)
    box(x - 5f, -14f, 10f, 28f, 0xFF1C1C1C)
    box(x - 4f, if (on) -13f else 1f, 8f, 12f, 0xFFECEFF1)
    box(x - 4f, -30f, 8f, 4f, if (on) 0xFFB71C1C else 0xFF2E7D32, 1f)
}

private fun DrawScope.contactBlock(x: Float, y0: Float, y1: Float, closed: Boolean, nc: Boolean) {
    box(x - 8f, y0, 16f, y1 - y0, 0xFF37474F)
    box(x - 5f, (y0 + y1) / 2 - 6f, 10f, 12f, if (closed) 0xFF00E676 else 0xFFB0BEC5, 1f)
    bar(x - 5f, y0 + 4f, x + 5f, y0 + 4f, if (nc) 0xFFC62828 else 0xFF2E7D32, 2f)
}

fun DrawScope.drawRealistic(
    def: ComponentDefinition, active: Boolean, operated: Boolean, spin: Float = 0f, pos: Int = 0,
    level: Float = if (active) 1f else 0f, burnt: Boolean = false, termLabels: Map<String, String> = emptyMap(),
) {
    val t = def.type
    val pic = PICS[t]
    val pimg = pic?.let { RealisticAssets.pic(it.key) }
    val pictured = pic != null && pimg != null
    when {
        pic != null && pimg != null -> drawPicture(t, pic, pimg, active, operated, level, burnt, spin, termLabels)
        // ---------------- sources: coloured bus bar ----------------
        def.category == Category.POWER -> {
            def.terminals.groupBy { it.name.substringBefore(':') }.forEach { (label, ts) ->
                val y = ts[0].dy
                bar(-160f, y, 160f, y, 0xFF455A64, 9f)
                bar(-160f, y, 160f, y, phaseColor(label), 7f)
                if (label == "PE") bar(-160f, y, 160f, y, 0xFFFFEB3B, 2.5f)
                shaded(-178f, y, 11f, 0xFFECEFF1, phaseColor(label))
            }
            return
        }
        // ---------------- complete devices: ONE housing ----------------
        t == "contactor" -> {
            body(-74f, -52f, 156f, 104f, 0xFF78909C, 0xFF455A64, 5f)
            body(-74f, -52f, 156f, 20f, 0xFF37474F, 0xFF263238, 5f)
            body(-74f, 32f, 156f, 20f, 0xFF37474F, 0xFF263238, 5f)
            box(-70f, -26f, 40f, 52f, 0xFF455A64)                    // coil head
            box(-66f, -20f, 32f, 14f, if (active) 0xFFA5D6A7 else 0xFFCFD8DC)
            box(-62f, 4f, 24f, 6f, 0xFFECEFF1)
            listOf(-15f, 5f, 25f).forEach { x ->                      // power poles
                box(x - 8f, -28f, 16f, 56f, 0xFF607D8B)
                box(x - 5f, -20f, 10f, 14f, 0xFF90A4AE)
            }
            box(-24f, 6f, 60f, 10f, if (operated) 0xFF00E676 else 0xFFCFD8DC)   // position flag
            contactBlock(50f, -28f, 28f, operated, false)           // auxiliary NO
            contactBlock(70f, -28f, 28f, !operated, true)           // auxiliary NC
        }
        t == "relay_unit" || t == "timer_unit" -> {
            body(-52f, -52f, 112f, 104f, 0xFFECEFF1, 0xFFB0BEC5, 5f)           // socket / base
            body(-46f, -44f, 100f, 70f, if (t == "relay_unit") 0xFF81D4FA else 0xFFB0BEC5, 0xFF4FC3F7, 6f)
            box(-40f, -34f, 28f, 22f, if (active) 0xFFA5D6A7 else 0xFFE0E0E0)
            disc(-26f, 6f, 6f, if (active) 0xFF43A047 else 0xFF9E9E9E)
            if (t == "timer_unit") { shaded(30f, -12f, 12f, 0xFF90A4AE, 0xFF37474F); bar(30f, -12f, 30f, -22f, 0xFFFFFFFF, 1.5f) }
            else { box(10f, -34f, 36f, 44f, 0xFFB3E5FC); bar(10f, -12f, 46f, -12f, 0xFF0288D1, 1.5f) }
            box(-20f, 30f, 60f, 16f, 0xFF455A64)
        }
        // ---------------- protection ----------------
        t == "fuse" -> fuseBody(0f, burnt)
        t == "fuse3" -> { body(-34f, -34f, 68f, 68f, 0xFFECEFF1, 0xFFB0BEC5); listOf(-20f, 0f, 20f).forEach { fuseBody(it, burnt) } }
        def.category == Category.PROTECTION && t != "thermal3" && t != "thermal_nc" -> {
            val xs = def.terminals.filter { it.dy < 0 }.map { it.dx }
            val dark = t == "mccb3"
            if (dark) body(xs.min() - 14f, -34f, xs.max() - xs.min() + 28f, 68f, 0xFF546E7A, 0xFF263238)
            for (x in xs) breakerModule(x, !operated, dark)
        }
        t == "thermal_unit" -> {
            body(-34f, -52f, 144f, 104f, 0xFF90A4AE, 0xFF546E7A, 5f)
            box(-28f, -46f, 56f, 14f, 0xFF37474F)
            shaded(-6f, 4f, 11f, 0xFF64B5F6, 0xFF1565C0)
            box(14f, -2f, 18f, 12f, if (operated) 0xFFE53935 else 0xFFFFA726)
            contactBlock(55f, -30f, 30f, !operated, true)
            contactBlock(80f, -30f, 30f, operated, false)
        }
        t == "thermal3" -> {
            body(-34f, -34f, 68f, 68f, 0xFF90A4AE, 0xFF546E7A)
            box(-28f, -28f, 56f, 14f, 0xFF37474F)
            shaded(-8f, 4f, 9f, 0xFF64B5F6, 0xFF1565C0)             // current dial
            box(10f, -2f, 18f, 12f, if (operated) 0xFFE53935 else 0xFFFFA726)   // trip / reset
            box(-28f, 20f, 56f, 8f, 0xFFB0BEC5)
        }
        t == "thermal_nc" || t.startsWith("contact_") && !t.startsWith("contact_co") -> {
            body(-12f, -34f, 24f, 68f, 0xFFECEFF1, 0xFFB0BEC5)
            val nc = t == "thermal_nc" || t.endsWith("_nc")
            val closed = if (nc) !operated else operated
            box(-7f, -8f, 14f, 16f, if (closed) 0xFF00E676 else 0xFFEEEEEE, 1f)
            if (t == "thermal_nc") shaded(0f, -22f, 5f, 0xFF64B5F6, 0xFF1565C0)
            if (t.contains("_ton_") || t.contains("_tof_")) bar(-6f, 22f, 6f, 22f, 0xFFFFA000, 2f)
        }
        t == "contact_co" -> { body(-30f, -34f, 60f, 68f, 0xFFECEFF1, 0xFFB0BEC5); box(-7f, -8f, 14f, 16f, if (operated) 0xFFFFA726 else 0xFFEEEEEE) }
        t == "contactor3" -> {
            body(-34f, -34f, 68f, 68f, 0xFF78909C, 0xFF455A64)
            body(-34f, -34f, 68f, 14f, 0xFF37474F, 0xFF263238)
            listOf(-20f, 0f, 20f).forEach { box(it - 7f, -14f, 14f, 30f, 0xFF607D8B) }
            box(-26f, 20f, 52f, 8f, if (operated) 0xFF00E676 else 0xFFCFD8DC)
        }
        // ---------------- control devices ----------------
        t == "pb_no" || t == "pb_nc" -> {
            body(-12f, -34f, 24f, 68f, 0xFF546E7A, 0xFF37474F)
            shaded(0f, 0f, 18f, 0xFFECEFF1, 0xFF90A4AE)                       // chrome bezel
            shaded(0f, 0f, if (operated) 11f else 14f, if (t == "pb_no") 0xFF00E676 else 0xFFEF5350, if (t == "pb_no") 0xFF1B5E20 else 0xFF7F0000)
        }
        t == "pb_dual" -> {
            body(-30f, -34f, 60f, 68f, 0xFF546E7A, 0xFF37474F)
            shaded(-9f, 0f, 11f, 0xFF00E676, 0xFF1B5E20); shaded(9f, 0f, 11f, 0xFFEF5350, 0xFF7F0000)
        }
        t == "estop" -> {
            body(-12f, -34f, 24f, 68f, 0xFF546E7A, 0xFF37474F)
            shaded(0f, 0f, 20f, 0xFFFFE082, 0xFFF9A825)                       // yellow collar
            shaded(0f, 0f, if (operated) 12f else 15f, 0xFFEF5350, 0xFF8E0000) // red mushroom
        }
        t == "selector" || t == "rotary" || t == "key_sw" -> {
            body(-12f, -34f, 24f, 68f, 0xFF546E7A, 0xFF37474F)
            shaded(0f, 0f, 17f, 0xFFECEFF1, 0xFF90A4AE)
            shaded(0f, 0f, 13f, 0xFF424242, 0xFF111111)
            val a = if (operated) 0.6 else -0.6
            bar(0f, 0f, (11 * sin(a)).toFloat(), (-11 * cos(a)).toFloat(), 0xFFFFFFFF, 2.5f)
            if (t == "key_sw") disc(0f, 0f, 4f, 0xFFB0BEC5)
        }
        t == "sel3_fr" || t == "sel3_2speed" -> {
            body(-34f, -34f, 68f, 68f, 0xFF546E7A, 0xFF37474F)
            shaded(0f, 0f, 20f, 0xFFECEFF1, 0xFF90A4AE)
            shaded(0f, 0f, 16f, 0xFF424242, 0xFF111111)
            val a = when (pos) { 1 -> -0.9; 2 -> 0.9; else -> 0.0 }
            bar(0f, 0f, (14 * sin(a)).toFloat(), (-14 * cos(a)).toFloat(), 0xFFFFFFFF, 3f)
        }
        t == "limit_no" -> {
            body(-14f, -34f, 28f, 68f, 0xFF78909C, 0xFF455A64)
            val ay = if (operated) 10f else 2f
            bar(-4f, 2f, -24f, ay, 0xFF37474F, 3.5f)
            shaded(-26f, ay, 6f, 0xFFFFB74D, 0xFFE65100)
        }
        t.startsWith("prox_") -> {
            body(-9f, -34f, 18f, 68f, 0xFFD4AF37, 0xFF8D6E10)
            body(-9f, -34f, 18f, 14f, 0xFF42A5F5, 0xFF1565C0)
            disc(0f, -8f, 3f, if (operated) 0xFF43A047 else 0xFF9E9E9E)
        }
        t.startsWith("press_") -> {
            body(-12f, -34f, 24f, 68f, 0xFF78909C, 0xFF455A64)
            shaded(-24f, 2f, 12f, 0xFFFAFAFA, 0xFFB0BEC5)
            val a = if (operated) 0.8 else -0.8
            bar(-24f, 2f, -24f + (9 * sin(a)).toFloat(), 2f - (9 * cos(a)).toFloat(), 0xFFD32F2F, 1.5f)
        }
        t.startsWith("float_") -> {
            body(-12f, -34f, 24f, 68f, 0xFF78909C, 0xFF455A64)
            val fy = if (operated) 6f else 18f
            bar(-4f, 2f, -28f, fy, 0xFF37474F, 3f)
            shaded(-30f, fy + 2f, 8f, 0xFFFFB74D, 0xFFE65100)
        }
        // ---------------- coils / relays / timers (coil modules) ----------------
        t == "coil" || t.startsWith("relay_") || t.startsWith("timer_") -> {
            val timer = t.startsWith("timer_")
            body(-32f, -22f, 64f, 44f, if (timer) 0xFFB0BEC5 else 0xFF90A4AE, if (timer) 0xFF78909C else 0xFF546E7A)
            box(-26f, -14f, 26f, 28f, if (active) 0xFFA5D6A7 else 0xFFE0E0E0)
            disc(14f, -8f, 4f, if (active) 0xFF43A047 else 0xFF9E9E9E)
            if (timer) shaded(18f, 8f, 7f, 0xFF90A4AE, 0xFF37474F)
        }
        // ---------------- indicators ----------------
        def.category == Category.INDICATORS && (t.startsWith("lamp")) -> {
            body(-8f, -34f, 16f, 68f, 0xFF546E7A, 0xFF37474F)
            shaded(0f, 0f, 18f, 0xFFECEFF1, 0xFF90A4AE)
            val base = Color(def.activeFillArgb ?: 0xFFFFEB3B)
            val lv = level.coerceIn(0f, 1.3f)
            if (burnt) {
                drawCircle(Color(0xFF3E2723), 14f, Offset.Zero)                      // burnt-out lens
                bar(-7f, -7f, 7f, 7f, 0xFF000000, 2f); bar(-7f, 7f, 7f, -7f, 0xFF000000, 2f)
            } else {
                if (lv > 0.05f) drawCircle(base.copy(alpha = (0.35f * lv).coerceAtMost(0.45f)), 18f + 12f * lv, Offset.Zero)
                drawCircle(base.copy(alpha = (0.2f + 0.8f * lv).coerceIn(0.2f, 1f)), 14f, Offset.Zero)   // dim ... bright
                drawCircle(Color.White.copy(alpha = 0.15f + 0.3f * lv.coerceAtMost(1f)), 5f, Offset(-4f, -4f))
            }
        }
        t == "buzzer" || t == "horn" -> {
            shaded(0f, 0f, 16f, 0xFF616161, 0xFF212121)
            disc(0f, 0f, 4f, if (active) 0xFFFF9800 else 0xFF000000)
        }
        t == "led" -> {
            shaded(0f, 0f, 12f, if (active) 0xFFFF8A80 else 0xFFEF9A9A, 0xFFC62828)
            bar(-12f, 8f, 12f, 8f, 0xFF8E0000, 1.5f)
        }
        // ---------------- motors: end view with fan cover ----------------
        (t == "motor1" || t == "motor3") && RealisticAssets.hasImages -> {
            // pictures: green = single-phase motor, blue = simple three-phase motor (other motors keep the drawn look)
            val img = (if (t == "motor1") RealisticAssets.motor1 else RealisticAssets.motor3)!!
            val h = 132
            val w = (h * img.width.toFloat() / img.height).toInt()
            drawImage(img, dstOffset = IntOffset(-w / 2, -52), dstSize = IntSize(w, h), filterQuality = FilterQuality.High)
            if (active) {                                  // moving fan blades over the fan cover
                val cy = -52f + h * 0.64f
                for (i in 0 until 10) {
                    val a = i * 2 * PI / 10 + spin * PI / 180.0
                    bar((10 * cos(a)).toFloat(), cy + (10 * sin(a)).toFloat(),
                        (27 * cos(a)).toFloat(), cy + (27 * sin(a)).toFloat(), 0x66FFFFFF, 3f)
                }
            }
        }
        def.category == Category.MOTORS -> {
            shaded(0f, 10f, 36f, 0xFF90A4AE, 0xFF455A64)
            shaded(0f, 10f, 27f, 0xFF607D8B, 0xFF37474F)
            for (i in 0 until 12) {
                val a = i * PI / 6 + spin * PI / 180.0
                bar((14 * cos(a)).toFloat(), 10f + (14 * sin(a)).toFloat(),
                    (26 * cos(a)).toFloat(), 10f + (26 * sin(a)).toFloat(), 0xFF212121, 3f)
            }
            disc(0f, 10f, 7f, 0xFFB0BEC5)
            body(-26f, -32f, 52f, 14f, 0xFF37474F, 0xFF263238)                  // terminal box
            def.terminals.filter { it.dy < -40f }.forEach { bar(it.dx, it.dy, it.dx, -32f, 0xFF8D6E63, 3f) }
            def.terminals.filter { it.dy > 60f }.forEach { bar(it.dx, it.dy, it.dx, 40f, 0xFF8D6E63, 3f) }
        }
        // ---------------- terminals ----------------
        t == "terminal" -> {
            body(-9f, -20f, 18f, 40f, 0xFFFFA726, 0xFFE65100)
            bar(-4f, -10f, 4f, -10f, 0xFF455A64, 1.4f); bar(-4f, 10f, 4f, 10f, 0xFF455A64, 1.4f)
        }
        t == "junction" -> disc(0f, 0f, 4f, 0xFF212121)
        t == "ground" -> {
            bar(0f, -20f, 0f, -4f, 0xFF7CB342, 3f)
            body(-14f, -4f, 28f, 8f, 0xFF7CB342, 0xFF558B2F)
            bar(-6f, -4f, -2f, 4f, 0xFFFFEB3B, 3f); bar(4f, -4f, 8f, 4f, 0xFFFFEB3B, 3f)
        }
        else -> {
            body(-def.halfW + 4f, -def.halfH + 4f, 2 * def.halfW - 8f, 2 * def.halfH - 8f, 0xFFECEFF1, 0xFFB0BEC5)
            drawOps(def.symbol, Color(0xFF263238))
        }
    }
    if (t != "junction" && t != "ground" && !pictured) screws(def, (t == "motor1" || t == "motor3") && RealisticAssets.hasImages)
}
