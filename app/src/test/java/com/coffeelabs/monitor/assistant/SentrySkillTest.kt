package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.BtAttempt
import com.coffeelabs.monitor.data.FixAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentrySkillTest {
    private var track = false
    private var cleared = 0
    private var tries = listOf(
        BtAttempt("AA:BB:CC:DD:EE:01", "Fone X", "fone/caixa de som", BtAttempt.Kind.PAIR_ASK, 10 * 60_000L),
        BtAttempt("AA:BB:CC:DD:EE:02", "Aparelho sem nome", "computador", BtAttempt.Kind.CONNECT_UNPAIRED, 0L),
    )

    private fun access(ready: Boolean = true, radar: Boolean = true, wifi: Boolean = true, bt: Boolean = true, btAllowed: Boolean = true, last: Long = 0L) = SentryAccess(
        wifiOn = wifi, btOn = bt, btAllowed = btAllowed, trackOn = track, trackReady = ready, radarAllowed = radar,
        setTrack = { track = it }, lastSweep = last, attempts = { tries }, clearAttempts = { cleared++; tries = emptyList() }, now = { 20 * 60_000L },
    )

    private fun say(s: String, a: SentryAccess = access()): Reply = SentrySkill.answer(SentrySkill.ask(s) ?: error("\"$s\" não é da guarda"), a)

    @Test fun frasesDaGuarda() {
        for (s in listOf(
            "guarda", "Guarda", "helio, guarda", "status da guarda", "como está a guarda?", "guarda de rede", "guarda do bluetooth", "segurança ativa", "guarda de rastreadores",
            "tentativas de conexão", "tentativas", "ver tentativas de pareamento", "quem tentou conectar?", "alguém tentou parear no meu celular?", "quem tentou se conectar no meu bluetooth?",
            "ligar guarda de rastreadores", "ativar radar em segundo plano", "vigiar rastreadores", "me avise se tiver rastreador comigo",
            "desligar guarda de rastreadores", "desligar radar em segundo plano", "parar de vigiar rastreadores", "limpar tentativas", "apagar as tentativas",
        )) assertNotNull("\"$s\" deveria ser da guarda", SentrySkill.ask(s))
        // o que é de outros donos continua com eles
        for (s in listOf(
            "radar", "ligar o radar", "desligar radar", "limpar radar", "radar wifi", "tem rastreador comigo?", "ligar guarda de instalação", "desligar guarda de instalação",
            "alguém tentou entrar no meu wifi?", "tentar de novo", "tenta de novo", "bluetooth", "aparelhos pareados", "quem está no meu wifi?", "guarda-chuva", "vou precisar de guarda chuva?",
            "ligar avisos de bluetooth", "status de segurança", "firewall",
        )) assertNull("\"$s\" não é da guarda", SentrySkill.ask(s))
    }

    @Test fun statusMostraOQueFalta() {
        say("guarda", access(last = 15 * 60_000L)).let { r ->
            assertEquals("Guarda de rede e Bluetooth", r.card!!.title)
            assertEquals("desligada", r.card!!.rows[2].second)
            assertEquals("2", r.card!!.rows[3].second)
            assertTrue(r.actions.any { it.query == SentrySkill.ASK_TRACK_ON }); assertTrue(r.actions.any { it.query == SentrySkill.ASK_ATTEMPTS })
        }
        track = true
        say("guarda", access(last = 15 * 60_000L)).let { r ->
            assertEquals(Tone.GOOD, r.card!!.tone); assertTrue(r.text, "completa" in r.text)
            assertEquals("✓ ligada · ouviu há 5 min", r.card!!.rows[2].second)
            assertFalse(r.actions.any { it.query == SentrySkill.ASK_TRACK_ON })
        }
        assertEquals("falta permissão", say("guarda", access(ready = false)).card!!.rows[2].second)
        assertEquals("✓ ligada (ainda sem conferência)", say("guarda", access()).card!!.rows[2].second)
        say("guarda", access(btAllowed = false, wifi = false)).let { r ->
            assertEquals("falta permissão", r.card!!.rows[1].second); assertEquals("desligado", r.card!!.rows[0].second)
            assertTrue(r.actions.any { it.kind == ChatAction.Kind.BLUETOOTH })
        }
    }

    @Test fun ligarEDesligarRastreadores() {
        assertTrue("ligada ✓" in say("ligar guarda de rastreadores").text); assertTrue(track)
        assertTrue("desligada" in say("desligar radar em segundo plano").text); assertFalse(track)
        // sem a localização "o tempo todo": fica marcada e mostra o caminho
        say("radar em segundo plano", access()).let { assertEquals("Guarda de rede e Bluetooth", it.card!!.title) } // só a frase: mostra o estado
        say("ativar radar em segundo plano", access(ready = false)).let { r ->
            assertTrue(track); assertTrue(r.text, "Permitir o tempo todo" in r.text)
            assertEquals(FixAction.APP_DETAILS, r.actions.single().fix); assertEquals("self", r.actions.single().pkg)
        }
        // sem nem a permissão do radar: primeiro o pedido normal, depois a tela do app
        say("ligar guarda de rastreadores", access(ready = false, radar = false)).let { r ->
            assertEquals(listOf(ChatAction.Kind.RADAR, ChatAction.Kind.FIX), r.actions.map { it.kind })
        }
    }

    @Test fun tentativasListamEApagam() {
        say("quem tentou conectar?").let { r ->
            assertTrue(r.text, r.text.startsWith("2 registro(s)")); assertTrue(r.text, "2 de aparelho que tentou" in r.text)
            assertEquals("Fone X (fone/caixa de som) · EE:01" to "pediu pareamento · há 10 min", r.card!!.rows[0])
            assertEquals("conectou sem estar pareado · há 20 min", r.card!!.rows[1].second)
        }
        assertTrue("apagado" in say("limpar tentativas").text); assertEquals(1, cleared)
        assertTrue(say("tentativas de conexão").text.startsWith("Nenhuma tentativa"))
    }
}
