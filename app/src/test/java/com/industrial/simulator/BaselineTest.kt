package com.industrial.simulator

import com.industrial.simulator.model.Project
import com.industrial.simulator.project.ProjectSerializer
import com.industrial.simulator.project.SampleProjects
import com.industrial.simulator.simulation.SimResult
import com.industrial.simulator.simulation.SimulationEngine
import org.junit.Assert.*
import org.junit.Test

class BaselineTest {
    private fun sample(prefix: String) = SampleProjects.all.first { it.title.startsWith(prefix) }.build()
    private fun Project.id(ref: String, type: String) = components.first { it.reference == ref && it.type == type }.id
    private fun Project.run(prev: SimResult? = null, pressed: Set<String> = emptySet(), latched: Set<String> = emptySet()) =
        SimulationEngine.step(this, pressed, latched, emptyMap(), emptySet(), prev, 0.1f)

    @Test fun contactorHoldsAfterStartAndDropsOnStop() {
        val p = sample("1)")
        val idle = p.run()
        assertFalse(p.id("K1", "coil") in idle.coilsOn)
        val started = p.run(idle, pressed = setOf(p.id("S2", "pb_no")))
        val held = p.run(started)
        assertTrue(p.id("K1", "coil") in held.coilsOn)
        val stopped = p.run(held, pressed = setOf(p.id("S1", "pb_nc")))
        assertFalse(p.id("K1", "coil") in stopped.coilsOn)
    }

    @Test fun trippedThermalRelayDropsContactor() {
        val p = sample("1)")
        val held = p.run(p.run(pressed = setOf(p.id("S2", "pb_no"))))
        val relay = p.components.first { it.reference == "F2" }.id
        val tripped = p.run(held, latched = setOf(relay))
        assertFalse(p.id("K1", "coil") in tripped.coilsOn)
    }

    @Test fun saveAndLoadKeepsEverySample() {
        SampleProjects.all.filter { it.enabled }.forEach {
            val p = it.build()
            assertEquals(p, ProjectSerializer.decode(ProjectSerializer.encode(p)))
        }
    }
}
