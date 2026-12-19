package com.industrial.simulator.teacher

import com.industrial.simulator.cabinet.*
import com.industrial.simulator.cabinet.teacher.*
import com.industrial.simulator.teacher.Kit.id
import org.junit.Assert.*
import org.junit.Test

/** A scripted voice that records what was spoken and lets the test decide when speech ends. */
class FakeVoice(var available: Boolean = true) : VoiceEngine {
    override val id = "fake"; override val label = "تست"
    val spoken = ArrayList<String>(); var stops = 0
    private var done: ((Boolean) -> Unit)? = null
    var autoFinish = false
    override fun isAvailable() = available
    override fun speak(text: String, tone: Tone, rate: Float, volume: Float, done: (Boolean) -> Unit) { spoken += text; if (autoFinish) done(true) else this.done = done }
    fun finish() { val d = done; done = null; d?.invoke(true) }
    override fun stop() { stops++; done = null }
    override fun release() {}
}

class SpeechManagerTest {
    private fun mgr(v: FakeVoice, clock: Kit.Clock, cfg: TeacherConfig = TeacherConfig()) = TeacherSpeechManager(v, TeacherRules { cfg.intervention }, { cfg }, clock)

    @Test fun onlyOneMessageAtATimeAndLowPriorityIsDroppedNotQueuedForever() {
        val v = FakeVoice(); val c = Kit.Clock(); val m = mgr(v, c)
        assertEquals(TeacherSpeechManager.Result.SPOKEN, m.submit("توضیح اول", Tone.CALM, Priority.EXPLAIN))
        assertEquals(TeacherSpeechManager.Result.DROPPED_BUSY, m.submit("تشویق", Tone.ENCOURAGING, Priority.PRAISE))
        assertEquals(TeacherSpeechManager.Result.QUEUED, m.submit("توضیح دوم", Tone.CALM, Priority.EXPLAIN))
        assertEquals(1, v.spoken.size)
    }

    @Test fun criticalCutsInAndDuplicatesAreRemoved() {
        val v = FakeVoice(); val c = Kit.Clock(); val m = mgr(v, c)
        m.submit("یک توضیح بلند", Tone.CALM, Priority.EXPLAIN)
        assertEquals(TeacherSpeechManager.Result.SPOKEN, m.submit("خطر اتصال کوتاه", Tone.ALERT, Priority.CRITICAL))
        assertEquals(listOf("یک توضیح بلند", "خطر اتصال کوتاه"), v.spoken); assertTrue(v.stops >= 1)
        assertEquals(TeacherSpeechManager.Result.DROPPED_DUPLICATE, m.submit("خطر اتصال کوتاه", Tone.ALERT, Priority.CRITICAL))
    }

    @Test fun quietGapIsKeptBetweenMessages() {
        val v = FakeVoice(); val c = Kit.Clock(); val m = mgr(v, c)
        m.submit("اول", Tone.CALM, Priority.EXPLAIN); v.finish()
        m.submit("دوم", Tone.CALM, Priority.EXPLAIN)
        assertEquals(1, v.spoken.size)
        c.t += 6000; m.tick()
        assertEquals(2, v.spoken.size)
    }

    @Test fun staleQueuedMessagesExpireAndStopClearsEverything() {
        val v = FakeVoice(); val c = Kit.Clock(); val m = mgr(v, c)
        m.submit("اول", Tone.CALM, Priority.EXPLAIN); m.submit("دوم", Tone.CALM, Priority.EXPLAIN)
        c.t += 20_000; m.tick(); v.finish(); m.tick()
        assertEquals(1, v.spoken.size)
        m.stop(); assertFalse(m.speaking)
    }

    @Test fun mutedBlocksAutomaticButNotDirectRequests() {
        val v = FakeVoice(); val c = Kit.Clock(); val m = mgr(v, c, TeacherConfig(muted = true))
        assertEquals(TeacherSpeechManager.Result.DROPPED_MUTED, m.submit("خودکار", Tone.CALM, Priority.EXPLAIN))
        assertEquals(TeacherSpeechManager.Result.SPOKEN, m.submit("درخواست", Tone.CALM, Priority.DIRECT, direct = true))
    }

    @Test fun voiceFallsBackAndTellsTheStudent() {
        val neural = FakeVoice(available = false); val sys = FakeVoice()
        var notice: String? = null
        val v = TeacherVoice(listOf(neural, object : VoiceEngine by sys { override val id = "sys"; override val label = "سیستم" }), { notice = it.notice })
        assertTrue(v.status().fallback); assertTrue(v.status().notice!!.contains("جایگزین"))
        var ok = false; sys.autoFinish = true; v.speak("سلام", Tone.FRIENDLY, 1f, 1f) { ok = it }
        assertTrue(ok); assertNotNull(notice)
        sys.available = false
        val none = TeacherVoice(listOf(neural), {}); var res = true; none.speak("x", Tone.CALM, 1f, 1f) { res = it }
        assertFalse(res)   // no engine at all: the teacher keeps working, text only
    }
}

