package com.industrial.simulator.cabinet

import com.industrial.simulator.cabinet.teacher.HighlightTarget
import com.industrial.simulator.simulation.SimResult
import com.industrial.simulator.simulation.SimulationEngine

enum class Lesson(val title: String, val problem: String, val goal: String, val steps: String) {
    JOG("۱. کنترل لحظه‌ای کنتاکتور", "دستگاه فقط تا وقتی دست روی شستی است باید کار کند.",
        "شناخت بوبین A1-A2 و کنتاکت باز شستی",
        "فاز کابل به ۱ مینیاتوری\n۲ مینیاتوری به ۱۳ شستی‌های استارت\n۱۴ شستی‌های استارت به A1\nA2 به شینهٔ نول"),
    HOLD("۲. راه‌اندازی دائم (خودنگهدار)", "موتور باید با یک بار فشردن استارت روشن بماند و با استپ خاموش شود.",
        "کنتاکت خودنگهدار 13-14 و شستی استپ",
        "فاز کابل به ۱ مینیاتوری\n۲ مینیاتوری به ۱۱ شستی‌های استپ\n۱۲ شستی‌های استپ به ۱۳ شستی‌های استارت\n۱۴ شستی‌های استارت به A1\nکنتاکت 13-14 کنتاکتور موازی استارت\nA2 به شینهٔ نول"),
    THERMAL("۳. خودنگهدار با حفاظت بی‌متال", "هنگام اضافه‌بار، کنتاکتور باید قطع شود.",
        "کاربرد کنتاکت بسته 95-96",
        "مانند مدار خودنگهدار، ولی کنتاکت 95-96 بی‌متال را سری با استپ قرار دهید."),
    STATIONS("۴. فرمان از دو ایستگاه", "دستگاه باید از دو محل روشن و خاموش شود.",
        "استپ‌ها سری و استارت‌ها موازی",
        "ایستگاه اول ستون اول و ایستگاه دوم ستون دوم جعبه‌ها است (استپ ۱۱-۱۲ و ۲۱-۲۲، استارت ۱۳-۱۴ و ۲۳-۲۴).\nدو استپ را پشت سر هم (سری) ببندید.\nدو استارت و کنتاکت 13-14 را موازی کنید."),
    INTERLOCK("۵. اینترلاک دو کنتاکتور (فرمان چپ‌گرد و راست‌گرد)", "دو کنتاکتور هرگز نباید همزمان وصل شوند.",
        "کنتاکت بستهٔ 21-22 کنتاکت کمکی",
        "استپ مشترک (۱۱-۱۲)، سپس برای هر کنتاکتور یک مدار خودنگهدار.\nدر مسیر بوبین هر کنتاکتور، 21-22 کنتاکتور دیگر را سری کنید.\nستون اول استارت (۱۳-۱۴) برای کنتاکتور چپ و ستون دوم (۲۳-۲۴) برای کنتاکتور راست است.");

    val parts get() = start().items.filter { it.kind != Kind.RAIL && it.kind != Kind.DUCT }.groupBy { it.kind.title }
        .map { "${it.key} × ${it.value.size}" }.joinToString("، ")

    /** The prepared work bench: everything mounted, nothing wired. */
    fun start(): Cabinet {
        val items = mutableListOf<Item>()
        fun put(kind: Kind, x: Int, y: Int, length: Int = kind.w, rail: Int? = null, host: Int? = null, vertical: Boolean = false, cable: Int = 0): Int {
            items += Item(items.size + 1, kind, x, y, length, vertical, rail, host = host, cable = cable)
            return items.size
        }
        val top = put(Kind.RAIL, 50, 100, 340)
        val low = put(Kind.RAIL, 50, 300, 190)
        put(Kind.MCB1, 60, 75, rail = top)
        val count = if (this == INTERLOCK) 2 else 1
        repeat(count) { n ->
            val x = 60 + 90 * n
            val k = put(Kind.CONTACTOR, x, 277, rail = low)
            if (this == THERMAL) put(Kind.THERMAL, x + 1, 341, host = k)
            if (this == INTERLOCK) put(Kind.AUX, x + 10, 300, host = k)
        }
        // push-button boxes on the bench: the stop box and the start box (one column per station)
        if (this != JOG) put(Kind.BSTOP, 430, 80)
        put(Kind.BSTART, 580, 80)
        put(Kind.NBAR, 100, 430)
        put(Kind.GLAND, 320, 440, cable = 1)
        return Cabinet(width = 1000, height = 480, bench = true, items = items)
    }
}

