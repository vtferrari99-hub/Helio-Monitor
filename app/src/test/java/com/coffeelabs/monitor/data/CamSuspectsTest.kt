package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CamSuspectsTest {
    private val at = 1_800_000_000_000L
    private val min = 60_000L
    private val self = "com.coffeelabs.monitor"
    private val names = mapOf("a.foto" to "Foto", "b.chat" to "Chat", "c.jogo" to "Jogo", "d.musica" to "Música")
    private val perms = mapOf("a.foto" to (true to true), "b.chat" to (true to false), "c.jogo" to (false to false), "d.musica" to (false to false))

    private fun judge(spans: List<CamSuspects.Span>) =
        CamSuspects.judge(at, spans, self, { perms[it] ?: (false to false) }, { names[it] ?: it })

    @Test fun servicoQueCruzaAJanelaConta() {
        // começou 1 min antes do uso e parou 1 min depois: dentro da janela de ±2 min
        val spans = CamSuspects.spans(
            listOf(CamSuspects.Raw(CamSuspects.FGS_START, "a.foto", at - min), CamSuspects.Raw(CamSuspects.FGS_STOP, "a.foto", at + min)),
            from = at - CamSuspects.LOOKBACK_MS, to = at + CamSuspects.WINDOW_MS,
        )
        val r = judge(spans)
        assertEquals(listOf("a.foto"), r.main.map { it.pkg })
        assertTrue(r.main.single().fgsCamera)
        assertEquals(2 * min, r.main.single().ms)
    }

    @Test fun serviceAntesDaJanelaContaDesdeOComecoDela() {
        // já rodava desde 30 min antes e ainda estava de pé: sem evento de início na janela
        val from = at - CamSuspects.WINDOW_MS
        val spans = CamSuspects.spans(listOf(CamSuspects.Raw(CamSuspects.FGS_START, "b.chat", at - 30 * min)), from, at + CamSuspects.WINDOW_MS)
        assertEquals(listOf("b.chat"), judge(spans).main.map { it.pkg })
    }

    @Test fun servicoFechadoLongeDoUsoNaoEntra() {
        val spans = CamSuspects.spans(
            listOf(CamSuspects.Raw(CamSuspects.FGS_START, "b.chat", at - 20 * min), CamSuspects.Raw(CamSuspects.FGS_STOP, "b.chat", at - 10 * min)),
            at - CamSuspects.LOOKBACK_MS, at + CamSuspects.WINDOW_MS,
        )
        assertTrue(judge(spans).main.isEmpty() && judge(spans).others.isEmpty())
    }

    @Test fun ordemComServicoDeCameraPrimeiroEDepoisComPermissao() {
        val spans = listOf(
            CamSuspects.Span("b.chat", at - min, at + min),       // sem serviço de câmera, 2 min
            CamSuspects.Span("a.foto", at - 30_000L, at + 30_000L), // com serviço de câmera, 1 min
            CamSuspects.Span("c.jogo", at - min, at + min),       // sem permissão de câmera
        )
        val r = judge(spans)
        assertEquals(listOf("a.foto", "b.chat"), r.main.map { it.pkg })
        assertEquals(listOf("c.jogo"), r.others.map { it.pkg })
    }

    @Test fun ocProprioHelioFicaDeFora() {
        val spans = listOf(CamSuspects.Span(self, at - min, at + min))
        val r = judge(spans)
        assertTrue(r.main.isEmpty() && r.others.isEmpty())
    }

    @Test fun textoSemSuspeitoDizQueNaoAponta() {
        val t = CamSuspects.text(CamSuspects.Result(at, emptyList(), emptyList()))
        assertTrue(t.contains("nenhum app rodou escondido"))
        assertTrue(t.contains("não tenho quem apontar"))
    }

    @Test fun textoComSuspeitosNaoViraProva() {
        val r = judge(listOf(CamSuspects.Span("a.foto", at - min, at + min), CamSuspects.Span("c.jogo", at - min, at + min)))
        val t = CamSuspects.text(r)
        assertTrue(t.contains("Não é prova"))
        assertTrue(t.contains("Foto (serviço de câmera)"))
        assertTrue(t.contains("Jogo"))
    }

    @Test fun reconheceAPerguntaDeCamera() {
        assertTrue(CamSuspects.isAsk("quem usou a camera"))
        assertTrue(CamSuspects.isAsk("vasculha a camera escondida"))
        assertTrue(CamSuspects.isAsk("quem estava ativo na camera"))
        assertFalse(CamSuspects.isAsk("tira uma foto com a camera dos oculos"))
        assertFalse(CamSuspects.isAsk("quem gasta internet em segundo plano"))
    }
}
