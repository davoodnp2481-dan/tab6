package com.industrial.simulator.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import com.industrial.simulator.components.CircleOp
import com.industrial.simulator.components.DrawOp
import com.industrial.simulator.components.LineOp
import com.industrial.simulator.components.RectOp

/** Draws data-driven symbol primitives (component-local coordinates). Shared by canvas and palette. */
fun DrawScope.drawOps(ops: List<DrawOp>, col: Color, strokeScale: Float = 1f) {
    val st = Stroke(2f * strokeScale, cap = StrokeCap.Round)
    val dash = PathEffect.dashPathEffect(floatArrayOf(4f * strokeScale, 3f * strokeScale))
    for (op in ops) when (op) {
        is LineOp -> drawLine(col, Offset(op.x1, op.y1), Offset(op.x2, op.y2), op.w * strokeScale,
            StrokeCap.Round, if (op.dash) dash else null)
        is RectOp -> drawRect(col, Offset(op.x, op.y), Size(op.w, op.h), style = if (op.filled) Fill else st)
        is CircleOp -> drawCircle(col, op.r, Offset(op.cx, op.cy), style = if (op.filled) Fill else st)
    }
}