data class Check(val title: String, val passed: Boolean)

/** Tests the student's wiring by operating the buttons in the simulation engine. */
fun Cabinet.assess(lesson: Lesson): List<Check> {
    val project = toProject()
    fun ids(kind: Kind) = items.filter { it.kind == kind }.sortedBy { it.id }.map { "${it.id}" }
    val k = ids(Kind.CONTACTOR)
    // a push-button column is a key: "g<col>" = start contacts (NO), "s<col>" = stop contacts (NC)
    val s = ids(Kind.BSTART).firstOrNull()?.let { listOf("${it}g0", "${it}g1") }.orEmpty()
    val p = ids(Kind.BSTOP).firstOrNull()?.let { listOf("${it}s0", "${it}s1") }.orEmpty()
    var last: SimResult? = null
    var burnt = emptySet<String>()
    var shorted = false
    var both = false
    fun run(pressed: Set<String> = emptySet(), latched: Set<String> = emptySet()): List<Boolean> {
        repeat(3) {
            val r = SimulationEngine.step(project, pressed, latched, emptyMap(), burnt, last, 0.1f)
            burnt = r.burnt
            if (r.faults.any { it.fatal }) shorted = true
            last = r
        }
        val on = k.map { "${it}c" in last!!.coilsOn }
        if (on.count { it } > 1) both = true
        return on
    }
    fun reset() { last = null }
    if (k.isEmpty() || s.isEmpty() || (lesson != Lesson.JOG && p.isEmpty())) return listOf(Check("قطعات اصلی درس در تابلو باشند", false))

    val checks = mutableListOf<Check>()
    fun check(title: String, ok: Boolean) { checks += Check(title, ok) }
    check("در حالت عادی کنتاکتور قطع است", run().none { it })
    check("با فشردن استارت کنتاکتور وصل می‌شود", run(setOf(s[0]))[0])
    val after = run()[0]
    if (lesson == Lesson.JOG) check("با رها کردن استارت قطع می‌شود", !after)
    else {
        check("پس از رها کردن استارت وصل می‌ماند", after)
        val stopped = !run(setOf(p[0]))[0]
        check("استپ مدار را قطع می‌کند", after && stopped && !run()[0])
    }
    when (lesson) {
        Lesson.THERMAL -> {
            reset()
            run(setOf(s[0]))
            val held = run()[0]
            val relay = ids(Kind.THERMAL).toSet()
            check("تریپ بی‌متال کنتاکتور را قطع می‌کند", held && !run(latched = relay)[0])
        }
        Lesson.STATIONS -> {
            reset()
            val second = s.size > 1 && run(setOf(s[1]))[0] && run()[0]
            check("استارت ایستگاه دوم کار می‌کند", second)
            check("استپ ایستگاه دوم قطع می‌کند", second && p.size > 1 && !run(setOf(p[1]))[0] && !run()[0])
        }
        Lesson.INTERLOCK -> {
            reset()
            run(setOf(s[0])); run()
            val blocked = run(setOf(s[1])).let { it.size > 1 && it[0] && !it[1] }
            check("وقتی کنتاکتور اول وصل است دومی وصل نمی‌شود", blocked && !run()[1])
            run(setOf(p[0])); run()
            check("استارت دوم کنتاکتور دوم را وصل می‌کند", run(setOf(s[1])).getOrElse(1) { false } && run().getOrElse(1) { false })
            run(setOf(s[0]))
            check("دو کنتاکتور هرگز همزمان وصل نشدند", blocked && !both)
        }
        else -> {}
    }
    reset()
    val breaker = ids(Kind.MCB1).toSet() + ids(Kind.MCB3)
    val live = run(setOf(s[0]))[0]
    reset()
    check("ایمنی: با قطع کلید، مدار فرمان بی‌برق می‌شود", live && !run(setOf(s[0]), breaker)[0])
    check("ایمنی: اتصال کوتاه وجود ندارد", wires.isNotEmpty() && !shorted && burnt.isEmpty())
    check("جانمایی بدون تداخل و داخل محفظه", conflicts().isEmpty() && outside().isEmpty())
    check("همهٔ سیم‌ها مسیر داکت دارند", wires.isNotEmpty() && layout().all { it != null })
    return checks
}

