package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.kit.Parallax25
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.35.0: chat inicial em conversa (rolagem) e fundo 2.5D (camadas). 1.42.0: Hélio grande e comandos em coluna. */
class TalkLayoutTest {

    @Test fun azulSeFundeNoEnviar() {
        // só onde o azul abre os comandos, e só com o campo tocado
        assertTrue(TalkLayout.raiseSend(menuButton = true, focused = true))
        assertFalse(TalkLayout.raiseSend(menuButton = true, focused = false))
        assertFalse(TalkLayout.raiseSend(menuButton = false, focused = true)) // Storm e abas: o azul já envia
        // antes: só o círculo azul, com a seta para cima
        assertEquals(TalkLayout.ORB, TalkLayout.slotWidth(0f), 0.01f)
        assertEquals(TalkLayout.ORB / 2f, TalkLayout.sendCorner(0f), 0.01f)
        assertEquals(1f, TalkLayout.orbIcon(0f), 0.01f)
        assertEquals(0f, TalkLayout.sendContent(0f), 0.01f)
        // depois: só o Enviar, retangular de pontas curvas (o azul sumiu dentro dele)
        assertEquals(TalkLayout.SEND_W, TalkLayout.slotWidth(1f), 0.01f)
        assertEquals(TalkLayout.SEND_CORNER, TalkLayout.sendCorner(1f), 0.01f)
        assertEquals(0f, TalkLayout.orbIcon(1f), 0.01f)
        assertEquals(1f, TalkLayout.sendContent(1f), 0.01f)
        assertEquals(90f, TalkLayout.orbTurn(1f), 0.01f)
        // a seta some antes de o texto chegar: nunca os dois por cima um do outro
        for (i in 0..100) { val t = i / 100f; assertTrue("t=$t", TalkLayout.orbIcon(t) == 0f || TalkLayout.sendContent(t) == 0f) }
        // a gota achata no meio e volta inteira nas pontas
        assertEquals(1f, TalkLayout.squash(0f), 0.001f)
        assertEquals(1f, TalkLayout.squash(1f), 0.001f)
        assertEquals(0.90f, TalkLayout.squash(0.5f), 0.001f)
        // fora de 0..1 nada estoura
        assertEquals(TalkLayout.SEND_W, TalkLayout.slotWidth(3f), 0.01f)
        assertEquals(TalkLayout.ORB, TalkLayout.slotWidth(-1f), 0.01f)
    }

    @Test fun velocidadeDoTeclado() {
        assertEquals(650, KeyboardPace.clamp(640))
        assertEquals(KeyboardPace.MIN, KeyboardPace.clamp(0))
        assertEquals(KeyboardPace.MAX, KeyboardPace.clamp(99_999))
        assertEquals(KeyboardPace.MIN, KeyboardPace.fromSlider(0f))
        assertEquals(KeyboardPace.MAX, KeyboardPace.fromSlider(1f))
        assertEquals(800, KeyboardPace.fromSlider(KeyboardPace.toSlider(800)))
        assertEquals("0,65 s", KeyboardPace.label(650))
        assertEquals("1,20 s", KeyboardPace.label(1200))
        assertEquals("rápido", KeyboardPace.feel(250))
        assertEquals("calmo", KeyboardPace.feel(KeyboardPace.OPEN_DEFAULT))
        assertEquals("câmera lenta", KeyboardPace.feel(2000))
        // subindo, a barra cola no teclado; descendo, vem no tempo do Hélio, sem ficar atrás do teclado
        assertEquals(300f, KeyboardPace.barLift(imeNow = 300f, glide = 900f, closing = false), 0.01f)
        assertEquals(700f, KeyboardPace.barLift(imeNow = 200f, glide = 700f, closing = true), 0.01f)
        assertEquals(500f, KeyboardPace.barLift(imeNow = 500f, glide = 100f, closing = true), 0.01f)
    }

    @Test fun falaNovaDesceSoSeVoceEstaNoFim() {
        assertTrue(TalkScroll.follow(pinned = true, lastFromUser = false))
        // subiu para ler o começo: a resposta do Hélio não puxa a tela
        assertFalse(TalkScroll.follow(pinned = false, lastFromUser = false))
        // a sua fala sempre desce, mesmo se você estava lá em cima
        assertTrue(TalkScroll.follow(pinned = false, lastFromUser = true))
    }

