package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.ui.DockLogic.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.43.0: o Orfeu virou o próprio Hélio (dança com a música, pop-up do som) e os avisos abrem com o mesmo voo. */
class DockLogicTest {

    @Test fun dancaComMusicaMasOAlertaVence() {
        assertTrue(DockLogic.dances(playing = true, alarm = false))
        assertFalse(DockLogic.dances(playing = false, alarm = false))
        // aparelho em risco: ele não dança, para o vermelho com átomos correndo continuar sendo só o sinal de perigo
        assertFalse(DockLogic.dances(playing = true, alarm = true))
        // dançando os átomos giram mais rápido que o calmo, mas menos que o alerta (ritmo 0,25)
        assertEquals(1f, DockLogic.tempo(false), 0.0001f)
        assertTrue(DockLogic.tempo(true) < 1f && DockLogic.tempo(true) > 0.25f)
    }

    @Test fun vooSaiDeCasaEChegaNoCanto() {
        assertEquals(200f, DockLogic.flyX(0f, 200f, 64f), 0.001f)
        assertEquals(64f, DockLogic.flyX(1f, 200f, 64f), 0.001f)
        assertEquals(80f, DockLogic.flyY(0f, 80f, 56f, 16f), 0.001f)
        assertEquals(56f, DockLogic.flyY(1f, 80f, 56f, 16f), 0.01f)
        // no meio do caminho ele está mais baixo do que a linha reta (flutua)
        assertTrue(DockLogic.flyY(0.5f, 80f, 56f, 16f) > (80f + 56f) / 2f)
        // encolhe devagar: sempre diminuindo, do tamanho de casa até o do canto
        assertEquals(TalkLayout.HELIO_BIG, DockLogic.flyScale(0f, TalkLayout.HELIO_BIG), 0.0001f)
        assertEquals(DockLogic.CORNER, DockLogic.flyScale(1f, TalkLayout.HELIO_BIG), 0.0001f)
        val sizes = (0..10).map { DockLogic.flyScale(it / 10f, TalkLayout.HELIO_BIG) }
        assertEquals(sizes.sortedDescending(), sizes)
        // fora da faixa não passa do ponto
        assertEquals(64f, DockLogic.flyX(3f, 200f, 64f), 0.001f)
        assertEquals(200f, DockLogic.flyX(-1f, 200f, 64f), 0.001f)
    }

    @Test fun avisoNovoAbreAsNotificacoesSozinho() {
        assertEquals(Card.NOTES, DockLogic.onQueue(Card.NONE, listOf("a"), emptySet()))
        // sem aviso, nada abre
        assertEquals(Card.NONE, DockLogic.onQueue(Card.NONE, emptyList(), emptySet()))
        // você fechou com o aviso ainda na fila: não reabre sozinho
        assertEquals(Card.NONE, DockLogic.onQueue(Card.NONE, listOf("a"), setOf("a")))
        // chegou outro que você não viu: reabre
        assertEquals(Card.NOTES, DockLogic.onQueue(Card.NONE, listOf("a", "b"), setOf("a")))
        // com o som aberto, o aviso espera (aparece o ponto na seta); fechou o som, ele abre
        assertEquals(Card.SOUND, DockLogic.onQueue(Card.SOUND, listOf("a"), emptySet()))
        // apagou o último aviso: as notificações fecham
        assertEquals(Card.NONE, DockLogic.onQueue(Card.NOTES, emptyList(), emptySet()))
        assertEquals(Card.NOTES, DockLogic.onQueue(Card.NOTES, listOf("a"), setOf("a")))
    }

    @Test fun toqueNoHelioAbreOSomEFechaOQueEstiverAberto() {
        assertEquals(Card.SOUND, DockLogic.onTapHelio(Card.NONE))
        assertEquals(Card.NONE, DockLogic.onTapHelio(Card.SOUND))
        assertEquals(Card.NONE, DockLogic.onTapHelio(Card.NOTES))
        assertEquals("1 notificação", DockLogic.countLabel(1))
        assertEquals("3 notificações", DockLogic.countLabel(3))
        assertFalse(DockLogic.clearVisible(1))
        assertTrue(DockLogic.clearVisible(2))
    }

