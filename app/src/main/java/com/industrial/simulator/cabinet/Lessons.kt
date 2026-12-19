package com.industrial.simulator.cabinet

import com.industrial.simulator.simulation.SimResult
import com.industrial.simulator.simulation.SimulationEngine

enum class Lesson(val title: String, val problem: String, val goal: String, val steps: String) {
    JOG("۱. کنترل لحظه‌ای کنتاکتور", "دستگاه فقط تا وقتی دست روی شستی است باید کار کند.",
        "شناخت بوبین A1-A2 و کنتاکت باز شستی",
        "فاز کابل به ۱ مینیاتوری\n۲ مینیاتوری به ۱۳ استارت\n۱۴ استارت به A1\nA2 به شینهٔ نول"),
    HOLD("۲. راه‌اندازی دائم (خودنگهدار)", "موتور باید با یک بار فشردن استارت روشن بماند و با استپ خاموش شود.",
        "کنتاکت خودنگهدار 13-14 و شستی استپ",
        "فاز کابل به ۱ مینیاتوری\n۲ مینیاتوری به ۱۱ استپ\n۱۲ استپ به ۱۳ استارت\n۱۴ استارت به A1\nکنتاکت 13-14 کنتاکتور موازی استارت\nA2 به شینهٔ نول"),
    THERMAL("۳. خودنگهدار با حفاظت بی‌متال", "هنگام اضافه‌بار، کنتاکتور باید قطع شود.",
        "کاربرد کنتاکت بسته 95-96",
        "مانند مدار خودنگهدار، ولی کنتاکت 95-96 بی‌متال را سری با استپ قرار دهید."),
    STATIONS("۴. فرمان از دو ایستگاه", "دستگاه باید از دو محل روشن و خاموش شود.",
        "استپ‌ها سری و استارت‌ها موازی",
        "دو استپ را پشت سر هم (سری) ببندید.\nدو استارت و کنتاکت 13-14 را موازی کنید."),
    INTERLOCK("۵. اینترلاک دو کنتاکتور (فرمان چپ‌گرد و راست‌گرد)", "دو کنتاکتور هرگز نباید همزمان وصل شوند.",
        "کنتاکت بستهٔ 21-22 کنتاکت کمکی",
        "استپ مشترک، سپس برای هر کنتاکتور یک مدار خودنگهدار.\nدر مسیر بوبین هر کنتاکتور، 21-22 کنتاکتور دیگر را سری کنید.\nاستارت چپ برای کنتاکتور چپ و استارت راست برای کنتاکتور راست است.");

    val parts get() = start().items.filter { it.kind != Kind.RAIL && it.kind != Kind.DUCT }.groupBy { it.kind.title }
        .map { "${it.key} × ${it.value.size}" }.joinToString("، ")

    /** The prepared cabinet: everything mounted, nothing wired. */
    fun start(): Cabinet {
        val items = mutableListOf<Item>()
        fun put(kind: Kind, x: Int, y: Int, length: Int = kind.w, rail: Int? = null, host: Int? = null, vertical: Boolean = false, cable: Int = 0): Int {
            items += Item(items.size + 1, kind, x, y, length, vertical, rail, host = host, cable = cable)
            return items.size
        }
        listOf(20, 200, 420).forEach { put(Kind.DUCT, 10, it, 380) }
        put(Kind.DUCT, 0, 20, 440, vertical = true)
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
        put(Kind.STOP, 255, 265)
        put(Kind.START, 320, 265)
        if (this == STATIONS) { put(Kind.STOP, 255, 335); put(Kind.START, 320, 335) }
        if (this == INTERLOCK) put(Kind.START, 320, 335)
        put(Kind.NBAR, 100, 465)
        put(Kind.GLAND, 320, 466, cable = 1)
        return Cabinet(items = items)
    }
}

data class Check(val title: String, val passed: Boolean)

/** Tests the student's wiring by operating the buttons in the simulation engine. */
fun Cabinet.assess(lesson: Lesson): List<Check> {
    val project = toProject()
    fun ids(kind: Kind) = items.filter { it.kind == kind }.sortedBy { it.id }.map { "${it.id}" }
    val k = ids(Kind.CONTACTOR)
    val s = ids(Kind.START)
    val p = ids(Kind.STOP)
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
        items.filter { it.id in parts && it.kind in listOf(Kind.CONTACTOR, Kind.START, Kind.STOP, Kind.MCB1, Kind.MCB3, Kind.THERMAL, Kind.AUX) }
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