    @Test fun contaAsFalasQueFicaramEmbaixo() {
        assertEquals(1, TalkScroll.unseen(before = 0, added = 1, follow = false))
        assertEquals(3, TalkScroll.unseen(before = 1, added = 2, follow = false))
        assertEquals(0, TalkScroll.unseen(before = 3, added = 1, follow = true))
        // chat recomeçou (menos falas que antes): zera
        assertEquals(0, TalkScroll.unseen(before = 3, added = -5, follow = false))
        assertEquals("Ir para o fim", TalkScroll.label(0))
        assertEquals("1 fala nova", TalkScroll.label(1))
        assertEquals("4 falas novas", TalkScroll.label(4))
    }

    @Test fun camadaMaisPertoAndaMais() {
        val reach = Parallax25.Layer.values().map { it.reach }
        assertEquals(reach.sorted(), reach) // da mais distante para a mais próxima
        assertEquals(reach.distinct().size, reach.size)
        Parallax25.Layer.values().forEach {
            assertEquals(it.reach, Parallax25.shift(it, 1f), 0.0001f)
            assertEquals(-it.reach, Parallax25.shift(it, -1f), 0.0001f)
            assertEquals(0f, Parallax25.shift(it, 0f), 0.0001f)
            assertEquals(it.reach, Parallax25.shift(it, 9f), 0.0001f) // nunca passa do limite
        }
    }

    @Test fun balancoNaoDaTrancoNaEmenda() {
        assertEquals(0f, Parallax25.sway(0f), 0.0001f)
        assertEquals(1f, Parallax25.sway(0.25f), 0.0001f)
        assertEquals(-1f, Parallax25.sway(0.75f), 0.0001f)
        assertEquals(Parallax25.sway(0f), Parallax25.sway(1f), 0.0001f)
        (0..100).forEach { assertTrue(Parallax25.sway(it / 100f) in -1f..1f) }
    }

    @Test fun fundoSemPredios() {
        // 1.41.0: os prédios saíram do fundo; ficam só as camadas de céu, névoa, nuvens, chão e poeira de luz
        assertEquals(listOf("STARS", "HAZE", "CLOUDS", "FLOOR", "DUST"), Parallax25.Layer.values().map { it.name })
        Parallax25.dust.forEach { assertEquals(4, it.size) }
    }

    @Test fun helioGrandeNoAltoEncolheComTecladoOuAviso() {
        // 1.42.0: com espaço, o Hélio do topo é o grande; com o teclado aberto ou ao lado de um aviso, o pequeno
        assertEquals(TalkLayout.HELIO_BIG, TalkLayout.helioScale(open = 1f, notice = 0f), 0.0001f)
        assertEquals(TalkLayout.HELIO_SMALL, TalkLayout.helioScale(open = 0f, notice = 0f), 0.0001f)
        assertEquals(TalkLayout.HELIO_SMALL, TalkLayout.helioScale(open = 1f, notice = 1f), 0.0001f)
        assertTrue(TalkLayout.HELIO_BIG > TalkLayout.HELIO_SMALL * 1.5f)
        // no meio do caminho fica entre os dois, e valores estranhos não passam dos limites
        assertTrue(TalkLayout.helioScale(0.5f, 0f) in TalkLayout.HELIO_SMALL..TalkLayout.HELIO_BIG)
        assertEquals(TalkLayout.HELIO_BIG, TalkLayout.helioScale(7f, -3f), 0.0001f)
        // o lugar do pequeno continua o de antes (88 x 62), que é o que cabe ao lado do balão de aviso
        assertEquals(88f, TalkLayout.helioBoxWidth(TalkLayout.HELIO_SMALL), 0.5f)
        assertEquals(62f, TalkLayout.helioBoxHeight(TalkLayout.HELIO_SMALL), 0.5f)
        assertTrue(TalkLayout.helioBoxHeight(TalkLayout.HELIO_BIG) > 100f)
    }

    @Test fun chatsIndividuaisUsamOLayoutDeConversa() {
        // 1.44.0: o chat inicial e os chats que você criou; os que têm cenário ou tela própria continuam do jeito deles
        assertTrue(TalkLayout.talkRoom("geral", general = true))
        assertTrue(TalkLayout.talkRoom("trabalho", general = false))
        assertTrue(TalkLayout.talkRoom("viagem-2027", general = false))
        for (own in listOf("manual", "wallet", "casa", "seguranca", "storm", "firewall", "storage", "campo", "pesquisas", "usbc", "fundos", "alertas", "earth")) {
            assertFalse(own, TalkLayout.talkRoom(own, general = false))
        }
        assertFalse(TalkLayout.talkRoom(null, general = false))
        assertFalse(TalkLayout.talkRoom("", general = false))
    }