    @Test fun nomeDaMusicaVemLimpo() {
        assertEquals("Uma música boa", DockLogic.clean("  Uma\nmúsica\t\u0000 boa  "))
        assertEquals("", DockLogic.clean(null))
        assertEquals(80, DockLogic.clean("x".repeat(500)).length)
        assertEquals("Tocando agora", DockLogic.label(playing = true, known = true))
        assertEquals("Pausado", DockLogic.label(playing = false, known = true))
        assertEquals("Som do celular", DockLogic.label(playing = false, known = false))
        assertEquals("Faixa", DockLogic.title("Faixa", playing = true))
        assertEquals("Música tocando", DockLogic.title("", playing = true))
        assertEquals("Nada tocando", DockLogic.title("", playing = false))
        assertEquals("Artista · Tocador", DockLogic.sub("Artista", "Tocador", playing = true, access = true))
        assertEquals("Tocador", DockLogic.sub("", "Tocador", playing = true, access = true))
        // sem o acesso a notificações o Android não diz o nome: ele explica
        assertTrue("acesso a notificações" in DockLogic.sub("", "", playing = true, access = false))
        assertEquals("", DockLogic.sub("", "", playing = true, access = true))
        assertTrue("último app" in DockLogic.sub("", "", playing = false, access = true))
    }

    @Test fun tempoEVolume() {
        assertEquals("0:00", DockLogic.clock(0))
        assertEquals("3:07", DockLogic.clock(187_000))
        assertEquals("1:02:03", DockLogic.clock(3_723_000))
        assertEquals("0:00", DockLogic.clock(-5))
        assertFalse(DockLogic.hasProgress(0))
        assertTrue(DockLogic.hasProgress(1))
        assertEquals(0.5f, DockLogic.progress(30_000, 60_000), 0.0001f)
        assertEquals(1f, DockLogic.progress(90_000, 60_000), 0.0001f)
        assertEquals(0f, DockLogic.progress(10, 0), 0.0001f)
        // barra de volume em pé: em cima 100, embaixo 0, e o dedo fora da barra não passa dos limites
        assertEquals(100, DockLogic.volumeAt(0f, 200f))
        assertEquals(0, DockLogic.volumeAt(200f, 200f))
        assertEquals(50, DockLogic.volumeAt(100f, 200f))
        assertEquals(100, DockLogic.volumeAt(-40f, 200f))
        assertEquals(0, DockLogic.volumeAt(900f, 200f))
        assertEquals(0, DockLogic.volumeAt(10f, 0f))
    }

    @Test fun cartaoGuardado() {
        // 1.56.0: com os avisos guardados, o cartão só abre sozinho com aviso não visto
        assertEquals(Card.NOTES, DockLogic.onQueue(Card.NONE, empty = false, fresh = true))
        assertEquals(Card.NONE, DockLogic.onQueue(Card.NONE, empty = false, fresh = false))
        assertEquals(Card.NONE, DockLogic.onQueue(Card.NOTES, empty = true, fresh = false))
        assertEquals(Card.SOUND, DockLogic.onQueue(Card.SOUND, empty = false, fresh = true))
        assertEquals("3 notificações", DockLogic.headline(0, 3))
        assertEquals("3 notificações", DockLogic.headline(3, 3))
        assertEquals("1 nova · 15 no total", DockLogic.headline(1, 15))
        assertEquals("2 novas · 15 no total", DockLogic.headline(2, 15))
        assertEquals("Apagar todas as notificações", DockLogic.clearLabel(false, 4))
        assertEquals("Toque de novo para apagar as 4", DockLogic.clearLabel(true, 4))
    }
}
