package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertTalkTest {
    @Test fun avisoDosArquivosJaVaiAtrasDosFatos() {
        val a = HelioAlert(1, "files", "⚠️ Muitos arquivos sumiram",
            "414 arquivo(s) foram apagados ou movidos desde a última checagem, a maioria de WhatsApp. Se não foi você nem um app que você usa para limpar, me diga \"o que mudou nos arquivos\".", 1, 0)
        val o = AlertTalk.opening(a, "08:24")
        assertEquals("o que mudou nos arquivos", o.run)
        assertTrue(o.text.startsWith("Sobre o aviso das 08:24 (atenção): ⚠️ Muitos arquivos sumiram"))
        assertTrue(o.text.contains("414 arquivo(s)"))
        assertEquals(listOf("status de segurança"), o.buttons.map { it.second })
    }

    @Test fun semPedidoCitadoOfereceOStatus() {
        val a = HelioAlert(2, "fw", "🧱 Firewall barrou Instagram", "Tentou usar a internet fora da tela.", 2, 0)
        val o = AlertTalk.opening(a, "09:00")
        assertNull(o.run)
        assertTrue(o.text.contains("Foi você?"))
        assertEquals("Status de segurança", o.buttons.single().first)
    }

    @Test fun avisoDeAparelhoNovoViraOAssunto() {
        val a = HelioAlert(3, "lan:n:amzn.dmgr:b4c1", "🆕 Aparelho novo no Wi-Fi \"IB Corretora-5G\"",
            "📺 Amazon Fire TV (192.168.1.187) entrou na rede. Se não é de ninguém da casa, troque a senha do Wi-Fi.", 1, 0)
        assertEquals("192.168.1.187", AlertTalk.lanNew(a))
        val o = AlertTalk.opening(a, "11:37")
        assertNull(o.run)
        assertEquals("investigar o aparelho 192.168.1.187", o.topic)
        assertTrue(o.text.contains("diga \"verifique\""))
        assertEquals(listOf("O que é esse aparelho?", "É de casa", "Não conheço", "Quem está no Wi-Fi?"), o.buttons.map { it.first })
        // empresa: o nome do Wi-Fi entre aspas não vira pedido
        val emp = a.copy(title = "🏢 Aparelho novo na rede da empresa", text = "💻 PC (192.168.1.50) entrou no Wi-Fi \"Corp\". Se ninguém da equipe reconhece, troque a senha.")
        assertEquals("investigar o aparelho 192.168.1.50", AlertTalk.opening(emp, "20:10").topic)
        assertEquals("", AlertTalk.lanNew(a.copy(title = "🆕 3 aparelhos novos no Wi-Fi \"Casa\"", text = "📺 TV, ❔ Aparelho sem nome. Abra o Hélio.")))
        assertNull(AlertTalk.lanNew(a.copy(key = "files")))
        assertNull(AlertTalk.opening(HelioAlert(2, "fw", "🧱 Firewall barrou Instagram", "x", 2, 0), "09:00").topic)
    }

    @Test fun pedidosCitados() {
        assertEquals(listOf("o que mudou nos arquivos", "maiores arquivos"), AlertTalk.commands("diga “o que mudou nos arquivos” ou \"maiores arquivos.\""))
        assertTrue(AlertTalk.commands("sem nada \"x\" citado").isEmpty())
    }
}
