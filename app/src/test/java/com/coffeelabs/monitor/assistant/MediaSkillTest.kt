package com.coffeelabs.monitor.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MediaSkillTest {
    private val spotify = Player("com.spotify.music", "Spotify")
    private val ytm = Player("com.google.android.apps.youtube.music", "YouTube Music")
    private var installed = listOf(ytm, spotify)
    private val played = mutableListOf<Pair<String, String>>()
    private val keys = mutableListOf<MediaKey>()
    private var playing = true
    private var accepts = true
    private val bars = mutableListOf<Boolean>()
    private var granted = true
    private fun media() = MediaAccess(players = { installed }, play = { p, q -> played += p to q; accepts }, key = { keys += it; true }, playing = { playing }, bar = { bars += it; granted })
    private fun ask(s: String) = MediaSkill.answer(s, media())

    @Before fun limpa() { played.clear(); keys.clear(); bars.clear(); granted = true; playing = true; accepts = true; installed = listOf(ytm, spotify) }

    @Test fun notificacaoDeMusicaLigaEDesliga() {
        listOf("notificação de música", "Hélio, ligar notificação de música", "mostrar a notificação da música", "quero notificação de música").forEach {
            assertTrue(it, MediaSkill.isBar(it))
            assertNotNull(it, ask(it))
        }
        assertEquals(listOf(true, true, true, true), bars)
        bars.clear()
        val off = ask("desligar a notificação de música")!!
        assertEquals(listOf(false), bars)
        assertTrue(off.text, off.text.startsWith("Desliguei"))
        ask("tirar notificação da música")
        assertEquals(listOf(false, false), bars)
        // sem o Acesso a notificações: liga, mas avisa
        granted = false
        assertTrue(ask("ligar notificação de música")!!.text.contains("Acesso a notificações"))
        // nada de tocar música nem botão de mídia por engano
        assertTrue(played.isEmpty() && keys.isEmpty())
        // não confunde com outros pedidos
        listOf("notificações", "abrir notificações", "tocar música notificação", "pausar a música").forEach { assertTrue(it, !MediaSkill.isBar(it)) }
        assertTrue(MediaSkill.answer("ligar notificação de música", null)!!.failed)
    }

    @Test fun tocaPelaPortaDoSpotify() {
        val r = ask("Hélio, tocar música Evidências")!!
        assertEquals(listOf("com.spotify.music" to "evidencias"), played) // sem dizer o app: Spotify
        assertTrue(r.text, r.text.startsWith("Pedi \"evidencias\" ao Spotify."))
        ask("toca a playlist treino pesado no spotify")
        assertEquals("com.spotify.music" to "treino pesado", played.last())
        ask("ouvir Legião Urbana no Spotify")
        assertEquals("com.spotify.music" to "legiao urbana", played.last())
        // nome com "e": não é dividido em dois pedidos
        ask("tocar música Chitãozinho e Xororó")
        assertEquals("chitaozinho e xororo", played.last().second)
        // outro app, pelo nome
        ask("toca a banda Queen no youtube music")
        assertEquals(ytm.pkg to "queen", played.last())
        // "no …" que faz parte do nome da música
        ask("tocar musica garota no rio")
        assertEquals("com.spotify.music" to "garota no rio", played.last())
    }

    @Test fun semSpotifyUsaOQueTiver() {
        installed = listOf(ytm)
        ask("tocar música Evidências")
        assertEquals(ytm.pkg, played.last().first)
        installed = emptyList()
        val r = ask("tocar música Evidências")!!
        assertTrue(r.failed && "Não achei um app de música" in r.text)
        // o app recusou: oferece abrir
        installed = listOf(spotify); accepts = false
        val no = ask("tocar música Evidências")!!
        assertTrue(no.failed)
        assertEquals("com.spotify.music", no.actions.single().pkg)
    }

    @Test fun botoesDeMidia() {
        assertEquals("Pausei. ✓", ask("pausar a música")!!.text)
        assertEquals("Pausei. ✓", ask("pausar")!!.text)
        assertEquals("Próxima. ✓", ask("próxima música")!!.text)
        assertEquals("Próxima. ✓", ask("pula essa")!!.text)
        assertEquals("Próxima. ✓", ask("helio, pular a faixa")!!.text)
        assertEquals("Voltei uma. ✓", ask("música anterior")!!.text)
        assertEquals("Voltei uma. ✓", ask("voltar a música")!!.text)
        assertEquals("Tocando de novo. ✓", ask("continuar a música")!!.text)
        assertEquals(listOf(MediaKey.PAUSE, MediaKey.PAUSE, MediaKey.NEXT, MediaKey.NEXT, MediaKey.NEXT, MediaKey.PREV, MediaKey.PREV, MediaKey.PLAY), keys)
        // nada tocando: não finge que pausou
        playing = false; keys.clear()
        assertEquals("Não tem nada tocando agora.", ask("pausar a música")!!.text)
        assertTrue(keys.isEmpty())
    }

    @Test fun trocarDeAparelhoAindaNaoFaz() {
        listOf("mudar para aparelho Sala", "mudar para o aparelho da sala", "tocar na caixa da cozinha", "passar a música para a TV", "trocar para a caixa de som").forEach {
            val r = ask(it)
            assertNotNull(it, r)
            assertTrue(it, "ainda não faço" in r!!.text)
            assertEquals(it, "com.spotify.music", r.actions.single().pkg)
        }
        assertTrue(played.isEmpty() && keys.isEmpty())
    }

    @Test fun naoRoubaOutrosComandos() {
        listOf(
            "coloca o brilho no máximo", "tocar nos ajustes", "ativar helio toque", "aumentar volume", "volume 60", "voltar", "continuar", "próxima",
            "abrir spotify", "o spotify é seguro?", "bota a lanterna", "como está a bateria?", "mudar para chat casa", "mostrar câmera da garagem", "mudar de câmera",
            "apelido 3 tv da sala", "bloquear aparelho 3", "o 3 é a TV da sala", "liga o bluetooth e mostra a câmera da garagem", "lembre que a música da festa é surpresa",
            "parar", "para", "modo trava", "qual a música mais tocada do mundo?",
        ).forEach { assertNull(it, ask(it)) }
        assertTrue(played.isEmpty() && keys.isEmpty())
    }

    @Test fun semAcessoNaoQuebra() {
        assertTrue(MediaSkill.answer("tocar música Evidências", null)!!.failed)
        assertNull(MediaSkill.answer("tocar evidências no spotify", null))
        assertTrue(MediaSkill.answer("pausar a música", null)!!.failed)
    }
}
