package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetSkillTest {
    private val on = HashMap<String, Boolean>()
    private var offline = false
    private var log = listOf(NetLog(System.currentTimeMillis(), "Clima", "api.open-meteo.com", null), NetLog(System.currentTimeMillis(), "Cotações", "evil.com", "site fora da lista"))
    private fun net() = NetAccess(
        list = { listOf(NetItem("CLIMA", "Clima", on["CLIMA"] != false, "cidade", "api.open-meteo.com"), NetItem("COTACAO", "Cotações", on["COTACAO"] != false, "moeda", "api.coingecko.com"), NetItem("WIKIPEDIA", "Wikipédia", true, "termo", "pt.wikipedia.org")) },
        set = { id, v -> on[id] = v }, offline = offline, setOffline = { offline = it }, log = { log }, clearLog = { log = emptyList() },
    )
    private fun ask(s: String): Reply { val q = HelioNorm.of(s); assertTrue(s, NetSkill.matches(q)); return NetSkill.answer(q, net()) }

    @Test fun lista() {
        val r = ask("conectores do Hélio")
        assertTrue(r.card!!.rows.any { "Clima" in it.first })
        assertEquals(3, r.actions.size)
        assertTrue(r.actions.any { it.query == "abrir apis" })
    }
    @Test fun desligaELigaUm() {
        ask("desligar conector cotações"); assertEquals(false, on["COTACAO"]); assertTrue(on["CLIMA"] != false)
        // 1.20.1: ligar é com a digital, na aba APIs: o chat só abre a aba
        ask("ligar conector cotacoes").let { assertTrue(it.apis); assertEquals(false, on["COTACAO"]) }
        ask("desligar conector wikipédia"); assertEquals(false, on["WIKIPEDIA"])
    }
    @Test fun semNomePergunta() { assertTrue("Qual conector" in ask("desligar conector").text); assertTrue(on.isEmpty()) }
    @Test fun offlineEVolta() {
        ask("modo offline"); assertTrue(offline)
        // 1.20.1: voltar a ligar é com a digital (aba APIs); o chat não liga sozinho
        assertTrue(ask("ligar internet do Hélio").apis); assertTrue(offline)
        assertTrue(ask("voltar online").apis); assertTrue(offline)
        ask("desligar internet do helio"); assertTrue(offline)
    }
    @Test fun registro() {
        val r = ask("o que saiu do celular hoje?")
        assertTrue(r.text, "1 chamada" in r.text && "1 barrada" in r.text)
        ask("limpar registro de internet"); assertTrue(log.isEmpty())
        assertTrue("não falei" in ask("o que saiu do celular hoje?").text)
    }
    @Test fun naoRoubaOutrasFrases() {
        for (s in listOf("desligar wifi", "quem esta no wifi", "ligar bluetooth", "clima hoje", "cotacao do dolar", "registro de chamadas"))
            assertFalse(s, NetSkill.matches(HelioNorm.of(s)))
    }
}