    @Test fun comandosAbremPeloBotaoAzul() {
        // escondida até você tocar no botão; com o teclado aberto, espera ele fechar
        assertFalse(TalkLayout.commands(open = false, typing = false))
        assertTrue(TalkLayout.commands(open = true, typing = false))
        assertFalse(TalkLayout.commands(open = true, typing = true))
        assertFalse(TalkLayout.commands(open = false, typing = true))
        // 1.52.0: o botão dourado é "comandos" em todos os chats e abas (no Storm também: ao tocar no campo ele vira o Enviar)
        assertTrue(TalkLayout.menuButton(talk = true, multiline = false))
        assertTrue(TalkLayout.menuButton(talk = false, multiline = false))
        assertTrue(TalkLayout.menuButton(talk = true, multiline = true))
        // botões no tamanho mínimo de toque
        assertTrue(TalkLayout.BUTTON >= 44f)
        // a coluna fica centrada em cima do botão dourado (52 dp, a 16 dp da borda)
        assertEquals(16f + 52f / 2f, TalkLayout.EDGE + TalkLayout.BUTTON / 2f, 0.01f)
        assertEquals(0f, TalkLayout.columnHeight(0), 0.0001f)
        assertEquals(44f * 5 + 8f * 4, TalkLayout.columnHeight(5), 0.0001f)
    }

    // ---------- 2.8.0: Hélio embaixo ----------
    @Test fun helioEmbaixoNaTelaGrandeENoFechadoSoSeLigar() {
        assertTrue(TalkLayout.low(talk = true, side = true, closedToo = false))
        assertFalse(TalkLayout.low(talk = true, side = false, closedToo = false))
        assertTrue(TalkLayout.low(talk = true, side = false, closedToo = true))
        // fora da conversa (painéis, Firewall, Wallet) nada muda
        assertFalse(TalkLayout.low(talk = false, side = true, closedToo = true))
    }

    @Test fun helioEmbaixoEncolheComOTeclado() {
        assertEquals(TalkLayout.LOW_BIG, TalkLayout.lowScale(1f), 0.0001f)
        assertEquals(TalkLayout.LOW_SMALL, TalkLayout.lowScale(0f), 0.0001f)
        assertTrue(TalkLayout.lowScale(0.5f) > TalkLayout.LOW_SMALL && TalkLayout.lowScale(0.5f) < TalkLayout.LOW_BIG)
        assertEquals(TalkLayout.LOW_BIG, TalkLayout.lowScale(7f), 0.0001f)
        // embaixo ele é menor que no alto: sobra tela para as falas
        assertTrue(TalkLayout.LOW_BIG < TalkLayout.HELIO_BIG)
    }

    @Test fun cartoesEncolhemComTecladoOuListaAbertaNaConversa() {
        assertFalse(TalkLayout.slimCards(typing = false, listOpen = false, talking = true))
        assertFalse(TalkLayout.slimCards(typing = false, listOpen = true, talking = false))
        assertTrue(TalkLayout.slimCards(typing = false, listOpen = true, talking = true))
        assertTrue(TalkLayout.slimCards(typing = true, listOpen = false, talking = false))
    }

    @Test fun larguraDaFilaDeCartoes() {
        // 2.9.0: cartões quase quadrados e compactos (98 por 86), com a lista de chats aberta ou não
        assertEquals(98f, TalkLayout.cardsWidth(slim = false, listOpen = false), 0.001f)
        assertEquals(98f, TalkLayout.cardsWidth(slim = false, listOpen = true), 0.001f)
        assertEquals(66f, TalkLayout.cardsWidth(slim = true, listOpen = true), 0.001f)
        assertTrue(TalkLayout.CARD_H / TalkLayout.CARDS_W in 0.8f..1f)
        // a conversa deixa o espaço da fila mais as duas margens; sem fila, a margem de sempre
        assertEquals(122f, TalkLayout.lowEnd(cards = true, slim = false, listOpen = false), 0.001f)
        assertEquals(90f, TalkLayout.lowEnd(cards = true, slim = true, listOpen = false), 0.001f)
        assertEquals(14f, TalkLayout.lowEnd(cards = false, slim = false, listOpen = false), 0.001f)
        // com a lista aberta (chat de 434 dp) ainda sobra mais da metade para as falas
        assertTrue(434f - 14f - TalkLayout.lowEnd(true, slim = false, listOpen = true) >= 217f)
    }
}
