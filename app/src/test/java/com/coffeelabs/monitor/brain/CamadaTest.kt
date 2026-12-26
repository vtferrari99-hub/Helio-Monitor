package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.brain.Camada.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.44.0: comandos curtos da camada da conversa. */
class CamadaTest {

    private fun k(q: String) = Camada.ask(q)?.kind

    @Test fun entendeOsCurtos() {
        listOf("visualizar", "Visualizar!", "ver", "mostra", "me mostra", "helio visualiza", "quero ver", "card do chat", "resumo do chat", "visualizar este chat", "camada da conversa").forEach { assertEquals(it, Kind.VIEW, k(it)) }
        listOf("mostra de novo", "visualizar isso", "ver de novo", "abre isso", "mostra outra vez").forEach { assertEquals(it, Kind.AGAIN, k(it)) }
        listOf("verifique", "Verifica isso", "confere ai", "checa pra mim", "da uma olhada", "valide", "analisa isso", "olha isso").forEach { assertEquals(it, Kind.CHECK, k(it)) }
        listOf("ele esta privado?", "Ele está privado?", "esta privado", "é público?", "verifique se está privado", "o repositório está público ou privado", "ta aberto pra todo mundo").forEach { assertEquals(it, Kind.PRIVATE, k(it)) }
        // frase com objeto, conversa e teste ficam com quem já entendia
        listOf("verificar o site loja.com.br", "ver a bateria", "teste", "visualizar o gráfico da ram", "mostra a ram", "oi", "visão geral", "o que aconteceu no github", "").forEach { assertNull(it, Camada.ask(it)) }
    }

    @Test fun planoPeloQueEstaNaConversa() {
        val gh = Camada.Layer(Camada.GITHUB, "Helio-Monitor", null)
        assertEquals(Camada.Plan.Run("repositorio Helio-Monitor esta privado"), Camada.plan(Camada.Ask(Kind.PRIVATE), gh))
        assertEquals(Camada.Plan.Run("repositorio Helio-Monitor"), Camada.plan(Camada.Ask(Kind.CHECK), gh))
        assertEquals(Camada.Plan.Run(Camada.GITHUB), Camada.plan(Camada.Ask(Kind.AGAIN), gh))
        assertEquals(Camada.Plan.Card, Camada.plan(Camada.Ask(Kind.VIEW), gh))
        val ghNoRepo = Camada.Layer(Camada.GITHUB, null, null)
        assertEquals(Camada.Plan.Run("seguranca do github"), Camada.plan(Camada.Ask(Kind.CHECK), ghNoRepo))
        assertEquals(Camada.Plan.Run("meu github esta privado"), Camada.plan(Camada.Ask(Kind.PRIVATE), ghNoRepo))
        val bat = Camada.Layer("Como está a bateria?", null, null)
        assertEquals(Camada.Plan.Run("por que a bateria esta acabando rapido"), Camada.plan(Camada.Ask(Kind.CHECK), bat))
        assertEquals(Camada.Plan.Run("Tem algo suspeito?"), Camada.plan(Camada.Ask(Kind.CHECK), Camada.Layer("Tem algo suspeito?", null, null)))
        val app = Camada.Layer(null, null, "AcmePay")
        assertEquals(Camada.Plan.Run("validar github do AcmePay"), Camada.plan(Camada.Ask(Kind.PRIVATE), app))
        assertEquals(Camada.Plan.Run("validar AcmePay"), Camada.plan(Camada.Ask(Kind.CHECK), app))
        val empty = Camada.Layer(null, null, null)
        assertEquals(Camada.Plan.What, Camada.plan(Camada.Ask(Kind.CHECK), empty))
        assertEquals(Camada.Plan.What, Camada.plan(Camada.Ask(Kind.PRIVATE), empty))
        assertEquals(Camada.Plan.Card, Camada.plan(Camada.Ask(Kind.AGAIN), empty))
    }

    @Test fun repositorioDoCartao() {
        assertEquals("Helio-Monitor", Camada.repoInCard(listOf("Apagado em Helio-Monitor" to "há 1 dias", "Push em Outro" to "", "0 commits em Helio-Monitor" to "")))
        assertEquals("Rede-ACME", Camada.repoInCard(listOf("Build" to "vt/Rede-ACME")))
        assertEquals("X", Camada.repoInCard(listOf("Falando de" to "X")))
        assertNull(Camada.repoInCard(listOf("Bateria" to "80%")))
    }
}
