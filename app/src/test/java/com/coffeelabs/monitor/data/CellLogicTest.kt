package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CellLogicTest {
    private fun cell(t: CellTech, serving: Boolean, dbm: Int? = -95, mcc: String? = "72406", area: Int? = 1234, op: String? = "Vivo") =
        CellSeen(t, serving, mcc, area, 12345L, dbm, op)

    private fun view(vararg c: CellSeen, sim: String = "72406", roaming: Boolean = false) =
        CellView(allowed = true, hasSim = true, cells = c.toList(), simMccMnc = sim, simName = "Vivo", roaming = roaming)

    @Test
    fun normalNaoAlerta() {
        val r = CellLogic.check(view(cell(CellTech.G4, true), cell(CellTech.G4, false), cell(CellTech.G5, false)))
        assertEquals(Level.GOOD, r.level)
        assertTrue(r.rows.first().second, r.rows.first().second.startsWith("Vivo · 4G · sinal bom"))
        assertTrue(r.rows.any { it.first == "Torres vizinhas" && it.second == "2 (4G: 1, 5G: 1)" })
        assertTrue(r.rows.any { it.first == "Torre falsa" && it.second == "nenhum sinal ✓" })
        assertTrue("sempre diz o limite", r.rows.last().second.contains("indícios, não prova"))
    }

    @Test
    fun quedaPara2gComQuatroGPorPerto() {
        val r = CellLogic.check(view(cell(CellTech.G2, true, -70), cell(CellTech.G4, false)))
        assertEquals(Level.WARN, r.level)
        assertTrue(r.findings.first().text.contains("truque clássico da torre falsa"))
        // 2G sozinho: área sem cobertura, só informa
        assertEquals(Level.INFO, CellLogic.check(view(cell(CellTech.G2, true, -90), cell(CellTech.G2, false))).level)
    }

    @Test
    fun operadoraDiferente() {
        // outra operadora do mesmo país: dividem antena, só informa
        assertEquals(Level.INFO, CellLogic.check(view(cell(CellTech.G4, true, mcc = "72402"), cell(CellTech.G4, false))).level)
        // outro país sem roaming: alerta
        val r = CellLogic.check(view(cell(CellTech.G4, true, mcc = "310260"), cell(CellTech.G4, false)))
        assertEquals(Level.WARN, r.level)
        // em roaming é normal
        assertEquals(Level.GOOD, CellLogic.check(view(cell(CellTech.G4, true, mcc = "310260"), cell(CellTech.G4, false), roaming = true)).level)
    }

    @Test
    fun fortedemaisSemVizinhas() {
        assertEquals(Level.WARN, CellLogic.check(view(cell(CellTech.G4, true, -55))).level)
        // forte mas com vizinhas: normal (antena do prédio)
        assertEquals(Level.GOOD, CellLogic.check(view(cell(CellTech.G4, true, -55), cell(CellTech.G4, false))).level)
    }

    @Test
    fun trocaDeAreaNaSessao() {
        val m = CellLogic.AreaMemory()
        assertEquals(0, m.add(1, 0))
        assertEquals(1, m.add(2, 60_000))
        assertEquals(1, m.add(2, 70_000))
        assertEquals(2, m.add(1, 120_000))
        assertEquals(3, m.add(2, 180_000))
        assertEquals(Level.WARN, CellLogic.check(view(cell(CellTech.G4, true), cell(CellTech.G4, false)), areaFlips = 3).level)
        // passados 10 minutos, esquece
        assertEquals(0, m.add(2, 180_000 + CellLogic.AREA_MS + 1))
    }

    @Test
    fun semChipOuModoAviao() {
        assertEquals(Level.INFO, CellLogic.check(CellView(true, hasSim = false, cells = emptyList())).level)
        assertEquals("modo avião", CellLogic.check(CellView(true, true, emptyList(), airplane = true)).rows.single().second)
        assertTrue(CellLogic.check(view()).rows.first().second.contains("não informou"))
    }
}
