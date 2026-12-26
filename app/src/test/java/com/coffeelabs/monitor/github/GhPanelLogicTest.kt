package com.coffeelabs.monitor.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Aba GitHub: qual bloco abre, o que o Hélio fala e o que fica guardado. */
class GhPanelLogicTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private fun at(s: String) = java.time.ZonedDateTime.parse(s).toInstant().toEpochMilli()
    private val now = at("2026-11-20T10:00:00-03:00")

    /** Números de exemplo. */
    private val real = GhPanelData(
        repo = "Helio-Monitor", fullName = "exemplo-hub/Helio-Monitor", isPrivate = true, owner = "exemplo-hub",
        trafficOk = true, views = 29, people = 1,
        days = listOf(GhDay("2026-11-17", 0, 0), GhDay("2026-11-18", 26, 1), GhDay("2026-11-19", 3, 1)),
        refs = listOf(GhRef("github.com", 8, 1)),
        pages = listOf(GhPage("Página inicial", 8)),
        clones = 119,
        cloneDays = listOf(CloneDay("2026-11-18", 71, 71, 22, true), CloneDay("2026-11-19", 48, 48, 45, true), CloneDay("2026-11-20", 0, 0, 20, true)),
        commits = listOf(
            GhCommitLine("Hélio 0.39.0: token mascarado não entra no arquivo do chat", "exemplo-hub", at("2026-11-20T09:48:00-03:00")),
            GhCommitLine("Hélio 0.39.0: chats separados com memória por chat", "exemplo-hub", at("2026-11-20T09:40:00-03:00")),
        ),
        forced = emptyList(), forks = 0, forkList = emptyList(), stars = 0, watchers = 0, time = now,
    )

    @Test
    fun perguntaAbreOBlocoCerto() {
        fun tab(q: String) = GhPanelLogic.tabFor(q)
        assertEquals(GhTab.VISITAS, tab("visitas do github"))
        assertEquals(GhTab.VISITAS, tab("quem visitou meu repositorio"))
        assertEquals(GhTab.DOWNLOADS, tab("quem baixou meu codigo"))
        assertEquals(GhTab.DOWNLOADS, tab("alguem clonou meu repositorio"))
        assertEquals(GhTab.COMMITS, tab("commits do github"))
        assertEquals(GhTab.COMMITS, tab("alguem copiou meu repositorio"))
        assertEquals(GhTab.COMMITS, tab("tem fork do meu projeto"))
        assertEquals(GhTab.RESUMO, tab("abrir aba github"))
        // configuração continua sendo conversa, não view
        assertNull(tab("silenciar visitas"))
        assertNull(tab("pare de avisar commits"))
        assertNull(tab("avise a cada visita"))
        assertNull(tab("status dos builds"))
        assertEquals(GhTab.DOWNLOADS, GhTab.of("downloads"))
        assertEquals(GhTab.RESUMO, GhTab.of("nada"))
    }

    @Test
    fun falaDoHelioEmUmaLinha() {
        assertEquals("29 visitas de 1 pessoa, ninguém copiou e os downloads batem com os seus builds.", GhPanelLogic.say(real, GhTab.RESUMO, now, zone))
        assertEquals("29 visitas de 1 pessoa em 14 dias.", GhPanelLogic.say(real, GhTab.VISITAS, now, zone))
        assertEquals("119 downloads, todos em dia de trabalho seu.", GhPanelLogic.say(real, GhTab.DOWNLOADS, now, zone))
        assertEquals("Último commit hoje, 09:48, por você. Ninguém copiou.", GhPanelLogic.say(real, GhTab.COMMITS, now, zone))
        assertFalse(GhPanelLogic.alert(real))
        // hoje ainda sem número do GitHub: não é download estranho
        assertTrue(GhPanelLogic.strangeDays(real).isEmpty())
        assertTrue(GhPanelLogic.waiting(real.cloneDays.last(), "2026-11-20"))
        assertFalse(GhPanelLogic.waiting(real.cloneDays.first(), "2026-11-20"))
    }

    @Test
    fun oQueEEstranhoViraAlerta() {
        // download em dia sem build nem alteração
        val idle = real.copy(cloneDays = real.cloneDays + CloneDay("2026-11-22", 1, 1, 0, false))
        assertTrue(GhPanelLogic.alert(idle))
        assertTrue(GhPanelLogic.say(idle, GhTab.DOWNLOADS, now, zone).startsWith("Atenção. 22/11: 1 download"))
        assertTrue(GhPanelLogic.say(idle, GhTab.RESUMO, now, zone).contains("tem download sem explicação"))
        // commit de outra pessoa
        val other = real.copy(commits = listOf(GhCommitLine("ajuste", "fulano", at("2026-11-19T22:10:00-03:00"))) + real.commits)
        assertEquals(listOf("fulano"), GhPanelLogic.others(other).map { it.login })
        assertEquals("Atenção: commit de fulano, ontem, 22:10.", GhPanelLogic.say(other, GhTab.COMMITS, now, zone))
        // envio forçado e cópia
        val forced = real.copy(forced = listOf(GhPush("fulano", at("2026-11-18T14:02:00-03:00"))), forks = 2)
        assertEquals("Atenção: envio forçado por fulano, 18/11, 14:02.", GhPanelLogic.say(forced, GhTab.COMMITS, now, zone))
        assertTrue(GhPanelLogic.say(forced, GhTab.RESUMO, now, zone).contains("2 cópias"))
        // token sem permissão para visitas
        val blind = real.copy(trafficOk = false, views = 0, people = 0, clones = 0, cloneDays = emptyList())
        assertTrue(GhPanelLogic.say(blind, GhTab.VISITAS, now, zone).contains("Administration"))
        assertFalse(GhPanelLogic.alert(blind))
    }

    @Test
    fun guardaAsVisitasAlemDos14Dias() {
        val old = listOf(GhDay("2026-11-01", 4, 2), GhDay("2026-11-18", 20, 1))
        val merged = GhPanelLogic.mergeKept(old, real.days)
        // dia antigo continua; para o mesmo dia vale o maior número; fica em ordem
        assertEquals(listOf("2026-11-01", "2026-11-17", "2026-11-18", "2026-11-19"), merged.map { it.day })
        assertEquals(26, merged.first { it.day == "2026-11-18" }.views)
        assertEquals(26, GhPanelLogic.mergeKept(merged, listOf(GhDay("2026-11-18", 9, 1))).first { it.day == "2026-11-18" }.views)
        assertEquals(2, GhPanelLogic.mergeKept(merged, emptyList(), max = 2).size)
        // gráfico: usa o guardado quando já passa do que o GitHub mostra
        assertEquals(3, GhPanelLogic.chartDays(real).size)
        assertEquals(4, GhPanelLogic.chartDays(real.copy(kept = merged)).size)
        assertEquals("18/11", GhDay("2026-11-18", 1, 1).label)
    }

    @Test
    fun nomesDasPaginas() {
        val full = "exemplo-hub/Helio-Monitor"
        val pages = GhPanelLogic.pages(full, listOf("/$full" to 8, "/$full/issues" to 3, "/$full/pulls" to 2, "/$full/pulls/assigned/exemplo-hub" to 1, "/$full/blob/main/README.md" to 1))
        assertEquals(listOf("Página inicial" to 8, "Issues" to 3, "Pull requests" to 3, "Arquivo: README.md" to 1), pages.map { it.label to it.views })
    }

    @Test
    fun guardaELeAUltimaLeitura() {
        val kept = real.copy(kept = real.days, forkList = listOf(GhFork("fulano", 5L)), forced = listOf(GhPush("fulano", 7L)), cloneDays = real.cloneDays + CloneDay("2026-11-21", 1, 1, null, false))
        assertEquals(kept, GhPanelJson.decode(GhPanelJson.encode(kept)))
        assertNull(GhPanelJson.decode(null))
        assertNull(GhPanelJson.decode("{quebrado"))
    }
}
