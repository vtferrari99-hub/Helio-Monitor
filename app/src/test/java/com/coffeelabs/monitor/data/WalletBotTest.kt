package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class WalletBotTest {
    private val rule = BotRule(lamports = 500_000_000, refUsd = 100.0, gainPct = 8.0, lossPct = 4.0, slippageBps = 50, createdAt = 1L)

    @Test fun alvosDaPorcentagem() {
        val (g, l) = WalletBot.targets(rule)
        assertEquals(108.0, g, 1e-9); assertEquals(96.0, l, 1e-9)
        assertNull(WalletBot.check(rule, 107.99))
        assertEquals(BotSide.GANHO, WalletBot.check(rule, 108.0))
        assertEquals(BotSide.PERDA, WalletBot.check(rule, 95.5))
        // pausada, concluída ou já esperando a digital: não dispara de novo
        assertNull(WalletBot.check(rule.copy(active = false), 200.0))
        assertNull(WalletBot.check(rule.copy(done = true), 200.0))
        assertNull(WalletBot.check(rule.copy(hit = BotHit(BotSide.GANHO, 110.0, 2L)), 200.0))
        assertNull(WalletBot.check(rule, null)); assertNull(WalletBot.check(null, 200.0)); assertNull(WalletBot.check(rule, Double.NaN))
    }

    @Test fun reservaETrocaPossivel() {
        assertEquals(990_000_000L, WalletBot.maxSell(1_000_000_000))
        assertEquals(0L, WalletBot.maxSell(5_000_000))
        assertEquals(500_000_000L, WalletBot.sellNow(rule, 2_000_000_000))
        // saldo caiu: troca o que dá
        assertEquals(290_000_000L, WalletBot.sellNow(rule, 300_000_000))
        assertNull(WalletBot.sellNow(rule, 10_500_000))
    }

    @Test fun camposDaRegra() {
        assertNull(WalletBot.ruleProblem(500_000_000, 1_000_000_000, 100.0, 8.0, 4.0, 50))
        assertTrue(WalletBot.ruleProblem(null, null, 100.0, 8.0, 4.0, 50)!!.contains("quanto SOL"))
        assertTrue(WalletBot.ruleProblem(500_000, null, 100.0, 8.0, 4.0, 50)!!.contains("mínimo"))
        assertTrue(WalletBot.ruleProblem(995_000_000, 1_000_000_000, 100.0, 8.0, 4.0, 50)!!.contains("Passa"))
        assertTrue(WalletBot.ruleProblem(500_000_000, null, null, 8.0, 4.0, 50)!!.contains("referência"))
        assertTrue(WalletBot.ruleProblem(500_000_000, null, 100.0, 0.1, 4.0, 50)!!.contains("ganho"))
        assertTrue(WalletBot.ruleProblem(500_000_000, null, 100.0, 8.0, 60.0, 50)!!.contains("perda"))
        assertTrue(WalletBot.ruleProblem(500_000_000, null, 100.0, 8.0, 4.0, 500)!!.contains("derrapagem"))
        assertEquals(8.5, WalletBot.parsePct("8,5%")!!, 1e-9)
        assertEquals(1234.5, WalletBot.parseUsd("US$ 1,234.50")!!, 1e-9)
        assertEquals(180.25, WalletBot.parseUsd("180,25")!!, 1e-9)
    }

    @Test fun limitesEmReais() {
        val lim = BotLimits(300.0, 600.0)
        assertNull(WalletBot.overLimit(250.0, lim, 0.0))
        assertTrue(WalletBot.overLimit(350.0, lim, 0.0)!!.contains("por troca"))
        assertTrue(WalletBot.overLimit(250.0, lim, 400.0)!!.contains("do dia"))
        assertTrue(WalletBot.overLimit(null, lim, 0.0)!!.contains("Cotações"))
        assertTrue(WalletBot.overLimit(10.0, null, 0.0)!!.contains("limites"))
        assertTrue(WalletBot.limitsProblem(700.0, 600.0)!!.contains("não pode passar"))
        val day = 1_700_000_000_000L
        val log = listOf(BotTrade(day, 100.0, "a"), BotTrade(day - 86_400_000L * 2, 999.0, "b"))
        assertEquals(100.0, WalletBot.spentToday(log, day, ZoneOffset.UTC), 1e-9)
    }

    @Test fun avisoSemValorDaCarteira() {
        val (t, m) = WalletBot.hitAlert(BotSide.PERDA, 96.0, rule)
        assertTrue(t.contains("perda"))
        assertTrue(m.contains("digital"))
        assertTrue(!m.contains("SOL protegido") && !m.contains("0,5"))
    }

    @Test fun guardaEVolta() {
        val r = rule.copy(hit = BotHit(BotSide.GANHO, 109.5, 99L), active = false)
        assertEquals(r, WalletBot.decodeRule(WalletBot.encodeRule(r)))
        assertEquals(rule, WalletBot.decodeRule(WalletBot.encodeRule(rule)))
        assertEquals(BotLimits(1.5, 2.5), WalletBot.decodeLimits(WalletBot.encodeLimits(BotLimits(1.5, 2.5))))
        val ev = listOf(BotEvent(1L, "a"), BotEvent(2L, "b"))
        assertEquals(ev, WalletBot.decodeEvents(WalletBot.encodeEvents(ev)))
        val tr = listOf(BotTrade(1L, 2.0, "s"))
        assertEquals(tr, WalletBot.decodeTrades(WalletBot.encodeTrades(tr)))
        assertNull(WalletBot.decodeRule("lixo"))
    }

    @Test fun precoAgoraPeloMinuto() {
        val u = WalletBot.priceUrl(1_000_000)
        assertTrue(u.contains("granularity=ONE_MINUTE") && u.contains("start=999700") && u.contains("end=1000000"))
    }

    @Test fun telaSimples() {
        // três jeitos prontos e "Meu jeito"
        assertEquals(listOf("Cauteloso", "Equilibrado", "Ousado"), WalletBot.PRESETS.map { it.label })
        assertEquals("Equilibrado", WalletBot.presetOf(10.0, 5.0)!!.label)
        assertNull(WalletBot.presetOf(8.0, 4.0))
        // fatias do que dá para proteger (deixa 0,01 SOL), arredondadas para baixo em 0,0001 SOL
        assertEquals(495_000_000L, WalletBot.share(1_000_000_000, 50))
        assertEquals(990_000_000L, WalletBot.share(1_000_000_000, 100))
        assertEquals(247_500_000L, WalletBot.share(1_000_000_000, 25))
        assertEquals(0L, WalletBot.share(5_000_000, 50))
        assertEquals(0L, WalletBot.share(1_234_567_891, 50) % 100_000)
        // régua: perda < referência < ganho, e o preço de agora no meio
        val (l, ref, g, now) = WalletBot.ruler(rule, 100.0)
        assertTrue(l in 0f..1f && l < ref && ref < g && g <= 1f)
        assertEquals(ref, now, 1e-6f)
        // preço além do ganho: o ponto fica depois do alvo, dentro da barra
        val past = WalletBot.ruler(rule, 120.0)
        assertTrue(past[3] > past[2] && past[3] <= 1f)
        // sem preço: o ponto fica na referência
        assertEquals(WalletBot.ruler(rule, null)[1], WalletBot.ruler(rule, null)[3], 1e-6f)
    }
}
