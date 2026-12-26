package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RepertoireTest {
    private fun say(raw: String, seed: Int = 0, recent: List<String> = emptyList(), rnd: Random = Random(7)) =
        Repertoire.answer(Repertoire.plain(raw), raw, seed, recent, rnd)

    @Test fun entendeOPapoDoDiaADia() {
        listOf(
            "Cara ou coroa?", "rola um dado", "sorteia um número de 1 a 10", "jokenpô", "Hélio, escolhe entre pizza ou hambúrguer",
            "me conta uma curiosidade", "outra curiosidade", "me dá uma dica", "dica de segurança", "outra dica", "conta uma história",
            "vamos conversar", "me anima", "tô feliz hoje", "to com fome", "que sono", "não consigo dormir", "que calor!", "tô com frio",
            "vou trabalhar", "tô dirigindo", "vou pra academia", "sextou!", "odeio segunda", "bom fim de semana", "hoje é meu aniversário",
            "me deseja sorte", "tô sozinho", "o que você está fazendo?", "qual sua cor favorita?", "qual seu time?", "quantos anos você tem?",
            "onde você mora?", "por que Hélio?", "qual seu signo?", "você sonha?", "você namora?", "qual o sentido da vida?", "você acredita em deus?",
        ).forEach { assertNotNull(it, say(it)) }
    }

    @Test fun naoPegaPedidoDoCelular() {
        listOf(
            "o celular está com calor", "minha bateria está fria", "que calor em São Paulo", "vai fazer frio amanhã", "como está a bateria",
            "quem está no meu wifi", "tenho uma curiosidade sobre o firewall do helio e as portas", "me dá uma dica de como bloquear o instagram no wifi de casa",
            "não deu tudo certo", "o que está fazendo o celular esquentar", "você começa a vigiar quando", "escolher outro arquivo", "abrir o app de dados",
            "tempo do fim de semana", "o app ta congelando",
        ).forEach { assertNull(it, say(it)) }
    }

    @Test fun naoRepeteAsUltimasFalas() {
        val said = mutableListOf<String>()
        // as últimas 10 falas nunca se repetem
        repeat(11) { said += say("outra curiosidade", seed = 3, recent = said)!!.text }
        assertEquals(11, said.toSet().size)
        val tips = mutableListOf<String>()
        repeat(5) { tips += say("outra dica", seed = 11, recent = tips)!!.text }
        assertEquals(5, tips.toSet().size)
        assertTrue(Repertoire.tips.size >= 10 && Repertoire.facts.size >= 10)
        // falas curtas no jeito do Hélio
        (Repertoire.tips + Repertoire.facts).forEach { assertTrue(it, it.length <= 150) }
    }

    @Test fun jogos() {
        repeat(30) { i ->
            val coin = say("cara ou coroa", rnd = Random(i))!!.text
            assertTrue(coin, coin == "Deu cara! 🪙" || coin == "Deu coroa! 🪙")
            val die = say("rola um dado", rnd = Random(i))!!.text
            assertTrue(die, Regex("🎲 Caiu [1-6]\\.").matches(die))
            val n = Regex("Deu (-?\\d+)").find(say("sorteia um numero entre 5 e 9", rnd = Random(i))!!.text)!!.groupValues[1].toInt()
            assertTrue(n in 5..9)
        }
        assertEquals(1L to 100L, Repertoire.range("sorteia um numero"))
        assertEquals(1L to 6L, Repertoire.range("sorteia ate 6"))
        assertEquals(10L to 20L, Repertoire.range("de 20 a 10"))
        // jokenpô: sem jogada pede a sua; com jogada, joga junto e diz o resultado
        assertEquals(3, say("jokenpo")!!.asks.size)
        val r = say("jokenpo pedra")!!.text
        assertTrue(r, r.startsWith("Eu fui de ") && ("Empate" in r || "ganhou" in r || "Ganhei" in r))
    }

    @Test fun escolheEntreOpcoes() {
        assertEquals(listOf("pizza", "hambúrguer"), Repertoire.options("Hélio, escolhe entre pizza ou hambúrguer?"))
        assertEquals(listOf("Praia", "Campo", "Serra"), Repertoire.options("decide: Praia, Campo ou Serra"))
        assertEquals(listOf("cinema", "série em casa"), Repertoire.options("escolhe pra mim cinema ou série em casa"))
        assertTrue(Repertoire.choiceAsk(Repertoire.plain("me ajuda a escolher entre azul e verde")))
        assertFalse(Repertoire.choiceAsk(Repertoire.plain("escolher outro arquivo")))
        repeat(10) { i ->
            val t = say("escolhe entre pizza ou hambúrguer", rnd = Random(i))!!.text
            assertTrue(t, "izza" in t || "ambúrguer" in t)
        }
        assertNull(say("escolhe"))
    }
}
