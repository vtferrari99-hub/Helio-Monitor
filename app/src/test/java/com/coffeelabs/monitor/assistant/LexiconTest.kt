package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dicionário do Hélio (0.98.0): os outros jeitos de pedir viram o jeito que as regras conhecem. */
class LexiconTest {

    @Test
    fun sinonimosViramOJeitoDoHelio() {
        assertEquals("verificar o wi-fi", Lexicon.rewrite("Dá uma olhada no Wi Fi"))
        assertEquals("bloquear a net do insta", Lexicon.rewrite("barra a net do insta"))
        assertEquals("bloquear a internet do tiktok", Lexicon.rewrite("corta a internet do tiktok"))
        assertEquals("onde esta meus alertas", Lexicon.rewrite("cadê meus alertas"))
        assertEquals("tem espiao no celular", Lexicon.rewrite("tem spyware no celular?"))
        assertEquals("fui hackeado", Lexicon.rewrite("invadiram meu celular"))
        assertEquals("aumentar o volume", Lexicon.rewrite("sobe o volume"))
        assertEquals("esta ligado o bluetooth", Lexicon.rewrite("tá ligado o bluetooth?"))
    }

    @Test
    fun naoMexeNoQueJaEstaCertoNemEmFraseComNao() {
        assertNull(Lexicon.rewrite("como esta a bateria"))
        // "corta" só vira bloquear quando fala de internet/rede
        assertNull(Lexicon.rewrite("corta o cabelo"))
        // segurança: com "não", "nunca", "sem" o sinônimo nunca inverte o pedido
        assertNull(Lexicon.rewrite("não barra o whatsapp"))
        assertNull(Lexicon.rewrite("nunca corta a internet do spotify"))
        assertNull(Lexicon.rewrite("tô sem bateria"))
        assertNull(Lexicon.rewrite(""))
    }

    @Test
    fun notaDaLinguaDoHelio() {
        val known = Lexicon.knownWords()
        assertEquals(1.0, Lexicon.score("pausar a musica", known), 0.001)
        assertEquals(0.0, Lexicon.score("pausa a mosca", known), 0.001)
        assertEquals(1.0 / 3, Lexicon.score("tocar [unk] e [unk]", known), 0.001)
        assertEquals(0.0, Lexicon.score("", known), 0.001)
        // nomes dos apps entram como palavras do Hélio
        assertTrue("nubank" in Lexicon.knownWords(listOf("Nubank")))
    }

    @Test
    fun pedidoDitoDeOutroJeitoEhEntendido() {
        // abreviações novas valem em tudo
        assertEquals("clima em sao paulo", Understand.clean("clima em sp"))
        assertEquals("adicionar camera", Understand.clean("add camera"))
    }
}
