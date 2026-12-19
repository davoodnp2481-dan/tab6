package com.industrial.simulator

import com.industrial.simulator.cabinet.*
import com.industrial.simulator.simulation.SimulationEngine
import org.junit.Assert.*
import org.junit.Test

class NewPartsTest {
    private fun run(c: Cabinet, latched: Set<String>) = SimulationEngine.step(c.toProject(), emptySet(), latched, emptyMap(), emptySet(), null, 1f)
    private fun bench(vararg k: Pair<Kind, Int>): Cabinet {
        var x = 20
        val list = mutableListOf(Item(1, Kind.GLAND, 10, 300, cable = 3))
        k.forEachIndexed { n, (kind, _) -> list += Item(n + 2, kind, x, 100); x += kind.w + 20 }
        return Cabinet(bench = true, items = list)
    }

    @Test fun twoWaySwitchChangesWhichLampLights() {
        // L -> two-way switch common; terminal 1 -> lamp A; terminal 2 -> lamp B; both lamps return to N
        val c = bench(Kind.SW3 to 0, Kind.BULB to 0, Kind.BULB to 0)
            .connect(1, "L1", 2, "L").connect(2, "1", 3, "x1").connect(2, "2", 4, "x1")
            .connect(3, "x2", 1, "N").connect(4, "x2", 1, "N")
        val a = run(c, emptySet())
        assertTrue("lamp on terminal 1 lit", "3" in a.coilsOn); assertFalse("4" in a.coilsOn)
        val b = run(c, setOf("2"))
        assertTrue("4" in b.coilsOn); assertFalse("3" in b.coilsOn)
    }

    @Test fun singlePoleSwitchSwitchesTheBulb() {
        val c = bench(Kind.SW1 to 0, Kind.BULB to 0).connect(1, "L1", 2, "a").connect(2, "b", 3, "x1").connect(3, "x2", 1, "N")
        assertFalse("3" in run(c, emptySet()).coilsOn)
        assertTrue("3" in run(c, setOf("2")).coilsOn)
    }

    @Test fun doubleSwitchKeysAreIndependent() {
        val c = bench(Kind.SW2 to 0, Kind.BULB to 0, Kind.BULB to 0)
            .connect(1, "L1", 2, "L").connect(2, "1", 3, "x1").connect(2, "2", 4, "x1")
            .connect(3, "x2", 1, "N").connect(4, "x2", 1, "N")
        val r = run(c, setOf("2b"))
        assertTrue("4" in r.coilsOn); assertFalse("3" in r.coilsOn)
    }

    @Test fun crossSwitchSwapsTheTwoWays() {
        // two-way (id 2) -> cross (id 3) -> two-way (id 4) -> lamp: the classic three-point lighting circuit
        val c = bench(Kind.SW3 to 0, Kind.SWX to 0, Kind.SW3 to 0, Kind.BULB to 0)
            .connect(1, "L1", 2, "L").connect(2, "1", 3, "L1a").connect(2, "2", 3, "L1b")
            .connect(3, "L2a", 4, "1").connect(3, "L2b", 4, "2").connect(4, "L", 5, "x1").connect(5, "x2", 1, "N")
        val lit = { latched: Set<String> -> "5" in run(c, latched).coilsOn }
        val base = lit(emptySet())
        assertEquals("toggling the first switch flips the lamp", !base, lit(setOf("2")))
        assertEquals("toggling the cross switch flips the lamp", !base, lit(setOf("3")))
        assertEquals("toggling the last switch flips the lamp", !base, lit(setOf("4")))
        assertEquals("two toggles restore it", base, lit(setOf("2", "3")))
    }

    @Test fun phaseRelaySwitchesContactsOnlyWithAllThreePhases() {
        fun cab(phases: List<String>): Cabinet {
            var c = Cabinet(items = listOf(Item(1, Kind.GLAND, 10, 300, cable = 3), Item(2, Kind.PHASEREL, 100, 100), Item(3, Kind.BULB, 200, 100)))
            listOf("R" to "L1", "S" to "L2", "T" to "L3").filter { it.second in phases }.forEach { c = c.connect(1, it.second, 2, it.first) }
            return c.connect(2, "15", 1, "L1").connect(2, "18", 3, "x1").connect(3, "x2", 1, "N")
        }
        assertTrue("healthy supply: NO contact 15-18 closes", "3" in run(cab(listOf("L1", "L2", "L3")), emptySet()).coilsOn)
        assertFalse("a missing phase keeps the relay off", "3" in run(cab(listOf("L1", "L2")), emptySet()).coilsOn)
    }

    @Test fun voltmeterReadsLineVoltage() {
        val c = Cabinet(items = listOf(Item(1, Kind.GLAND, 10, 300, cable = 3), Item(2, Kind.VOLT, 100, 100)))
            .connect(1, "L1", 2, "R").connect(1, "L2", 2, "S")
        val r = run(c, emptySet())
        assertEquals(381f, c.voltmeterReading(2, r.termLabels, 0), 2f)
    }

