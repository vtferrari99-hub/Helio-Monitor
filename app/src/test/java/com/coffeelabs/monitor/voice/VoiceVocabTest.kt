package com.coffeelabs.monitor.voice

import com.coffeelabs.monitor.assistant.Lexicon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ouvido com o vocabulário do Hélio (0.98.0): escolhe a transcrição que fala a língua dele. */
class VoiceVocabTest {
    private val known = Lexicon.knownWords()

    @Test
    fun microfoneDoChatFicaComAMelhorTranscricao() {
        assertEquals("pausar a musica", VoiceText.best(listOf("pausa a mosca", "pausar a musica"), known))
        // a primeira vale quando já é boa
        assertEquals("como esta a bateria", VoiceText.best(listOf("como esta a bateria", "como esta a bateira"), known))
        assertEquals("oi", VoiceText.best(listOf("  ", "oi"), known))
        assertNull(VoiceText.best(emptyList(), known))
        assertNull(VoiceText.best(null, known))
    }

    @Test
    fun chamadoHelioUsaOGuiadoSoQuandoEleEntendeBemMais() {
        // nome de música: o livre continua valendo
        assertEquals("tocar chitaozinho e xororo", VoiceText.pickWake("tocar chitaozinho e xororo", "helio tocar [unk] e [unk]", known))
        // o livre errou, o guiado acertou
        assertEquals("pausar a musica", VoiceText.pickWake("para a mosca", "helio pausar a musica", known))
        // sem ouvido guiado: o livre
        assertEquals("como esta a bateria", VoiceText.pickWake("como esta a bateria", null, known))
        // nenhum dos dois tem pedido
        assertNull(VoiceText.pickWake(null, "[unk] [unk]", known))
    }

    @Test
    fun gramaticaDoOuvidoGuiado() {
        val g = VoiceText.grammar(listOf("Música", "wi-fi", "123", "hélio"))
        assertEquals("[\"fi\", \"hélio\", \"música\", \"wi\", \"[unk]\"]", g)
        val all = VoiceText.grammar(VoiceText.VOICE_WORDS)
        assertTrue("\"bateria\"" in all && "\"câmera\"" in all && all.endsWith("\"[unk]\"]"))
        assertFalse("\"\"" in all)
    }

    @Test
    fun palavrasQueOMicrofonePrefere() {
        val b = VoiceText.biasWords(listOf("Nubank", "Nubank", "X"))
        assertTrue("Hélio" in b && "Nubank" in b)
        assertFalse("X" in b) // nome curto demais
        assertTrue(b.size <= VoiceText.MAX_BIAS)
    }
}
