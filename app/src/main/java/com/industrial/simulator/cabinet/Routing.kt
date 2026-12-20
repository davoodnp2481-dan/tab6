package com.industrial.simulator.cabinet

import kotlin.math.hypot

data class P(val x: Float, val y: Float)

private fun Item.start() = if (vertical) P(x + w / 2f, y.toFloat()) else P(x.toFloat(), y + h / 2f)
private fun Item.end() = if (vertical) P(x + w / 2f, (y + h).toFloat()) else P((x + w).toFloat(), y + h / 2f)

/**
 * Wire path from device [a] to [b]: a short lead leaving each device at right angles to its rail (never
 * crossing another rail), then duct centre lines only. [fa], [fb] place the terminal along the device.
 */
fun Cabinet.route(a: Int, at: String, b: Int, bt: String, relaxed: Boolean = false): List<P>? {
    val ducts = items.filter { it.kind == Kind.DUCT }
    val on = ducts.map { mutableListOf(it.start(), it.end()) }
    fun enter(id: Int, name: String): Pair<List<P>, P>? {
        val d = item(id) ?: return null
        val pin = point(id, name) ?: return null
        // A2 / 14 of a contactor carrying a bimetal, and the lower terminals of its auxiliary block, step out beside the
        // contactor first, so the wire stays visible next to the bimetal instead of vanishing under it
        val host = if (d.kind == Kind.AUX) item(d.host) else d
        val lower = pin.y > d.y + d.h / 2f
        val thermal = host != null && items.any { it.kind == Kind.THERMAL && it.host == host.id }
        val beside = !d.vertical && !d.flipped && host != null && host.kind == Kind.CONTACTOR && !host.vertical &&
            ((d.kind == Kind.CONTACTOR && name in listOf("A2", "14") && thermal) || (d.kind == Kind.AUX && lower && thermal))
        val sideX = if (!beside) null else if (pin.x < host!!.x + host.w / 2f) host.x - 4f else host.x + host.w + 4f
        // just under the terminal row of the block (above the contactor's lower power screws); the outer screw takes the
        // upper lane so wires of neighbouring screws never cross
        val lane: Float? = null
        // the upper screws of an auxiliary block pass through the black gaps between L1/L2 and L2/L3 of the contactor,
        // so the power screws stay free
        val upperAux = d.kind == Kind.AUX && !d.vertical && !d.flipped && host?.kind == Kind.CONTACTOR && !lower && name in listOf("13", "21", "33", "41")
        // the lower screws use the gaps between the lower power screws too: straight down to the duct when there is no
        // bimetal, otherwise down to the joint of contactor and bimetal, then out to the side
        val lowerAux = d.kind == Kind.AUX && !d.vertical && !d.flipped && host?.kind == Kind.CONTACTOR && lower && name in listOf("14", "22", "34", "42")
        val leftGap = name == "13" || name == "21" || name == "14" || name == "22"
        val gapX = if (!upperAux && !lowerAux) null else host!!.x + host.w * (if (leftGap) 0.36f else 0.64f) + (if (name == "13" || name == "33" || name == "14" || name == "34") -1.6f else 1.6f)
        val outer = name == "14" || name == "42"   // these take the upper lane, so neighbouring wires never cross
        val gapLane = if (gapX == null) null else if (lowerAux) pin.y + 4.5f + 2.2f * (if (outer) 0 else 1) else pin.y - 5f - 1.5f * (if (name == "13" || name == "33") 0 else 1)
        val jointY = if (lowerAux && sideX != null) host!!.y + host.h - 4f + 2.5f * (if (outer) 0 else 1) else null
        val t = (if (jointY != null) sideX else gapX) ?: sideX ?: if (d.vertical) pin.y else pin.x
        val mid = if (d.vertical) pin.x else pin.y
        var best: Triple<Int, P, P>? = null
        var dist = Float.MAX_VALUE
        ducts.forEachIndexed { i, u ->
            if (u.vertical != d.vertical) return@forEachIndexed
            // upper screws always leave through the duct above, lower screws through the duct below
            if (!relaxed && d.kind.terminals.isNotEmpty() && d.kind != Kind.NBAR && d.kind != Kind.EBAR && (u.start().y < pin.y) != (pin.y < d.y + d.h / 2f)) return@forEachIndexed
            val s = u.start()
            val e = u.end()
            if (if (d.vertical) t !in s.y..e.y else t !in s.x..e.x) return@forEachIndexed
            val line = if (d.vertical) s.x else s.y
            val edge = mid
            val lo = minOf(line, edge)
            val hi = maxOf(line, edge)
            val blocked = items.any { o ->
                o.kind == Kind.RAIL && o.id != d.rail && o.id != item(d.host)?.rail &&
                    if (d.vertical) t > o.y && t < o.y + o.h && lo < o.x + o.w && hi > o.x
                    else t > o.x && t < o.x + o.w && lo < o.y + o.h && hi > o.y
            }
            val l = kotlin.math.abs(line - mid)
            if (!blocked && l < dist) {
                dist = l
                best = if (d.vertical) Triple(i, P(edge, t), P(line, t)) else Triple(i, P(t, edge), P(t, line))
            }
        }
        val (i, from, q) = best ?: return null
        on[i].add(q)
        val lead = if (jointY != null) listOf(pin, P(pin.x, gapLane!!), P(gapX!!, gapLane), P(gapX, jointY), P(sideX!!, jointY))
            else if (gapX != null) listOf(pin, P(pin.x, gapLane!!), P(gapX, gapLane))
            else if (sideX == null) listOf(pin)
            else listOfNotNull(pin, lane?.let { P(pin.x, it) }, P(sideX, lane ?: pin.y))
        return lead to q
    }
    val (ca, qa) = enter(a, at) ?: return null
    val (cb, qb) = enter(b, bt) ?: return null
    // ducts of the same direction joined end to end
    ducts.forEachIndexed { i, m ->
        ducts.forEachIndexed { j, n ->
            if (i != j && m.vertical == n.vertical && m.near(n, 5) && m.start().let { s -> if (m.vertical) s.x == n.start().x else s.y == n.start().y }) {
                on[i].add(n.start())
                on[j].add(n.start())
            }
        }
    }
    // junctions between horizontal and vertical ducts that touch each other
    ducts.forEachIndexed { i, h ->
        ducts.forEachIndexed { j, v ->
            if (!h.vertical && v.vertical && h.near(v, 5)) {
                val p = P(v.x + v.w / 2f, h.y + h.h / 2f)
                on[i].add(p)
                on[j].add(p)
            }
        }
    }
    val edges = HashMap<P, MutableList<P>>()
    on.forEach { pts ->
        pts.sortedWith(compareBy({ it.x }, { it.y })).zipWithNext().forEach { (m, n) ->
            edges.getOrPut(m) { mutableListOf() }.add(n)
            edges.getOrPut(n) { mutableListOf() }.add(m)
        }
    }
    // Dijkstra
    val cost = hashMapOf(qa to 0f)
    val from = HashMap<P, P>()
    val done = HashSet<P>()
    while (true) {
        val u = cost.keys.filter { it !in done }.minByOrNull { cost.getValue(it) } ?: return null
        if (u == qb) break
        done.add(u)
        edges[u]?.forEach { v ->
            val c = cost.getValue(u) + hypot(v.x - u.x, v.y - u.y)
            if (c < (cost[v] ?: Float.MAX_VALUE)) { cost[v] = c; from[v] = u }
        }
    }
    val path = generateSequence(qb) { from[it] }.toList().reversed()
    return ca + path + cb.reversed()
}


