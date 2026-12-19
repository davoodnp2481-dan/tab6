package com.industrial.simulator.teacher

import com.industrial.simulator.cabinet.*
import com.industrial.simulator.cabinet.teacher.*
import com.industrial.simulator.teacher.Kit.id
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class KnowledgeAndSpeechTextTest {
    @Test fun knowledgeHasAllRequiredTopicsInThreeLevels() {
        val k = Kit.knowledge
        val required = listOf("basics", "electrical_basics", "phase_neutral", "earth_protection", "fuse_mcb", "mccb", "contactor", "aux_relay", "thermal", "timer", "start_stop", "no_nc",
            "self_hold", "single_phase", "three_phase", "motor_start", "forward_reverse", "star_delta", "protection_circuits", "troubleshooting", "wiring_method", "terminal_numbering",
            "schematic_reading", "installation", "testing_commissioning")
        for (t in required) { assertTrue("missing $t", k.has(t)); Level.values().forEach { l -> assertTrue("$t $l", k.entries.any { it.topic == t && it.level == l }) } }
    }

    @Test fun searchFindsTopicsByPersianAndLatinWords() {
        assertEquals("self_hold", Kit.knowledge.search("خودنگهدار").first().topic)
        assertEquals("thermal", Kit.knowledge.search("95 96").first().topic)
        assertTrue(Kit.knowledge.search("کنتاکتور بوبین").any { it.topic == "contactor" })
    }

    @Test fun technicalTermsAreSpokenInPersian() {
        fun n(s: String) = SpeechNormalizer.normalize(s)
        assertEquals("ان او", n("NO")); assertEquals("ان سی", n("NC"))
        assertEquals("ای یک", n("A1")); assertEquals("ای دو", n("A2"))
        assertTrue(n("ترمینال 13").contains("سیزده")); assertTrue(n("ترمینال ۱۴").contains("چهارده"))
        assertTrue(n("95-96").contains("نود و پنج تا نود و شش"))
        assertTrue(n("ولتاژ 380V").contains("سیصد و هشتاد ولت"))
        assertEquals("ال یک", n("L1")); assertTrue(n("⚠ خطا").startsWith("خطا"))
        assertFalse(Regex("[A-Za-z0-9]").containsMatchIn(n("کنتاکت NO و A1 و 13-14 و 95 و 96 و KM1")))
    }

    @Test fun chunksKeepPauses() {
        val c = SpeechNormalizer.chunks("سلام. این یک تست است؟ بله!")
        assertEquals(3, c.size); assertTrue(c.all { it.pauseMs > 0 })
    }

    @Test fun memoryLevelsAndClear() {
        val rig = Kit.Rig()
        rig.memory.startSession()
        assertEquals(Level.BASIC, rig.memory.profile().level)
        repeat(3) { rig.memory.recordMistake("no_nc") }
        assertEquals(listOf("no_nc"), rig.memory.profile().weakTopics)
        repeat(3) { rig.memory.recordCompletion("HOLD", true, true); rig.memory.recordSuccess("contactor") }
        assertEquals(Level.MID, rig.memory.profile().level)
        rig.memory.clear()
        assertTrue(rig.memory.profile().isNew && rig.memory.profile().weakTopics.isEmpty())
    }

    @Test fun settingsPersist() {
        val kv = MapKeyValueStore()
        TeacherSettings(kv).update { it.copy(rate = 1.2f, muted = true, intervention = Intervention.LOW, detail = DetailPref.ADVANCED) }
        val s = TeacherSettings(kv).value
        assertEquals(1.2f, s.rate); assertTrue(s.muted); assertEquals(Intervention.LOW, s.intervention); assertEquals(DetailPref.ADVANCED, s.detail)
    }

    @Test fun noSpeechRecognitionOrMicrophoneAnywhere() {
        val banned = Regex("RECORD_AUDIO|SpeechRecognizer|AudioRecord|MediaRecorder|Vosk|Whisper|INTERNET", RegexOption.IGNORE_CASE)
        // comments that merely name the forbidden things are allowed; code and manifest must not use them
        val real = File("src/main").walkTopDown().filter { it.isFile && (it.extension == "kt" || it.name == "AndroidManifest.xml") }.filter { f ->
            f.readLines().filterNot { it.trim().startsWith("//") || it.trim().startsWith("*") || it.trim().startsWith("/*") }.any { banned.containsMatchIn(it) }
        }.map { it.name }.toList()
        assertTrue("forbidden API found in $real", real.isEmpty())
    }
}

class DiagnosticTest {
    @Test fun correctSelfHoldingCircuitHasNoDangerAndNoFault() {
        val r = Kit.Runner(Kit.holdWired(), Lesson.HOLD)
        r.step(); r.step(setOf("${id(r.cab, Kind.START)}")); val snap = r.step()
        val d = TeacherDiagnostic.analyze(snap)
        assertTrue(d.joinToString { it.title }, d.none { it.cls == DiagClass.DANGER || it.cls == DiagClass.FAULT || it.cls == DiagClass.MISTAKE })
    }

    @Test fun phaseToNeutralIsReportedAsShortWithEvidence() {
        val c = Lesson.HOLD.start(); val cable = id(c, Kind.GLAND); val n = id(c, Kind.NBAR)
        val d = TeacherDiagnostic.analyze(c.connect(cable, "L", n, "N1").toTeacherSnapshotPlain())
        val s = d.first()
        assertEquals("short_circuit", s.topic); assertEquals(Severity.CRITICAL, s.severity); assertTrue(s.evidence.isNotEmpty() && s.confidence >= 0.9f && s.safetyFirst)
    }

