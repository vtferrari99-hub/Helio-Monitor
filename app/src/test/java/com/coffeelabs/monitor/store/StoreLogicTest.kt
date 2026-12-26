package com.coffeelabs.monitor.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreLogicTest {
    private val min = 60_000L
    private val day = 86_400_000L
    private var nextId = 1L
    private fun row(ts: Long, source: String, kind: String = "aviso", level: Int = 0, title: String = "x", data: Map<String, String> = emptyMap()) =
        StoreRow(nextId++, ts, source, kind, level, title, data)

    @Test fun aChaveDoAvisoDizAOrigem() {
        assertEquals(StoreLogic.FIREWALL, StoreLogic.sourceOf("fw:com.instagram.android"))
        assertEquals(StoreLogic.BLUETOOTH, StoreLogic.sourceOf("bt:AA:BB:CC:DD:EE:FF"))
        assertEquals("bt", StoreLogic.kindOf("bt:AA:BB:CC:DD:EE:FF"))
        assertEquals(StoreLogic.REDE, StoreLogic.sourceOf("lan:many"))
        assertEquals(StoreLogic.REDE, StoreLogic.sourceOf("wifi"))
        assertEquals(StoreLogic.REDE, StoreLogic.sourceOf("usb:/dev/bus/usb/001/002"))
        assertEquals(StoreLogic.GITHUB, StoreLogic.sourceOf("gh"))
        assertEquals(StoreLogic.ARQUIVOS, StoreLogic.sourceOf("dl:boleto.pdf"))
        assertEquals(StoreLogic.ARQUIVOS, StoreLogic.sourceOf("files:tidy"))
        assertEquals(StoreLogic.APPS, StoreLogic.sourceOf("install:com.x"))
        assertEquals(StoreLogic.APPS, StoreLogic.sourceOf("ask:com.x"))
        assertEquals(StoreLogic.SISTEMA, StoreLogic.sourceOf("temp"))
        assertEquals(StoreLogic.SISTEMA, StoreLogic.sourceOf("rule:3"))
        // o que não tem origem própria é segurança (acessibilidade, administrador, certificado, varredura surpresa…)
        assertEquals(StoreLogic.SEGURANCA, StoreLogic.sourceOf("acc:com.x"))
        assertEquals(StoreLogic.SEGURANCA, StoreLogic.sourceOf("spot:123"))
        assertEquals(StoreLogic.SEGURANCA, StoreLogic.sourceOf("status"))
        assertEquals("aviso", StoreLogic.kindOf(""))
        // toda origem usada tem nome e ícone
        StoreLogic.sources.forEach { assertTrue(it.id, it.label.isNotBlank() && it.icon.isNotBlank()) }
        assertEquals(StoreLogic.sources.size, StoreLogic.sources.map { it.id }.distinct().size)
    }

    @Test fun achaAOrigemPeloJeitoDeFalar() {
        assertEquals(StoreLogic.REDE, StoreLogic.find("do wifi")?.id)
        assertEquals(StoreLogic.REDE, StoreLogic.find("rede")?.id)
        assertEquals(StoreLogic.FIREWALL, StoreLogic.find("firewall")?.id)
        assertEquals(StoreLogic.APPS, StoreLogic.find("dos apps")?.id)
        assertEquals(StoreLogic.SISTEMA, StoreLogic.find("da bateria")?.id)
        assertEquals(StoreLogic.GITHUB, StoreLogic.find("github")?.id)
        assertEquals(StoreLogic.APRENDIZADO, StoreLogic.find("do aprendizado")?.id)
        assertEquals(StoreLogic.APRENDIZADO, StoreLogic.find("estudos")?.id)
        assertEquals(StoreLogic.APRENDIZADO, StoreLogic.sourceOf("estudo"))
        assertEquals(StoreLogic.REDE, StoreLogic.sourceOf("rotina:trafego"))
        org.junit.Assert.assertFalse(StoreLogic.routine(StoreLogic.KIND_LEARN))
        assertNull(StoreLogic.find("instagram"))
        assertNull(StoreLogic.find(""))
        // cada palavra leva a uma origem só
        val words = StoreLogic.sources.flatMap { it.words }
        assertEquals(words.size, words.distinct().size)
    }

    @Test fun rotinaNaoContaComoAcontecimento() {
        assertTrue(StoreLogic.routine(StoreLogic.KIND_SAMPLE))
        assertTrue(StoreLogic.routine(StoreLogic.KIND_DAY))
        assertTrue(StoreLogic.routine(StoreLogic.KIND_STATUS))
        assertFalse(StoreLogic.routine("fw"))
    }

    @Test fun cruzamentoPrecisaDeOrigensDiferentesEPerto() {
        val t = 1_000_000_000L
        val rows = listOf(
            // 1: Bluetooth novo e, 3 min depois, o firewall barrando → cruzamento (com amostra no meio, que não conta)
            row(t, StoreLogic.BLUETOOTH, "bt", 1, "Bluetooth novo"),
            row(t + 1 * min, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE),
            row(t + 3 * min, StoreLogic.FIREWALL, "fw", 2, "Firewall barrou X"),
            // 2: dois avisos da mesma origem, juntos → não é cruzamento
            row(t + 60 * min, StoreLogic.FIREWALL, "fw"),
            row(t + 61 * min, StoreLogic.FIREWALL, "fw"),
            // 3: origens diferentes, mas com 6 min de diferença → não é
            row(t + 120 * min, StoreLogic.REDE, "lan"),
            row(t + 126 * min, StoreLogic.APPS, "install"),
            // 4: rede + apps + github em sequência → um cruzamento só
            row(t + 200 * min, StoreLogic.REDE, "wifi", 0, "Wi-Fi novo"),
            row(t + 202 * min, StoreLogic.APPS, "install", 0, "App instalado"),
            row(t + 204 * min, StoreLogic.GITHUB, "gh", 1, "Clone"),
        )
        val found = StoreLogic.clusters(rows.shuffled(java.util.Random(7)))
        assertEquals(2, found.size)
        // do mais recente para o mais antigo
        assertEquals(listOf(StoreLogic.REDE, StoreLogic.APPS, StoreLogic.GITHUB), found[0].sources)
        assertEquals(t + 200 * min, found[0].start)
        assertEquals(t + 204 * min, found[0].end)
        assertEquals(1, found[0].level)
        assertEquals(listOf(StoreLogic.BLUETOOTH, StoreLogic.FIREWALL), found[1].sources)
        assertEquals(2, found[1].level)
        assertEquals(listOf("Bluetooth novo", "Firewall barrou X"), found[1].rows.map { it.title })
        assertTrue(StoreLogic.clusters(emptyList()).isEmpty())
    }

    @Test fun umMomentoNaoPassaDe15Minutos() {
        val t = 5_000_000_000L
        // avisos de 4 em 4 min alternando origem por 40 min: sem o teto, seria um momento só
        val rows = (0..10).map { row(t + it * 4 * min, if (it % 2 == 0) StoreLogic.REDE else StoreLogic.FIREWALL, "x") }
        val found = StoreLogic.clusters(rows)
        assertTrue(found.size >= 2)
        found.forEach { assertTrue(it.end - it.start <= 15 * min) }
        assertEquals(rows.size, found.sumOf { it.rows.size })
    }

    @Test fun inicioDoDiaRespeitaOFuso() {
        val brt = -3 * 3_600_000L
        // 2026-11-22 01:30 UTC ainda é dia 21 em Brasília (22:30)
        val ts = 1_795_311_000_000L
        val start = StoreLogic.dayStart(ts, brt)
        assertTrue(start <= ts && ts - start < day)
        assertEquals(0L, Math.floorMod(start + brt, day))
        assertEquals(start, StoreLogic.dayStart(start, brt))
        assertEquals(start, StoreLogic.dayStart(start + day - 1, brt))
        assertEquals(start + day, StoreLogic.dayStart(start + day, brt))
        // antes de 1970 também funciona (conta para trás)
        assertEquals(-day, StoreLogic.dayStart(-1L, 0L))
    }

    @Test fun diaDeAmostrasViraResumo() {
        fun s(bat: Int, temp: String, ram: String, livre: Long) =
            row(0, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE, data = mapOf("bat" to bat.toString(), "temp" to temp, "ram" to ram, "livre" to livre.toString()))
        val sum = StoreLogic.daySummary(listOf(s(80, "30.5", "60.0", 5000), s(42, "36.2", "71.5", 4000), s(100, "28.0", "65.0", 4500), row(0, StoreLogic.FIREWALL, "fw")))!!
        assertEquals("3", sum["n"])
        assertEquals("42", sum["bat_min"])
        assertEquals("100", sum["bat_max"])
        assertEquals("36.2", sum["temp_max"])
        assertEquals("65.5", sum["ram_med"])
        assertEquals("71.5", sum["ram_max"])
        assertEquals("4000", sum["livre_min"])
        assertEquals("3 amostras · bateria 42–100% · até 36.2 °C · RAM média 65.5%", StoreLogic.dayTitle(sum))
        // o resumo volta a ser lido como números (é o que fica guardado no lugar das amostras)
        assertEquals(sum, StoreLogic.daySummary(listOf(s(80, "30.5", "60.0", 5000), s(42, "36.2", "71.5", 4000), s(100, "28.0", "65.0", 4500))))
        // amostra sem um dos números só fica fora daquele número
        val partial = StoreLogic.daySummary(listOf(row(0, StoreLogic.SISTEMA, StoreLogic.KIND_SAMPLE, data = mapOf("bat" to "50"))))!!
        assertEquals("50", partial["bat_min"])
        assertNull(partial["temp_max"])
        assertEquals("1 amostras · bateria 50–50%", StoreLogic.dayTitle(partial))
        assertNull(StoreLogic.daySummary(listOf(row(0, StoreLogic.FIREWALL, "fw"))))
        assertNull(StoreLogic.daySummary(emptyList()))
    }

    @Test fun textoGrandeECortado() {
        assertEquals("a b c", StoreLogic.tidy("  a\n b\t\tc ", 10))
        val cut = StoreLogic.tidy("x".repeat(500), StoreLogic.MAX_TITLE)
        assertEquals(StoreLogic.MAX_TITLE, cut.length)
        assertTrue(cut.endsWith("…"))
        assertEquals("curto", StoreLogic.tidy("curto", 5))
    }
}
