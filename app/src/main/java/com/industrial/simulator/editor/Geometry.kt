package com.industrial.simulator.editor

import com.industrial.simulator.components.ComponentDefinition
import com.industrial.simulator.components.ComponentRegistry
import com.industrial.simulator.components.TerminalDef
import com.industrial.simulator.model.Component
import com.industrial.simulator.model.Project
import com.industrial.simulator.model.Pt
import kotlin.math.abs
import kotlin.math.roundToInt

data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    fun inflate(d: Float) = Box(l - d, t - d, r + d, b + d)
    fun overlaps(o: Box) = l < o.r && r > o.l && t < o.b && b > o.t
}

data class Dir(val dx: Int, val dy: Int)

object Geometry {
    /** Rotate by a multiple of 90° (clockwise on screen, y down). */
    fun rotate(dx: Float, dy: Float, deg: Int): Pt = when (((deg % 360) + 360) % 360) {
        90 -> Pt(-dy, dx)
        180 -> Pt(-dx, -dy)
        270 -> Pt(dy, -dx)
        else -> Pt(dx, dy)
    }

    fun terminalWorld(c: Component, t: TerminalDef): Pt {
        val r = rotate(t.dx * c.scale, t.dy * c.scale, c.rotation)
        return Pt(c.x + r.x, c.y + r.y)
    }

    /** Direction in which a wire leaves the terminal (away from the body). */
    fun exitDir(c: Component, def: ComponentDefinition, t: TerminalDef): Dir {
        if (t.dirX != 0 || t.dirY != 0) {
            val f = rotate(t.dirX.toFloat(), t.dirY.toFloat(), c.rotation)
            return Dir(f.x.roundToInt(), f.y.roundToInt())
        }
        val local = if (abs(t.dx / def.halfW) > abs(t.dy / def.halfH))
            Pt(if (t.dx >= 0) 1f else -1f, 0f) else Pt(0f, if (t.dy >= 0) 1f else -1f)
        val r = rotate(local.x, local.y, c.rotation)
        return Dir(r.x.roundToInt(), r.y.roundToInt())
    }

    /** A terminal that is just a point (junction): its wires leave straight toward the other end. */
    fun isPoint(t: TerminalDef) = t.dx == 0f && t.dy == 0f && t.dirX == 0 && t.dirY == 0

    fun toward(a: Pt, b: Pt): Dir {
        val dx = b.x - a.x; val dy = b.y - a.y
        return if (abs(dy) >= abs(dx)) Dir(0, if (dy >= 0) 1 else -1) else Dir(if (dx >= 0) 1 else -1, 0)
    }

    fun bounds(c: Component): Box {
        val def = ComponentRegistry.get(c.type)
        var hw = (def?.halfW ?: 20f) * c.scale
        var hh = (def?.halfH ?: 20f) * c.scale
        if (((c.rotation % 180) + 180) % 180 == 90) { val t = hw; hw = hh; hh = t }
        return Box(c.x - hw, c.y - hh, c.x + hw, c.y + hh)
    }

    fun distToSegment(p: Pt, a: Pt, b: Pt): Float {
        val dx = b.x - a.x; val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        val cx = a.x + t * dx; val cy = a.y + t * dy
        return kotlin.math.hypot(p.x - cx, p.y - cy)
    }
}

object Wiring {
    /** Route of every wire (by id), recomputed whenever components or wires change. */
    fun routes(project: Project): Map<String, List<Pt>> {
        val comps = project.components.associateBy { it.id }
        // Source buses are never obstacles: wires may cross them.
        val boxes = project.components.filter { ComponentRegistry.get(it.type)?.bus != true }.map { Geometry.bounds(it) }
        val out = HashMap<String, List<Pt>>()
        val taken = ArrayList<Seg>()
        for (w in project.wires) {
            val ca = comps[w.start.componentId] ?: continue
            val cb = comps[w.end.componentId] ?: continue
            val da = ComponentRegistry.get(ca.type) ?: continue
            val db = ComponentRegistry.get(cb.type) ?: continue
            val ta = da.terminal(w.start.terminal) ?: continue
            val tb = db.terminal(w.end.terminal) ?: continue
            val p1 = Geometry.terminalWorld(ca, ta)
            val p2 = Geometry.terminalWorld(cb, tb)
            val route = if (w.points.isNotEmpty()) listOf(p1) + w.points + listOf(p2)
            else {
                val pa = Geometry.isPoint(ta); val pb = Geometry.isPoint(tb)
                val d1 = if (pa) Geometry.toward(p1, p2) else Geometry.exitDir(ca, da, ta)
                val d2 = if (pb) Geometry.toward(p2, p1) else Geometry.exitDir(cb, db, tb)
                // parts that are close together: the two stubs shrink so the wire becomes a straight (or one-step) line
                val gap = (p2.x - p1.x) * d1.dx + (p2.y - p1.y) * d1.dy
                val facing = d1.dx == -d2.dx && d1.dy == -d2.dy
                val s = if (facing && gap > 0f) minOf(20f, gap / 2f) else 20f
                RoutingEngine.route(p1, d1, p2, d2, boxes, taken, if (pa) 0f else s, if (pb) 0f else s)
            }
            out[w.id] = route
            for (i in 0 until route.size - 1) taken += Seg(route[i], route[i + 1])
        }
        return out
    }
}
