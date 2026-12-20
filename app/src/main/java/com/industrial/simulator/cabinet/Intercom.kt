package com.industrial.simulator.cabinet

/**
 * Video door phone: one outdoor panel (two call buttons), two indoor panels, a 12 V AC power supply and an electric lock.
 * Whether it works is judged from the wiring the user made: terminals joined by wires form "nets".
 */
class IntercomNets(private val cab: Cabinet) {
    private val parent = HashMap<String, String>()
    private fun key(id: Int, t: String) = "$id:$t"
    private fun find(x: String): String {
        var r = x
        while (true) { val p = parent[r] ?: break; if (p == r) break; r = p }
        var c = x
        while (c != r) { val n = parent[c] ?: r; parent[c] = r; c = n }
        return r
    }
    private fun union(a: String, b: String) { val ra = find(a); val rb = find(b); if (ra != rb) parent[ra] = rb }

    init {
        for (l in cab.allWires()) {
            if (l.broken || cab.item(l.a)?.dead == true || cab.item(l.b)?.dead == true) continue
            union(key(l.a, l.at), key(l.b, l.bt))
        }
        // terminal blocks and bars pass the wire straight through
        for (i in cab.items) when (i.kind) {
            Kind.TERMINAL -> union(key(i.id, "a"), key(i.id, "b"))
            Kind.NBAR, Kind.EBAR -> { val n = cab.names(i); for (t in n.drop(1)) union(key(i.id, n.first()), key(i.id, t)) }
            else -> {}
        }
    }

    fun net(id: Int, t: String) = find(key(id, t))
}

/**
 * What the wiring between one indoor panel and one outdoor panel really carries. Each function depends only on its own wires
 * (plus the shared ground GND-3): a cut video wire does not stop the bell, a cut lock wire only affects the lock.
 */
data class IntercomLink(val unit: Int, val outdoor: Int, val line: Int, val video: Boolean, val audio: Boolean, val open: Boolean)

class IntercomPlan(val cab: Cabinet, coilsOn: Set<String>) {
    private val nets = IntercomNets(cab)
    private fun distinct(vararg n: String) = n.toSet().size == n.size

    /** Outdoor panels whose 12 and 0 terminals are wired to the two outputs of a working power supply. */
    val outdoorPowered: Set<Int>
    /** Indoor panels (mains-powered) wired to an outdoor panel: shared video/audio lines and one bell line each. */
    val links: List<IntercomLink>
    /** Electric lock id -> outdoor panel that feeds it. */
    val locks: Map<Int, Int>

    init {
        val supplies = cab.items.filter { it.kind == Kind.VPSU && "${it.id}" in coilsOn }
        val outdoors = cab.items.filter { it.kind == Kind.VOUT }
        outdoorPowered = outdoors.filter { o ->
            val a = nets.net(o.id, "12"); val b = nets.net(o.id, "0")
            distinct(a, b) && supplies.any { p ->
                val v1 = nets.net(p.id, "V1"); val v2 = nets.net(p.id, "V2")
                distinct(v1, v2) && setOf(a, b) == setOf(v1, v2)
            }
        }.map { it.id }.toSet()
        val out = ArrayList<IntercomLink>()
        for (o in outdoors.filter { it.id in outdoorPowered }) {
            val n1 = nets.net(o.id, "1"); val n2 = nets.net(o.id, "2"); val n3 = nets.net(o.id, "3"); val n4 = nets.net(o.id, "4")
            val b1 = nets.net(o.id, "B1"); val b2 = nets.net(o.id, "B2")
            for (u in cab.items.filter { it.kind == Kind.VIN && "${it.id}" in coilsOn }) {
                // bell line: rings (and wakes) the indoor panel of the pressed button
                val bell = nets.net(u.id, "BELL")
                val line = if (!distinct(b1, b2)) 0 else when (bell) { b1 -> 1; b2 -> 2; else -> 0 }
                val gnd = nets.net(u.id, "GND") == n3
                val video = gnd && distinct(n1, n3) && nets.net(u.id, "VIDEO") == n1   // picture: VIDEO-1 and ground
                val audio = gnd && distinct(n4, n3) && nets.net(u.id, "AUD") == n4     // voice: AUD-4 and ground
                val open = gnd && distinct(n2, n3) && nets.net(u.id, "PIN2") == n2     // door-open command: PIN2-2 and ground
                if (line != 0 || video || audio || open) out += IntercomLink(u.id, o.id, line, video, audio, open)
            }
        }
        links = out
        val lk = HashMap<Int, Int>()
        for (k in cab.items.filter { it.kind == Kind.VLOCK }) for (o in outdoors.filter { it.id in outdoorPowered }) {
            val a = nets.net(k.id, "L1"); val b = nets.net(k.id, "L2")
            val c = nets.net(o.id, "L1"); val d = nets.net(o.id, "L2")
            if (distinct(a, b) && distinct(c, d) && setOf(a, b) == setOf(c, d)) lk[k.id] = o.id
        }
        locks = lk
    }
}

