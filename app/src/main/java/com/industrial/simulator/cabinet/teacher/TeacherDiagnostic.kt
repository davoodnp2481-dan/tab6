package com.industrial.simulator.cabinet.teacher

enum class DiagClass { DANGER, FAULT, MISTAKE, INCOMPLETE, PROTECTION, INFO }

/**
 * One finding. Every finding carries the evidence that produced it; a finding without evidence cannot exist,
 * which is what stops the teacher from announcing invented faults.
 */
data class Diagnosis(
    val id: String,
    val title: String,
    val location: String,
    val partId: Int?,
    val partTitle: String?,
    val terminal: String?,
    val cause: String,
    val evidence: List<String>,
    /** 0..1. Structural proof or an engine fault is 0.9-1.0; heuristics stay below 0.85. */
    val confidence: Float,
    val fix: String,
    /** Short teaching explanation of the concept behind the finding. */
    val lesson: String,
    /** One clue only, without giving the answer away. */
    val hint: String,
    val severity: Severity,
    val cls: DiagClass,
    val topic: String,
    val highlights: List<HighlightTarget> = emptyList(),
    val safetyFirst: Boolean = false,
) {
    init { require(evidence.isNotEmpty()) { "a diagnosis needs evidence: $id" } }
}

/** What the observer remembers about the run and the teacher passes to the rules. */
data class DiagContext(
    /** Contactors whose coil pulled in while a button was held and dropped when it was released. */
    val droppedAfterRelease: Set<Int> = emptySet(),
    /** Contactors that were observed holding after the button was released. */
    val heldAfterRelease: Set<Int> = emptySet(),
    val startedPressed: Boolean = false,
)

object TeacherDiagnostic {
    private val SWITCH_PAIRS = mapOf(
        "CONTACTOR" to listOf("A1" to "A2", "13" to "14"), "START" to listOf("13" to "14"), "STOP" to listOf("11" to "12"),
        "AUX" to listOf("13" to "14", "21" to "22", "33" to "34", "41" to "42"), "THERMAL" to listOf("95" to "96", "97" to "98"),
        "MCB1" to listOf("1" to "2"), "MCB3" to listOf("1" to "2", "3" to "4", "5" to "6"), "MCCB" to listOf("1" to "2", "3" to "4", "5" to "6"),
    )
    private val NC_AUX = listOf("21" to "22", "41" to "42")

    fun clean(msg: String) = msg.replace("⚠", "").trim()

    fun analyze(s: CircuitSnapshot, ctx: DiagContext = DiagContext(), lesson: LessonProfile? = null): List<Diagnosis> {
        val n = s.nets()
        val out = ArrayList<Diagnosis>()
        out += shorts(s, n)
        out += engineFaults(s)
        out += protection(s)
        out += interlockViolation(s)
        out += coilProblems(s, n, ctx)
        out += selfHold(s, n, ctx)
        out += motorProblems(s, n)
        out += timerProblems(s, n)
        out += reversing(s, n)
        out += coilNoPower(s, n)
        out += thermalRules(s, n, lesson)
        out += lessonBehaviour(s, lesson)
        return out.distinctBy { it.id }.sortedWith(compareByDescending<Diagnosis> { it.severity }.thenByDescending { it.confidence })
    }

    // ---- structural: a direct wire path between supply cores -------------------------------------------------

    /** Phase to neutral/earth, or phase to another phase, joined by wires only: a dead short, regardless of devices. */
    fun shorts(s: CircuitSnapshot, n: Nets = s.nets()): List<Diagnosis> {
        val out = ArrayList<Diagnosis>()
        val seen = HashSet<String>()
        for (g in s.parts.filter { it.kind == "GLAND" }) for (t in g.terminals.filter { it in Nets.PHASES }) {
            if (!n.wired(g.id, t)) continue
            val others = n.phases(g.id, t) - t
            val clash = others.firstOrNull { it != t } 
            val neutral = n.hasNeutral(g.id, t)
            val earth = n.hasEarth(g.id, t)
            if (!neutral && !earth && clash == null) continue
            val what = when { neutral -> "نول"; earth -> "ارت"; else -> "فاز $clash" }
            if (!seen.add("${g.id}:$t:$what")) continue
            val net = n.connectedTo(g.id, t).filter { s.part(it.first)?.kind != "GLAND" }.map { "${s.title(it.first)} ${it.second}" }
            out += Diagnosis(
                id = "short:${g.id}:$t:$what", title = "اتصال کوتاه", location = "از ترمینال $t کابل ورودی تا $what",
                partId = g.id, partTitle = g.title, terminal = t,
                cause = "یک مسیر مستقیم فقط با سیم بین فاز $t و $what وجود دارد و هیچ بار یا کلیدی وسط راه نیست.",
                evidence = listOf("ترمینال $t کابل با سیم‌کشی به $what وصل شده است", "قطعات روی این مسیر: " + net.take(6).joinToString("، ").ifEmpty { "فقط سیم" }),
                confidence = 0.97f, fix = "سیم تازه را بردار و مطمئن شو فاز فقط به کلید، شستی یا ورودی بار برسد.",
                lesson = "فاز و نول (یا ارت) باید همیشه از یک مصرف‌کننده یا بوبین عبور کنند. اگر مستقیم به هم برسند جریان بسیار زیاد می‌شود و کلید یا فیوز قطع می‌کند.",
                hint = "مسیر فاز را از کابل دنبال کن؛ آیا بدون هیچ قطعه‌ای به نول یا ارت رسیده؟",
                severity = Severity.CRITICAL, cls = DiagClass.DANGER, topic = "short_circuit", safetyFirst = true,
                highlights = listOf(HighlightTarget.Terminal(g.id, t)),
            )
        }
        return out
    }

