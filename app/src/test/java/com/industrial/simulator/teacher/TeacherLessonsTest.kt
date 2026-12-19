package com.industrial.simulator.teacher

import com.industrial.simulator.cabinet.*
import com.industrial.simulator.cabinet.teacher.*
import org.junit.Assert.*
import org.junit.Test

/** Every lesson circuit, correct and with each wire missing: the teacher must agree with the simulation engine. */
class TeacherLessonsTest {
    private fun snapOf(c: Cabinet, l: Lesson) = Kit.Runner(c, l).design()
    private fun diags(s: CircuitSnapshot, p: LessonProfile) = TeacherDiagnostic.analyze(s, DiagContext(), p)
    private val okPhrases get() = Kit.personality.bank.variants("check_ok")
    private fun saysOk(r: TeacherResponse) = okPhrases.any { r.text.contains(it) }

    @Test fun correctCircuitsAreRecognisedAsCorrect() {
        for (l in Lesson.values()) { val p = LessonProfiles.of(l)!!
            for ((name, c) in LessonSolutions.all(l)) {
                val s = snapOf(c, l)
                assertTrue("$l/$name engine", s.failedChecks().isEmpty())
                assertNull("$l/$name next step ${p.next(s)}", p.next(s))
                val bad = diags(s, p).filter { it.severity >= Severity.WARNING }
                assertTrue("$l/$name false alarm: ${bad.joinToString { it.title }}", bad.isEmpty())
                val rig = Kit.Rig()
                assertTrue("$l/$name", saysOk(rig.brain.onHelp(HelpKind.CHECK, s, diags(s, p), p)))
            }
        }
    }

    @Test fun teacherNeverSaysOkWhileTheEngineFindsAFailure() {
        var cases = 0
        for (l in Lesson.values()) { val p = LessonProfiles.of(l)!!
            for ((name, full) in LessonSolutions.all(l)) for (w in full.wires) {
                val c = full.copy(wires = full.wires - w)
                val s = snapOf(c, l)
                if (s.failedChecks().isEmpty()) continue
                cases++
                val d = diags(s, p)
                val chk = Kit.Rig().brain.onHelp(HelpKind.CHECK, s, d, p)
                assertFalse("$l/$name minus ${w.a}:${w.at}-${w.b}:${w.bt} CHECK said ok: ${chk.text}", saysOk(chk))
                val g = Kit.Rig().brain.onHelp(HelpKind.GUIDE, s, d, p)
                assertFalse("$l/$name GUIDE had nothing: ${g.text}", okPhrases.any { g.text.contains(it) } || g.text == Kit.personality.bank.variants("no_diag").firstOrNull())
                assertTrue("$l/$name guide empty", g.text.isNotBlank())
            }
        }
        assertTrue("too few cases: $cases", cases > 25)
    }

    @Test fun bimetalIsNotIgnored() {
        // the self-holding circuit without any bimetal wiring, inside the bimetal lesson
        val c = LessonSolutions.hold(false).let { h -> Lesson.THERMAL.start().let { t -> LessonSolutions.thermal(0).copy(wires = LessonSolutions.thermal(0).wires.filter { it.a != Kit.id(t, Kind.THERMAL) && it.b != Kit.id(t, Kind.THERMAL) }) } }
        val p = LessonProfiles.of(Lesson.THERMAL)!!
        val withoutTh = c.connect(Kit.id(c, Kind.START), "14", Kit.id(c, Kind.CONTACTOR), "A1")
        val s = snapOf(withoutTh, Lesson.THERMAL)
        assertTrue("engine must fail the bimetal test", s.failedChecks().any { it.title.contains("بی‌متال") })
        val d = diags(s, p)
        assertTrue(d.joinToString { it.id }, d.any { it.id.startsWith("thermal_unwired") })
        val chk = Kit.Rig().brain.onHelp(HelpKind.CHECK, s, d, p)
        assertTrue(chk.text, chk.text.contains("بی‌متال")); assertFalse(saysOk(chk))
        val g = Kit.Rig().brain.onHelp(HelpKind.GUIDE, s, d, p)
        assertTrue(g.text, g.text.contains("بی‌متال") || g.text.contains("95") || g.text.contains("96"))
    }

    @Test fun freeDesignWarnsAboutUnwiredBimetal() {
        val c = LessonSolutions.hold(false).let { h ->
            val km = Kit.id(h, Kind.CONTACTOR); h.copy(items = h.items + Item(h.items.maxOf { it.id } + 1, Kind.THERMAL, 0, 0, host = km))
        }
        val s = Kit.Runner(c, null).design()
        assertTrue(TeacherDiagnostic.analyze(s).any { it.id.startsWith("thermal_unwired") })
    }

    @Test fun stepsFollowTheSquaredSheetTopLeftDownThenRight() {
        val p = LessonProfiles.of(Lesson.HOLD)!!
        val seq = p.expected.map { "${it.a.kind}.${it.at}-${it.b.kind}.${it.bt}" }
        assertEquals(listOf("GLAND.L-MCB1.1", "MCB1.2-STOP.11", "STOP.12-START.13", "START.14-CONTACTOR.A1", "CONTACTOR.A2-NBAR.*", "CONTACTOR.13-STOP.12", "CONTACTOR.14-START.14"), seq)
        val q = LessonProfiles.of(Lesson.THERMAL)!!.expected.map { "${it.a.kind}.${it.at}" }
        assertEquals("GLAND.L", q.first())
        // guidance: first step of an empty cabinet is the top-left one
        val s = snapOf(Lesson.HOLD.start(), Lesson.HOLD)
        val g = Kit.Rig().brain.onHelp(HelpKind.GUIDE, s, emptyList(), p)
        assertTrue(g.text, g.text.contains("برگهٔ شطرنجی") && g.text.contains("مینیاتوری"))
    }
}