/** What is happening right now: which indoor screens are on, which are ringing, which locks are open. */
class IntercomRuntime {
    val awakeUntil = HashMap<Int, Long>()
    val ringUntil = HashMap<Int, Long>()
    val lockOpenUntil = HashMap<Int, Long>()
    /** Indoor panel -> outdoor panel that is calling it. */
    val caller = HashMap<Int, Int>()
    /** Outdoor panels whose lens is covered by the user's hand. */
    val covered = HashSet<Int>()
    private val closing = HashSet<Int>()

    fun reset() { awakeUntil.clear(); ringUntil.clear(); lockOpenUntil.clear(); caller.clear(); covered.clear(); closing.clear() }
    fun awake(id: Int, now: Long) = (awakeUntil[id] ?: 0L) > now
    fun ringing(id: Int, now: Long) = (ringUntil[id] ?: 0L) > now
    fun open(id: Int, now: Long) = (lockOpenUntil[id] ?: 0L) > now
    fun toggleCover(outdoor: Int): Boolean { if (!covered.remove(outdoor)) covered.add(outdoor); return outdoor in covered }

    /** Outdoor button [line] pressed on panel [outdoor]. Returns the sound to play. */
    fun callPressed(plan: IntercomPlan, outdoor: Int, line: Int, now: Long): CabSfx {
        if (outdoor !in plan.outdoorPowered) return CabSfx.BUTTON
        val units = plan.links.filter { it.outdoor == outdoor && it.line == line }
        if (units.isEmpty()) return CabSfx.BUTTON
        for (u in units) { awakeUntil[u.unit] = now + 25000; ringUntil[u.unit] = now + 2400; caller[u.unit] = outdoor }
        return CabSfx.CHIME
    }

    /** OPEN pressed on indoor panel [unit]: needs its screen on, the open-command wires, and a lock wired to the same outdoor panel. */
    fun openPressed(plan: IntercomPlan, unit: Int, now: Long): CabSfx? {
        if (!awake(unit, now)) return null
        val link = plan.links.firstOrNull { it.unit == unit && it.open && it.outdoor == caller[unit] } ?: return null
        val ks = plan.locks.filter { it.value == link.outdoor }.keys
        if (ks.isEmpty()) return null
        for (k in ks) { lockOpenUntil[k] = now + 4500; closing += k }
        return CabSfx.LOCK_OPEN
    }

    /** True once for each lock that has just snapped shut again. */
    fun lockClosed(now: Long): Boolean {
        val done = closing.filter { !open(it, now) }
        closing.removeAll(done.toSet())
        return done.isNotEmpty()
    }
}

/** Puts the whole video door phone set on the bench: outdoor panel, supply, lock and two indoor panels. */
fun Cabinet.addIntercom(panel: Int): Cabinet {
    val left = panel * step
    var id = (items.maxOfOrNull { it.id } ?: 0)
    val layout = listOf(Kind.VOUT to (20 to 0), Kind.VPSU to (150 to 0), Kind.VLOCK to (250 to 0), Kind.VIN to (20 to 140), Kind.VIN to (165 to 140))
    val others = items.filter { it.kind != Kind.RAIL && it.kind != Kind.DUCT }
    var dy = 20
    while (dy <= height - 260) {
        val test = layout.map { (k, p) -> Item(0, k, left + p.first, dy + p.second) }
        if (test.none { t -> others.any { t.near(it, 6) } }) break
        dy += 10
    }
    if (dy > height - 260) dy = 20
    val add = layout.map { (k, p) -> Item(++id, k, left + p.first, dy + p.second) }
    return copy(items = items + add)
}
