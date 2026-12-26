package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.DiscreetState
import com.coffeelabs.monitor.data.FixAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscreetSkillTest {
    private val open = DiscreetState(btOn = true, btVisible = false, name = "Galaxy S25 FE de Ana", nfcOn = true, hotspotOn = false, wifiOn = true, wifiScanAlways = true)
    private val closed = DiscreetState(btOn = false, btVisible = false, name = "Galaxy S25 FE", nfcOn = false, hotspotOn = false, wifiOn = false, wifiScanAlways = false)

    private fun say(s: String, st: DiscreetState = open, touch: Boolean = true): Reply =
        DiscreetSkill.answer(DiscreetSkill.ask(s) ?: error("\"$s\" não é do modo discreto"), DiscreetAccess({ st }, touch))

    @Test fun frasesDoModoDiscreto() {
        for (s in listOf(
            "modo discreto", "Modo discreto", "helio, modo discreto", "estou visível?", "tô exposto?", "o que me expõe?", "quem me vê?", "quem enxerga meu celular?",
            "meu celular está visível?", "o que meu celular mostra para fora?", "visibilidade",
            "ficar invisível", "quero ficar invisível", "fica discreto", "me deixa invisível", "ativar modo discreto", "entrar no modo discreto", "modo invisível",
            "me esconde", "esconder meu sinal", "ocultar o celular", "sumir do radar",
            "sair do modo discreto", "desligar modo discreto", "voltar a ficar visível",
        )) assertNotNull("\"$s\" deveria ser do modo discreto", DiscreetSkill.ask(s))
        for (s in listOf(
            "radar", "limpar radar", "desligar bluetooth", "ligar bluetooth", "modo trava", "modo avião", "modo escuro", "esconder notificações", "o que você vê?",
            "quem está no meu wifi?", "esse wi-fi é seguro?", "estou sendo rastreado?", "ficar offline", "modo offline",
        )) assertNull("\"$s\" não é do modo discreto", DiscreetSkill.ask(s))
    }

    @Test fun mostraOQueEstaExposto() {
        say("modo discreto").let { r ->
            assertEquals("Modo discreto", r.card!!.title); assertEquals(Tone.BAD, r.card!!.tone)
            assertTrue(r.text, r.text.startsWith("1 ponto(s) deixam o celular visível agora e 3 pedem atenção."))
            assertEquals("🔴 Bluetooth", r.card!!.rows.first().first)
            assertEquals(listOf("Ficar discreto", "Trocar nome", "Abrir Bluetooth"), r.actions.map { it.label })
            assertEquals(FixAction.DEVICE_NAME, r.actions[1].fix)
            assertTrue("Quick Share" in r.text) // o que não dá para ler é dito, não escondido
        }
        say("estou visível?", closed).let { r ->
            assertEquals(Tone.GOOD, r.card!!.tone); assertTrue(r.text.startsWith("Você está discreto")); assertTrue(r.actions.isEmpty())
        }
    }

    @Test fun ficarDiscretoPedeDigitalESoCorta() {
        say("ficar invisível").let { r ->
            assertEquals("DISCREET", r.autoTouch); assertEquals(ChatAction.Kind.TOUCH, r.actions.single().kind); assertEquals("DISCREET", r.actions.single().query)
            assertTrue(r.text, "o Bluetooth e o NFC" in r.text); assertTrue("digital" in r.text)
        }
        // sem o Hélio Toque: nada automático, só os botões do Android
        say("ficar invisível", touch = false).let { r ->
            assertNull(r.autoTouch); assertEquals(listOf(FixAction.BT_DISABLE, FixAction.NFC_PANEL), r.actions.map { it.fix })
        }
        // só o Bluetooth ligado: fala só dele
        say("me esconde", open.copy(nfcOn = false)).let { assertTrue(it.text, "o Bluetooth por você" in it.text) }
        // já desligado: não pede digital à toa
        say("ativar modo discreto", closed).let { assertNull(it.autoTouch); assertTrue(it.actions.isEmpty()); assertTrue("já está discreto" in it.text) }
        // voltar: ligar é sempre com você
        say("sair do modo discreto").let { assertNull(it.autoTouch); assertEquals("ligar bluetooth", it.actions.first().query) }
    }
}
