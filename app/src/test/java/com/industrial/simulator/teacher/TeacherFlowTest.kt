package com.industrial.simulator.teacher

import com.industrial.simulator.cabinet.*
import com.industrial.simulator.cabinet.teacher.*
import com.industrial.simulator.teacher.Kit.id
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ObserverFlowTest {
    private fun obs(c: Kit.Clock) = TeacherObserver(c) { n -> Lesson.values().firstOrNull { it.name == n }?.let(LessonProfiles::of) }
    private fun snap(c: Cabinet, l: Lesson = Lesson.HOLD) = c.toTeacherSnapshot(l, null, false, emptySet())

    @Test fun correctStepIsRecognisedAndWrongOnesAreNot() {
        val clock = Kit.Clock(); val o = obs(clock); val c0 = Lesson.HOLD.start()
        o.onSnapshot(snap(c0))
        val q = id(c0, Kind.MCB1); val cable = id(c0, Kind.GLAND)
        val ev = o.onSnapshot(snap(c0.connect(cable, "L", q, "1")))
        assertTrue(ev.map { it.eventType }.toString(), ev.any { it.eventType == EventType.WIRE_CORRECT })
        assertTrue(ev.none { it.eventType == EventType.WIRE_SUSPECT || it.eventType == EventType.WIRE_SHORT })
    }

    @Test fun shortCircuitWireRaisesCriticalEventAndRemovingItIsPraised() {
        val clock = Kit.Clock(); val o = obs(clock); val c0 = Lesson.HOLD.start()
        o.onSnapshot(snap(c0)); val cable = id(c0, Kind.GLAND); val n = id(c0, Kind.NBAR)
        val bad = c0.connect(cable, "L", n, "N1")
        val ev = o.onSnapshot(snap(bad)).first { it.eventType == EventType.WIRE_SHORT }
        assertEquals(Severity.CRITICAL, ev.severity); assertNotNull(ev.diagnosis)
        val fixed = o.onSnapshot(snap(c0))
        assertTrue(fixed.any { it.eventType == EventType.MISTAKE_FIXED })
    }

    @Test fun bypassingTheCoilIsASuspectWire() {
        val clock = Kit.Clock(); val o = obs(clock); val c0 = Lesson.HOLD.start(); val km = id(c0, Kind.CONTACTOR)
        o.onSnapshot(snap(c0))
        val ev = o.onSnapshot(snap(c0.connect(km, "A1", km, "A2")))
        assertTrue(ev.any { it.eventType == EventType.WIRE_SUSPECT && it.diagnosis?.topic == "contactor" })
    }

    @Test fun startButtonConnectedToNeutralIsFlaggedWithHedgedConfidence() {
        val clock = Kit.Clock(); val o = obs(clock); val c0 = Lesson.HOLD.start()
        o.onSnapshot(snap(c0))
        val ev = o.onSnapshot(snap(c0.connect(id(c0, Kind.START), "13", id(c0, Kind.NBAR), "N1")))
        val d = ev.first { it.eventType == EventType.WIRE_SUSPECT }.diagnosis!!
        assertTrue(d.confidence < 0.85f)
    }

    @Test fun addingAnUnneededPartInALessonIsAWrongPartButFreeDesignIsNeverJudged() {
        val clock = Kit.Clock(); val o = obs(clock); val c0 = Lesson.JOG.start()
        o.onSnapshot(snap(c0, Lesson.JOG))
        val c1 = c0.add(Kind.TIMER, preferred = id(c0, Kind.RAIL))
        val ev = o.onSnapshot(snap(c1, Lesson.JOG))
        assertTrue(ev.any { it.eventType == EventType.WRONG_PART && it.componentType == "TIMER" })
        val o2 = obs(clock); val f0 = Cabinet().add(Kind.RAIL); o2.onSnapshot(f0.toTeacherSnapshot(null, null, false, emptySet()))
        assertTrue(o2.onSnapshot(f0.add(Kind.TIMER).toTeacherSnapshot(null, null, false, emptySet())).none { it.eventType == EventType.WRONG_PART })
    }

    @Test fun automaticNeutralCoresAreNotReportedAsStudentWires() {
        val clock = Kit.Clock(); val o = obs(clock); val c0 = Cabinet().add(Kind.GLAND)
        o.onSnapshot(c0.toTeacherSnapshot(null, null, false, emptySet()))
        val ev = o.onSnapshot(c0.add(Kind.NBAR).toTeacherSnapshot(null, null, false, emptySet()))
        assertTrue(ev.none { it.eventType == EventType.WIRE_ADDED })
    }

    @Test fun simulationEventsFromTheRealEngine() {
        val cab = Kit.holdWired(); val r = Kit.Runner(cab, Lesson.HOLD); val clock = Kit.Clock(); val o = obs(clock)
        o.onSnapshot(r.design()); val go = "${id(cab, Kind.START)}"
        val types = ArrayList<EventType>()
        types += o.onSnapshot(r.step()).map { it.eventType }
        types += o.onSnapshot(r.step(setOf(go))).map { it.eventType }
        types += o.onSnapshot(r.step()).map { it.eventType }
        assertTrue(types.toString(), EventType.SIM_STARTED in types && EventType.BUTTON_PRESSED in types && EventType.COIL_PULLED in types)
        assertFalse("self-holding circuit must not drop", EventType.COIL_DROPPED in types)
    }

    @Test fun thermalTripIsObservedAndExplainedFromEngineEvidence() {
        val c0 = Lesson.THERMAL.start(); val th = id(c0, Kind.THERMAL)
        val r = Kit.Runner(c0, Lesson.THERMAL); val o = obs(Kit.Clock()); o.onSnapshot(r.design()); o.onSnapshot(r.step())
        r.latched = setOf("$th")
        val s = r.step(); val ev = o.onSnapshot(s)
        assertTrue(ev.any { it.eventType == EventType.PROTECTION_TRIPPED })
        assertTrue(TeacherDiagnostic.analyze(s).any { it.id == "prot:$th" && it.confidence == 1f })
    }

    @Test fun assessmentBecomesCompletionOrFailureEvent() {
        val o = obs(Kit.Clock())
        assertEquals(EventType.CIRCUIT_COMPLETED, o.onAssessment(listOf(CheckSnap("الف", true)), 0, "HOLD").eventType)
        val f = o.onAssessment(listOf(CheckSnap("پس از رها کردن استارت وصل می‌ماند", false)), 1, "HOLD")
        assertEquals(EventType.ATTEMPT_FAILED, f.eventType); assertEquals("self_hold", f.metadata["topic"])
    }

    @Test fun idleIsReportedOnceAndNotEverySecond() {
        val c = Kit.Clock(); val o = obs(c); val rules = TeacherRules()
        assertNull(o.idle(rules.idleAfterMs, rules.idleRepeatMs))
        c.t += 50_000; assertNotNull(o.idle(rules.idleAfterMs, rules.idleRepeatMs))
        c.t += 5_000; assertNull(o.idle(rules.idleAfterMs, rules.idleRepeatMs))
    }

    @Test fun lessonProfileTracksProgress() {
        val c0 = Lesson.HOLD.start(); val p = LessonProfiles.of(Lesson.HOLD)!!
        assertEquals(0, p.done(snap(c0)).size)
        val c1 = c0.connect(id(c0, Kind.GLAND), "L", id(c0, Kind.MCB1), "1")
        assertEquals(1, p.done(snap(c1)).size); assertNotNull(p.next(snap(c1)))
        assertEquals(p.expected.size, p.done(snap(Kit.holdWired())).size)
    }
}

