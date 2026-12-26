package com.coffeelabs.monitor.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeTextTest {
    @Test fun leOJsonDoOuvido() {
        assertEquals("helio", WakeText.field("{\n  \"partial\" : \"helio\"\n}", "partial"))
        assertEquals("helio preciso saber a bateria", WakeText.field("{\"text\": \"helio preciso saber a bateria\"}", "text"))
        assertEquals("", WakeText.field("{\"text\" : \"\"}", "text"))
        assertEquals("", WakeText.field(null, "text"))
        assertEquals("", WakeText.field("{\"partial\": \"helio\"}", "text"))
        assertEquals("diz \"oi\"", WakeText.field("{\"text\": \"diz \\\"oi\\\"\"}", "text"))
    }

    @Test fun ouveAPalavraHelio() {
        assertTrue(WakeText.hasWake("helio"))
        assertTrue(WakeText.hasWake("[unk] helio"))
        assertTrue(WakeText.hasWake("Hélio"))
        assertFalse(WakeText.hasWake("[unk]"))
        assertFalse(WakeText.hasWake(""))
        assertFalse(WakeText.hasWake("helioinho"))
    }

    @Test fun separaOPedido() {
        assertEquals("preciso saber a bateria", WakeText.command("helio preciso saber a bateria"))
        assertEquals("que horas sao", WakeText.command("ok hélio que horas são"))
        assertEquals("como esta a ram", WakeText.command(" hélio  hélio como está a RAM"))
        // o reconhecimento completo trocou a palavra no começo: o vigia já tinha ouvido Hélio
        assertEquals("como esta a ram", WakeText.command("élio como está a ram"))
        // só o nome (ainda sem pedido)
        assertNull(WakeText.command("helio"))
        assertNull(WakeText.command(" [unk] helio "))
        assertNull(WakeText.command(""))
        // o reconhecimento completo escreveu outra palavra no lugar de "Hélio", ou nem escreveu (o vigia já ouviu o chamado)
        assertEquals("pausar musica", WakeText.command("hello pausar música"))
        assertEquals("proxima musica", WakeText.command("ok élio próxima música"))
        assertEquals("proxima musica", WakeText.command("próxima música"))
        assertEquals("tocar musica", WakeText.command("eli tocar música"))
        assertEquals("qual o seu nome", WakeText.command("qual o seu nome"))
        assertEquals("que horas sao", WakeText.command("o hélio que horas são"))
        // pedido que chega em pedaços (pausa depois de "Hélio,")
        assertEquals("qual o wifi", WakeText.command(" helio qual o wifi"))
        assertEquals(WakeText.MAX_LEN, WakeText.command("helio " + "a".repeat(900))!!.length)
    }

    @Test fun panicoNuncaPorVoz() {
        // app fechado: a frase que o dono pediu
        assertEquals(WakeText.OPEN_APP, WakeText.refusal("modo pânico", background = true))
        assertEquals(WakeText.OPEN_APP, WakeText.refusal("trava tudo", background = true, panic = true))
        assertEquals(WakeText.OPEN_APP, WakeText.refusal("fui hackeado", background = true))
        // app aberto, pelo microfone: só pelo botão
        assertEquals(WakeText.PANIC_TOUCH, WakeText.refusal("travar agora", background = false))
        assertEquals(WakeText.PANIC_TOUCH, WakeText.refusal("travar", background = false, panic = true))
        // pedido comum pelo microfone com o app aberto: segue
        assertNull(WakeText.refusal("apagar arquivo boleto.pdf", background = false))
        assertNull(WakeText.refusal("como está a bateria", background = false))
    }

    @Test fun travasComOAppFechado() {
        listOf(
            "apagar os apks da pasta download", "destrancar memórias", "restaurar todos", "esvaziar quarentena",
            "conectar drive", "fazer backup", "atualizar o helio", "instalar o apk", "o que você lembra de mim",
            "desligar o vigia de downloads", "parar alertas", "desligar o firewall", "ligar internet do helio",
            "ligar conector clima", "bloquear aparelho 3", "helio toque", "minhas correções", "abrir storm",
            // modo discreto e guarda: o que mexe em ajuste ou desliga defesa só com o app aberto
            "ficar invisível", "ativar modo discreto", "me esconde", "esconder meu sinal", "sumir do radar",
            "desligar guarda de rastreadores", "desligar radar em segundo plano", "limpar tentativas",
            // 1.20.1: o que abre site fora da lista fixa
            "confirmar pesquisa profunda energia solar", "confirmar baixar apk https://exemplo.com/app.apk",
        ).forEach { assertEquals(it, WakeText.OPEN_APP, WakeText.refusal(it, background = true)) }
        // GitHub (trancado com a digital) e trava de abertura do Hélio
        assertEquals(WakeText.OPEN_APP, WakeText.refusal("quem visitou meu repositório", background = true, github = true))
        assertEquals(WakeText.OPEN_APP, WakeText.refusal("como está a bateria", background = true, appLock = true))
        // consultas do dia a dia passam
        listOf(
            "como está a bateria", "quanto de memória ram", "preciso saber o espaço", "quem está no wifi", "temperatura",
            "tocar música rock no spotify", "aumentar volume", "como está o tempo", "esse wifi é seguro",
            "guarda", "modo discreto", "estou visível", "tentativas de conexão", "radar",
        ).forEach { assertNull(it, WakeText.refusal(it, background = true)) }
        // desligar a escuta sempre vale (até com a trava de abertura)
        assertNull(WakeText.refusal("desligar escuta", background = true, appLock = true))
        assertNull(WakeText.refusal("para de me ouvir", background = true, appLock = true))
    }

    @Test fun surdoEnquantoFala() {
        WakeState.chatMic = false
        WakeState.speaking(true, now = 1_000)
        assertTrue(WakeState.muted(now = 1_100))
        WakeState.speaking(false, now = 2_000)
        assertTrue(WakeState.muted(now = 2_500))   // eco da própria voz
        assertFalse(WakeState.muted(now = 3_000))
        WakeState.chatMic = true
        assertTrue(WakeState.muted(now = 9_000))
        WakeState.chatMic = false
        // a voz do celular não avisou que acabou: depois de 45 s a escuta volta a reagir
        WakeState.speaking(true, now = 10_000)
        assertTrue(WakeState.muted(now = 30_000))
        assertFalse(WakeState.muted(now = 10_000 + WakeState.MAX_SPEAK_MS + 1))
        WakeState.speaking(false, now = 0)
    }

    @Test fun microfoneMudo() {
        // aberto há 30 s sem nenhum som: o Android está mandando silêncio
        assertTrue(WakeDiag.quiet(now = 31_000, sinceSound = 0, opened = 1_000))
        // teve som há 5 s
        assertFalse(WakeDiag.quiet(now = 31_000, sinceSound = 26_000, opened = 1_000))
        // acabou de abrir
        assertFalse(WakeDiag.quiet(now = 31_000, sinceSound = 0, opened = 25_000))
        assertEquals("nunca", WakeDiag.ago(0, now = 5_000))
        assertEquals("há 12 s", WakeDiag.ago(3_000, now = 15_000))
        assertEquals("há 3 min", WakeDiag.ago(0 + 1, now = 180_001))
    }
}