private data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    fun inside(x: Float, y: Float) = x > l && x < r && y > t && y < b
}

/**
 * Open workbench wiring without ducts: a wire leaves its screw straight, then runs in level and plumb lines.
 * It never passes over or under another part and never crosses a rail except through the visible gap between
 * two neighbouring parts of that rail. Returns null when no such path exists.
 */
fun Cabinet.benchRoute(w: Link): List<P>? {
    val ia = item(w.a) ?: return null
    val ib = item(w.b) ?: return null
    val pa = point(w.a, w.at) ?: return null
    val pb = point(w.b, w.bt) ?: return null
    fun base(i: Item) = if (i.kind.isAccessory) item(i.host) ?: i else i
    fun group(i: Item): Box {
        val m = items.filter { it.id == i.id || it.host == i.id }
        return Box(m.minOf { it.x }.toFloat(), m.minOf { it.y }.toFloat(), m.maxOf { it.x + it.w }.toFloat(), m.maxOf { it.y + it.h }.toFloat())
    }
    val parts = items.filter { it.kind != Kind.RAIL && it.kind != Kind.DUCT && it.kind != Kind.PROBE && !it.kind.isAccessory }
    val obstacles = parts.map { group(it).let { g -> Box(g.l - 1.5f, g.t - 1.5f, g.r + 1.5f, g.b + 1.5f) } }
    val rails = items.filter { it.kind == Kind.RAIL }
    // visible gaps between neighbouring parts of one rail
    val gaps = rails.associate { r ->
        val on = parts.filter { it.rail == r.id }.sortedBy { it.x }
        r.id to on.zipWithNext().mapNotNull { (m, n) -> if (n.x - (m.x + m.w) in 3..24) (m.x + m.w + 0.5f) to (n.x - 0.5f) else null }
    }
    fun dirOf(i: Item, p: P) = when (i.kind) {
        Kind.BULB -> if (p.x < i.x + i.w / 2f) 3 else 1
        Kind.VOUT -> 1
        Kind.VIN, Kind.VLOCK -> 3
        else -> if (p.y < i.y + i.h / 2f) 0 else 2
    }
    val clear = 6f
    fun exit(i: Item, p: P): Pair<P, Int> {
        val g = group(base(i)); val d = dirOf(i, p)
        return when (d) {
            0 -> P(p.x, g.t - clear) to d
            2 -> P(p.x, g.b + clear) to d
            3 -> P(g.l - clear, p.y) to d
            else -> P(g.r + clear, p.y) to d
        }
    }
    val (ea, da) = exit(ia, pa)
    val (eb, _) = exit(ib, pb)
    fun blocked(x: Float, y: Float): Boolean {
        if (obstacles.any { it.inside(x, y) }) return true
        return rails.any { r -> x > r.x && x < r.x + r.w && y > r.y && y < r.y + r.h && gaps[r.id].orEmpty().none { x >= it.first && x <= it.second } }
    }
    val all = parts + rails
    val minX = minOf(all.minOf { it.x }.toFloat(), pa.x, pb.x) - 60f
    val maxX = maxOf(all.maxOf { it.x + it.w }.toFloat(), pa.x, pb.x) + 60f
    val minY = minOf(all.minOf { it.y }.toFloat(), pa.y, pb.y) - 60f
    val maxY = maxOf(all.maxOf { it.y + it.h }.toFloat(), pa.y, pb.y) + 60f
    val xs = sortedSetOf<Float>(); val ys = sortedSetOf<Float>()
    var gx = minX; while (gx <= maxX) { xs.add(gx); gx += 8f }
    var gy = minY; while (gy <= maxY) { ys.add(gy); gy += 8f }
    listOf(pa.x, pb.x, ea.x, eb.x).forEach { xs.add(it) }
    listOf(ea.y, eb.y).forEach { ys.add(it) }
    obstacles.forEach { xs.add(it.l - 2f); xs.add(it.r + 2f); ys.add(it.t - 2f); ys.add(it.b + 2f) }
    gaps.values.flatten().forEach { xs.add((it.first + it.second) / 2f) }
    val X = xs.toFloatArray(); val Y = ys.toFloatArray()
    val nx = X.size; val ny = Y.size
    val ok = BooleanArray(nx * ny) { !blocked(X[it % nx], Y[it / nx]) }
    val sx = X.indexOfFirst { it == ea.x }; val sy = Y.indexOfFirst { it == ea.y }
    val tx = X.indexOfFirst { it == eb.x }; val ty = Y.indexOfFirst { it == eb.y }
    if (sx < 0 || sy < 0 || tx < 0 || ty < 0 || !ok[sy * nx + sx] || !ok[ty * nx + tx]) return null
    val dxs = intArrayOf(0, 1, 0, -1); val dys = intArrayOf(-1, 0, 1, 0)
    fun id(ix: Int, iy: Int, d: Int) = (iy * nx + ix) * 4 + d
    val dist = FloatArray(nx * ny * 4) { Float.MAX_VALUE }
    val prev = IntArray(nx * ny * 4) { -1 }
    val queue = java.util.PriorityQueue<Pair<Float, Int>>(compareBy { it.first })
    // the wire has just left the screw in direction da; the first step may go any way except back
    for (d in 0..3) if (d != (da + 2) % 4) { val k = id(sx, sy, d); dist[k] = if (d == da) 0f else 12f; queue.add(dist[k] to k) }
    var goal = -1
    while (queue.isNotEmpty()) {
        val (c, k) = queue.poll()
        if (c > dist[k]) continue
        val d = k % 4; val cell = k / 4; val ix = cell % nx; val iy = cell / nx
        if (ix == tx && iy == ty) { goal = k; break }
        for (nd in 0..3) {
            if (nd == (d + 2) % 4) continue
            val jx = ix + dxs[nd]; val jy = iy + dys[nd]
            if (jx !in 0 until nx || jy !in 0 until ny || !ok[jy * nx + jx]) continue
            val mx = (X[ix] + X[jx]) / 2f; val my = (Y[iy] + Y[jy]) / 2f
            if (blocked(mx, my)) continue
            val len = Math.abs(X[jx] - X[ix]) + Math.abs(Y[jy] - Y[iy])
            val nc = c + len + (if (nd != d) 12f else 0f)
            val nk = id(jx, jy, nd)
            if (nc < dist[nk]) { dist[nk] = nc; prev[nk] = k; queue.add(nc to nk) }
        }
    }
    if (goal < 0) return null
    val nodes = generateSequence(goal) { prev[it].takeIf { p -> p >= 0 } }.toList().reversed()
        .map { P(X[(it / 4) % nx], Y[(it / 4) / nx]) }
    return listOf(pa) + nodes + pb
}