    // ---- facts reported by the simulation engine ------------------------------------------------------------

    fun engineFaults(s: CircuitSnapshot): List<Diagnosis> = s.sim?.faults.orEmpty().map { f ->
        val m = clean(f.message)
        val fatal = f.fatal
        Diagnosis(
            id = "engine:${m.hashCode()}", title = if (fatal) "خطای بحرانی شبیه‌ساز" else "هشدار شبیه‌ساز", location = "در مدار در حال اجرا",
            partId = null, partTitle = null, terminal = null, cause = m, evidence = listOf("موتور شبیه‌سازی گزارش داد: $m"),
            confidence = 1f, fix = if (fatal) "شبیه‌سازی را متوقف کن، سیم‌کشی را اصلاح کن و دوباره اجرا کن." else "سیم‌کشی قطعهٔ نام‌برده را بررسی کن.",
            lesson = "شبیه‌ساز مثل یک مدار واقعی رفتار می‌کند؛ پیام‌های آن بر پایهٔ همان مسیرهایی است که تو سیم‌کشی کرده‌ای.",
            hint = "پیام خطای بالای صفحه را بخوان؛ مربوط به کدام قطعه است؟",
            severity = if (fatal) Severity.CRITICAL else Severity.WARNING, cls = if (fatal) DiagClass.DANGER else DiagClass.FAULT,
            topic = if (m.contains("کوتاه")) "short_circuit" else if (m.contains("موتور")) "motor_start" else "troubleshooting", safetyFirst = fatal,
        )
    }

    fun protection(s: CircuitSnapshot): List<Diagnosis> {
        val sim = s.sim ?: return emptyList()
        val out = ArrayList<Diagnosis>()
        for (p in s.parts) {
            val key = "${p.id}"
            if (key !in sim.latched) continue
            when (p.kind) {
                "THERMAL" -> out += protectionDiag(p, "بی‌متال عمل کرده است", "تریپ بی‌متال", "thermal",
                    "بی‌متال به‌خاطر جریان زیاد (اضافه‌بار) یا لمس تست، کنتاکت بستهٔ 95-96 را باز کرده و مدار فرمان قطع شده.",
                    "بی‌متال دما را حس می‌کند: جریان اضافه، تیغه‌های دو‌فلزی را گرم و خم می‌کند و کنتاکت 95-96 باز می‌شود. بعد از سرد شدن باید ریست شود.")
                "MCB1", "MCB3", "MCCB", "RCD" -> out += protectionDiag(p, "کلید حفاظتی قطع است", "کلید ${p.title} قطع شده", "fuse_mcb",
                    "کلید حفاظتی در حالت قطع است، پس پایین‌دست آن برق ندارد.", "کلید حفاظتی برای محافظت از سیم و تجهیز، در اتصال کوتاه و اضافه‌بار قطع می‌کند. قبل از وصل دوباره، علت را پیدا کن.")
            }
        }
        for (b in sim.burnt) out += Diagnosis(
            id = "burnt:$b", title = "قطعهٔ سوخته", location = "قطعهٔ $b", partId = null, partTitle = null, terminal = null,
            cause = "موتور شبیه‌سازی اعلام کرد این قطعه بر اثر جریان یا ولتاژ نامناسب سوخته.", evidence = listOf("قطعهٔ $b در فهرست قطعات سوختهٔ شبیه‌ساز است"),
            confidence = 1f, fix = "شبیه‌سازی را از نو شروع کن و پیش از اجرا ولتاژ و حفاظت را بررسی کن.",
            lesson = "ولتاژ بیش از حد یا جریان زیاد، فیوز یا بوبین را می‌سوزاند.", hint = "ولتاژ این قطعه را با مقدار نامی‌اش مقایسه کن.",
            severity = Severity.CRITICAL, cls = DiagClass.DANGER, topic = "protection_circuits", safetyFirst = true)
        return out
    }

    private fun protectionDiag(p: PartSnap, title: String, loc: String, topic: String, cause: String, lesson: String) = Diagnosis(
        id = "prot:${p.id}", title = title, location = loc, partId = p.id, partTitle = p.title, terminal = null, cause = cause,
        evidence = listOf("${p.title} در وضعیت قطع/تریپ شبیه‌ساز است"), confidence = 1f,
        fix = "علت را بررسی کن، سپس قطعه را ریست یا وصل کن.", lesson = lesson, hint = "وضعیت ${p.title} را نگاه کن؛ وصل است یا قطع؟",
        severity = Severity.WARNING, cls = DiagClass.PROTECTION, topic = topic, highlights = listOf(HighlightTarget.Part(p.id)),
    )

