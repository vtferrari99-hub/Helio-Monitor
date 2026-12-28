package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ManualBrowseTest {
    private val small = ManualLogic.parse(
        """
        versao: 9.9.9
        ## Novidades
        - 9.9.9 | Coisa nova.
        ## Rede
        Tudo sobre a rede.
        ### Casa
        A rede de casa.
        - rede de casa | Mostra a rede.
        - quem está na rede | Lista os aparelhos.
        ### Bluetooth
        - bluetooth | Mostra o Bluetooth.
        ## Celular
        - bateria | Mostra a bateria.
        """.trimIndent(),
    )

    private fun real(): Manual {
        val f = listOf("src/main/assets/helio/manual.md", "app/src/main/assets/helio/manual.md").map(::File).first { it.exists() }
        return ManualLogic.parse(f.readText())
    }

    @Test fun comecoMostraOsAssuntosEAsNovidadesPorUltimo() {
        val p = ManualBrowse.page(small, ManualBrowse.Place())
        assertEquals("4 comandos", p.big)
        assertEquals(listOf("Rede", "Celular", "Novidades"), p.rows.map { it.title })
        assertEquals("3 comandos", p.rows[0].sub)
        assertEquals("1 comando", p.rows[1].sub)
        assertTrue(p.entries.isEmpty())
        assertNull(p.up)
    }

    @Test fun assuntoComGruposMostraOsGruposEVoltaParaOComeco() {
        val p = ManualBrowse.page(small, ManualBrowse.Place("Rede"))
        assertEquals("Rede", p.big)
        assertEquals("3 comandos", p.sub)
        assertEquals("Tudo sobre a rede.", p.intro)
        assertEquals(listOf("Casa", "Bluetooth"), p.rows.map { it.title })
        assertEquals(ManualBrowse.Place(), p.up)
        assertEquals(ManualBrowse.Place("Rede", "Casa"), ManualBrowse.open(p.rows[0]))
    }

    @Test fun grupoMostraOsComandosEVoltaParaOAssunto() {
        val p = ManualBrowse.page(small, ManualBrowse.Place("Rede", "Casa"))
        assertEquals("Casa", p.big)
        assertEquals("Rede · 2 comandos", p.sub)
        assertEquals("A rede de casa.", p.intro)
        assertEquals(listOf("rede de casa", "quem está na rede"), p.entries.map { it.say })
        assertTrue(p.rows.isEmpty())
        assertEquals(ManualBrowse.Place("Rede"), p.up)
    }

    @Test fun assuntoDeUmGrupoSoEAsNovidadesMostramOsComandosDireto() {
        val one = ManualBrowse.page(small, ManualBrowse.Place("Celular"))
        assertEquals(listOf("bateria"), one.entries.map { it.say })
        assertEquals(ManualBrowse.Place(), one.up)
        val news = ManualBrowse.page(small, ManualBrowse.Place("Novidades"))
        assertEquals(listOf("9.9.9"), news.entries.map { it.say })
        assertEquals(ManualBrowse.Place(), news.up)
    }

    @Test fun lugarQueNaoExisteVoltaParaOComecoOuParaOAssunto() {
        assertNull(ManualBrowse.page(small, ManualBrowse.Place("Não existe")).up)
        val p = ManualBrowse.page(small, ManualBrowse.Place("Rede", "Não existe"))
        assertEquals(listOf("Casa", "Bluetooth"), p.rows.map { it.title })
    }

    @Test fun noManualDeVerdadeTodoComandoTemCaminhoSemIrParaAConversa() {
        val m = real()
        val top = ManualBrowse.page(m, ManualBrowse.Place())
        val seen = HashSet<ManualEntry>()
        for (r in top.rows) {
            val sec = ManualBrowse.page(m, ManualBrowse.open(r))
            assertNotNull(sec.up)
            assertTrue("${r.title}: página vazia", sec.rows.isNotEmpty() || sec.entries.isNotEmpty())
            seen += sec.entries
            for (g in sec.rows) {
                val grp = ManualBrowse.page(m, ManualBrowse.open(g))
                assertTrue("${r.title} › ${g.title}: sem comandos", grp.entries.isNotEmpty())
                assertEquals(ManualBrowse.Place(r.section), grp.up)
                seen += grp.entries
            }
        }
        assertEquals(m.sections.sumOf { it.entries.size }, seen.size)
    }
}