    @Test fun rcdNeedsPhaseAndNeutral() {
        fun cab(withN: Boolean): Cabinet {
            var c = bench(Kind.RCD to 0, Kind.BULB to 0).connect(1, "L1", 2, "1").connect(2, "2", 3, "x1").connect(3, "x2", 1, "N")
            if (withN) c = c.connect(1, "N", 2, "N")
            return c
        }
        assertTrue("phase and neutral: the RCD passes power", "3" in run(cab(true), emptySet()).coilsOn)
        assertFalse("no neutral on the RCD: it stays off", "3" in run(cab(false), emptySet()).coilsOn)
        assertFalse("tripped RCD", "3" in run(cab(true), setOf("2")).coilsOn)
    }

    @Test fun freeScrewUnderLiveBreakerCarriesPhase() {
        val c = bench(Kind.MCB1 to 0).connect(1, "L1", 2, "1")
        val r = run(c, emptySet())
        assertTrue(r.termLabels[c.simTerminal(2, "2")!!].orEmpty().any { it == "L" || it == "L1" })
        assertTrue("breaker off: nothing below", r.termLabels[c.simTerminal(2, "2")!!] == null || run(c, setOf("2")).termLabels[c.simTerminal(2, "2")!!].isNullOrEmpty())
    }

    @Test fun voltmeterModes() {
        val c = Cabinet(items = listOf(Item(1, Kind.GLAND, 10, 300, cable = 3), Item(2, Kind.VOLT, 100, 100)))
            .connect(1, "L1", 2, "R").connect(1, "L2", 2, "S").connect(1, "L3", 2, "T").connect(1, "N", 2, "N")
        val r = run(c, emptySet())
        for (m in 0..2) assertEquals(381f, c.voltmeterReading(2, r.termLabels, m), 2f)
        for (m in 3..5) assertEquals(220f, c.voltmeterReading(2, r.termLabels, m), 2f)
    }

    @Test fun photocellSwitchesLoadOnlyInTheDark() {
        val c = bench(Kind.PHOTO to 0, Kind.BULB to 0).connect(1, "L1", 2, "L").connect(1, "N", 2, "N")
            .connect(2, "Load", 3, "x1").connect(3, "x2", 1, "N")
        assertFalse("daylight", "3" in run(c, emptySet()).coilsOn)
        assertTrue("dark", "3" in run(c, setOf("2")).coilsOn)
    }

    @Test fun capacitorDecidesDirectionOfDeltaMotorOnSinglePhase() {
        fun cab(cap: String?): Cabinet {
            var c = bench(Kind.MOTOR to 0, Kind.CAP to 0)
                .connect(2, "U1", 2, "W2").connect(2, "V1", 2, "U2").connect(2, "W1", 2, "V2")
                .connect(1, "L1", 2, "U1").connect(1, "N", 2, "V1")
            if (cap != null) c = c.connect(3, "a", 2, "W1").connect(3, "b", 2, cap)
            return c
        }
        assertEquals(0, run(cab(null), emptySet()).motorDir["2"] ?: 0)
        val toPhase = run(cab("U1"), emptySet()).motorDir["2"] ?: 0
        val toNeutral = run(cab("V1"), emptySet()).motorDir["2"] ?: 0
        assertTrue(toPhase != 0 && toNeutral != 0)
        assertEquals(-toPhase, toNeutral)
    }

    @Test fun bellPushIsClosedOnlyWhileHeld() {
        val c = bench(Kind.BELL to 0, Kind.BULB to 0).connect(1, "L1", 2, "a").connect(2, "b", 3, "x1").connect(3, "x2", 1, "N")
        fun go(pressed: Set<String>) = SimulationEngine.step(c.toProject(), pressed, emptySet(), emptyMap(), emptySet(), null, 1f)
        assertFalse("released", "3" in go(emptySet()).coilsOn)
        assertTrue("held", "3" in go(setOf("2")).coilsOn)
    }

    @Test fun benchWiresAvoidPartsAndRails() {
        val c = Cabinet(bench = true, items = listOf(
            Item(1, Kind.RAIL, 20, 100, length = 300), Item(2, Kind.MCB1, 40, 70, rail = 1), Item(3, Kind.MCB1, 120, 70, rail = 1),
            Item(4, Kind.RAIL, 20, 260, length = 300), Item(5, Kind.MCB1, 80, 230, rail = 4),
        )).connect(2, "2", 5, "1").connect(3, "2", 5, "2")
        val paths = c.layout()
        assertTrue(paths.all { it != null })
        for (p in paths.filterNotNull()) for ((a, b) in p.zipWithNext()) {
            // sample the segment: never inside another part
            for (s in 0..20) {
                val x = a.x + (b.x - a.x) * s / 20f; val y = a.y + (b.y - a.y) * s / 20f
                c.items.filter { it.kind == Kind.MCB1 }.forEach { o ->
                    val own = o.id in setOf(2, 3, 5)
                    // inside the footprint is only allowed at the very start/end (the screw lead)
                    if (x > o.x + 1 && x < o.x + o.w - 1 && y > o.y + 12 && y < o.y + o.h - 12) fail("wire crosses part ${o.id} at $x,$y ($own)")
                }
            }
        }
    }
}