    /** Two contactors on together (e.g. forward and reverse): phases are shorted through the power contacts. */
    fun interlockViolation(s: CircuitSnapshot): List<Diagnosis> {
        val sim = s.sim ?: return emptyList()
        val on = s.partsOf("CONTACTOR").filter { "${it.id}c" in sim.coilsOn }
        if (on.size < 2) return emptyList()
        return listOf(Diagnosis(
            id = "both_on", title = "دو کنتاکتور هم‌زمان وصل شده‌اند", location = on.joinToString(" و ") { "کنتاکتور ${it.id}" },
            partId = on[0].id, partTitle = on[0].title, terminal = null,
            cause = "بوبین هر دو کنتاکتور هم‌زمان برق دارد. اگر این دو برای چپ‌گرد و راست‌گرد باشند، فازها از طریق کنتاکت‌ها اتصال کوتاه می‌شوند.",
            evidence = listOf("شبیه‌ساز نشان می‌دهد بوبین کنتاکتورهای ${on.joinToString("، ") { "${it.id}" }} هم‌زمان وصل است"),
            confidence = 0.95f, fix = "کنتاکت بستهٔ 21-22 هر کنتاکتور را سری با بوبین دیگری ببند (اینترلاک).",
            lesson = "اینترلاک یعنی هر کنتاکتور با کنتاکت بستهٔ خودش جلوی وصل شدن دیگری را می‌گیرد.",
            hint = "وقتی کنتاکتور اول وصل است، مسیر بوبین دومی باید چه چیزی را ببیند؟",
            severity = Severity.CRITICAL, cls = DiagClass.DANGER, topic = "interlock", safetyFirst = true,
            highlights = on.map { HighlightTarget.Part(it.id) },
        ))
    }

    // ---- coils and self-holding ---------------------------------------------------------------------------

    private fun coilProblems(s: CircuitSnapshot, n: Nets, ctx: DiagContext): List<Diagnosis> {
        val out = ArrayList<Diagnosis>()
        for (k in s.partsOf("CONTACTOR")) {
            val w1 = n.wired(k.id, "A1"); val w2 = n.wired(k.id, "A2")
            if (w1 && w2 && n.same(k.id, "A1", k.id, "A2"))
                out += Diagnosis("coil_shorted:${k.id}", "بوبین کوتاه شده", "بین A1 و A2 کنتاکتور ${k.id}", k.id, k.title, "A1",
                    "A1 و A2 با یک مسیر سیمی مستقیم به هم وصل‌اند و ولتاژی به دو سر بوبین نمی‌رسد.",
                    listOf("A1 و A2 در یک نقطهٔ الکتریکی‌اند"), 0.9f, "سیمی را که A1 را به A2 می‌رساند بردار؛ بوبین باید بین فاز (از مسیر فرمان) و نول باشد.",
                    "بوبین برای وصل شدن باید ولتاژ دو سرش را ببیند. اگر دو سر هم‌پتانسیل باشند، ولتاژی نیست.", "A1 و A2 را روی یک نقطه نگاه کن؛ بوبین کجا ولتاژ می‌بیند؟",
                    Severity.WARNING, DiagClass.MISTAKE, "contactor", listOf(HighlightTarget.Terminal(k.id, "A1"), HighlightTarget.Terminal(k.id, "A2")))
            else if (w1 != w2) {
                val miss = if (w1) "A2" else "A1"
                out += Diagnosis("coil_open:${k.id}:$miss", "بوبین کنتاکتور کامل نشده", "ترمینال $miss کنتاکتور ${k.id}", k.id, k.title, miss,
                    "فقط یک سر بوبین سیم‌کشی شده؛ بدون هر دو سر، بوبین ولتاژ نمی‌بیند و کنتاکتور وصل نمی‌شود.",
                    listOf("روی ترمینال $miss سیمی وجود ندارد", "سر دیگر بوبین سیم دارد"), 0.9f, "ترمینال $miss را به مسیر مناسب وصل کن (A2 به نول، A1 به مسیر فرمان).",
                    "بوبین کنتاکتور بین A1 و A2 است و برای عمل کردن باید هر دو سرش به مدار وصل باشد.", "به شمارهٔ ترمینال‌های کنتاکتور نگاه کن؛ آیا هر دو سر بوبین سیم دارد؟",
                    Severity.NOTICE, DiagClass.INCOMPLETE, "contactor", listOf(HighlightTarget.Terminal(k.id, miss)))
            }
            if (w2 && !n.same(k.id, "A2", k.id, "A1")) {
                val ph = n.phases(k.id, "A2")
                val neutral = n.hasNeutral(k.id, "A2")
                if (ph.isNotEmpty())
                    out += Diagnosis("coil_a2_phase:${k.id}", "A2 به فاز وصل شده", "ترمینال A2 کنتاکتور ${k.id}", k.id, k.title, "A2",
                        "A2 در همان نقطه‌ای است که فاز ${ph.first()} وجود دارد. بوبین ۲۲۰ ولتی باید بین فاز و نول باشد.",
                        listOf("A2 با سیم‌کشی به ترمینال ${ph.first()} کابل رسیده است"), 0.7f, "A2 را به شینهٔ نول وصل کن.",
                        "بوبین ۲۲۰ ولت بین فاز و نول کار می‌کند؛ اگر هر دو سر به فاز برسند ولتاژی ندارد.", "A2 معمولاً به کدام سیم می‌رود؟",
                        Severity.NOTICE, DiagClass.MISTAKE, "contactor", listOf(HighlightTarget.Terminal(k.id, "A2")))
                else if (!neutral && s.partsOf("NBAR").isNotEmpty() && ctx.startedPressed)
                    out += Diagnosis("coil_a2_noneutral:${k.id}", "A2 به نول نرسیده", "ترمینال A2 کنتاکتور ${k.id}", k.id, k.title, "A2",
                        "مسیر A2 به شینهٔ نول یا نول کابل نمی‌رسد؛ احتمالاً مسیر برگشت بوبین کامل نیست.",
                        listOf("A2 سیم دارد", "در شبکهٔ A2 هیچ ترمینال نولی نیست"), 0.55f, "مسیر A2 را تا شینهٔ نول دنبال کن.",
                        "هر مصرف‌کننده برای کامل شدن حلقه به یک مسیر برگشت (نول) نیاز دارد.", "مسیر A2 تا کجا می‌رسد؟",
                        Severity.NOTICE, DiagClass.INCOMPLETE, "phase_neutral", listOf(HighlightTarget.Terminal(k.id, "A2")))
            }
        }
        return out
    }

