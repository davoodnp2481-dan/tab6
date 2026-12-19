package com.industrial.simulator.teacher

import com.industrial.simulator.cabinet.*
import com.industrial.simulator.cabinet.teacher.*
import com.industrial.simulator.simulation.SimResult
import com.industrial.simulator.simulation.SimulationEngine
import java.io.File

object Kit {
    private fun asset(name: String) = File("src/main/assets/teacher/$name").readText()
    val knowledge: KnowledgeBase by lazy { KnowledgeBase.parse(asset("knowledge/knowledge_fa.txt")) }
    val personality: Personality by lazy { Personality(Personality.DEFAULT_NAME, PhraseBank.parse(asset("personalities/default_fa.txt"))) }

    class Clock(var t: Long = 1_000_000L) : () -> Long { override fun invoke() = t }

    class Rig(val cfg: TeacherConfig = TeacherConfig(), val clock: Clock = Clock(), val store: TeacherStore = InMemoryTeacherStore()) {
        var config = cfg
        val memory = TeacherMemory(store, clock)
        val rules = TeacherRules { config.intervention }
        val dialogue = TeacherDialogue(personality, knowledge, 1)
        val brain = TeacherBrain({ config }, memory, knowledge, dialogue, rules, clock)
    }

    /** Drives the real simulation engine exactly like the screen does. */
    class Runner(var cab: Cabinet, val lesson: Lesson?) {
        var last: SimResult? = null; var burnt = emptySet<String>(); var latched = emptySet<String>()
        fun step(pressed: Set<String> = emptySet(), n: Int = 3): CircuitSnapshot {
            val project = cab.toProject()
            repeat(n) { val r = SimulationEngine.step(project, pressed, latched, emptyMap(), burnt, last, 0.1f); latched = r.latched; burnt = r.burnt; last = r }
            return cab.toTeacherSnapshot(lesson, last, true, pressed)
        }
        fun design() = cab.toTeacherSnapshot(lesson, null, false, emptySet())
    }

    fun id(c: Cabinet, k: Kind, n: Int = 0) = c.items.filter { it.kind == k }.sortedBy { it.id }[n].id

    /** Fully correct self-holding circuit (same wiring as the existing LessonTest). */
    fun holdWired(withSelfHold: Boolean = true): Cabinet {
        val c = Lesson.HOLD.start()
        val q = id(c, Kind.MCB1); val km = id(c, Kind.CONTACTOR); val stop = id(c, Kind.BSTOP); val go = id(c, Kind.BSTART); val n = id(c, Kind.NBAR); val cable = id(c, Kind.GLAND)
        var w = c.connect(cable, "L", q, "1").connect(q, "2", stop, "11").connect(stop, "12", go, "13").connect(go, "14", km, "A1").connect(km, "A2", n, "N1")
        if (withSelfHold) w = w.connect(stop, "12", km, "13").connect(km, "14", km, "A1")
        return w
    }
}
