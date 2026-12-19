package com.industrial.simulator.cabinet.teacher

data class CheckSnap(val title: String, val passed: Boolean)

/**
 * Watches the student by comparing consecutive snapshots of the cabinet and of the simulation, and turns every
 * meaningful difference into a standard [TeacherEvent]. It only reads snapshots, so it cannot slow the editor
 * or change the circuit; the controller runs it off the UI thread.
 */
class TeacherObserver(private val clock: () -> Long = System::currentTimeMillis, private val profileFor: (String?) -> LessonProfile? = { null }) {
    private var prev: CircuitSnapshot? = null
    private var satisfied = emptySet<ExpectedLink>()
    private val open = HashMap<String, String>()          // wire key -> diagnosis id of a mistake not yet fixed
    private val mistakeCounts = HashMap<String, Int>()
    private val lastMoved = HashMap<Int, Long>()
    private val heldOnPress = HashSet<Int>()
    private val dropped = HashSet<Int>()
    private val held = HashSet<Int>()
    private var startedPressed = false
    var lastActivity = clock(); private set
    private var lastIdleAt = 0L

    val context: DiagContext get() = DiagContext(dropped.toSet(), held.toSet(), startedPressed)

    fun reset() { prev = null; satisfied = emptySet(); open.clear(); heldOnPress.clear(); dropped.clear(); held.clear(); startedPressed = false; lastActivity = clock() }

    private fun ev(t: EventType, now: Long, p: PartSnap? = null, term: String? = null, related: Int? = null, prevS: String? = null, cur: String? = null,
                   sev: Severity = Severity.INFO, meta: Map<String, String> = emptyMap(), d: Diagnosis? = null) =
        TeacherEvent(t, now, p?.id, p?.kind, term, related, prevS, cur, sev, meta, d)

    fun onSnapshot(cur: CircuitSnapshot): List<TeacherEvent> {
        val old = prev
        prev = cur
        val now = clock()
        if (old == null) { satisfied = profileFor(cur.lessonId)?.doneLinks(cur).orEmpty(); return emptyList() }
        val out = ArrayList<TeacherEvent>()
        diffParts(old, cur, now, out)
        diffWires(old, cur, now, out)
        diffSim(old, cur, now, out)
        if (out.any { it.eventType in ACTIVITY }) lastActivity = now
        return out
    }

    private fun diffParts(o: CircuitSnapshot, c: CircuitSnapshot, now: Long, out: MutableList<TeacherEvent>) {
        val before = o.parts.associateBy { it.id }
        val profile = profileFor(c.lessonId)
        for (p in c.parts) {
            val b = before[p.id]
            if (b == null) {
                val wrong = profile != null && profile.requiredKinds.isNotEmpty() && p.kind !in profile.requiredKinds && p.kind !in LessonProfile.NEUTRAL
                if (wrong) {
                    val n = bump("part:${p.kind}")
                    out += ev(EventType.WRONG_PART, now, p, sev = Severity.NOTICE, meta = mapOf("count" to "$n", "lesson" to (c.lessonId ?: "")))
                } else out += ev(EventType.PART_ADDED, now, p)
            } else {
                if (b.x != p.x || b.y != p.y) {
                    if (now - (lastMoved[p.id] ?: 0L) > 700) { out += ev(EventType.PART_MOVED, now, p); }
                    lastMoved[p.id] = now
                }
                if (b.vertical != p.vertical || b.flipped != p.flipped) out += ev(EventType.PART_ROTATED, now, p)
                if (b.dead && !p.dead) out += ev(EventType.MISTAKE_FIXED, now, p, meta = mapOf("what" to "part", "topic" to KnowledgeBase.topicOfPart(p.kind)))
            }
        }
        for (b in o.parts) if (c.parts.none { it.id == b.id }) out += ev(EventType.PART_REMOVED, now, b)
    }

