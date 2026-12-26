package com.coffeelabs.monitor.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Alguém baixou o código": separa o seu próprio build (alarme falso) de download sem explicação. */
class CloneJudgeTest {
    @Test
    fun buildsExplicamOsDownloads() {
        // números de exemplo (um alarme falso)
        assertTrue(CloneJudge.explained(CloneDay("2026-11-18", clones = 71, added = 71, builds = 22, commits = true)))
        assertTrue(CloneJudge.explained(CloneDay("2026-11-19", clones = 48, added = 3, builds = 45, commits = true)))
        // dia em que você só enviou alteração (sem build): poucos downloads são seus
        assertTrue(CloneJudge.explained(CloneDay("2026-11-21", clones = 2, added = 2, builds = 0, commits = true)))
    }

    @Test
    fun downloadSemExplicacaoContinuaSendoAlerta() {
        // ninguém trabalhou no repositório e mesmo assim baixaram
        assertFalse(CloneJudge.explained(CloneDay("2026-11-22", clones = 1, added = 1, builds = 0, commits = false)))
        // muito acima do que os builds explicam
        assertFalse(CloneJudge.explained(CloneDay("2026-11-23", clones = 60, added = 60, builds = 2, commits = true)))
        assertFalse(CloneJudge.explained(CloneDay("2026-11-23", clones = 30, added = 30, builds = 0, commits = true)))
        // não deu para ler os builds: na dúvida, avisa
        assertFalse(CloneJudge.explained(CloneDay("2026-11-23", clones = 1, added = 1, builds = null, commits = false)))
    }

    @Test
    fun diasQueCresceram() {
        val now = listOf("2026-11-18" to 71, "2026-11-19" to 48, "2026-11-20" to 5)
        // com registro por dia: só o que aumentou, e quanto
        assertEquals(listOf("2026-11-19" to 3, "2026-11-20" to 5), CloneJudge.grown(now, mapOf("2026-11-18" to 71, "2026-11-19" to 45), "2026-11-20"))
        assertTrue(CloneJudge.grown(now, mapOf("2026-11-18" to 71, "2026-11-19" to 48, "2026-11-20" to 5), "2026-11-20").isEmpty())
        // dia antigo que saiu da conta de 14 dias não vira "download novo"
        assertTrue(CloneJudge.grown(listOf("2026-11-19" to 48), mapOf("2026-11-05" to 9, "2026-11-19" to 48), "2026-11-20").isEmpty())
        // primeira vez depois de atualizar (sem registro por dia): olha hoje e ontem
        assertEquals(listOf("2026-11-19" to 48, "2026-11-20" to 5), CloneJudge.grown(now, null, "2026-11-20"))
    }

    @Test
    fun guardaELeOsDias() {
        val days = listOf("2026-11-18" to 71, "2026-11-19" to 48)
        assertEquals(days.toMap(), CloneJudge.parse(CloneJudge.format(days)))
        assertNull(CloneJudge.parse(null))
        assertEquals(emptyMap<String, Int>(), CloneJudge.parse(""))
    }

    @Test
    fun textos() {
        val ok = CloneDay("2026-11-19", 48, 3, 45, true)
        val bad = CloneDay("2026-11-22", 1, 1, 0, false)
        assertEquals("19/11: 48 downloads, 45 builds seus.", CloneJudge.line(ok))
        assertEquals("22/11: 1 download, nenhum build nem alteração sua.", CloneJudge.line(bad))
        assertTrue(CloneJudge.quiet(listOf(ok)).endsWith("Nada estranho."))
        assertTrue(CloneJudge.alert(listOf(bad), isPrivate = true).contains("revise colaboradores e tokens"))
        assertTrue(CloneJudge.alert(listOf(bad), isPrivate = false).contains("deixe o repositório privado"))
    }
}