/** Drops repeated points and the middle of straight runs. */
private fun simplify(path: List<P>): List<P> {
    val out = mutableListOf<P>()
    for (p in path) {
        if (out.lastOrNull() == p) continue
        if (out.size > 1) {
            val m = out[out.size - 2]
            val n = out.last()
            if ((m.x == n.x && n.x == p.x) || (m.y == n.y && n.y == p.y)) out.removeAt(out.size - 1)
        }
        out.add(p)
    }
    return out
}

/** All wires, laid side by side (touching) inside the ducts they share. Null = no duct route. */
fun Cabinet.layout(): List<List<P>?> {
    // wires between two panels leave through a gland, run outside, and enter through the other gland
    var relaxed = false
    fun path(w: Link): List<P>? {
        val pa = panelOf((point(w.a, w.at) ?: return null).x)
        val pb = panelOf((point(w.b, w.bt) ?: return null).x)
        if (pa == pb) return route(w.a, w.at, w.b, w.bt, relaxed)
        fun gland(p: Int) = items.firstOrNull { it.kind == Kind.GLAND && panelOf(it.x.toFloat()) == p && it.y > 0 }
        val ga = gland(pa) ?: return null
        val gb = gland(pb) ?: return null
        val first = route(w.a, w.at, ga.id, "link") ?: return null
        val last = route(gb.id, "link", w.b, w.bt) ?: return null
        val low = height + 90f
        return first + P(first.last().x, low) + P(last.first().x, low) + last
    }
    // neutral and earth bars are wired directly when no duct leads there
    fun direct(w: Link): List<P>? {
        if (listOf(w.a, w.b).none { item(it)?.kind == Kind.NBAR || item(it)?.kind == Kind.EBAR }) return null
        val a = point(w.a, w.at) ?: return null
        val b = point(w.b, w.bt) ?: return null
        if (panelOf(a.x) != panelOf(b.x)) return null
        val mid = (a.y + b.y) / 2
        return listOf(a, P(a.x, mid), P(b.x, mid), b)
    }
    // terminals of two parts stacked close together are joined without going through a duct
    fun stacked(w: Link): List<P>? {
        val a = item(w.a) ?: return null
        val b = item(w.b) ?: return null
        val up = if (a.y < b.y) a else b
        val down = if (up == a) b else a
        if (a.id == b.id || down.y - (up.y + up.h) !in 0..30 || a.x >= b.x + b.w || b.x >= a.x + a.w) return null
        val pu = point(up.id, if (up == a) w.at else w.bt) ?: return null
        val pd = point(down.id, if (up == a) w.bt else w.at) ?: return null
        if (pu.y < up.y + up.h / 2f || pd.y > down.y + down.h / 2f) return null
        val mid = (up.y + up.h + down.y) / 2f
        val line = listOf(pu, P(pu.x, mid), P(pd.x, mid), pd)
        return if (up == a) line else line.reversed()
    }
    // bench wiring: leave each screw straight, run in level and plumb lines
    fun open(w: Link): List<P>? {
        val a = point(w.a, w.at) ?: return null
        val b = point(w.b, w.bt) ?: return null
        fun out(id: Int, p: P) = item(id)!!.let { if (p.y < it.y + it.h / 2f) -1 else 1 }
        val da = out(w.a, a)
        val db = out(w.b, b)
        val ya = a.y + da * 25
        val yb = b.y + db * 25
        if (da == db) {
            val y = if (da < 0) minOf(ya, yb) else maxOf(ya, yb)
            return listOf(a, P(a.x, y), P(b.x, y), b)
        }
        val x = (a.x + b.x) / 2
        return listOf(a, P(a.x, ya), P(x, ya), P(x, yb), P(b.x, yb), b)
    }
    // wires of door parts run together along the middle of the door and enter one duct
    fun door(w: Link): List<P>? {
        val a = item(w.a) ?: return null
        val b = item(w.b) ?: return null
        if (bench || (!a.kind.isDoor && !b.kind.isDoor) || items.any { it.kind == Kind.DUCT && onDoor(it.x + it.w / 2f) }) return null
        val pa = point(w.a, w.at) ?: return null
        val pb = point(w.b, w.bt) ?: return null
        val trunk = height / 2f
        if (a.kind.isDoor && b.kind.isDoor) return listOf(pa, P(pa.x, trunk), P(pb.x, trunk), pb)
        val onDoor = if (a.kind.isDoor) pa else pb
        val panel = panelOf((if (a.kind.isDoor) pb else pa).x)
        val duct = items.filter { it.kind == Kind.DUCT && !it.vertical && panelOf(it.x + it.w / 2f) == panel }
            .minByOrNull { kotlin.math.abs(it.y + it.h / 2f - trunk) } ?: return null
        val entry = Item(-1, Kind.GLAND, duct.x + duct.w - 45, duct.y + duct.h / 2 - Kind.GLAND.h / 2)
        val inside = copy(items = items + entry)
        val rest = (if (a.kind.isDoor) inside.route(-1, "link", w.b, w.bt) else inside.route(-1, "link", w.a, w.at)) ?: return null
        val x = rest.first().x
        val line = listOf(onDoor, P(onDoor.x, trunk), P(x, trunk)) + rest
        return if (a.kind.isDoor) line else line.reversed()
    }
    val ducted = bench && items.any { it.kind == Kind.DUCT }
    val paths = allWires().map { w ->
        (door(w) ?: stacked(w) ?: if (bench) ((if (ducted) (path(w) ?: run { relaxed = true; path(w).also { relaxed = false } }) else null) ?: benchRoute(w) ?: open(w)) else path(w) ?: direct(w))?.let { simplify(it) }
    }
    fun key(m: P, n: P) = if (m.y == n.y) true to m.y else false to m.x
    val lanes = HashMap<Pair<Boolean, Float>, MutableList<Int>>()
    paths.forEachIndexed { i, p ->
        p?.zipWithNext()?.drop(1)?.dropLast(1)?.forEach { (m, n) ->
            val users = lanes.getOrPut(key(m, n)) { mutableListOf() }
            if (i !in users) users.add(i)
        }
    }
    return paths.mapIndexed { i, p ->
        if (p == null || p.size < 4) return@mapIndexed p
        val segments = p.zipWithNext().mapIndexed { s, (m, n) ->
            val k = key(m, n)
            val users = lanes[k]
            val shift = if (s == 0 || s == p.size - 2 || users == null) 0f
                else (users.indexOf(i) - (users.size - 1) / 2f) * minOf(2.4f, 22f / maxOf(1, users.size - 1))
            k.first to k.second + shift
        }
        val corners = segments.zipWithNext().map { (m, n) -> if (m.first) P(n.second, m.second) else P(m.second, n.second) }
        listOf(p.first()) + corners + p.last()
    }
}