    private fun diffWires(o: CircuitSnapshot, c: CircuitSnapshot, now: Long, out: MutableList<TeacherEvent>) {
        val oldKeys = o.wires.associateBy { it.key }
        val newKeys = c.wires.associateBy { it.key }
        val added = c.wires.filter { it.key !in oldKeys && !it.auto }
        val removed = o.wires.filter { it.key !in newKeys && !it.auto }
        val profile = profileFor(c.lessonId)
        val oldShorts = TeacherDiagnostic.shorts(o).map { it.id }.toSet()
        val shorts = TeacherDiagnostic.shorts(c).filter { it.id !in oldShorts }
        val doneNow = profile?.doneLinks(c).orEmpty()

        for (w in removed) {
            val pa = o.part(w.a)
            val fixed = open.remove(w.key)
            out += ev(EventType.WIRE_REMOVED, now, pa, w.at, w.b, meta = mapOf("wire" to w.key))
            if (fixed != null) out += ev(EventType.MISTAKE_FIXED, now, pa, w.at, w.b, meta = mapOf("what" to "wire", "topic" to (fixed.substringBefore(':'))))
        }
        for (w in added) {
            val pa = c.part(w.a)
            val base = ev(EventType.WIRE_ADDED, now, pa, w.at, w.b, meta = mapOf("wire" to w.key))
            out += base
            val bad = TeacherDiagnostic.bypassOf(c, w) ?: TeacherDiagnostic.suspicious(c, w)
            when {
                shorts.isNotEmpty() && out.none { it.eventType == EventType.WIRE_SHORT } -> {
                    val d = shorts.first(); open[w.key] = "short_circuit:${d.id}"
                    out += ev(EventType.WIRE_SHORT, now, pa, w.at, w.b, sev = Severity.CRITICAL, meta = mapOf("wire" to w.key, "count" to "${bump(d.id)}"), d = d)
                }
                bad != null -> {
                    open[w.key] = "${bad.topic}:${bad.id}"
                    out += ev(EventType.WIRE_SUSPECT, now, pa, w.at, w.b, sev = bad.severity, meta = mapOf("wire" to w.key, "count" to "${bump(bad.id)}"), d = bad)
                }
                profile != null && profile.stepsOf(c, w).isNotEmpty() && (doneNow - satisfied).isNotEmpty() -> {
                    val step = (doneNow - satisfied).first()
                    out += ev(EventType.WIRE_CORRECT, now, pa, w.at, w.b, meta = mapOf("wire" to w.key, "topic" to step.topic))
                }
                profile != null && profile.strict -> mismatch(c, w, profile)?.let { d ->
                    open[w.key] = "${d.topic}:${d.id}"
                    out += ev(EventType.WIRE_SUSPECT, now, pa, w.at, w.b, sev = Severity.NOTICE, meta = mapOf("wire" to w.key, "count" to "${bump(d.id)}"), d = d)
                }
            }
        }
        if (added.isNotEmpty() && removed.isNotEmpty()) out += ev(EventType.WIRE_REROUTED, now, c.part(added.first().a), added.first().at, added.first().b)
        // a broken (cut) wire that was replaced counts as a fix too
        for (w in c.wires) { val b = oldKeys[w.key]; if (b != null && b.broken && !w.broken) out += ev(EventType.MISTAKE_FIXED, now, c.part(w.a), w.at, w.b, meta = mapOf("what" to "wire", "topic" to "troubleshooting")) }
        satisfied = doneNow
    }

    /** Low-confidence note: the wire disagrees with the lesson's usual step for one of its terminals. */
    private fun mismatch(c: CircuitSnapshot, w: WireSnap, profile: LessonProfile): Diagnosis? {
        val n = c.nets()
        for ((id, t, oid, ot) in listOf(listOf(w.a, w.at, w.b, w.bt), listOf(w.b, w.bt, w.a, w.at)).map { Q(it[0] as Int, it[1] as String, it[2] as Int, it[3] as String) }) {
            val p = c.part(id) ?: continue; val q = c.part(oid) ?: continue
            if (p.kind in LessonProfile.NEUTRAL || q.kind in LessonProfile.NEUTRAL) continue
            val partners = profile.partnersOf(c, id, t)
            if (partners.isEmpty()) continue
            if (partners.any { (pid, pt) -> if (pt == "*") true else n.same(oid, ot, pid, pt) }) continue
            val (pid, pt) = partners.first()
            return Diagnosis("mismatch:${w.key}", "اتصال غیرمعمول", "ترمینال $t ${p.title}", id, p.title, t,
                "این سیم با روش معمول این درس فرق دارد و ممکن است درست نباشد.",
                listOf("در این درس ترمینال $t ${p.title} معمولاً به ${c.title(pid)} ${if (pt == "*") "" else pt} وصل می‌شود، نه ${q.title} $ot"), 0.4f,
                "مسیر فاز را از ابتدا دوباره دنبال کن.", "ترتیب قرار گرفتن قطعات در مسیر فرمان مهم است.", "ابتدا این قسمت را بررسی کن: ترمینال $t ${p.title} به کجا باید برسد؟",
                Severity.NOTICE, DiagClass.MISTAKE, KnowledgeBase.topicOfPart(p.kind), listOf(HighlightTarget.Terminal(id, t)))
        }
        return null
    }
    private data class Q(val a: Int, val b: String, val c: Int, val d: String)

