package com.industrial.simulator.editor

import com.industrial.simulator.model.Pt
import kotlin.math.abs

/**
 * Orthogonal (90°) auto-router. Tries a set of candidate H/V paths between
 * the two terminal stubs and picks the cheapest one that avoids components.
 */
data class Seg(val a: Pt, val b: Pt)

object RoutingEngine {

    fun route(
        p1: Pt, d1: Dir, p2: Pt, d2: Dir, obstacles: List<Box>,
        others: List<Seg> = emptyList(), stub1: Float = 20f, stub2: Float = 20f,
    ): List<Pt> {
        val a = Pt(p1.x + d1.dx * stub1, p1.y + d1.dy * stub1)
        val b = Pt(p2.x + d2.dx * stub2, p2.y + d2.dy * stub2)
        val mx = (a.x + b.x) / 2; val my = (a.y + b.y) / 2

        val cands = ArrayList<List<Pt>>()
        cands += listOf(a, Pt(a.x, b.y), b)
        cands += listOf(a, Pt(b.x, a.y), b)
        val lanes = listOf(-100f, -80f, -60f, -40f, -20f, 20f, 40f, 60f, 80f, 100f)
        val xs = listOf(mx) + lanes.flatMap { listOf(a.x + it, b.x + it) } + listOf(minOf(a.x, b.x) - 60, maxOf(a.x, b.x) + 60)
        val ys = listOf(my) + lanes.flatMap { listOf(a.y + it, b.y + it) } + listOf(minOf(a.y, b.y) - 60, maxOf(a.y, b.y) + 60)
        for (x in xs) cands += listOf(a, Pt(x, a.y), Pt(x, b.y), b)
        for (y in ys) cands += listOf(a, Pt(a.x, y), Pt(b.x, y), b)

        var best: List<Pt> = listOf(p1, a, b, p2)
        var bestCost = Float.MAX_VALUE
        for (c in cands) {
            val pts = listOf(p1) + c + listOf(p2)
            val cost = cost(pts, d1, d2, obstacles, others)
            if (cost < bestCost) { bestCost = cost; best = pts }
        }
        return simplify(best)
    }

    private fun cost(pts: List<Pt>, d1: Dir, d2: Dir, obs: List<Box>, others: List<Seg>): Float {
        var len = 0f; var bends = 0; var hits = 0; var overlaps = 0; var crossings = 0
        var prevDx = 0; var prevDy = 0
        for (i in 0 until pts.size - 1) {
            val s = pts[i]; val e = pts[i + 1]
            len += abs(e.x - s.x) + abs(e.y - s.y)
            val dx = Integer.signum((e.x - s.x).toInt()); val dy = Integer.signum((e.y - s.y).toInt())
            if (i > 0 && (dx != prevDx || dy != prevDy) && (dx != 0 || dy != 0)) bends++
            if (dx != 0 || dy != 0) { prevDx = dx; prevDy = dy }
            // Middle segments must not cross any component body.
            if (i in 1..(pts.size - 3)) {
                val sb = Box(minOf(s.x, e.x), minOf(s.y, e.y), maxOf(s.x, e.x), maxOf(s.y, e.y))
                    .let { Box(it.l - 0.5f, it.t - 0.5f, it.r + 0.5f, it.b + 0.5f) }
                if (obs.any { it.inflate(2f).overlaps(sb) }) hits++
                // Never run along another wire: two wires must not look like a single wire.
                if (others.any { overlap(s, e, it.a, it.b) }) overlaps++
                crossings += others.count { crosses(s, e, it.a, it.b) }
            }
        }
        var penalty = 0f
        if (pts.size >= 4) {
            val a = pts[1]; val n = pts[2]
            if ((n.x - a.x) * d1.dx + (n.y - a.y) * d1.dy < 0) penalty += 300f
            val pb = pts[pts.size - 3]; val b = pts[pts.size - 2]
            if ((b.x - pb.x) * d2.dx + (b.y - pb.y) * d2.dy > 0) penalty += 300f
        }
        return len + bends * 8f + hits * 1000f + overlaps * 400f + crossings * 25f + penalty
    }

    /** True when a horizontal and a vertical segment cross each other (parallel wires then stay parallel). */
    private fun crosses(a: Pt, b: Pt, c: Pt, d: Pt): Boolean {
        val ah = abs(a.y - b.y) < 0.5f
        val ch = abs(c.y - d.y) < 0.5f
        if (ah == ch) return false
        val (h1, h2, v1, v2) = if (ah) listOf(a, b, c, d) else listOf(c, d, a, b)
        return v1.x > minOf(h1.x, h2.x) + 0.5f && v1.x < maxOf(h1.x, h2.x) - 0.5f &&
            h1.y > minOf(v1.y, v2.y) + 0.5f && h1.y < maxOf(v1.y, v2.y) - 0.5f
    }

    /** True when two axis-aligned segments lie on the same line and share a stretch. */
    private fun overlap(a: Pt, b: Pt, c: Pt, d: Pt): Boolean {
        val ah = abs(a.y - b.y) < 0.5f
        val ch = abs(c.y - d.y) < 0.5f
        return when {
            ah && ch -> abs(a.y - c.y) < 1.5f &&
                minOf(maxOf(a.x, b.x), maxOf(c.x, d.x)) - maxOf(minOf(a.x, b.x), minOf(c.x, d.x)) > 1f
            !ah && !ch -> abs(a.x - c.x) < 1.5f &&
                minOf(maxOf(a.y, b.y), maxOf(c.y, d.y)) - maxOf(minOf(a.y, b.y), minOf(c.y, d.y)) > 1f
            else -> false
        }
    }

    private fun simplify(pts: List<Pt>): List<Pt> {
        val dedup = ArrayList<Pt>()
        for (p in pts) if (dedup.isEmpty() || abs(dedup.last().x - p.x) > 0.01f || abs(dedup.last().y - p.y) > 0.01f) dedup += p
        if (dedup.size < 3) return dedup
        val out = arrayListOf(dedup.first())
        for (i in 1 until dedup.size - 1) {
            val a = out.last(); val b = dedup[i]; val c = dedup[i + 1]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) > 0.01f) out += b
        }
        out += dedup.last()
        return out
    }
}
