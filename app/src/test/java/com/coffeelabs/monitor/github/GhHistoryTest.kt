package com.coffeelabs.monitor.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GhHistoryTest {
    private val repo = "exemplo-hub/Helio-Monitor"

    @Test fun historicoCresceAlemDos14Dias() {
        // primeira leitura: dias 1 a 14; um mês depois o GitHub só devolve dias 31 a 44
        var h = GhHistory().mergeDays(repo, (1..14).map { GhDayStat("2026-10-%02d".format(it), views = it, clones = 2) }, 1)
        h = h.mergeDays(repo, (1..14).map { GhDayStat("2026-11-%02d".format(it), views = 1, clones = 1) }, 2)
        val r = h.repo(repo)
        assertEquals(28, r.days.size)
        assertEquals("2026-10-01", r.firstDay)
        assertEquals((1..14).sum() + 14, r.totalViews)
        assertEquals(28 + 14, r.totalClones)
    }

    @Test fun numeroDoDiaSoCresceEBuildNaoSome() {
        var h = GhHistory().mergeDays(repo, listOf(GhDayStat("2026-11-18", views = 5, visitors = 2, clones = 40, cloners = 3, builds = 22)), 1)
        h = h.mergeDays(repo, listOf(GhDayStat("2026-11-18", views = 9, visitors = 2, clones = 71, cloners = 4, builds = null)), 2)
        h = h.mergeDays(repo, listOf(GhDayStat("2026-11-18", views = 3, clones = 10)), 3) // leitura velha/errada não diminui
        val d = h.repo(repo).days.getValue("2026-11-18")
        assertEquals(GhDayStat("2026-11-18", 9, 2, 71, 4, 22), d)
    }

    @Test fun diaInvalidoEIgnoradoELimiteDeDias() {
        var h = GhHistory().mergeDays(repo, listOf(GhDayStat("ontem", clones = 5), GhDayStat("2026-11-18", clones = 1)), 1)
        assertEquals(setOf("2026-11-18"), h.repo(repo).days.keys)
        val start = java.time.LocalDate.of(2024, 1, 1)
        h = GhHistory().mergeDays(repo, (0 until 800).map { GhDayStat(start.plusDays(it.toLong()).toString(), clones = 1) }, 1)
        assertEquals(GhHistory.MAX_DAYS, h.repo(repo).days.size)
        assertEquals(start.plusDays(799).toString(), h.repo(repo).days.keys.max())
    }

    @Test fun arquivosSomamMesmoQuandoOBuildZeraOContador() {
        // primeira vez: já tinha 2 downloads → conta, mas marcado como "primeira leitura"
        var (h, d) = GhHistory().mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 100, 2), GhAssetCount("version.json", 101, 3)), "2026-11-20", 1)
        assertEquals(listOf(GhFileDelta("Helio.apk", 2, true), GhFileDelta("version.json", 3, true)), d)
        // mesmo arquivo, subiu de 2 para 5
        h.mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 100, 5), GhAssetCount("version.json", 101, 3)), "2026-11-20", 2).let { h = it.first; d = it.second }
        assertEquals(listOf(GhFileDelta("Helio.apk", 3, false)), d)
        // build novo trocou o arquivo: id novo, contador voltou para 1
        h.mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 200, 1)), "2026-11-21", 3).let { h = it.first; d = it.second }
        assertEquals(listOf(GhFileDelta("Helio.apk", 1, false)), d)
        val f = h.repo(repo).files.getValue("Helio.apk")
        assertEquals(6, f.total)
        assertEquals(mapOf("2026-11-20" to 5, "2026-11-21" to 1), f.perDay)
        // sem mudança: nada novo
        assertTrue(h.mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 200, 1)), "2026-11-21", 4).second.isEmpty())
        // contador menor com o mesmo id (não devia acontecer): não vira número negativo
        assertTrue(h.mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 200, 0)), "2026-11-21", 5).second.isEmpty())
    }

    @Test fun linhasDaTelaELeituraCompleta() {
        var h = GhHistory().mergeReading(
            repo,
            views = listOf(Triple("2026-11-19", 4, 1), Triple("2026-11-20", 2, 1)),
            clones = listOf("2026-11-18" to 71, "2026-11-19" to 48),
            builds = mapOf("2026-11-18" to 22, "2026-11-19" to null),
            now = 1,
        )
        assertEquals(GhDayStat("2026-11-18", clones = 71, builds = 22), h.repo(repo).days.getValue("2026-11-18"))
        assertEquals(GhDayStat("2026-11-19", views = 4, visitors = 1, clones = 48), h.repo(repo).days.getValue("2026-11-19"))
        assertEquals(119, h.repo(repo).totalClones)
        val (n1, d1) = h.mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 100, 2), GhAssetCount("version.json", 101, 3)), "2026-11-20", 2)
        assertEquals(listOf(GhFileRow("version.json", 3, 3, 3, true), GhFileRow("Helio.apk", 2, 2, 2, true)), n1.rows(repo, d1, "2026-11-20"))
        val (n2, d2) = n1.mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 100, 6), GhAssetCount("version.json", 101, 3)), "2026-11-21", 3)
        assertEquals(listOf(GhFileRow("Helio.apk", 6, 4, 4, false), GhFileRow("version.json", 3, 0, 0, false)), n2.rows(repo, d2, "2026-11-21"))
    }

    @Test fun gravaELeDeVolta() {
        var h = GhHistory().mergeDays(repo, listOf(GhDayStat("2026-11-18", 9, 2, 71, 4, 22), GhDayStat("2026-11-19", 4, 1, 48, 2, null)), 7)
        h = h.mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 100, 2)), "2026-11-20", 8).first
        val back = GhHistory.fromJson(h.toJson())
        assertEquals(h, back)
        assertNull(back.repo(repo).days.getValue("2026-11-19").builds)
    }

    @Test fun arquivoEstranhoNaoEntra() {
        assertTrue(runCatching { GhHistory.fromJson("{\"repos\":{}}") }.isFailure)
        assertTrue(runCatching { GhHistory.fromJson("<html>") }.isFailure)
        val odd = "{\"helio\":\"github-historico\",\"repos\":{\"../../x\":{\"days\":[]},\"a/b\":{\"days\":[{\"d\":\"2026-11-18\",\"c\":-5},{\"d\":\"x\",\"c\":9}],\"files\":[{\"n\":\"\",\"t\":3}]}}}"
        val h = GhHistory.fromJson(odd)
        assertEquals(setOf("a/b"), h.repos.keys)
        assertEquals(0, h.repo("a/b").days.getValue("2026-11-18").clones)
        assertEquals(1, h.repo("a/b").days.size)
        assertTrue(h.repo("a/b").files.isEmpty())
    }

    @Test fun juntaCelularComCopiaDoDrive() {
        val phone = GhHistory().mergeDays(repo, listOf(GhDayStat("2026-11-19", clones = 48), GhDayStat("2026-11-20", clones = 5)), 10)
            .mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 200, 1)), "2026-11-20", 10).first
        val drive = GhHistory().mergeDays(repo, listOf(GhDayStat("2026-10-01", clones = 7), GhDayStat("2026-11-19", clones = 40)), 5)
            .mergeFiles(repo, listOf(GhAssetCount("Helio.apk", 100, 4)), "2026-10-01", 5).first
        val all = phone.mergeWith(drive)
        assertEquals(listOf("2026-10-01", "2026-11-19", "2026-11-20"), all.repo(repo).days.keys.toList())
        assertEquals(48, all.repo(repo).days.getValue("2026-11-19").clones)
        val f = all.repo(repo).files.getValue("Helio.apk")
        assertEquals(mapOf("2026-10-01" to 4, "2026-11-20" to 1), f.perDay.toMap())
        assertEquals(5, f.total)
        assertEquals(10, all.updated)
        // juntar duas vezes não dobra nada
        assertEquals(all.repo(repo), all.mergeWith(drive).repo(repo))
    }
}