class BrainTest {
    private fun ev2(t: EventType, now: Long, d: Diagnosis? = null, meta: Map<String, String> = emptyMap(), kind: String? = null, id: Int? = null, sev: Severity = Severity.INFO) =
        TeacherEvent(t, now, id, kind, severity = sev, metadata = meta, diagnosis = d)

    private fun diag(conf: Float = 0.9f, id: String = "x", cls: DiagClass = DiagClass.MISTAKE, sev: Severity = Severity.WARNING, safety: Boolean = false) = Diagnosis(id, "عنوان", "محل", 1, "کنتاکتور", "A1", "علت مشخص است.", listOf("شاهد"), conf,
        "راه حل مشخص.", "توضیح آموزشی.", "یک سرنخ.", sev, cls, "contactor", listOf(HighlightTarget.Terminal(1, "A1")), safety)

    @Test fun newStudentIsGreetedReturningStudentGetsHistory() {
        val rig = Kit.Rig()
        val r = rig.brain.onEvent(ev2(EventType.SESSION_START, rig.clock.t), null, emptyList(), null)
        assertTrue(r.speak); assertEquals(Reaction.GREETING, r.reaction); assertTrue(r.text.contains("مدارآزما"))
        repeat(3) { rig.memory.recordMistake("no_nc") }
        rig.clock.t += 5 * 86_400_000L
        val r2 = Kit.Rig(store = rig.store, clock = rig.clock).brain.onEvent(ev2(EventType.SESSION_START, rig.clock.t), null, emptyList(), null)
        assertTrue(r2.text, r2.text.contains("NO و NC") || r2.text.contains("کنتاکت NO و NC"))
    }