    private fun selfHold(s: CircuitSnapshot, n: Nets, ctx: DiagContext): List<Diagnosis> {
        val out = ArrayList<Diagnosis>()
        val starts = s.partsOf("START")
        if (starts.isEmpty()) return out
        for (k in s.partsOf("CONTACTOR")) {
            // a normally-closed auxiliary contact placed in the self-holding position
            for (aux in s.parts.filter { it.kind == "AUX" && it.host == k.id }) for ((p1, p2) in NC_AUX) for (st in starts) {
                val par = (n.same(aux.id, p1, st.id, "13") && n.same(aux.id, p2, st.id, "14")) || (n.same(aux.id, p1, st.id, "14") && n.same(aux.id, p2, st.id, "13"))
                if (par && n.wired(aux.id, p1) && n.wired(aux.id, p2))
                    out += Diagnosis("nc_selfhold:${aux.id}:$p1", "کنتاکت بسته به جای باز", "ترمینال‌های $p1 و $p2 کنتاکت کمکی", aux.id, aux.title, p1,
                        "کنتاکت بستهٔ $p1-$p2 موازی شستی استارت شده است. برای خودنگهدار باید کنتاکت باز 13-14 استفاده شود.",
                        listOf("$p1 و $p2 هم‌نقطهٔ ۱۳ و ۱۴ استارت‌اند", "کنتاکت‌های ۲۱-۲۲ و ۴۱-۴۲ از نوع بسته (NC) هستند"), 0.85f,
                        "کنتاکت را روی ترمینال‌های 13 و 14 (کنتاکت باز) ببند.",
                        "NO در حالت عادی باز است و با وصل شدن بوبین می‌بندد؛ NC برعکس. خودنگهدار باید بعد از وصل شدن کنتاکتور مسیر را ببندد، پس NO می‌خواهد.",
                        "این کنتاکت در حالت عادی باز است یا بسته؟ خودنگهدار چه نوعی لازم دارد؟", Severity.WARNING, DiagClass.MISTAKE, "no_nc",
                        listOf(HighlightTarget.Terminal(aux.id, p1), HighlightTarget.Terminal(aux.id, p2)))
            }
            // the coil dropped when the button was released
            if (k.id in ctx.droppedAfterRelease && s.lessonId != "JOG") {
                val ok = starts.any { st -> n.same(k.id, "13", st.id, "13") && n.same(k.id, "14", st.id, "14") || n.same(k.id, "13", st.id, "14") && n.same(k.id, "14", st.id, "13") }
                val free = s.lessonId == null
                val unwired = !n.wired(k.id, "13") && !n.wired(k.id, "14")
                val ev = mutableListOf("با رها کردن شستی استارت بوبین کنتاکتور ${k.id} قطع شد")
                if (unwired) ev += "کنتاکت 13-14 کنتاکتور سیم‌کشی نشده است" else if (!ok) ev += "کنتاکت 13-14 موازی شستی استارت نیست"
                if (unwired || !ok) out += Diagnosis("selfhold_missing:${k.id}", "خودنگهدار کامل نیست", "کنتاکت 13-14 کنتاکتور ${k.id}", k.id, k.title, "13",
                    "کنتاکتور فقط تا وقتی شستی فشرده است وصل می‌ماند؛ کنتاکت 13-14 جای شستی را نمی‌گیرد.", ev,
                    if (free) 0.55f else if (unwired) 0.9f else 0.7f,
                    "کنتاکت باز 13-14 کنتاکتور را موازی شستی استارت ببند.",
                    "مدار خودنگهدار: بعد از وصل شدن کنتاکتور، کنتاکت باز 13-14 آن مسیر بوبین را از راه دیگری هم می‌بندد، پس با رها کردن استارت هم وصل می‌ماند.",
                    "وقتی استارت را رها می‌کنی، چه چیزی باید بوبین را برق‌دار نگه دارد؟", Severity.NOTICE, DiagClass.MISTAKE, "self_hold",
                    listOf(HighlightTarget.Terminal(k.id, "13"), HighlightTarget.Terminal(k.id, "14")))
            }
        }
        return out
    }

    // ---- power side -----------------------------------------------------------------------------------------