    @Test fun missingSelfHoldIsDiagnosedOnlyAfterTheCoilDropsOnRelease() {
        val cab = Kit.holdWired(withSelfHold = false); val r = Kit.Runner(cab, Lesson.HOLD)
        val go = "${id(cab, Kind.START)}"
        val obs = TeacherObserver({ 0L }) { Lesson.values().firstOrNull { l -> l.name == it }?.let(LessonProfiles::of) }
        obs.onSnapshot(r.design())
        assertTrue(TeacherDiagnostic.analyze(r.step(), obs.context).none { it.topic == "self_hold" })
        obs.onSnapshot(r.step()); obs.onSnapshot(r.step(setOf(go)))
        val ev = obs.onSnapshot(r.step())
        assertTrue(ev.any { it.eventType == EventType.COIL_DROPPED && it.metadata["afterRelease"] == "true" })
        val d = TeacherDiagnostic.analyze(r.step(), obs.context).first { it.id.startsWith("selfhold_missing") }
        assertTrue(d.evidence.any { it.contains("13-14") } && d.confidence >= 0.85f)
    }

    @Test fun jogLessonNeverBlamesTheMissingSelfHold() {
        val c = Lesson.JOG.start(); val q = id(c, Kind.MCB1); val km = id(c, Kind.CONTACTOR); val go = id(c, Kind.START); val n = id(c, Kind.NBAR); val cable = id(c, Kind.GLAND)
        val cab = c.connect(cable, "L", q, "1").connect(q, "2", go, "13").connect(go, "14", km, "A1").connect(km, "A2", n, "N1")
        val r = Kit.Runner(cab, Lesson.JOG); val obs = TeacherObserver({ 0L }); obs.onSnapshot(r.design())
        obs.onSnapshot(r.step(setOf("$go"))); obs.onSnapshot(r.step())
        assertTrue(TeacherDiagnostic.analyze(r.step(), obs.context).none { it.topic == "self_hold" })
    }

    @Test fun normallyClosedAuxInSelfHoldPositionIsCaught() {
        val c = Lesson.INTERLOCK.start()
        val km = id(c, Kind.CONTACTOR); val aux = id(c, Kind.AUX); val go = id(c, Kind.START)
        val d = TeacherDiagnostic.analyze(c.connect(aux, "21", go, "13").connect(aux, "22", go, "14").toTeacherSnapshotPlain(Lesson.INTERLOCK))
        assertTrue(d.joinToString { it.id }, d.any { it.topic == "no_nc" && it.confidence >= 0.85f }); assertNotEquals(0, km)
    }

    @Test fun unwiredCoilEndIsIncompleteNotFault() {
        val c = Lesson.HOLD.start(); val km = id(c, Kind.CONTACTOR); val n = id(c, Kind.NBAR)
        val d = TeacherDiagnostic.analyze(c.connect(km, "A2", n, "N1").toTeacherSnapshotPlain()).first { it.id.startsWith("coil_open") }
        assertEquals(DiagClass.INCOMPLETE, d.cls); assertEquals("A1", d.terminal)
    }

    @Test fun incompleteMotorPhasesAreReported() {
        val c = Cabinet().add(Kind.RAIL).add(Kind.MCB3).add(Kind.MOTOR)
        val d = TeacherDiagnostic.analyze(c.connect(id(c, Kind.MOTOR), "U", id(c, Kind.MCB3), "2").toTeacherSnapshotPlain())
        assertTrue(d.any { it.id.startsWith("motor_phase") && it.evidence.size >= 2 })
    }

    @Test fun nothingIsInventedForAnEmptyOrCorrectlyUnwiredCabinet() {
        assertTrue(TeacherDiagnostic.analyze(Lesson.HOLD.start().toTeacherSnapshotPlain()).none { it.severity >= Severity.WARNING })
    }
}

fun Cabinet.toTeacherSnapshotPlain(lesson: Lesson? = null) = toTeacherSnapshot(lesson, null, false, emptySet())


class TeacherTopicMemoryTest {
    private fun mem(t: LongArray) = TeacherMemory(InMemoryTeacherStore()) { t[0] }

    @org.junit.Test fun timeToFixAndIndependence() {
        val t = longArrayOf(1_000L); val m = mem(t)
        m.recordMistake("nono")
        t[0] += 20_000L
        m.recordSuccess("nono")                         // fixed without any hint
        val x = m.ext("nono")
        org.junit.Assert.assertEquals(1, x.fixes); org.junit.Assert.assertEquals(20, x.avgFixSec)
        org.junit.Assert.assertEquals(1, x.independent); org.junit.Assert.assertEquals(0, x.dependent)
        m.recordMistake("nono"); m.recordHint("nono"); m.recordHintKind("nono", "HINT"); t[0] += 5_000L; m.recordSuccess("nono")
        org.junit.Assert.assertEquals(1, m.ext("nono").dependent); org.junit.Assert.assertEquals("HINT", m.ext("nono").lastHint)
    }

    @org.junit.Test fun eachTopicHasItsOwnLevel() {
        val t = longArrayOf(1L); val m = mem(t)
        repeat(3) { m.recordMistake("weak"); t[0]++ }
        repeat(4) { m.recordMistake("strong"); t[0]++; m.recordSuccess("strong"); t[0]++ }
        org.junit.Assert.assertEquals(Level.BASIC, m.topicLevel("weak", Level.ADVANCED))
        org.junit.Assert.assertEquals(Level.ADVANCED, m.topicLevel("strong", Level.MID))
        org.junit.Assert.assertEquals(Level.MID, m.topicLevel("never_seen", Level.MID))
    }

    @org.junit.Test fun promptFactsUseOnlyRealData() {
        val t = longArrayOf(1L); val m = mem(t)
        val facts = TeacherPrompt.facts(null, listOf("PART_SELECTED"), m, null, null)
        org.junit.Assert.assertEquals("", facts)
    }
}
