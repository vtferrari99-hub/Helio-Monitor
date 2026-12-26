package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassesLogicTest {
    // exemplo oficial do manual do Pix (Banco Central): CRC 1D3D
    private val bcb = "00020126580014br.gov.bcb.pix0136123e4567-e12b-12d1-a456-4266554400005204000053039865802BR5913Fulano de Tal6008BRASILIA62070503***63041D3D"

    @Test fun crcDoBancoCentral() {
        assertEquals("1D3D", GlassesLogic.crc16(bcb.dropLast(4)))
    }

    @Test fun pixEstaticoDoBancoCentral() {
        val p = GlassesLogic.parsePix(bcb)!!
        assertTrue(p.crcOk)
        assertEquals("Fulano de Tal", p.name)
        assertEquals("BRASILIA", p.city)
        assertEquals("123e4567-e12b-12d1-a456-426655440000", p.key)
        assertEquals("chave aleatória", p.keyKind)
        assertNull(p.amount)
        assertNull(p.txid) // "***" = sem identificador
        assertNull(p.url)
        val w = GlassesLogic.pixWarnings(p)
        assertTrue(w.any { "valor" in it })
        assertTrue(w.any { "aleatória" in it })
        assertFalse(w.any { "adulterado" in it })
    }

    @Test fun pixComValorTelefoneEIdentificador() {
        val p = GlassesLogic.parsePix("00020126360014br.gov.bcb.pix0114+55119999999995204000053039865406150.005802BR5911LOJA TESTE 6009SAO PAULO62140510PEDIDO12346304" +
            GlassesLogic.crc16("00020126360014br.gov.bcb.pix0114+55119999999995204000053039865406150.005802BR5911LOJA TESTE 6009SAO PAULO62140510PEDIDO12346304"))!!
        assertTrue(p.crcOk)
        assertEquals("150.00", p.amount)
        assertEquals("telefone", p.keyKind)
        assertEquals("PEDIDO1234", p.txid)
        assertEquals("LOJA TESTE", p.name)
        assertTrue(GlassesLogic.pixWarnings(p).isEmpty())
    }

    @Test fun pixAdulteradoNaoBate() {
        // trocar o nome do recebedor sem refazer o CRC (golpe da plaquinha colada por cima)
        val fake = bcb.replace("5913Fulano de Tal", "5913Golpista ABCD")
        val p = GlassesLogic.parsePix(fake)!!
        assertFalse(p.crcOk)
        assertTrue(GlassesLogic.pixWarnings(p).first().contains("adulterado"))
    }

    @Test fun pixDinamicoAvisaDoLink() {
        val body = "00020101021226830014br.gov.bcb.pix2561qrcodespix.sejaefi.com.br/v2/41e0badf811a4ce6ad8a80b306821fce5204000053039865802BR5905EFISA6008SAOPAULO62070503***6304"
        val p = GlassesLogic.parsePix(body + GlassesLogic.crc16(body))!!
        assertTrue(p.crcOk)
        assertNotNull(p.url)
        assertNull(p.key)
        assertTrue(GlassesLogic.pixWarnings(p).any { "dinâmico" in it })
    }

    @Test fun tiposDeChave() {
        assertEquals("CPF", GlassesLogic.keyKind("12345678901"))
        assertEquals("CNPJ", GlassesLogic.keyKind("12345678000199"))
        assertEquals("e-mail", GlassesLogic.keyKind("loja@exemplo.com"))
        assertEquals("telefone", GlassesLogic.keyKind("+5511999999999"))
    }

    @Test fun qrQueNaoEPix() {
        val link = GlassesLogic.readQr("https://exemplo.com.br/cardapio")
        assertNull(link.pix)
        assertEquals(NfcKind.LINK, link.item!!.kind)
        val wifi = GlassesLogic.readQr("WIFI:S:Cafe;T:WPA;P:segredo123;;")
        assertEquals(NfcKind.WIFI, wifi.item!!.kind)
        assertTrue("senha de 10 caracteres" in wifi.item!!.detail)
        assertFalse("segredo123" in wifi.item!!.detail) // a senha nunca aparece
        assertEquals(NfcKind.TEXT, GlassesLogic.readQr("Mesa 12 - garçom: Carlos").item!!.kind)
        assertEquals(NfcKind.PHONE, GlassesLogic.readQr("tel:+5511999999999").item!!.kind)
        // começo de Pix quebrado ainda é Pix (e não confere)
        val broken = GlassesLogic.readQr("000201010212br.gov.bcb.pix")
        assertNotNull(broken.pix)
        assertFalse(broken.pix!!.crcOk)
    }

    @Test fun nomesDosOculos() {
        assertTrue(GlassesLogic.isGlassesName("Ray-Ban Meta 1A2B"))
        assertTrue(GlassesLogic.isGlassesName("RayBan Meta"))
        assertTrue(GlassesLogic.isGlassesName("Oakley Meta HSTN"))
        assertFalse(GlassesLogic.isGlassesName("Galaxy Buds3 Pro"))
        assertFalse(GlassesLogic.isGlassesName("Metallica Speaker"))
        assertFalse(GlassesLogic.isGlassesName(null))
    }

    @Test fun arquivosDoMetaAi() {
        assertTrue(GlassesLogic.isMetaFile(GlassesLogic.META_AI_PKG, null))
        assertTrue(GlassesLogic.isMetaFile(null, "Download/Meta AI/"))
        assertTrue(GlassesLogic.isMetaFile(null, "DCIM/Meta View/"))
        assertFalse(GlassesLogic.isMetaFile("com.whatsapp", "Pictures/WhatsApp/"))
        assertFalse(GlassesLogic.isMetaFile(null, "DCIM/Camera/"))
    }

    @Test fun importaSoONovoDoMaisRecente() {
        val all = (1L..50L).map { MetaMedia(it, "f$it.jpg", 1000, it * 1000, false) } +
            MetaMedia(99, "enorme.mp4", GlassesLogic.MAX_IMPORT + 1, 99_000, true) + MetaMedia(98, "vazio.jpg", 0, 98_000, false)
        val pick = GlassesLogic.toImport(all, done = setOf(50L, 49L))
        assertEquals(GlassesLogic.MAX_IMPORT_COUNT, pick.size)
        assertEquals(48L, pick.first().id)
        assertTrue(pick.none { it.id == 99L || it.id == 98L })
        val back = GlassesLogic.decodeDone(GlassesLogic.encodeDone(listOf(1L, 2L, 3L)))
        assertEquals(setOf(1L, 2L, 3L), back)
        assertTrue(GlassesLogic.decodeDone(null).isEmpty())
    }

    @Test fun textoLimpo() {
        assertEquals("PROMOÇÃO\nhoje só", GlassesLogic.tidy("  PROMOÇÃO  \n\n  hoje   só "))
        val long = GlassesLogic.tidy("palavra ".repeat(200), max = 50)
        assertTrue(long.length <= 51 && long.endsWith("…"))
        assertEquals(0, GlassesLogic.clampDelay(-3))
        assertEquals(10, GlassesLogic.clampDelay(60))
    }

    @Test fun primeiroPassoQueFalta() {
        val all = GlassesView(on = true, metaAi = true, btAllowed = true, ready = true, registered = true, connected = true)
        assertNull(GlassesLogic.missing(all))
        assertEquals(GlassesProblem.OFF, GlassesLogic.missing(all.copy(on = false, metaAi = false)))
        assertEquals(GlassesProblem.NO_META_AI, GlassesLogic.missing(all.copy(metaAi = false, btAllowed = false)))
        assertEquals(GlassesProblem.NO_BLUETOOTH, GlassesLogic.missing(all.copy(btAllowed = false)))
        assertEquals(GlassesProblem.NOT_REGISTERED, GlassesLogic.missing(all.copy(registered = false, connected = false)))
        assertEquals(GlassesProblem.NO_GLASSES, GlassesLogic.missing(all.copy(connected = false)))
        assertEquals(GlassesProblem.UPDATE, GlassesLogic.missing(all.copy(update = true)))
        val rows = GlassesLogic.statusRows(all.copy(name = "Ray-Ban Meta", battery = 72, charging = true, worn = true)).toMap()
        assertEquals("72% (carregando)", rows["Bateria"])
        assertEquals("sim", rows["No rosto"])
    }
}