/** Hides one random fault: an open wire or a dead part. Different every time; only faults the engine proves are used. */
fun Cabinet.injectFault(lesson: Lesson): Cabinet? {
    if (assess(lesson).any { !it.passed }) return null
    val parts = wires.flatMap { listOf(it.a, it.b) }.toSet()
    val faults = wires.indices.map { n -> copy(wires = wires.mapIndexed { i, l -> if (i == n) l.copy(broken = true) else l }) } +
        items.filter { it.id in parts && it.kind in listOf(Kind.CONTACTOR, Kind.BSTART, Kind.BSTOP, Kind.MCB1, Kind.MCB3, Kind.THERMAL, Kind.AUX) }
            .map { p -> copy(items = items.map { if (it.id == p.id) it.copy(dead = true) else it }) }
    return faults.shuffled().firstOrNull { it.assess(lesson).any { c -> !c.passed } }
}

/** Offline tutor in plain spoken Persian. It only speaks about a fault the engine can prove. */
fun Cabinet.hint(lesson: Lesson, level: Int): String {
    val dead = items.firstOrNull { it.dead }
    val bad = wires.firstOrNull { it.broken }
    if (dead == null && bad == null) return "الان خطای پنهانی توی مدار نیست."
    val symptom = assess(lesson).firstOrNull { !it.passed }?.title ?: "رفتار مدار"
    fun end(id: Int, n: String) = "${item(id)?.kind?.title} روی ترمینال $n"
    return when (level) {
        1 -> "ببین، مدار یه مشکلی داره. این مورد برقرار نیست: $symptom.\nپیشنهاد می‌کنم شبیه‌سازی رو روشن کنی و نگاه کنی برق از کابل تا کجا میاد. هرجا نور زرد تموم شد، همون‌جا رو دقیق‌تر بررسی کن."
        2 -> if (dead != null) "به نظر میاد مشکل از خود ${dead.kind.title} باشه. سیم‌هاش سالمن، ولی قطعه درست کار نمی‌کنه. یه بار دقیق‌تر امتحانش کن."
             else "مشکل نزدیک ${end(bad!!.a, bad.at)} هست. سیم‌هایی که به اونجا وصلن رو یکی‌یکی بررسی کن."
        else -> if (dead != null) "قطعهٔ معیوب ${dead.kind.title} هست. اون رو انتخاب کن، ویرایش رو بزن و تعویض قطعه رو انتخاب کن. بعد دوباره مدار رو امتحان کن."
             else "سیم بین ${end(bad!!.a, bad.at)} و ${end(bad.b, bad.bt)} قطع شده. روی همون سیم بزن، تعویض سیم رو انتخاب کن و دوباره مدار رو امتحان کن."
    }
}

/** Competency report built only from what the engine and layout checks measured. */
fun competencyReport(lesson: Lesson, checks: List<Check>, hint: Int, wrong: Int): String {
    fun layout(c: Check) = c.title.startsWith("جانمایی") || c.title.startsWith("همهٔ سیم")
    val groups = listOf(
        "منطق و عملکرد مدار" to checks.filter { !layout(it) && !it.title.startsWith("ایمنی") },
        "ایمنی" to checks.filter { it.title.startsWith("ایمنی") },
        "جانمایی و سیم‌کشی" to checks.filter { layout(it) },
    )
    val competent = checks.isNotEmpty() && checks.all { it.passed }
    return buildString {
        appendLine("پروژه: ${lesson.title}")
        appendLine("وضعیت: ${if (competent) "شایسته" else "نیازمند تمرین بیشتر"}")
        groups.forEach { (name, list) -> appendLine("$name: ${list.count { it.passed }} از ${list.size}") }
        appendLine("بالاترین سطح راهنمایی: $hint")
        append("تعویض سیم سالم: $wrong")
    }
}


