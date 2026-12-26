package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.assistant.EarthBus.Order
import com.coffeelabs.monitor.data.EarthPlaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.5.0: os pedidos do chat Earth. */
class EarthSkillTest {

    private val places = EarthPlaces.parse(listOf(File("src/main/assets/earth/lugares.json"), File("app/src/main/assets/earth/lugares.json")).first { it.exists() }.readText())

    /** 25/12/2026 23:15 UTC (20h15 no Brasil). */
    private val now = 1_798_240_500_000L
    private fun ask(q: String, inRoom: Boolean = true) = EarthSkill.plan(q, inRoom, places, now)
    private fun go(q: String): Order.Go? = ask(q)?.orders?.filterIsInstance<Order.Go>()?.singleOrNull()

    private fun at(q: String, lat: Double, lon: Double) {
        val g = go(q)
        assertNotNull(q, g)
        assertEquals(q, lat, g!!.lat, 1.0); assertEquals(q, lon, g.lon, 1.0)
    }

    @Test fun levaATodoLugar() {
        at("mostra o Japão", 37.0, 138.0)
        at("vai para Paris", 48.9, 2.3)
        at("Hélio, me leva até Nova York", 40.8, -74.0)
        at("quero ver a Suíça", 46.7, 7.5)
        at("cadê Portugal?", 39.6, -8.3)
        at("onde fica o Everest", 28.0, 86.9)
        at("Tóquio", 35.7, 139.8)
        at("mostra Toquiu", 35.7, 139.8)
        at("eua", 39.5, -98.4)
        at("volta pro Brasil", -13.5, -52.5)
        at("mostra Santos", -23.9, -46.3)
        at("mostra o Pará", -4.2, -52.8)
        at("Pará", -4.2, -52.8)
        at("Paraguai", -21.7, -60.1)
        at("mostra Minas Gerais", -18.5, -44.6)
        assertEquals("Tóquio, Japão. Lá é dia agora.", ask("vai para Tóquio")!!.text)
        assertTrue(ask("mostra São Paulo")!!.text.endsWith("Lá é noite agora."))
        assertEquals("Everest.", ask("mostra o Everest")!!.text)
    }

    @Test fun maisPertoDeUmLugarEVariosPedidosJuntos() {
        assertTrue(go("mais perto de São Paulo")!!.z > go("São Paulo")!!.z)
        assertEquals(14.0, go("mostra Santos bem de perto")!!.z, 0.0)
        val p = ask("japao de dia sem nuvens")!!
        assertTrue(Order.Day(false) in p.orders && Order.Clouds(false) in p.orders && p.orders.any { it is Order.Go })
    }

    @Test fun mexeNaTerra() {
        assertEquals(listOf(Order.ZoomBy(2.2)), ask("chega mais perto")!!.orders)
        assertEquals(listOf(Order.ZoomBy(1 / 2.2)), ask("afasta")!!.orders)
        assertEquals(listOf(Order.ZoomTo(5.0)), ask("zoom 5x")!!.orders)
        assertEquals("Zoom em 2,5×.", ask("zoom 2,5x")!!.text)
        assertEquals(listOf(Order.ZoomTo(14.0)), ask("zoom 90x")!!.orders)
        assertEquals(listOf(Order.Turn(0, 1)), ask("gira para a direita")!!.orders)
        assertEquals(listOf(Order.Turn(1, 0)), ask("vai para o norte")!!.orders)
        assertEquals(listOf(Order.Spin(true)), ask("gira")!!.orders)
        assertEquals(listOf(Order.Spin(false)), ask("para")!!.orders)
        assertEquals(listOf(Order.Spin(false)), ask("para de girar")!!.orders)
        assertEquals(listOf(Order.Home), ask("volta")!!.orders)
        assertEquals(listOf(Order.Home), ask("a terra inteira")!!.orders)
        assertEquals(listOf(Order.Day(false)), ask("deixa de dia")!!.orders)
        assertEquals(listOf(Order.Day(true)), ask("dia e noite")!!.orders)
        assertEquals(listOf(Order.Clouds(false)), ask("tira as nuvens")!!.orders)
        assertEquals(listOf(Order.Lesson), ask("me ensina a usar")!!.orders)
        assertEquals(listOf(Order.Lesson), ask("ajuda")!!.orders)
    }

    @Test fun naoLeALocalizacao() {
        for (q in listOf("onde estou?", "mostra minha casa", "me acha")) {
            val p = ask(q)!!
            assertTrue(q, p.orders.isEmpty() && "não leio a sua localização" in p.text)
        }
    }

    @Test fun oQueNaoEDoMapaSegueParaOHelio() {
        for (q in listOf(
            "como está a bateria?", "abrir chat firewall", "mostra a bateria", "aumenta o volume", "diminui o brilho", "modo claro", "clima", "campo",
            "vai para a wallet", "mostra os apps", "bloquear internet do instagram", "volta a musica", "notas", "xyzabc", "",
        )) assertNull(q, ask(q))
    }

    @Test fun deOutroChat() {
        assertEquals("Abrindo a Terra.", ask("earth", inRoom = false)!!.text)
        assertNotNull(ask("abrir a terra", inRoom = false)); assertNotNull(ask("abrir chat earth", inRoom = false))
        assertEquals(138.0, (ask("mostra o Japão no globo", inRoom = false)!!.orders.single() as Order.Go).lon, 1.0)
        // sem falar do globo, o pedido é do Hélio de sempre
        for (q in listOf("mostra o Japão", "para", "volta", "ajuda", "zoom 5x", "Paris", "de dia", "onde estou?", "bateria no mapa")) assertNull(q, ask(q, inRoom = false))
    }

    @Test fun aListaDeLugares() {
        assertTrue(places.size > 2500)
        assertEquals("São Paulo", places.near(-23.5, -46.7, 9.0)?.name)
        assertEquals("Rio de Janeiro", places.near(-22.9, -43.3, 14.0)?.name)
        assertNull(places.near(-10.0, -25.0, 3.0))
        assertNull(EarthSkill.plan("mostra o Japão", true, null, now))
    }
}