class ControllerFlowTest {
    private fun rig(cfg: TeacherConfig = TeacherConfig(intervention = Intervention.HIGH), voice: FakeVoice = FakeVoice().also { it.autoFinish = true }): Triple<TeacherController, FakeVoice, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val kv = MapKeyValueStore(); val settings = TeacherSettings(kv); settings.update { cfg }
        val c = TeacherController(scope, settings, TeacherMemory(InMemoryTeacherStore()), Kit.knowledge, Kit.personality, voice, null, profileFor = { n -> Lesson.values().firstOrNull { it.name == n }?.let(LessonProfiles::of) })
        return Triple(c, voice, scope)
    }
    private fun waitFor(ms: Long = 4000, cond: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end && !cond()) Thread.sleep(20) }

    @Test fun greetsThenWarnsAboutAShortWithHighlight() {
        val (c, v, scope) = rig(); c.start()
        waitFor { v.spoken.isNotEmpty() }; assertTrue(v.spoken.first().contains("مدار"))
        val c0 = Lesson.HOLD.start()
        c.onSnapshot(c0.toTeacherSnapshot(Lesson.HOLD, null, false, emptySet()))
        c.onSnapshot(c0.connect(id(c0, Kind.GLAND), "L", id(c0, Kind.NBAR), "N1").toTeacherSnapshot(Lesson.HOLD, null, false, emptySet()))
        waitFor { v.spoken.size >= 2 }
        assertTrue(v.spoken.toString(), v.spoken.last().contains("نول") && v.spoken.last().contains("قطع کن"))
        assertTrue(c.highlights.value.isNotEmpty()); assertTrue(c.ui.value.diagnoses.any { it.topic == "short_circuit" })
        c.close(); scope.cancel()
    }

    @Test fun worksWithoutAnyVoiceAndWithoutLanguageModel() {
        val (c, v, scope) = rig(voice = FakeVoice(available = false)); c.start()
        val tv = TeacherVoice(listOf(v)); assertFalse(tv.isAvailable())
        c.say("سلام"); waitFor(500) { false }
        c.request(HelpKind.CHECK); waitFor { c.ui.value.lastText.isNotBlank() }
        assertTrue(c.ui.value.lastText.isNotBlank()); assertFalse(c.ui.value.smartReady)
        c.close(); scope.cancel()
    }

    @Test fun muteStopsAutomaticSpeechButAnalysisContinues() {
        val (c, v, scope) = rig(); c.start(); waitFor { v.spoken.isNotEmpty() }; val before = v.spoken.size
        c.request(HelpKind.MUTE); waitFor { c.settings.value.muted }
        val c0 = Lesson.HOLD.start(); val km = id(c0, Kind.CONTACTOR)
        c.onSnapshot(c0.toTeacherSnapshot(Lesson.HOLD, null, false, emptySet()))
        c.onSnapshot(c0.connect(km, "A1", km, "A2").toTeacherSnapshot(Lesson.HOLD, null, false, emptySet()))
        Thread.sleep(3500)
        assertTrue(v.spoken.drop(before).none { it.contains("بوبین") }); assertTrue(c.ui.value.diagnoses.any { it.id.startsWith("coil_shorted") })
        c.close(); scope.cancel()
    }

    @Test fun llmWordingIsRejectedWhenItInventsATerminal() {
        val base = "کنتاکتور وصل نمی‌شود چون روی A1 فاز نیست."
        assertNull(TeacherPrompt.guard("ترمینال 98 را بررسی کن", base))
        assertNull(TeacherPrompt.guard("this is an english sentence", base))
        assertNull(TeacherPrompt.guard(null, base))
        assertNotNull(TeacherPrompt.guard("به نظر می‌رسه روی A1 فاز نمی‌رسه.", base))
    }
}
