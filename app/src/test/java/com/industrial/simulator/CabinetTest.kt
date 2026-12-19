package com.industrial.simulator

import com.industrial.simulator.cabinet.*
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CabinetTest {
    private fun two(x2: Int, gap: Int = 0) = Cabinet(deviceGap = gap, items = listOf(
        Item(1, Kind.CONTACTOR, 100, 100), Item(2, Kind.CONTACTOR, x2, 100)))

    @Test fun overlapAndGap() {
        assertEquals(setOf(1, 2), two(120).conflicts())
        assertTrue(two(170).conflicts().isEmpty())
        assertEquals(setOf(1, 2), two(150, gap = 10).conflicts())
    }

    @Test fun boundsRotationAndOccupancy() {
        val c = Cabinet(items = listOf(Item(1, Kind.CONTACTOR, 360, 0)))
        assertEquals(setOf(1), c.outside())
        assertEquals(80, c.items[0].copy(vertical = true).w)
        assertEquals(2, c.occupancy())
    }

    @Test fun saveAndLoad() {
        val c = Cabinet().add(Kind.RAIL).add(Kind.MCB3)
        assertEquals(c, Json.decodeFromString<Cabinet>(Json.encodeToString(c)))
    }

    @Test fun deviceStaysCentredOnRail() {
        val c = Cabinet().add(Kind.RAIL).add(Kind.CONTACTOR)
        val rail = c.items[0]
        val d = c.move(2, 200, 400).items[1]
        assertEquals(rail.y + rail.h / 2, d.y + d.h / 2)
        assertTrue(Cabinet().add(Kind.CONTACTOR).items.isEmpty())
    }

    @Test fun accessoriesCablesAndColours() {
        var c = Cabinet().add(Kind.RAIL).add(Kind.CONTACTOR).add(Kind.AUX).add(Kind.THERMAL)
        assertTrue(c.conflicts().isEmpty())
        assertTrue("2" !in c.names(c.items[1]))
        c = c.add(Kind.GLAND).add(Kind.NBAR).add(Kind.EBAR)
        c = c.cable(5, 3)
        assertEquals(listOf("blue", "pe"), c.colors(c.allWires()))
        assertEquals(1, c.remove(2).items.count { it.kind == Kind.RAIL })
        assertTrue(c.remove(2).items.none { it.kind.isAccessory })
    }

    @Test fun barsNeedNoDuctAndCircuitIsBuilt() {
        val c = Cabinet().add(Kind.GLAND).add(Kind.NBAR).cable(1, 1)
        assertTrue(c.layout().single() != null)
        assertEquals(1, c.toProject().wires.size)
    }
}
