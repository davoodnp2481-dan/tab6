package com.industrial.simulator.cabinet.teacher

/**
 * Decides, for every situation, whether to speak, what to say and how. It never picks a fixed message per event:
 * it weighs the student's level, how often the same mistake happened, what was said recently, whether the
 * student is busy, and the settings. Silence is a normal answer.
 */
class TeacherBrain(
    private val config: () -> TeacherConfig,
    private val memory: TeacherMemory,
    private val knowledge: KnowledgeBase,
    private val dialogue: TeacherDialogue,
    private val rules: TeacherRules,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mistakeCount = HashMap<String, Int>()
    private val spokenAt = HashMap<String, Long>()
    private val recentTexts = LinkedHashMap<String, Long>()
    private val actions = ArrayDeque<Long>()
    private var lastSpokenAt = 0L
    private var idleOffers = 0
    private var hintLevel = 0
    private var hintFor: String? = null
    private var lastTopic: String? = null
    private var lastDiag: Diagnosis? = null
    private var pendingAnswer: String? = null
    private var gridExplained = false
    private val explainCount = HashMap<String, Int>()
    val awaitingAnswer: Boolean get() = pendingAnswer != null

    /** Fraction of the key words of [expected] that appear (by 4-letter stem) in the learner's typed [given] answer. */
    internal fun answerScore(given: String, expected: String): Float {
        val stop = setOf("است", "این", "که", "برای", "را", "با", "از", "به", "در", "یک", "هم", "یا", "باید", "می", "شود", "های", "تا")
        fun words(s: String) = KnowledgeBase.normalize(s).split(' ').filter { it.length >= 3 && it !in stop }
        val key = words(expected).distinct()
        val got = words(given)
        if (key.isEmpty() || got.isEmpty()) return 0f
        val hit = key.count { k -> got.any { g -> g == k || (minOf(g.length, k.length) >= 4 && g.take(4) == k.take(4)) } }
        return hit.toFloat() / key.size
    }
    private var lastText: String? = null
    private var lastHighlights: List<HighlightTarget> = emptyList()
    private var motorPraisedRun = false
    private val pickedQuestions = HashSet<String>()
    var lastSession: SessionInfo = SessionInfo(true, 0); private set

    fun level(p: LearningProfile = memory.profile()): Level = when (config().detail) {
        DetailPref.AUTO -> p.level; DetailPref.BASIC -> Level.BASIC; DetailPref.MID -> Level.MID; DetailPref.ADVANCED -> Level.ADVANCED
    }

    fun isBurst(now: Long): Boolean {
        while (actions.isNotEmpty() && now - actions.first() > rules.burstWindowMs) actions.removeFirst()
        return actions.size >= rules.burstEvents
    }

    /** Called when the controller actually sent a response to the speaker. */
    fun markSpoken(r: TeacherResponse) {
        val now = clock()
        if (!r.speak) return
        lastSpokenAt = now
        spokenAt[r.key.ifEmpty { r.topic ?: r.eventType?.name ?: "general" }] = now
        recentTexts[r.text] = now
        while (recentTexts.size > 40) recentTexts.remove(recentTexts.keys.first())
        lastText = r.text; lastTopic = r.topic ?: lastTopic
        if (r.highlights.isNotEmpty()) lastHighlights = r.highlights
    }

    // ---- gate: the single place where "may I speak now?" is decided -------------------------------------------

    private fun gate(r: TeacherResponse, bypassAllows: Boolean = false): TeacherResponse {
        if (!r.speak) return r
        val cfg = config(); val now = clock()
        fun no(why: String) = r.copy(speak = false, reason = why)
        if (!cfg.enabled) return no("disabled")
        val key = r.key.ifEmpty { r.topic ?: r.eventType?.name ?: "general" }
        if (!r.direct) {
            if (!cfg.autoSpeech) return no("auto_speech_off")
            if (cfg.muted) return no("muted")
            if (r.priority != Priority.CRITICAL) {
                if (!bypassAllows && !rules.allows(r.priority)) return no("intervention_level")
                if (isBurst(now)) return no("student_busy")
                if (now - lastSpokenAt < rules.minGapMs) return no("min_gap")
                spokenAt[key]?.let { if (now - it < rules.topicCooldownMs) return no("topic_cooldown") }
            }
            recentTexts[r.text]?.let { if (now - it < (if (r.priority == Priority.CRITICAL) 20_000L else rules.dedupeMs)) return no("duplicate") }
        }
        return r.copy(estimatedMs = TeacherResponse.estimate(r.text, cfg.rate), reason = if (r.direct) "requested" else "speak")
    }

    // ---- events ----------------------------------------------------------------------------------------------------

    fun onEvent(e: TeacherEvent, snap: CircuitSnapshot?, diags: List<Diagnosis>, lesson: LessonProfile?): TeacherResponse {
        val now = e.timestamp
        if (e.eventType in TeacherObserver.ACTIVITY) actions.addLast(now)
        if (!config().enabled) return TeacherResponse.silent("disabled", e.eventType)
        val profile = memory.profile(); val lv = level(profile)
        return when (e.eventType) {
            EventType.SESSION_START -> {
                lastSession = memory.startSession()
                val p = memory.profile()
                val text = dialogue.greeting(if (lastSession.isNew) p.copy(sessions = 1) else p, lastSession.daysAway)
                gate(TeacherResponse(true, Reaction.GREETING, text, lv, Tone.FRIENDLY, Priority.PRAISE, eventType = e.eventType, key = "greeting"), bypassAllows = true)
            }
            EventType.WIRE_SHORT -> critical(e, e.diagnosis)
            EventType.SIM_FAULT -> if (e.metadata["fatal"] == "true") critical(e, e.diagnosis) else mistake(e, e.diagnosis, lv)
            EventType.WIRE_SUSPECT -> mistake(e, e.diagnosis, lv)
            EventType.COIL_DROPPED -> if (e.metadata["afterRelease"] == "true") mistake(e, diags.firstOrNull { it.id == "selfhold_missing:${e.componentId}" }, lv)
                else TeacherResponse.silent("expected_release", e.eventType)
            EventType.PROTECTION_TRIPPED -> {
                val d = diags.firstOrNull { it.id == "prot:${e.componentId}" }
                if (d == null) TeacherResponse.silent("no_evidence", e.eventType) else explain(e, d, lv, Priority.EXPLAIN)
            }
            EventType.WRONG_PART -> wrongPart(e, lv)
            EventType.WIRE_CORRECT -> praiseWire(e, snap, lesson, lv)
            EventType.MISTAKE_FIXED -> {
                memory.recordSuccess(e.metadata["topic"] ?: "troubleshooting")
                gate(TeacherResponse(true, Reaction.PRAISE, dialogue.say("praise_fixed"), lv, Tone.ENCOURAGING, Priority.PRAISE, eventType = e.eventType, key = "fixed"))
            }
            EventType.SIM_STARTED -> { motorPraisedRun = false
                gate(TeacherResponse(true, Reaction.SIM_REPORT, dialogue.say("sim_start"), lv, Tone.FRIENDLY, Priority.PRAISE, eventType = e.eventType, key = "sim_start")) }
            EventType.COIL_PULLED -> gate(TeacherResponse(true, Reaction.SIM_REPORT, dialogue.say("sim_coil_on"), lv, Tone.CALM, Priority.INFO, eventType = e.eventType, key = "coil_on"))
            EventType.MOTOR_RUNNING -> {
                if (!motorPraisedRun && diags.none { it.severity >= Severity.WARNING }) { motorPraisedRun = true; memory.recordSuccess("motor_start") }
                if (diags.any { it.severity >= Severity.WARNING }) TeacherResponse.silent("faults_present", e.eventType)
                else gate(TeacherResponse(true, Reaction.SIM_REPORT, dialogue.say("sim_motor_on"), lv, Tone.ENCOURAGING, Priority.PRAISE, eventType = e.eventType, topic = "motor_start", key = "motor_on"))
            }
            EventType.PROBE_USED -> { memory.recordSuccess("testing_commissioning"); TeacherResponse.silent("noted", e.eventType) }
            EventType.CIRCUIT_COMPLETED -> {
                val lesson0 = e.metadata["lesson"] ?: "free"
                val unaided = e.metadata["unaided"] == "true"
                memory.recordCompletion(lesson0, true, unaided)
                gate(TeacherResponse(true, Reaction.EVALUATION, dialogue.say(if (unaided) "praise_unaided" else "praise_complete"), lv, Tone.ENCOURAGING, Priority.DIRECT, eventType = e.eventType, direct = true, key = "complete"))
            }
            EventType.ATTEMPT_FAILED -> {
                memory.recordCompletion(e.metadata["lesson"] ?: "free", false, false)
                memory.recordMistake(e.metadata["topic"] ?: "troubleshooting")
                val item = e.metadata["failed"]?.substringBefore('|').orEmpty()
                gate(TeacherResponse(true, Reaction.EVALUATION, dialogue.say("eval_failed", mapOf("item" to item)), lv, Tone.CALM, Priority.DIRECT, eventType = e.eventType,
                    topic = e.metadata["topic"], direct = true, key = "attempt"))
            }
            EventType.IDLE -> idle(e, diags, lv)
            else -> TeacherResponse.silent("no_reaction", e.eventType)
        }
    }

    private fun critical(e: TeacherEvent, d: Diagnosis?): TeacherResponse {
        if (d == null) return TeacherResponse.silent("no_evidence", e.eventType)
        val n = (mistakeCount[d.id] ?: 0) + 1; mistakeCount[d.id] = n
        memory.recordMistake(d.topic)
        lastDiag = d; lastTopic = d.topic
        val text = dialogue.forDiagnosis(d, if (n > 1) TeachMode.SOLVE else TeachMode.TEACH, level())
        return gate(TeacherResponse(true, Reaction.WARNING, text, level(), Tone.ALERT, Priority.CRITICAL, eventType = e.eventType, highlights = d.highlights, diagnosis = d,
            topic = d.topic, mode = TeachMode.TEACH, key = "crit:${d.id}"))
    }

    /** Which tutoring style: depends on the level and on how often this exact mistake happened. */
    fun modeFor(level: Level, n: Int, confidence: Float): TeachMode {
        val m = when (level) {
            Level.BASIC -> if (n <= 1) TeachMode.TEACH else TeachMode.SOLVE
            Level.MID -> if (n <= 1) TeachMode.HINT else if (n == 2) TeachMode.TEACH else TeachMode.SOLVE
            Level.ADVANCED -> if (n <= 2) TeachMode.HINT else if (n == 3) TeachMode.TEACH else TeachMode.SOLVE
        }
        return if (confidence < 0.6f && m == TeachMode.SOLVE) TeachMode.TEACH else m
    }

    /** The explaining level for one topic: each topic has its own level (unless the student fixed a level in the settings). */
    private fun levelFor(topic: String, lv: Level) = if (config().detail == DetailPref.AUTO) memory.topicLevel(topic, lv) else lv

    private fun mistake(e: TeacherEvent, d0: Diagnosis?, lv0: Level): TeacherResponse {
        if (d0 == null) return TeacherResponse.silent("no_evidence", e.eventType)
        val d: Diagnosis = d0; val lv = levelFor(d.topic, lv0)
        val n = (mistakeCount[d.id] ?: 0) + 1; mistakeCount[d.id] = n
        memory.recordMistake(d.topic)
        lastDiag = d; lastTopic = d.topic
        if (d.confidence < 0.5f && config().intervention != Intervention.HIGH) return TeacherResponse.silent("low_confidence", e.eventType)
        val mode = modeFor(lv, n, d.confidence)
        val body = dialogue.forDiagnosis(d, mode, lv)
        val text = if (n >= 2) dialogue.say("mistake_repeat", mapOf("n" to "$n")) + " " + body else body
        return gate(TeacherResponse(true, if (mode == TeachMode.HINT) Reaction.HINT else Reaction.EXPLANATION, text, lv, Tone.CALM, Priority.MISTAKE,
            eventType = e.eventType, highlights = d.highlights, diagnosis = d, topic = d.topic, mode = mode, key = "m:${d.id}"))
    }

    private fun explain(e: TeacherEvent, d: Diagnosis, lv0: Level, p: Priority): TeacherResponse {
        val lv = levelFor(d.topic, lv0)
        lastDiag = d; lastTopic = d.topic
        return gate(TeacherResponse(true, Reaction.EXPLANATION, dialogue.forDiagnosis(d, TeachMode.TEACH, lv), lv, Tone.CALM, p, eventType = e.eventType,
            highlights = d.highlights, diagnosis = d, topic = d.topic, mode = TeachMode.TEACH, key = "e:${d.id}"))
    }

    private fun wrongPart(e: TeacherEvent, lv: Level): TeacherResponse {
        val kind = e.componentType ?: return TeacherResponse.silent("unknown_part", e.eventType)
        val n = e.metadata["count"]?.toIntOrNull() ?: 1
        val topic = KnowledgeBase.topicOfPart(kind)
        memory.recordMistake(topic)
        val title = TITLES[kind] ?: "این قطعه"
        val base = dialogue.say(if (n >= 2) "wrong_part_repeat" else "wrong_part", mapOf("part" to title))
        val extra = if (n >= 2) dialogue.partFunction(kind, title, lv) else null
        val hl = e.componentId?.let { listOf<HighlightTarget>(HighlightTarget.Part(it)) }.orEmpty()
        return gate(TeacherResponse(true, Reaction.EXPLANATION, listOfNotNull(base, extra).joinToString(" "), lv, Tone.CALM, Priority.EXPLAIN, eventType = e.eventType,
            highlights = hl, topic = topic, mode = TeachMode.HINT, key = "wrong:$kind"))
    }

    private fun praiseWire(e: TeacherEvent, snap: CircuitSnapshot?, lesson: LessonProfile?, lv: Level): TeacherResponse {
        memory.recordSuccess(e.metadata["topic"] ?: "wiring_method")
        val now = clock()
        if (now - (spokenAt["praise"] ?: 0L) < rules.praiseGapMs) return TeacherResponse.silent("praise_cooldown", e.eventType)
        val next = if (snap != null && lesson != null && lv == Level.BASIC) lesson.next(snap)?.let { snap.part(snap.partsOf(it.b.kind).getOrNull(it.b.index)?.id)?.title } else null
        val text = if (next != null) dialogue.say("praise_next", mapOf("next" to next)) else dialogue.say("praise_step")
        return gate(TeacherResponse(true, Reaction.PRAISE, text, lv, Tone.ENCOURAGING, Priority.PRAISE, eventType = e.eventType, key = "praise"))
    }

    private fun idle(e: TeacherEvent, diags: List<Diagnosis>, lv: Level): TeacherResponse {
        if (idleOffers >= rules.maxIdleOffersPerSession) return TeacherResponse.silent("idle_limit", e.eventType)
        idleOffers++
        return gate(TeacherResponse(true, Reaction.IDLE_OFFER, dialogue.say(if (idleOffers == 1) "idle_offer" else "idle_offer_second"), lv, Tone.FRIENDLY, Priority.EXPLAIN, eventType = e.eventType, key = "idle"))
    }

    // ---- direct requests (buttons) ------------------------------------------------------------------------------

    /** [external] = the existing troubleshooting tutor of the lessons, used when a hidden fault was injected. */
    fun onHelp(kind: HelpKind, snap: CircuitSnapshot?, diags: List<Diagnosis>, lesson: LessonProfile?, selectedPart: Int? = null, external: ((Int) -> String?)? = null, userText: String? = null): TeacherResponse {
        val lv = level()
        fun direct(text: String, reaction: Reaction, topic: String? = null, d: Diagnosis? = null, mode: TeachMode? = null, tone: Tone = Tone.FRIENDLY, hl: List<HighlightTarget> = d?.highlights.orEmpty()) =
            gate(TeacherResponse(true, reaction, text, lv, tone, Priority.DIRECT, eventType = EventType.HELP_REQUESTED, highlights = hl, diagnosis = d, topic = topic, mode = mode, direct = true, key = "help:$kind"))
        val actionable = diags.filter { it.cls != DiagClass.INFO }
        val top = actionable.firstOrNull()
        if (kind == HelpKind.ANSWER) {
            val a = pendingAnswer ?: return direct("الان سؤالی از تو نپرسیده‌ام. اگه خواستی، دکمهٔ «می‌دونی که ...؟» رو بزن.", Reaction.ANSWER)
            pendingAnswer = null
            val ratio = answerScore(userText.orEmpty(), a)
            val verdict = when {
                ratio >= 0.5f -> "آفرین، پاسخت درسته."
                ratio >= 0.2f -> "نزدیک شدی، ولی کامل نیست."
                else -> "پاسخت با جواب درست فرق داشت، ناراحت نباش."
            }
            return direct("$verdict ${dialogue.say("answer_intro")} $a", Reaction.ANSWER, lastTopic, tone = if (ratio >= 0.5f) Tone.ENCOURAGING else Tone.FRIENDLY)
        }
        pendingAnswer?.let { a ->
            if (kind == HelpKind.GUIDE || kind == HelpKind.EXAMPLE || kind == HelpKind.CAUSE) { pendingAnswer = null; return direct(dialogue.say("answer_intro") + " " + a, Reaction.ANSWER, lastTopic) }
        }
        return when (kind) {
            HelpKind.GUIDE -> {
                val id = top?.id ?: "none"
                if (hintFor != id) { hintFor = id; hintLevel = 0 }
                hintLevel = minOf(3, hintLevel + 1)
                memory.recordHint(top?.topic); memory.recordHintKind(top?.topic, TeachMode.values()[hintLevel - 1].name)
                lesson?.let { memory.addLessonHint(it.id) }
                val ext = if (snap?.troubleshooting == true) external?.invoke(hintLevel) else null
                when {
                    ext != null -> direct(ext, Reaction.HINT, "troubleshooting", mode = TeachMode.values()[hintLevel - 1])
                    top != null -> { lastDiag = top; lastTopic = top.topic
                        direct(dialogue.forDiagnosis(top, TeachMode.values()[hintLevel - 1], lv), Reaction.HINT, top.topic, top, TeachMode.values()[hintLevel - 1], Tone.CALM) }
                    snap != null && lesson != null && lesson.next(snap) != null -> {
                        val l = lesson.next(snap)!!
                        direct(nextStepText(snap, lesson, l, lv), Reaction.HINT, l.topic, hl = stepHighlights(snap, l))
                    }
                    snap != null && snap.failedChecks().isNotEmpty() ->
                        direct("همهٔ اتصال‌های معمول انجام شده، ولی این رفتار هنوز درست نیست: ${snap.failedChecks().first().title}. نوع کنتاکت‌ها و ترتیبشون توی مسیر فرمان رو دوباره نگاه کن.", Reaction.HINT)
                    else -> direct(dialogue.say("no_diag"), Reaction.HINT)
                }
            }
            HelpKind.SOLUTION -> {
                val d = top ?: lastDiag
                if (d == null) direct(dialogue.say("no_diag"), Reaction.ANSWER) else { lastDiag = d; direct(dialogue.forDiagnosis(d, TeachMode.SOLVE, lv), Reaction.ANSWER, d.topic, d, TeachMode.SOLVE, Tone.CALM) }
            }
            HelpKind.CAUSE -> {
                val ext = if (snap?.troubleshooting == true) external?.invoke(2) else null
                when {
                    ext != null -> direct(ext, Reaction.EXPLANATION, "troubleshooting", mode = TeachMode.TEACH)
                    top != null -> { lastDiag = top; lastTopic = top.topic; direct(dialogue.forDiagnosis(top, TeachMode.TEACH, lv), Reaction.EXPLANATION, top.topic, top, TeachMode.TEACH, Tone.CALM) }
                    else -> direct(dialogue.say("no_diag"), Reaction.EXPLANATION)
                }
            }
            HelpKind.PART_FUNCTION -> {
                val p = snap?.part(selectedPart)
                if (p == null) direct(dialogue.say("pick_part"), Reaction.ANSWER)
                else { val t = KnowledgeBase.topicOfPart(p.kind); lastTopic = t
                    direct(dialogue.partFunction(p.kind, p.title, lv) ?: dialogue.say("pick_part"), Reaction.ANSWER, t, hl = listOf(HighlightTarget.Part(p.id))) }
            }
            HelpKind.CHECK -> {
                if (top != null) { lastDiag = top; lastTopic = top.topic
                    val prog = if (snap != null && lesson != null && lesson.expected.isNotEmpty()) dialogue.say("progress", mapOf("done" to "${lesson.done(snap).size}", "total" to "${lesson.active(snap).size}")) + " " else ""
                    direct(prog + dialogue.forDiagnosis(top, if (lv == Level.BASIC) TeachMode.TEACH else TeachMode.HINT, lv), Reaction.EXPLANATION, top.topic, top, tone = Tone.CALM) }
                else if (snap != null && snap.failedChecks().isNotEmpty()) {
                    // the engine's own tests decide: never say "all fine" while one of them fails
                    val nx = lesson?.next(snap)
                    if (nx != null) direct(nextStepText(snap, lesson, nx, lv, pending = true), Reaction.EXPLANATION, nx.topic, hl = stepHighlights(snap, nx), tone = Tone.CALM)
                    else direct("هنوز این رفتار مدار درست نیست: ${snap.failedChecks().first().title}. مسیر فرمان رو از فاز تا بوبین دوباره دنبال کن.", Reaction.EXPLANATION, tone = Tone.CALM)
                }
                else direct(dialogue.say("check_ok") + " " + dialogue.say("no_diag"), Reaction.EXPLANATION)
            }
            HelpKind.EXAMPLE -> {
                val t = lastTopic ?: top?.topic ?: lesson?.topics?.firstOrNull()
                val ex = t?.let { dialogue.example(it, lv) }
                if (ex == null) direct(dialogue.say("example_none"), Reaction.ANSWER) else direct(ex, Reaction.ANSWER, t)
            }
            HelpKind.SIMPLER, HelpKind.EXPERT -> {
                val t = lastTopic ?: top?.topic ?: lesson?.topics?.firstOrNull()
                val target = if (kind == HelpKind.SIMPLER) lv.lower() else lv.higher()
                val txt = t?.let { dialogue.topicExplanation(it, target, false) }
                if (txt == null) direct(dialogue.say("example_none"), Reaction.ANSWER)
                else direct(dialogue.say(if (kind == HelpKind.SIMPLER) "simple_prefix" else "expert_prefix") + " " + txt, Reaction.ANSWER, t)
            }
            HelpKind.QUESTION -> {   // "می‌دونی که …؟": a fact, then the learner answers with the two buttons (yes / explain)
                val pool = (memory.weakTopics() + lesson?.topics.orEmpty() + knowledge.topicsWithQuestions()).distinct().filter { dialogue.didYouKnow(it, lv) != null }
                val t = pool.firstOrNull { it !in pickedQuestions } ?: pool.firstOrNull()
                val q = t?.let { dialogue.didYouKnow(it, lv) }
                if (t == null || q == null) direct(dialogue.say("nothing_to_ask"), Reaction.ANSWER)
                else { pickedQuestions += t; pendingAnswer = null; lastTopic = t; direct(q, Reaction.QUESTION, t) }
            }
            HelpKind.EXPLAIN -> {
                val t = lastTopic ?: top?.topic ?: lesson?.topics?.firstOrNull()
                if (t == null) direct(dialogue.say("example_none"), Reaction.ANSWER)
                else {
                    val n = (explainCount[t] ?: 0) + 1; explainCount[t] = n
                    memory.recordHint(t)
                    val txt = when (n) {
                        1 -> dialogue.topicExplanation(t, levelFor(t, lv).lower(), true)
                        2 -> dialogue.example(t, lv) ?: dialogue.topicExplanation(t, Level.BASIC, true)
                        else -> dialogue.topicExplanation(t, Level.BASIC, true)
                    }
                    lastTopic = t
                    if (txt == null) direct(dialogue.say("example_none"), Reaction.ANSWER) else direct(txt, Reaction.ANSWER, t, tone = Tone.CALM)
                }
            }
            HelpKind.KNOWN -> { memory.recordSuccess(lastTopic ?: "wiring_method"); TeacherResponse.silent("known") }
            HelpKind.ANSWER -> TeacherResponse.silent("answer")
            HelpKind.MUTE -> direct(dialogue.say("muted_on"), Reaction.ANSWER)
            HelpKind.UNMUTE -> direct(dialogue.say("muted_off"), Reaction.ANSWER)
            HelpKind.REPEAT -> lastText?.let { direct(it, Reaction.ANSWER, lastTopic, hl = lastHighlights) } ?: direct(dialogue.say("repeat_none"), Reaction.ANSWER)
            HelpKind.STOP -> TeacherResponse.silent("stopped")
        }
    }

    /** Name of the n-th part of a kind; "شمارهٔ ۲" is added when the cabinet holds several of them. */
    private fun partName(snap: CircuitSnapshot, r: PartRef): String {
        val list = snap.partsOf(r.kind)
        val t = list.getOrNull(r.index)?.title ?: TITLES[r.kind] ?: r.kind
        return if (list.size > 1) "$t شمارهٔ ${r.index + 1}" else t
    }

    /** One wiring step in words, following the squared-sheet order of the standard diagram (top-left, downwards, then right). */
    internal fun nextStepText(snap: CircuitSnapshot, lesson: LessonProfile, l: ExpectedLink, lv: Level, pending: Boolean = false): String {
        val sb = StringBuilder()
        if (!gridExplained && lv == Level.BASIC) {
            gridExplained = true
            sb.append("نقشهٔ استاندارد این مدار رو مثل یه برگهٔ شطرنجی تصور کن که هر قطعه یه خونه داره. از بالا سمت چپ شروع می‌کنیم، به پایین میایم و بعد می‌ریم ستون بعدی سمت راست. ")
        }
        sb.append(if (pending) "هنوز این مرحله مونده: " else "مرحلهٔ بعد: ")
        sb.append("ترمینال ${l.at} ${partName(snap, l.a)} را به ")
        sb.append(if (l.bt == "*") "شینهٔ نول" else "ترمینال ${l.bt} ${partName(snap, l.b)}").append(" وصل کن.")
        lesson.cellOf(l.a, l.at)?.let { if (lv == Level.BASIC) sb.append(" (خونهٔ ستون ${it.col + 1}، ردیف ${it.row + 1})") }
        return sb.toString()
    }

    internal fun stepHighlights(snap: CircuitSnapshot, l: ExpectedLink): List<HighlightTarget> {
        val a = snap.partsOf(l.a.kind).getOrNull(l.a.index); val b = snap.partsOf(l.b.kind).getOrNull(l.b.index)
        return listOfNotNull(a?.let { HighlightTarget.Terminal(it.id, l.at) }, if (l.bt == "*") b?.let { HighlightTarget.Part(it.id) } else b?.let { HighlightTarget.Terminal(it.id, l.bt) })
    }

    companion object {
        val TITLES = mapOf("MCB1" to "مینیاتوری تک‌پل", "MCB3" to "مینیاتوری سه‌پل", "CONTACTOR" to "کنتاکتور", "AUX" to "کنتاکت کمکی", "THERMAL" to "بی‌متال", "TIMER" to "تایمر",
            "MCCB" to "کلید اتوماتیک", "RCD" to "محافظ جان", "LAMP" to "چراغ سیگنال", "VOLT" to "ولت‌متر", "START" to "شستی استارت", "STOP" to "شستی استپ", "MOTOR" to "موتور",
            "BLAMP" to "جعبه لامپ", "BSS" to "جعبهٔ استارت و استپ", "BSTART" to "جعبهٔ استارت", "BSTOP" to "جعبهٔ استپ")
    }
}