// ---------------------------------------------------------------------------------------------------------
// Step by step guide: compares the student's wiring with the lesson and says what to do next (read-only).
// ---------------------------------------------------------------------------------------------------------

/** What the teacher says now, and what he points at. */
class GuideStep(val text: String, val targets: List<HighlightTarget>)

private class W(val k1: Kind, val t1: String, val k2: Kind, val t2: String, val i1: Int = 0, val i2: Int = 0)

private fun Lesson.solution(): List<W> {
    val g = Kind.GLAND; val q = Kind.MCB1; val c = Kind.CONTACTOR; val sp = Kind.BSTOP; val st = Kind.BSTART; val n = Kind.NBAR; val th = Kind.THERMAL; val ax = Kind.AUX
    return when (this) {
        Lesson.JOG -> listOf(W(g, "L", q, "1"), W(q, "2", st, "13"), W(st, "14", c, "A1"), W(c, "A2", n, "N1"))
        Lesson.HOLD -> listOf(W(g, "L", q, "1"), W(q, "2", sp, "11"), W(sp, "12", st, "13"), W(st, "14", c, "A1"), W(c, "A2", n, "N1"),
            W(sp, "12", c, "13"), W(c, "14", st, "14"))
        Lesson.THERMAL -> listOf(W(g, "L", q, "1"), W(c, "A2", n, "N1"), W(q, "2", sp, "11"), W(sp, "12", st, "13"), W(st, "14", th, "95"),
            W(th, "96", c, "A1"), W(sp, "12", c, "13"), W(c, "14", th, "95"))
        Lesson.STATIONS -> listOf(W(g, "L", q, "1"), W(q, "2", sp, "11"), W(sp, "12", sp, "21"), W(sp, "22", st, "13"),
            W(st, "14", c, "A1"), W(st, "13", st, "23"), W(st, "14", st, "24"), W(sp, "22", c, "13"),
            W(c, "14", st, "14"), W(c, "A2", n, "N1"))
        Lesson.INTERLOCK -> listOf(W(g, "L", q, "1"), W(q, "2", sp, "11"), W(sp, "12", st, "13"), W(sp, "12", st, "23"),
            W(st, "14", ax, "21", 0, 1), W(ax, "22", c, "A1", 1, 0), W(sp, "12", c, "13"), W(c, "14", st, "14"), W(c, "A2", n, "N1"),
            W(st, "24", ax, "21", 0, 0), W(ax, "22", c, "A1", 0, 1), W(sp, "12", c, "13", 0, 1), W(c, "14", st, "24", 1, 0), W(c, "A2", n, "N1", 1, 0))
    }
}

private fun faN(n: Int) = n.toString().map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

