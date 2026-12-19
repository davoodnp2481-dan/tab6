package com.industrial.simulator

import com.industrial.simulator.cabinet.*
import org.junit.Assert.*
import org.junit.Test

class LessonTest {
    @Test fun preparedCabinetsAreClean() = Lesson.values().forEach {
        assertTrue(it.name, it.start().conflicts().isEmpty() && it.start().outside().isEmpty())
    }

    @Test fun correctSelfHoldingWiringPassesEveryCheck() {
        val c = Lesson.HOLD.start()
        fun id(k: Kind) = c.items.first { it.kind == k }.id
        val q = id(Kind.MCB1); val km = id(Kind.CONTACTOR); val stop = id(Kind.BSTOP)
        val go = id(Kind.BSTART); val n = id(Kind.NBAR); val cable = id(Kind.GLAND)
        val wired = c.connect(cable, "L", q, "1").connect(q, "2", stop, "11").connect(stop, "12", go, "13")
            .connect(go, "14", km, "A1").connect(stop, "12", km, "13").connect(km, "14", go, "14").connect(km, "A2", n, "N1")
        val failed = wired.assess(Lesson.HOLD).filterNot { it.passed }
        assertTrue(failed.joinToString { it.title }, failed.isEmpty())
        assertTrue(c.assess(Lesson.HOLD).any { !it.passed })
        val faulty = wired.injectFault(Lesson.HOLD)!!
        assertTrue(faulty.assess(Lesson.HOLD).any { !it.passed })
    }
}
