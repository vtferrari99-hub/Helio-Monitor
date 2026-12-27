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

    // ---------- 2.8.0: Hélio embaixo ----------
    @Test fun helioEmbaixoToqueAbreOsAvisosSeHouver() {
        assertEquals(DockLogic.Card.NOTES, DockLogic.onTapHelio(DockLogic.Card.NONE, low = true, hasNotes = true))
        assertEquals(DockLogic.Card.SOUND, DockLogic.onTapHelio(DockLogic.Card.NONE, low = true, hasNotes = false))
        // no alto, o toque continua abrindo o som
        assertEquals(DockLogic.Card.SOUND, DockLogic.onTapHelio(DockLogic.Card.NONE, low = false, hasNotes = true))
        assertEquals(DockLogic.Card.SOUND, DockLogic.onTapHelio(DockLogic.Card.NONE))
        // com um pop-up aberto, o toque fecha
        assertEquals(DockLogic.Card.NONE, DockLogic.onTapHelio(DockLogic.Card.NOTES, low = true, hasNotes = true))
        assertEquals(DockLogic.Card.NONE, DockLogic.onTapHelio(DockLogic.Card.SOUND, low = true, hasNotes = true))
    }

    @Test fun helioEmbaixoNaoVoa() {
        // 2.9.0: embaixo, o som também abre perto dele; no alto, ele voa como sempre
        assertTrue(DockLogic.stays(DockLogic.Card.NOTES, low = true))
        assertTrue(DockLogic.stays(DockLogic.Card.SOUND, low = true))
        assertFalse(DockLogic.stays(DockLogic.Card.NOTES, low = false))
        assertFalse(DockLogic.stays(DockLogic.Card.SOUND, low = false))
        assertFalse(DockLogic.stays(DockLogic.Card.NONE, low = true))
    }

    @Test fun comOCardNaDireitaOToqueNoHelioAbreOSom() {
        assertEquals(DockLogic.Card.SOUND, DockLogic.onTapHelio(DockLogic.Card.NONE, low = true, hasNotes = true, side = true))
        assertEquals(DockLogic.Card.SOUND, DockLogic.onTapHelio(DockLogic.Card.NONE, low = true, hasNotes = false, side = true))
        // sem a fila de cartões, vale a regra da 2.8.0
        assertEquals(DockLogic.Card.NOTES, DockLogic.onTapHelio(DockLogic.Card.NONE, low = true, hasNotes = true, side = false))
        // com um pop-up aberto, o toque fecha
        assertEquals(DockLogic.Card.NONE, DockLogic.onTapHelio(DockLogic.Card.SOUND, low = true, hasNotes = true, side = true))
        assertEquals(DockLogic.Card.NONE, DockLogic.onTapHelio(DockLogic.Card.NOTES, low = true, hasNotes = true, side = true))
    }

    @Test fun toqueNoCardAbreEFechaOsAvisos() {
        assertEquals(DockLogic.Card.NOTES, DockLogic.onTapCard(DockLogic.Card.NONE))
        assertEquals(DockLogic.Card.NONE, DockLogic.onTapCard(DockLogic.Card.NOTES))
        // com o som aberto, troca para os avisos
        assertEquals(DockLogic.Card.NOTES, DockLogic.onTapCard(DockLogic.Card.SOUND))
    }

    @Test fun comOCardSoAvisoDeRiscoAbreSozinho() {
        val none = DockLogic.Card.NONE
        // aviso novo comum: só acende o card
        assertEquals(none, DockLogic.onQueue(none, empty = false, fresh = true, side = true, risk = false))
        // aviso de risco: abre
        assertEquals(DockLogic.Card.NOTES, DockLogic.onQueue(none, empty = false, fresh = true, side = true, risk = true))
        // não passa por cima do som
        assertEquals(DockLogic.Card.SOUND, DockLogic.onQueue(DockLogic.Card.SOUND, empty = false, fresh = true, side = true, risk = true))
        // aberto pelo card, fica mesmo vazio (ele diz que não há avisos)
        assertEquals(DockLogic.Card.NOTES, DockLogic.onQueue(DockLogic.Card.NOTES, empty = true, fresh = false, side = true, risk = false))
        // sem o card, tudo como antes: todo aviso novo abre, e vazio fecha
        assertEquals(DockLogic.Card.NOTES, DockLogic.onQueue(none, empty = false, fresh = true, side = false, risk = false))
        assertEquals(none, DockLogic.onQueue(DockLogic.Card.NOTES, empty = true, fresh = false, side = false, risk = false))
    }

    @Test fun oQueOCardDoHelioDiz() {
        assertEquals("1 novo", DockLogic.cardNotes(1, 3, locked = false))
        assertEquals("2 novos", DockLogic.cardNotes(2, 3, locked = false))
        assertEquals("3 avisos", DockLogic.cardNotes(0, 3, locked = false))
        assertEquals("1 aviso", DockLogic.cardNotes(0, 1, locked = false))
        assertEquals("sem avisos", DockLogic.cardNotes(0, 0, locked = false))
        assertEquals("trancado", DockLogic.cardNotes(2, 3, locked = true))
        assertEquals("+2", DockLogic.cardNotesShort(2, 3, locked = false))
        assertEquals("9+", DockLogic.cardNotesShort(12, 30, locked = false))
        assertEquals("3", DockLogic.cardNotesShort(0, 3, locked = false))
        assertEquals("0", DockLogic.cardNotesShort(0, 0, locked = false))
        assertEquals("—", DockLogic.cardNotesShort(1, 1, locked = true))
    }

    @Test fun estadoDoHelioEmDuasLinhasCurtas() {
        assertEquals("atento" to "bateria 15%", DockLogic.cardState("atento: bateria em 15%"))
        assertEquals("atento" to "conferindo algo", DockLogic.cardState("atento: conferindo algo"))
        assertEquals("atenção" to "em risco", DockLogic.cardState("atenção: em risco"))
        assertEquals("vigiando" to "ao vivo", DockLogic.cardState("monitorando ao vivo"))
        assertEquals("vigiando" to "madrugada", DockLogic.cardState("vigiando a madrugada"))
        assertEquals("pensando…" to "", DockLogic.cardState("monitorando ao vivo", thinking = true))
        assertEquals("baixando" to "40%", DockLogic.cardState("monitorando ao vivo", thinking = true, download = "modelo · 40%"))
        // o card é estreito: o estado cabe em 9 letras
        listOf("atento: x", "atenção: em risco", "monitorando ao vivo", "vigiando a madrugada").forEach { assertTrue(DockLogic.cardState(it).first.length <= 9) }
    }

    @Test fun dancaMaisRapida() {
        // 2.9.0: uma vez e meia mais rápida que a da 2.8.0 (520, 1040 e 1560 ms)
        assertEquals(350, DockLogic.BEAT_MS)
        assertEquals(DockLogic.BEAT_MS * 2, DockLogic.SWAY_MS)
        assertEquals(DockLogic.BEAT_MS * 3, DockLogic.WAVE_MS)
        assertTrue(520f / DockLogic.BEAT_MS in 1.4f..1.6f)
        // os átomos também giram mais rápido que antes (0.5), mas ainda mais devagar que no alerta (0.25)
        assertTrue(DockLogic.DANCE_TEMPO < 0.5f && DockLogic.DANCE_TEMPO > 0.25f)
    }

    @Test fun volumeDeitado() {
        assertEquals(0, DockLogic.volumeAtX(0f, 200f))
        assertEquals(50, DockLogic.volumeAtX(100f, 200f))
        assertEquals(100, DockLogic.volumeAtX(200f, 200f))
        // dedo fora da barra não passa de 0 nem de 100; barra sem medida não quebra
        assertEquals(0, DockLogic.volumeAtX(-30f, 200f))
        assertEquals(100, DockLogic.volumeAtX(900f, 200f))
        assertEquals(0, DockLogic.volumeAtX(10f, 0f))
    }

    @Test fun popUpDoSomComCapa() {
        // 2.9.1: menor (era 430 de largura por 280 ou 332 de altura)
        assertEquals(340, DockLogic.SOUND_MAX_W)
        assertEquals(196, DockLogic.soundHeight(narrow = false, compact = false))
        assertEquals(236, DockLogic.soundHeight(narrow = true, compact = false))
        assertEquals(156, DockLogic.soundHeight(narrow = true, compact = true))
        assertEquals(204, DockLogic.soundHeight(narrow = false, compact = false, access = false))
        // na largura máxima cabem as teclas e o volume numa linha só
        assertTrue(DockLogic.SOUND_MAX_W >= DockLogic.SOUND_NARROW)
        assertTrue(DockLogic.SOUND_MAX_W * DockLogic.soundHeight(false, false) < 430 * 280 * 0.6)
        assertEquals(1, DockLogic.soundRows(narrow = false, compact = false))
        assertEquals(1, DockLogic.soundRows(narrow = false, compact = true))
        assertEquals(2, DockLogic.soundRows(narrow = true, compact = false))
        assertEquals(0, DockLogic.soundRows(narrow = true, compact = true))
        assertEquals("Artista · Tocador", DockLogic.coverSub("Artista", "Tocador", playing = true, access = true))
        assertTrue(DockLogic.coverSub("", "", playing = true, access = false).contains("ligue o acesso a notificações"))
        assertTrue(DockLogic.coverSub("", "", playing = false, access = false).contains("capa"))
        assertEquals("", DockLogic.coverSub("", "", playing = true, access = true))
        assertEquals("O tocar chama o último app de música", DockLogic.coverSub("", "", playing = false, access = true))
    }

    @Test fun tituloCurtoDoCartaoDeAvisos() {
        assertEquals("1 nova", DockLogic.slimHead(1, 4))
        assertEquals("3 novas", DockLogic.slimHead(3, 3))
        assertEquals("2 notificações", DockLogic.slimHead(0, 2))
        assertEquals("1 notificação", DockLogic.slimHead(0, 1))
    }

    @Test fun avisoNumaLinhaSo() {
        assertEquals("Wi-Fi conferido. Tudo certo.", DockLogic.oneLine("Wi-Fi conferido.\n  Tudo certo.\n"))
        assertEquals("", DockLogic.oneLine("  \n "))
    }

    @Test fun cartaoPequenoMostraTresLinhasEMeia() {
        // cada linha tem 48 dp mais o risco: a quarta aparece pela metade, para mostrar que a lista rola
        assertTrue(DockLogic.slimList(typing = false) in (3 * 49 + 12)..(4 * 49 - 12))
        assertEquals(104, DockLogic.slimList(typing = true))
        assertTrue(DockLogic.slimList(false) + DockLogic.OPEN_ROOM <= 320)
    }
}