    private fun motorProblems(s: CircuitSnapshot, n: Nets): List<Diagnosis> {
        val out = ArrayList<Diagnosis>()
        for (m in s.partsOf("MOTOR")) {
            val ph = listOf("U", "V", "W").filter { it in m.terminals }
            val wired = ph.filter { n.wired(m.id, it) }
            if (wired.isNotEmpty() && wired.size < ph.size) {
                val miss = ph - wired.toSet()
                out += Diagnosis("motor_phase:${m.id}", "موتور سه‌فاز ناقص سیم‌کشی شده", "ترمینال ${miss.joinToString("، ")} موتور", m.id, m.title, miss.first(),
                    "موتور سه‌فاز برای چرخیدن به هر سه فاز نیاز دارد، اما روی ${miss.joinToString("، ")} سیمی نیست.",
                    listOf("روی ترمینال‌های ${miss.joinToString("، ")} موتور سیم وجود ندارد", "ترمینال‌های ${wired.joinToString("، ")} سیم دارند"), 0.92f,
                    "ترمینال‌های ${miss.joinToString("، ")} را به خروجی کنتاکتور وصل کن.", "موتور سه‌فاز با سه فاز میدان گردان می‌سازد؛ با دو فاز تک‌فاز می‌شود و می‌سوزد یا نمی‌چرخد.",
                    "چند فاز به موتور رسیده؟", Severity.WARNING, DiagClass.MISTAKE, "motor_start", miss.map { HighlightTarget.Terminal(m.id, it) })
            }
            if (wired.size == ph.size) for (k in s.partsOf("CONTACTOR")) {
                val feeds = listOf("U", "V", "W").any { u -> listOf("2", "4", "6").any { t -> n.same(m.id, u, k.id, t) } }
                if (feeds) {
                    val inW = listOf("1", "3", "5").filter { !n.wired(k.id, it) }
                    if (inW.isNotEmpty()) out += Diagnosis("km_in:${k.id}", "ورودی قدرت کنتاکتور ناقص است", "ترمینال ${inW.joinToString("، ")} کنتاکتور ${k.id}", k.id, k.title, inW.first(),
                        "موتور به خروجی کنتاکتور وصل است ولی ورودی ${inW.joinToString("، ")} برق نمی‌گیرد.", listOf("ترمینال‌های ${inW.joinToString("، ")} کنتاکتور سیم ندارند", "موتور از ترمینال‌های ۲، ۴، ۶ تغذیه می‌شود"), 0.85f,
                        "فازها را از مینیاتوری سه‌پل به ترمینال‌های 1، 3 و 5 برسان.", "کنتاکت‌های اصلی کنتاکتور (۱-۲، ۳-۴، ۵-۶) سه فاز را برای موتور وصل و قطع می‌کنند.",
                        "برق سه‌فاز از کجا به ترمینال‌های بالای کنتاکتور می‌رسد؟", Severity.NOTICE, DiagClass.INCOMPLETE, "three_phase", inW.map { HighlightTarget.Terminal(k.id, it) })
                }
            }
        }
        return out
    }

    private fun timerProblems(s: CircuitSnapshot, n: Nets): List<Diagnosis> = s.partsOf("TIMER").mapNotNull { t ->
        val ph = n.wired(t.id, "PH"); val nn = n.wired(t.id, "N")
        if (ph == nn) null else {
            val miss = if (ph) "N" else "PH"
            Diagnosis("timer_supply:${t.id}", "تغذیهٔ تایمر ناقص است", "ترمینال $miss تایمر", t.id, t.title, miss,
                "تایمر برای کار کردن به دو سر تغذیه (PH و N) نیاز دارد و روی $miss سیمی نیست.", listOf("روی ترمینال $miss سیم نیست", "سر دیگر تغذیه سیم دارد"), 0.85f,
                "ترمینال $miss را به مسیر مناسب وصل کن (N به نول، PH به فاز فرمان).", "تایمر هم مثل بوبین برای کار کردن به ولتاژ بین دو ترمینال تغذیه نیاز دارد و بعد از زمان تنظیم‌شده کنتاکتش عوض می‌شود.",
                "تایمر چند ترمینال تغذیه دارد و چندتایشان سیم دارد؟", Severity.NOTICE, DiagClass.INCOMPLETE, "timer", listOf(HighlightTarget.Terminal(t.id, miss)))
        }
    }

    /** Two contactors on one motor wired with the same phase order cannot reverse it. */
    private fun reversing(s: CircuitSnapshot, n: Nets): List<Diagnosis> {
        val ks = s.partsOf("CONTACTOR")
        if (ks.size < 2) return emptyList()
        val out = ArrayList<Diagnosis>()
        for (m in s.partsOf("MOTOR")) {
            fun map(k: PartSnap) = listOf("U", "V", "W").map { ph -> listOf("2", "4", "6").firstOrNull { t -> n.same(m.id, ph, k.id, t) } }
            val maps = ks.map { it to map(it) }.filter { (_, mp) -> mp.all { it != null } }
            for (i in maps.indices) for (j in i + 1 until maps.size) if (maps[i].second == maps[j].second)
                out += Diagnosis("no_reverse:${m.id}:${maps[i].first.id}:${maps[j].first.id}", "جای دو فاز عوض نشده", "خروجی کنتاکتورهای ${maps[i].first.id} و ${maps[j].first.id}", maps[j].first.id, maps[j].first.title, null,
                    "هر دو کنتاکتور فازها را با یک ترتیب به موتور می‌دهند؛ پس موتور هیچ‌وقت جهتش عوض نمی‌شود.",
                    listOf("خروجی هر دو کنتاکتور مستقیم به ${m.title} وصل است", "ترتیب فازها (U، V، W) در هر دو یکسان است"), 0.7f,
                    "در یکی از دو کنتاکتور جای دو فاز را عوض کن.", "برای عوض شدن جهت چرخش موتور سه‌فاز کافی است جای دو فاز عوض شود.",
                    "برای عوض شدن جهت چرخش چه چیزی را باید جابه‌جا کرد؟", Severity.NOTICE, DiagClass.MISTAKE, "forward_reverse", listOf(HighlightTarget.Part(m.id)))
        }
        return out
    }