    private fun diffSim(o: CircuitSnapshot, c: CircuitSnapshot, now: Long, out: MutableList<TeacherEvent>) {
        val a = o.sim; val b = c.sim
        val wasRunning = a?.running == true; val isRunning = b?.running == true
        if (!wasRunning && isRunning) { heldOnPress.clear(); dropped.clear(); held.clear(); startedPressed = false; out += ev(EventType.SIM_STARTED, now) }
        if (wasRunning && !isRunning) { out += ev(EventType.SIM_STOPPED, now); heldOnPress.clear(); return }
        if (b == null || !isRunning) return
        val ap = a?.pressed.orEmpty()
        for (k in b.pressed - ap) {
            val part = c.part(k.takeWhile { it.isDigit() }.toIntOrNull())
            if (part != null && part.kind in listOf("START", "BSS", "BSTART")) startedPressed = true
            out += ev(EventType.BUTTON_PRESSED, now, part, meta = mapOf("button" to k))
        }
        for (k in b.latched - a?.latched.orEmpty()) {
            val part = c.part(k.takeWhile { it.isDigit() }.toIntOrNull()) ?: continue
            val kind = part.kind
            out += ev(if (kind == "THERMAL") EventType.PROTECTION_TRIPPED else EventType.SWITCH_CHANGED, now, part, prevS = "on", cur = "off",
                sev = if (kind == "THERMAL") Severity.WARNING else Severity.INFO)
        }
        for (k in a?.latched.orEmpty() - b.latched) c.part(k.takeWhile { it.isDigit() }.toIntOrNull())?.let { out += ev(EventType.SWITCH_CHANGED, now, it, prevS = "off", cur = "on") }
        for (k in c.partsOf("CONTACTOR")) {
            val was = a?.coilsOn.orEmpty().contains("${k.id}c"); val on = b.coilsOn.contains("${k.id}c")
            if (!was && on) { if (b.pressed.isNotEmpty()) heldOnPress += k.id; out += ev(EventType.COIL_PULLED, now, k, cur = "on") }
            if (was && !on) {
                val after = b.pressed.isEmpty() && k.id in heldOnPress
                if (after) { dropped += k.id; held -= k.id }
                out += ev(EventType.COIL_DROPPED, now, k, prevS = "on", cur = "off", meta = mapOf("afterRelease" to after.toString()))
            }
            if (on && b.pressed.isEmpty() && k.id in heldOnPress) { held += k.id; dropped -= k.id }
        }
        for (m in c.partsOf("MOTOR")) {
            val was = a?.active.orEmpty().contains("${m.id}"); val on = b.active.contains("${m.id}")
            if (!was && on) out += ev(EventType.MOTOR_RUNNING, now, m, cur = "on")
            if (was && !on) out += ev(EventType.MOTOR_STOPPED, now, m, cur = "off")
        }
        val oldF = a?.faults.orEmpty().map { it.message }.toSet()
        for (f in b.faults.filter { it.message !in oldF }) {
            val d = TeacherDiagnostic.engineFaults(c.copy(sim = b.copy(faults = listOf(f)))).first()
            out += ev(EventType.SIM_FAULT, now, sev = if (f.fatal) Severity.CRITICAL else Severity.WARNING, meta = mapOf("fatal" to f.fatal.toString()), d = d)
        }
        for (x in b.burnt - a?.burnt.orEmpty()) out += ev(EventType.SIM_FAULT, now, sev = Severity.CRITICAL, meta = mapOf("fatal" to "true", "burnt" to x),
            d = TeacherDiagnostic.protection(c.copy(sim = b.copy(burnt = setOf(x), latched = emptySet()))).first())
    }