    @Test fun firstMistakeIsGentleAndRepetitionGoesDeeper() {
        val rig = Kit.Rig(); val d = diag()
        val a = rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t, d), null, listOf(d), null)
        assertEquals(TeachMode.TEACH, a.mode) // beginner: the concept first
        rig.brain.markSpoken(a); rig.clock.t += 200_000
        val b = rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t, d), null, listOf(d), null)
        assertEquals(TeachMode.SOLVE, b.mode); assertTrue(b.text.contains("راه‌حل")); assertNotEquals(a.text, b.text)
        assertEquals(d.highlights, b.highlights)
    }

    @Test fun advancedStudentGetsOnlyAClueFirst() {
        val rig = Kit.Rig(TeacherConfig(detail = DetailPref.ADVANCED))
        val a = rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t, diag()), null, emptyList(), null)
        assertEquals(TeachMode.HINT, a.mode); assertFalse(a.text.contains("راه‌حل"))
    }

    @Test fun lowConfidenceUsesHedgingAndNeverClaimsTheAnswer() {
        val rig = Kit.Rig(TeacherConfig(intervention = Intervention.HIGH)); val d = diag(conf = 0.55f)
        val r = rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t, d), null, listOf(d), null)
        assertNotEquals(TeachMode.SOLVE, r.mode)
        assertTrue(r.text, r.text.contains("ابتدا این قسمت را بررسی کن") || r.text.contains("احتمالاً"))
        val rig2 = Kit.Rig(); val quiet = rig2.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig2.clock.t, diag(conf = 0.4f)), null, emptyList(), null)
        assertFalse(quiet.speak); assertEquals("low_confidence", quiet.reason)
    }

    @Test fun silenceRulesMutedBurstGapAndIntervention() {
        val rig = Kit.Rig(); val d = diag()
        rig.config = TeacherConfig(muted = true)
        assertEquals("muted", rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t, d), null, emptyList(), null).reason)
        rig.config = TeacherConfig(autoSpeech = false)
        assertEquals("auto_speech_off", rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t, d), null, emptyList(), null).reason)
        rig.config = TeacherConfig(enabled = false)
        assertFalse(rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t, d), null, emptyList(), null).speak)
        rig.config = TeacherConfig(intervention = Intervention.LOW)
        assertEquals("intervention_level", rig.brain.onEvent(ev2(EventType.MISTAKE_FIXED, rig.clock.t), null, emptyList(), null).reason)
        rig.config = TeacherConfig()
        repeat(7) { rig.brain.onEvent(ev2(EventType.PART_MOVED, rig.clock.t + it * 100), null, emptyList(), null) }
        assertEquals("student_busy", rig.brain.onEvent(ev2(EventType.WIRE_SUSPECT, rig.clock.t + 800, d), null, emptyList(), null).reason)
    }

    @Test fun criticalWarningsBreakThroughBusyButNotTheMuteChoice() {
        val rig = Kit.Rig(); val d = diag(0.97f, "short", DiagClass.DANGER, Severity.CRITICAL, safety = true)
        repeat(8) { rig.brain.onEvent(ev2(EventType.PART_MOVED, rig.clock.t + it * 50), null, emptyList(), null) }
        val r = rig.brain.onEvent(ev2(EventType.WIRE_SHORT, rig.clock.t + 500, d, sev = Severity.CRITICAL), null, listOf(d), null)
        assertTrue(r.speak); assertEquals(Priority.CRITICAL, r.priority); assertEquals(Tone.ALERT, r.tone); assertTrue(r.text.contains("ایمنی"))
        rig.config = TeacherConfig(muted = true)
        val m = rig.brain.onEvent(ev2(EventType.WIRE_SHORT, rig.clock.t + 900, d, sev = Severity.CRITICAL), null, listOf(d), null)
        assertFalse(m.speak); assertTrue(m.text.isNotBlank())   // still shown as text
    }

    @Test fun sameSentenceIsNotRepeatedAndTopicCoolsDown() {
        val rig = Kit.Rig()
        val a = rig.brain.onEvent(ev2(EventType.SIM_STARTED, rig.clock.t), null, emptyList(), null)
        assertTrue(a.speak); rig.brain.markSpoken(a)
        rig.clock.t += 6000
        assertEquals("topic_cooldown", rig.brain.onEvent(ev2(EventType.SIM_STARTED, rig.clock.t), null, emptyList(), null).reason)
    }

    @Test fun idleOfferIsLimitedAndNotRepeatedEndlessly() {
        val rig = Kit.Rig(); val spoken = ArrayList<TeacherResponse>()
        repeat(5) { rig.clock.t += 400_000; val r = rig.brain.onEvent(ev2(EventType.IDLE, rig.clock.t), null, emptyList(), null); if (r.speak) { spoken += r; rig.brain.markSpoken(r) } }
        assertEquals(2, spoken.size); assertNotEquals(spoken[0].text, spoken[1].text)
    }

    @Test fun helpButtonsEscalateHintTeachSolveAndAnswerQuestions() {
        val rig = Kit.Rig(); val d = diag()
        val h1 = rig.brain.onHelp(HelpKind.GUIDE, null, listOf(d), null); val h2 = rig.brain.onHelp(HelpKind.GUIDE, null, listOf(d), null); val h3 = rig.brain.onHelp(HelpKind.GUIDE, null, listOf(d), null)
        assertEquals(listOf(TeachMode.HINT, TeachMode.TEACH, TeachMode.SOLVE), listOf(h1.mode, h2.mode, h3.mode)); assertTrue(h1.direct && h1.speak)
        assertEquals(3, rig.memory.profile().hintsUsed)
        val q = rig.brain.onHelp(HelpKind.QUESTION, null, emptyList(), null); assertEquals(Reaction.QUESTION, q.reaction)
        assertTrue(q.text.startsWith("می‌دونی که"))
        val a = rig.brain.onHelp(HelpKind.EXPLAIN, null, emptyList(), null); assertEquals(Reaction.ANSWER, a.reaction); assertTrue(a.text.isNotBlank())
        assertTrue(rig.brain.onHelp(HelpKind.KNOWN, null, emptyList(), null).speak.not())
        assertEquals(Reaction.ANSWER, rig.brain.onHelp(HelpKind.REPEAT, null, emptyList(), null).reaction)
    }

    @Test fun noFindingMeansNoInventedFault() {
        val rig = Kit.Rig(); val r = rig.brain.onHelp(HelpKind.CAUSE, null, emptyList(), null)
        assertTrue(r.text.contains("قطعاً اشتباه") || r.text.contains("شواهد")); assertNull(r.diagnosis)
    }

    @Test fun partFunctionUsesKnowledgeAtStudentsLevel() {
        val rig = Kit.Rig()
        val snap = CircuitSnapshot(listOf(PartSnap(5, "THERMAL", "بی‌متال", listOf("95", "96"))), emptyList())
        val r = rig.brain.onHelp(HelpKind.PART_FUNCTION, snap, emptyList(), null, selectedPart = 5)
        assertTrue(r.text.contains("اضافه‌بار")); assertEquals(listOf<HighlightTarget>(HighlightTarget.Part(5)), r.highlights)
    }

    @Test fun completionAndFailureUpdateMemoryAndPraiseUnaided() {
        val rig = Kit.Rig()
        val ok = rig.brain.onEvent(ev2(EventType.CIRCUIT_COMPLETED, rig.clock.t, meta = mapOf("unaided" to "true", "lesson" to "HOLD")), null, emptyList(), null)
        assertTrue(ok.text.contains("بدون")); assertEquals(1, rig.memory.profile().completed)
        rig.brain.onEvent(ev2(EventType.ATTEMPT_FAILED, rig.clock.t, meta = mapOf("failed" to "پس از رها کردن استارت وصل می‌ماند", "topic" to "self_hold")), null, emptyList(), null)
        assertEquals(1, rig.memory.profile().failed)
    }
}