    /** The contactor is off although the button is held: follow the voltage the engine measured. */
    private fun coilNoPower(s: CircuitSnapshot, n: Nets): List<Diagnosis> {
        val sim = s.sim ?: return emptyList()
        if (!sim.running || sim.pressed.isEmpty() || sim.wireLabels.isEmpty()) return emptyList()
        val out = ArrayList<Diagnosis>()
        for (k in s.partsOf("CONTACTOR")) {
            if ("${k.id}c" in sim.coilsOn || !n.wired(k.id, "A1") || !n.wired(k.id, "A2") || n.same(k.id, "A1", k.id, "A2")) continue
            val hot1 = s.labelsAt(k.id, "A1").any { it.startsWith("L") }
            val hot2 = s.labelsAt(k.id, "A2").any { it == "N" }
            if (!hot1) {
                val clue = frontier(s)
                out += Diagnosis("no_phase_a1:${k.id}", "فاز به بوبین نمی‌رسد", "مسیر فرمان تا ترمینال A1 کنتاکتور ${k.id}", k.id, k.title, "A1",
                    "با فشردن شستی هنوز فازی روی A1 دیده نمی‌شود؛ مسیر فرمان در جایی قطع است.",
                    listOf("شستی فشرده شده و بوبین کنتاکتور ${k.id} وصل نشد", "شبیه‌ساز روی سیم‌های A1 ولتاژ فاز نشان نمی‌دهد") + listOfNotNull(clue?.first), 0.7f,
                    "مسیر برق را از کلید ورودی تا A1 دنبال کن و قطعه یا سیمی که برق را قطع می‌کند پیدا کن.",
                    "مدار فرمان مثل یک زنجیر است: اگر یک حلقه (سیم، کلید، شستی یا کنتاکت) قطع باشد، بوبین برق نمی‌بیند.",
                    "برق تا کدام قطعهٔ مسیر می‌رسد؟", Severity.NOTICE, DiagClass.FAULT, "troubleshooting", listOf(HighlightTarget.Terminal(k.id, "A1")) + listOfNotNull(clue?.second))
            } else if (!hot2) out += Diagnosis("no_neutral_a2:${k.id}", "نول به بوبین نمی‌رسد", "ترمینال A2 کنتاکتور ${k.id}", k.id, k.title, "A2",
                "فاز به A1 رسیده اما روی A2 نول دیده نمی‌شود؛ مسیر برگشت بوبین قطع است.", listOf("روی A1 فاز هست", "روی A2 نول دیده نمی‌شود"), 0.8f,
                "A2 را به شینهٔ نول وصل کن و سیم نول را بررسی کن.", "بوبین بین فاز و نول قرار دارد؛ بدون نول ولتاژی به آن نمی‌افتد.",
                "A2 را تا کجا می‌شود دنبال کرد؟", Severity.NOTICE, DiagClass.FAULT, "phase_neutral", listOf(HighlightTarget.Terminal(k.id, "A2")))
        }
        return out
    }

    // ---- bimetal and the lesson's behaviour tests ---------------------------------------------------------------

