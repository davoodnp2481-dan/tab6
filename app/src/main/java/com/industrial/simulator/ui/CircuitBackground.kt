package com.industrial.simulator.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Start-screen background: deep blue gradient with soft glows and glowing circuit traces in two corners. */
@Composable
fun CircuitBackground(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0A2459), Color(0xFF071B47), Color(0xFF040E26))))
        val c1 = Offset(w * 0.5f, h * 0.2f)
        drawCircle(Brush.radialGradient(listOf(Color(0x4D2AA0FF), Color.Transparent), c1, w * 0.95f), w * 0.95f, c1)
        val c2 = Offset(w * 0.9f, h * 0.95f)
        drawCircle(Brush.radialGradient(listOf(Color(0x402AA0FF), Color.Transparent), c2, w * 0.7f), w * 0.7f, c2)

        val u = w
        val traces = listOf(
            listOf(Offset(0f, .10f * u), Offset(.14f * u, .10f * u), Offset(.24f * u, .20f * u), Offset(.24f * u, .36f * u)),
            listOf(Offset(0f, .17f * u), Offset(.07f * u, .17f * u), Offset(.15f * u, .25f * u), Offset(.15f * u, .31f * u)),
            listOf(Offset(0f, .03f * u), Offset(.20f * u, .03f * u), Offset(.30f * u, .13f * u)),
            listOf(Offset(.30f * u, 0f), Offset(.30f * u, .06f * u), Offset(.38f * u, .14f * u)),
        )
        for (flip in listOf(false, true)) for (pts in traces) {
            trace(pts.map { if (flip) Offset(w - it.x, h - it.y) else it })
        }
    }
}

private fun DrawScope.trace(pts: List<Offset>) {
    val path = Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
    }
    drawPath(path, Color(0x2230B8FF), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, Color(0xCC3CC4FF), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    val e = pts.last()
    drawCircle(Color(0x3330B8FF), 7.dp.toPx(), e)
    drawCircle(Color(0xFF8FE3FF), 2.6.dp.toPx(), e)
}
