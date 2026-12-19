package com.industrial.simulator.teacher

import com.industrial.simulator.cabinet.*

/** Complete, correct wirings of every lesson, built with the real Cabinet (used by the tests as ground truth). */
object LessonSolutions {
    private fun id(c: Cabinet, k: Kind, n: Int = 0) = Kit.id(c, k, n)

    /** Several valid wirings per lesson (e.g. the bimetal contact placed in different places of the series chain). */
    fun all(lesson: Lesson): Map<String, Cabinet> = when (lesson) {
        Lesson.JOG -> mapOf("main" to jog())
        Lesson.HOLD -> mapOf("main" to hold(false), "hold14ToA1" to hold(true))
        Lesson.THERMAL -> mapOf("beforeCoil" to thermal(0), "afterBreaker" to thermal(1), "afterStop" to thermal(2))
        Lesson.STATIONS -> mapOf("main" to stations())
        Lesson.INTERLOCK -> mapOf("main" to interlock())
    }

    fun jog(): Cabinet {
        val c = Lesson.JOG.start()
        val q = id(c, Kind.MCB1); val go = id(c, Kind.START); val km = id(c, Kind.CONTACTOR); val n = id(c, Kind.NBAR); val g = id(c, Kind.GLAND)
        return c.connect(g, "L", q, "1").connect(q, "2", go, "13").connect(go, "14", km, "A1").connect(km, "A2", n, "N1")
    }

    fun hold(a1: Boolean): Cabinet {
        val c = Lesson.HOLD.start()
        val q = id(c, Kind.MCB1); val km = id(c, Kind.CONTACTOR); val stop = id(c, Kind.STOP); val go = id(c, Kind.START); val n = id(c, Kind.NBAR); val g = id(c, Kind.GLAND)
        val w = c.connect(g, "L", q, "1").connect(q, "2", stop, "11").connect(stop, "12", go, "13").connect(go, "14", km, "A1").connect(km, "A2", n, "N1")
            .connect(stop, "12", km, "13")
        return if (a1) w.connect(km, "14", km, "A1") else w.connect(km, "14", go, "14")
    }

    /** where: 0 = bimetal just before the coil, 1 = right after the breaker, 2 = between stop and start. */
    fun thermal(where: Int): Cabinet {
        val c = Lesson.THERMAL.start()
        val q = id(c, Kind.MCB1); val km = id(c, Kind.CONTACTOR); val stop = id(c, Kind.STOP); val go = id(c, Kind.START); val n = id(c, Kind.NBAR); val g = id(c, Kind.GLAND)
        val th = id(c, Kind.THERMAL)
        var w = c.connect(g, "L", q, "1").connect(km, "A2", n, "N1")
        w = when (where) {
            0 -> w.connect(q, "2", stop, "11").connect(stop, "12", go, "13").connect(go, "14", th, "95").connect(th, "96", km, "A1")
                .connect(stop, "12", km, "13").connect(km, "14", th, "95")
            1 -> w.connect(q, "2", th, "95").connect(th, "96", stop, "11").connect(stop, "12", go, "13").connect(go, "14", km, "A1")
                .connect(stop, "12", km, "13").connect(km, "14", go, "14")
            else -> w.connect(q, "2", stop, "11").connect(stop, "12", th, "95").connect(th, "96", go, "13").connect(go, "14", km, "A1")
                .connect(th, "96", km, "13").connect(km, "14", go, "14")
        }
        return w
    }

    fun stations(): Cabinet {
        val c = Lesson.STATIONS.start()
        val q = id(c, Kind.MCB1); val km = id(c, Kind.CONTACTOR); val n = id(c, Kind.NBAR); val g = id(c, Kind.GLAND)
        val s0 = id(c, Kind.STOP, 0); val s1 = id(c, Kind.STOP, 1); val g0 = id(c, Kind.START, 0); val g1 = id(c, Kind.START, 1)
        return c.connect(g, "L", q, "1").connect(q, "2", s0, "11").connect(s0, "12", s1, "11").connect(s1, "12", g0, "13")
            .connect(g0, "14", km, "A1").connect(g1, "13", g0, "13").connect(g1, "14", g0, "14")
            .connect(s1, "12", km, "13").connect(km, "14", g0, "14").connect(km, "A2", n, "N1")
    }

    fun interlock(): Cabinet {
        val c = Lesson.INTERLOCK.start()
        val q = id(c, Kind.MCB1); val n = id(c, Kind.NBAR); val g = id(c, Kind.GLAND); val stop = id(c, Kind.STOP)
        val k0 = id(c, Kind.CONTACTOR, 0); val k1 = id(c, Kind.CONTACTOR, 1); val a0 = id(c, Kind.AUX, 0); val a1 = id(c, Kind.AUX, 1)
        val g0 = id(c, Kind.START, 0); val g1 = id(c, Kind.START, 1)
        return c.connect(g, "L", q, "1").connect(q, "2", stop, "11").connect(stop, "12", g0, "13").connect(stop, "12", g1, "13")
            .connect(g0, "14", a1, "21").connect(a1, "22", k0, "A1").connect(stop, "12", k0, "13").connect(k0, "14", g0, "14").connect(k0, "A2", n, "N1")
            .connect(g1, "14", a0, "21").connect(a0, "22", k1, "A1").connect(stop, "12", k1, "13").connect(k1, "14", g1, "14").connect(k1, "A2", n, "N1")
    }
}