    /**
     * The bimetal's closed contact 95-96 must sit in series with the coil path, otherwise an overload cannot switch the
     * contactor off. Judged from the wiring (structure) and, in lessons, from the engine's own trip test.
     */
    private fun thermalRules(s: CircuitSnapshot, n: Nets, lesson: LessonProfile?): List<Diagnosis> {
        val out = ArrayList<Diagnosis>()
        val thermals = s.partsOf("THERMAL")
        val tripFailed = s.failedChecks().any { it.title.contains("بی‌متال") }
        val nxt = lesson?.next(s)
        val pendingThermal = nxt != null && (nxt.a.kind == "THERMAL" || nxt.b.kind == "THERMAL")
        val needsThermal = lesson != null && "thermal" in lesson.topics
        if (needsThermal && thermals.isEmpty()) {
            return listOf(Diagnosis("thermal_missing", "بی‌متال در تابلو نیست", "روی کنتاکتور", null, null, null,
                "این درس به بی‌متال نیاز دارد ولی بی‌متالی روی کنتاکتور نصب نیست.", listOf("در فهرست قطعات تابلو بی‌متالی دیده نمی‌شود"), 0.95f,
                "یک بی‌متال را از کتابخانهٔ قطعات روی کنتاکتور نصب کن و کنتاکت 95-96 آن را در مسیر فرمان ببند.",
                "بی‌متال در اضافه‌بار کنتاکت بستهٔ 95-96 را باز می‌کند و بوبین را بی‌برق می‌کند؛ بدون آن موتور از اضافه‌بار محافظت نمی‌شود.",
                "برای حفاظت موتور از اضافه‌بار چه قطعه‌ای کم است؟", Severity.WARNING, DiagClass.INCOMPLETE, "thermal"))
        }
        for (t in thermals) {
            val host = s.parts.firstOrNull { it.id == t.host } ?: s.partsOf("CONTACTOR").firstOrNull()
            val coilWired = host != null && n.wired(host.id, "A1") && n.wired(host.id, "A2")
            val w95 = n.wired(t.id, "95"); val w96 = n.wired(t.id, "96")
            val hl = listOf(HighlightTarget.Terminal(t.id, "95"), HighlightTarget.Terminal(t.id, "96"))
            val relevant = if (lesson != null) needsThermal && (pendingThermal || (tripFailed && nxt == null)) else coilWired
            if (!relevant) continue
            if (!w95 && !w96) out += Diagnosis("thermal_unwired:${t.id}", "بی‌متال در مدار نیست", "ترمینال‌های 95 و 96 ${t.title}", t.id, t.title, "95",
                "کنتاکت بستهٔ 95-96 بی‌متال به هیچ جا سیم‌کشی نشده؛ پس مدار بدون حفاظت اضافه‌بار کار می‌کند.",
                listOf("روی ترمینال‌های 95 و 96 بی‌متال سیمی نیست") + (if (tripFailed) listOf("آزمون شبیه‌ساز: تریپ بی‌متال کنتاکتور را قطع نمی‌کند") else emptyList()),
                if (lesson != null) 0.92f else 0.6f,
                "کنتاکت 95-96 را سری با مسیر فرمان ببند؛ مثلاً از خروجی استارت به 95 و از 96 به A1 بوبین.",
                "بی‌متال در اضافه‌بار کنتاکت بستهٔ 95-96 را باز می‌کند. این کنتاکت باید پشت‌سرهم (سری) با بوبین باشد تا با باز شدنش کنتاکتور قطع شود.",
                "اگر موتور اضافه‌بار بگیرد، کنتاکت بی‌متال در کدام قسمت مسیر فرمان قرار دارد؟", Severity.WARNING, DiagClass.INCOMPLETE, "thermal", hl)
            else if (w95 != w96) out += Diagnosis("thermal_half:${t.id}", "بی‌متال نیمه‌کاره سیم‌کشی شده", "ترمینال ${if (w95) "96" else "95"} ${t.title}", t.id, t.title, if (w95) "96" else "95",
                "فقط یک سر کنتاکت 95-96 سیم دارد؛ مسیر فرمان از بی‌متال عبور نمی‌کند.", listOf("روی ترمینال ${if (w95) "96" else "95"} سیمی نیست"), 0.85f,
                "سر دیگر کنتاکت بی‌متال را هم در مسیر بوبین ببند.", "کنتاکت بی‌متال مثل یک کلید است و باید هر دو سرش در مسیر باشد.",
                "کدام سر بی‌متال سیم ندارد؟", Severity.WARNING, DiagClass.INCOMPLETE, "thermal", hl)
            else if (lesson != null && tripFailed && lesson.next(s) == null) out += Diagnosis("thermal_parallel:${t.id}", "بی‌متال سری با بوبین نیست", "کنتاکت 95-96 ${t.title}", t.id, t.title, "95",
                "بی‌متال سیم دارد ولی تریپ آن کنتاکتور را قطع نمی‌کند؛ احتمالاً کنتاکت 95-96 در مسیر دیگری یا موازی بسته شده.",
                listOf("آزمون شبیه‌ساز: با تریپ بی‌متال کنتاکتور قطع نشد", "هر دو ترمینال 95 و 96 سیم دارند"), 0.8f,
                "مطمئن شو تمام جریان بوبین از 95 به 96 عبور می‌کند؛ سیمی که از روی بی‌متال رد می‌شود یا مسیر موازی را بردار.",
                "اگر کنتاکت بی‌متال موازی با مسیر دیگر باشد، با باز شدنش جریان از راه دیگر ادامه می‌دهد و حفاظت بی‌اثر می‌شود.",
                "برق بوبین فقط از یک مسیر می‌آید یا یک راه دیگر هم دارد؟", Severity.WARNING, DiagClass.MISTAKE, "thermal", hl)
        }
        return out
    }

    /** Failed lesson tests the engine proved, reported only when every planned wiring step is already done. */
    private fun lessonBehaviour(s: CircuitSnapshot, lesson: LessonProfile?): List<Diagnosis> {
        if (lesson == null || s.checks.isEmpty() || lesson.next(s) != null) return emptyList()
        return s.failedChecks().filter { !it.title.contains("بی‌متال") }.map { c ->
            val safety = c.title.startsWith("ایمنی")
            Diagnosis("check:${c.title.hashCode()}", if (safety) "مشکل ایمنی در مدار" else "رفتار مدار درست نیست", "نتیجهٔ آزمون: ${c.title}", null, null, null,
                "همهٔ اتصال‌های معمول این درس انجام شده ولی آزمون شبیه‌ساز برقرار نیست: ${c.title}.",
                listOf("شبیه‌ساز این رفتار را بررسی کرد و نتیجه ناموفق بود: ${c.title}"), 0.8f,
                "اتصال‌ها را یکی‌یکی مقایسه کن؛ مخصوصاً نوع کنتاکت (باز یا بسته) و ترتیب قرارگیری در مسیر فرمان.",
                "رفتار مدار از ترتیب و نوع کنتاکت‌ها در مسیر بوبین می‌آید؛ اگر یکی را اشتباه ببندیم، آزمون برقرار نمی‌شود.",
                "این رفتار از کدام قسمت مسیر فرمان می‌آید؟", if (safety) Severity.WARNING else Severity.NOTICE, if (safety) DiagClass.DANGER else DiagClass.FAULT,
                "troubleshooting", safetyFirst = safety)
        }
    }