fun Cabinet.guide(lesson: Lesson): GuideStep {
    // 1. missing parts
    val need = lesson.start().items.filter { it.kind != Kind.RAIL && it.kind != Kind.DUCT }.groupingBy { it.kind }.eachCount()
    for ((k, count) in need) {
        if (items.count { it.kind == k } < count) {
            return GuideStep("اول باید قطعهٔ «${k.title}» را اضافه کنی${if (count > 1) " (${faN(count)} عدد لازم است)" else ""}. از نوار پایین «قطعات» را بزن و «${k.title}» را انتخاب کن.", emptyList())
        }
    }
    fun part(k: Kind, i: Int) = items.filter { it.kind == k }.sortedBy { it.id }.getOrNull(i)
    fun name(k: Kind, i: Int) = k.title + if (items.count { it.kind == k } > 1) " ${faN(i + 1)}" else ""
    fun term(k: Kind, t: String) = when {
        k == Kind.GLAND && t == "L" -> "سیم فاز کابل"
        k == Kind.NBAR -> "یکی از ترمینال‌های شینهٔ نول"
        k == Kind.CONTACTOR && (t == "A1" || t == "A2") -> "ترمینال $t (بوبین)"
        else -> "ترمینال $t"
    }
    // 2. a faulty part or a broken wire (troubleshooting)
    items.firstOrNull { it.dead }?.let {
        return GuideStep("«${it.kind.title}» خراب است و مثل قطعه‌ای بدون اتصال رفتار می‌کند. روی آن بزن، «ویرایش» را باز کن و «تعویض قطعهٔ معیوب» را بزن.", listOf(HighlightTarget.Part(it.id)))
    }
    wires.firstOrNull { it.broken }?.let {
        return GuideStep("سیم بین «${item(it.a)?.kind?.title} – ترمینال ${it.at}» و «${item(it.b)?.kind?.title} – ترمینال ${it.bt}» قطع است. روی همان سیم بزن و حذفش کن، بعد دوباره همان دو ترمینال را وصل کن.",
            listOf(HighlightTarget.Terminal(it.a, it.at), HighlightTarget.Terminal(it.b, it.bt)))
    }
    // 3. wiring compared with the lesson
    val spec = lesson.solution()
    fun node(k: Kind, i: Int, t: String) = part(k, i)?.let { it.id to t }
    val user = HashMap<Pair<Int, String>, Pair<Int, String>>()
    fun find(m: HashMap<Pair<Int, String>, Pair<Int, String>>, x: Pair<Int, String>): Pair<Int, String> {
        var r = x
        var p = m[r]
        while (p != null && p != r) { r = p; p = m[r] }
        return r
    }
    fun union(m: HashMap<Pair<Int, String>, Pair<Int, String>>, a: Pair<Int, String>, b: Pair<Int, String>) {
        val ra = find(m, a); val rb = find(m, b)
        if (ra != rb) m[ra] = rb
    }
    wires.forEach { if (!it.broken) union(user, it.a to it.at, it.b to it.bt) }
    val req = HashMap<Pair<Int, String>, Pair<Int, String>>()
    val reqNodes = HashSet<Pair<Int, String>>()
    for (w in spec) {
        val a = node(w.k1, w.i1, w.t1) ?: continue
        val b = node(w.k2, w.i2, w.t2) ?: continue
        reqNodes += a; reqNodes += b
        union(req, a, b)
    }
    // a wire that joins two parts of the circuit that must stay separate
    for (l in wires) {
        val a = l.a to l.at; val b = l.b to l.bt
        if (a in reqNodes && b in reqNodes && find(req, a) != find(req, b)) {
            return GuideStep("این سیم اشتباه است: «${item(l.a)?.kind?.title} – ترمینال ${l.at}» نباید به «${item(l.b)?.kind?.title} – ترمینال ${l.bt}» وصل شود. روی همین سیم بزن و حذفش کن.",
                listOf(HighlightTarget.Wire(l.a, l.at, l.b, l.bt)))
        }
    }
    var done = 0
    var first: W? = null
    var firstNo = 0
    spec.forEachIndexed { n, w ->
        val a = node(w.k1, w.i1, w.t1); val b = node(w.k2, w.i2, w.t2)
        if (a != null && b != null && find(user, a) == find(user, b)) done++ else if (first == null) { first = w; firstNo = n + 1 }
    }
    val w = first
    if (w != null) {
        val a = node(w.k1, w.i1, w.t1)!!; val b = node(w.k2, w.i2, w.t2)!!
        return GuideStep(
            "سیم ${faN(firstNo)} از ${faN(spec.size)}: «${name(w.k1, w.i1)} – ${term(w.k1, w.t1)}» را به «${name(w.k2, w.i2)} – ${term(w.k2, w.t2)}» وصل کن. اول روی ترمینال اول بزن، بعد روی ترمینال دوم. (${faN(done)} سیم از ${faN(spec.size)} انجام شده)",
            listOf(HighlightTarget.Terminal(a.first, a.second), HighlightTarget.Terminal(b.first, b.second)))
    }
    // 4. everything is wired
    val bad = assess(lesson).firstOrNull { !it.passed }
    return if (bad == null) GuideStep("همه‌چیز درست است. «شروع شبیه‌سازی» را بزن و مدار را آزمایش کن؛ بعد «ارزیابی» را بزن.", emptyList())
    else GuideStep("همهٔ سیم‌ها وصل شده‌اند، ولی این مورد هنوز برقرار نیست: ${bad.title}. جای قطعات و ترمینال‌ها را دوباره با دقت نگاه کن.", emptyList())
}