    private var lastSelected: Int? = null
    private var lastTerminal: Pair<Int, String>? = null

    /** The student selected a part (or cleared the selection). Repeated reports of the same selection (recomposition) are ignored. */
    fun onSelect(partId: Int?): TeacherEvent? {
        if (partId == lastSelected) return null
        val before = lastSelected; lastSelected = partId
        val p = prev?.part(partId) ?: return null
        lastActivity = clock()
        return ev(EventType.PART_SELECTED, lastActivity, p, prevS = prev?.part(before)?.kind, cur = p.kind,
            meta = mapOf("title" to p.title, "topic" to KnowledgeBase.topicOfPart(p.kind)))
    }

    /** The student picked the first terminal of a wire (null = cancelled). */
    fun onTerminal(partId: Int?, terminal: String?): TeacherEvent? {
        val now = if (partId != null && terminal != null) partId to terminal else null
        if (now == lastTerminal) return null
        lastTerminal = now
        if (now == null) return null
        val p = prev?.part(partId) ?: return null
        lastActivity = clock()
        return ev(EventType.TERMINAL_SELECTED, lastActivity, p, term = terminal, meta = mapOf("title" to p.title))
    }

    fun onProbe(partId: Int?, terminal: String?, hot: Boolean): TeacherEvent {
        lastActivity = clock()
        return TeacherEvent(EventType.PROBE_USED, lastActivity, partId, prev?.part(partId)?.kind, terminal, currentState = if (hot) "hot" else "dead")
    }

    fun onAssessment(checks: List<CheckSnap>, hintsUsed: Int, lessonId: String?): TeacherEvent {
        val now = clock(); lastActivity = now
        val failed = checks.filter { !it.passed }
        return if (failed.isEmpty()) TeacherEvent(EventType.CIRCUIT_COMPLETED, now, severity = Severity.INFO, metadata = mapOf("unaided" to (hintsUsed == 0).toString(), "lesson" to (lessonId ?: "free")))
        else TeacherEvent(EventType.ATTEMPT_FAILED, now, severity = Severity.NOTICE, metadata = mapOf("failed" to failed.joinToString("|") { it.title }, "topic" to topicOfCheck(failed.first().title), "lesson" to (lessonId ?: "free")))
    }

    fun idle(rulesIdleAfter: Long, rulesRepeat: Long): TeacherEvent? {
        val now = clock()
        if (now - lastActivity < rulesIdleAfter || now - lastIdleAt < rulesRepeat) return null
        lastIdleAt = now
        return TeacherEvent(EventType.IDLE, now, metadata = mapOf("seconds" to "${(now - lastActivity) / 1000}"))
    }

    fun touch() { lastActivity = clock() }
    private fun bump(k: String): Int { val n = (mistakeCounts[k] ?: 0) + 1; mistakeCounts[k] = n; return n }

    companion object {
        val ACTIVITY = setOf(EventType.PART_ADDED, EventType.PART_REMOVED, EventType.PART_MOVED, EventType.PART_ROTATED, EventType.WRONG_PART, EventType.WIRE_ADDED,
            EventType.WIRE_REMOVED, EventType.PROBE_USED, EventType.BUTTON_PRESSED, EventType.SWITCH_CHANGED, EventType.PART_SELECTED, EventType.HELP_REQUESTED)

        fun topicOfCheck(title: String) = when {
            title.contains("خودنگهدار") || title.contains("وصل می‌ماند") || title.contains("رها کردن") -> "self_hold"
            title.contains("بی‌متال") -> "thermal"
            title.contains("اینترلاک") || title.contains("همزمان") || title.contains("دومی وصل نمی‌شود") -> "interlock"
            title.contains("ایستگاه") -> "stations"
            title.contains("استپ") -> "start_stop"
            title.contains("اتصال کوتاه") -> "short_circuit"
            title.contains("ایمنی") || title.contains("قطع کلید") -> "protection_circuits"
            title.contains("جانمایی") -> "mounting"
            title.contains("داکت") -> "wiring_method"
            title.contains("استارت") || title.contains("کنتاکتور") -> "contactor"
            else -> "troubleshooting"
        }
    }
}