    /** First control-path part where voltage is present on one terminal of a switching pair but not on the other. */
    fun frontier(s: CircuitSnapshot): Pair<String, HighlightTarget>? {
        for (p in s.parts) for ((a, b) in SWITCH_PAIRS[p.kind].orEmpty()) {
            if (p.kind == "CONTACTOR" || p.kind == "MCB3" || p.kind == "MCCB") continue
            val hotA = s.labelsAt(p.id, a).any { it.startsWith("L") }
            val hotB = s.labelsAt(p.id, b).any { it.startsWith("L") }
            if (hotA != hotB) {
                val last = if (hotA) a else b; val cold = if (hotA) b else a
                return "برق تا ترمینال $last ${p.title} می‌رسد ولی روی $cold نیست" to HighlightTarget.Terminal(p.id, cold)
            }
        }
        return null
    }

    // ---- classification of a freshly added wire ---------------------------------------------------------------

    /** Wires that bypass or shortcut the device they leave from (both ends on one switching pair). */
    fun bypassOf(s: CircuitSnapshot, w: WireSnap): Diagnosis? {
        if (w.a != w.b) return null
        val p = s.part(w.a) ?: return null
        val pair = SWITCH_PAIRS[p.kind].orEmpty().firstOrNull { (x, y) -> (w.at == x && w.bt == y) || (w.at == y && w.bt == x) } ?: return null
        val name = when (p.kind) { "CONTACTOR" -> if (pair.first == "A1") "بوبین" else "کنتاکت 13-14"; "START", "STOP" -> "شستی"; "THERMAL" -> "کنتاکت بی‌متال"; "AUX" -> "کنتاکت کمکی"; else -> "کلید" }
        val topic = when (p.kind) { "CONTACTOR" -> "contactor"; "START", "STOP" -> "start_stop"; "THERMAL" -> "thermal"; "AUX" -> "no_nc"; else -> "fuse_mcb" }
        return Diagnosis("bypass:${w.key}", "سیم از روی قطعه عبور کرده", "بین ${pair.first} و ${pair.second} ${p.title}", p.id, p.title, w.at,
            "این سیم دو سر $name را مستقیم به هم وصل می‌کند و کار آن را بی‌اثر می‌کند.", listOf("هر دو سر سیم روی دو ترمینال یک قطعه است (${pair.first} و ${pair.second})"),
            0.85f, "این سیم را بردار و هر ترمینال را به مسیر مناسب خودش وصل کن.", "هر قطعهٔ کلیدزنی باید بین دو نقطهٔ مدار قرار بگیرد، نه این‌که دو سرش به هم وصل شود.",
            "دو سر این سیم به کجا وصل است؟", Severity.WARNING, DiagClass.MISTAKE, topic, listOf(HighlightTarget.Terminal(p.id, w.at), HighlightTarget.Terminal(p.id, w.bt)))
    }

    /** Phase wired onto a neutral bar, or a button side wired to neutral, etc. Heuristic: confidence stays below 0.85. */
    fun suspicious(s: CircuitSnapshot, w: WireSnap): Diagnosis? {
        for ((id, t, oid, ot) in listOf(Quad(w.a, w.at, w.b, w.bt), Quad(w.b, w.bt, w.a, w.at))) {
            val p = s.part(id) ?: continue
            val q = s.part(oid) ?: continue
            // control contacts and button terminals are not switched on the neutral side in these lessons
            if (p.kind in listOf("START", "STOP") && (q.kind == "NBAR" || (q.kind == "GLAND" && ot == "N")))
                return Diagnosis("btn_neutral:${w.key}", "شستی به نول وصل شده", "ترمینال $t ${p.title}", p.id, p.title, t,
                    "ترمینال $t شستی به نول رسیده؛ در این مدار شستی باید در مسیر فاز به بوبین باشد.", listOf("یک سر شستی به نول وصل شده است"), 0.7f,
                    "شستی را در مسیر فاز و پیش از بوبین ببند.", "کلیدزنی فرمان را معمولاً روی فاز انجام می‌دهیم تا با قطع کلید، بوبین کاملاً بی‌برق شود.",
                    "شستی روی فاز است یا نول؟", Severity.NOTICE, DiagClass.MISTAKE, "start_stop", listOf(HighlightTarget.Terminal(p.id, t)))
            // control power taken straight from the cable, skipping the breaker
            if (q.kind == "GLAND" && ot in Nets.PHASES && p.kind in listOf("START", "STOP", "CONTACTOR", "MOTOR") && s.parts.any { it.kind in listOf("MCB1", "MCB3", "MCCB") })
                return Diagnosis("no_breaker:${w.key}", "فاز بدون حفاظت", "ترمینال $t ${p.title}", p.id, p.title, t,
                    "فاز کابل مستقیم به ${p.title} رفته و از کلید حفاظتی عبور نکرده است.", listOf("سیم از ترمینال $ot کابل مستقیم به ${p.title} می‌رسد", "در تابلو کلید حفاظتی وجود دارد"), 0.75f,
                    "فاز را اول به ورودی مینیاتوری و بعد از خروجی آن به بقیهٔ مدار ببر.", "کلید حفاظتی باید اولین قطعه روی مسیر فاز باشد تا بتواند مدار را در خطا قطع کند و هنگام کار بی‌برقش کند.",
                    "اولین قطعه‌ای که فاز باید از آن عبور کند چیست؟", Severity.WARNING, DiagClass.MISTAKE, "protection_circuits", listOf(HighlightTarget.Terminal(p.id, t)), safetyFirst = true)
        }
        return null
    }

    private data class Quad(val a: Int, val b: String, val c: Int, val d: String)
}
