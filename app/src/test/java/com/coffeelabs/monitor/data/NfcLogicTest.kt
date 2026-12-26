package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcLogicTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun s(t: String) = t.toByteArray(Charsets.UTF_8)
    private fun uri(prefix: Int, rest: String) = NfcRecord(1, s("U"), b(prefix) + s(rest))
    private fun one(r: NfcRecord) = NfcLogic.read(listOf(r)).single()

    @Test fun linkComPrefixoAbreviado() {
        one(uri(0x04, "itau.com.br/app")).let { assertEquals(NfcKind.LINK, it.kind); assertEquals("https://itau.com.br/app", it.url) }
        assertEquals("http://www.exemplo.com", one(uri(0x01, "exemplo.com")).url)
        assertEquals("https://bit.ly/x", one(uri(0x00, "https://bit.ly/x")).url)
        // endereço inteiro guardado como tipo (família 3)
        assertEquals("https://a.b/c", one(NfcRecord(3, s("https://a.b/c"), ByteArray(0))).url)
        // prefixo fora da tabela não quebra
        assertEquals(NfcKind.APP, one(uri(0x7F, "coisa:estranha")).kind)
    }

    @Test fun ligacaoSmsEmailMapaEApp() {
        one(uri(0x05, "+5511999990000")).let { assertEquals(NfcKind.PHONE, it.kind); assertEquals("+5511999990000", it.detail); assertTrue(it.warn != null) }
        one(uri(0x00, "sms:28282?body=SIM")).let { assertEquals(NfcKind.SMS, it.kind); assertEquals("28282", it.detail); assertTrue(it.warn != null) }
        one(uri(0x06, "a@b.com?subject=oi")).let { assertEquals(NfcKind.EMAIL, it.kind); assertEquals("a@b.com", it.detail) }
        assertEquals(NfcKind.PLACE, one(uri(0x00, "geo:-23.55,-46.63")).kind)
        // endereço que abre um app direto: avisa, e não é tratado como site
        one(uri(0x00, "intent://x#Intent;scheme=y;end")).let { assertEquals(NfcKind.APP, it.kind); assertNull(it.url); assertTrue("intent:" in it.warn!!) }
        one(NfcRecord(4, s("android.com:pkg"), s("com.exemplo.app"))).let { assertEquals(NfcKind.APP, it.kind); assertEquals("com.exemplo.app", it.pkg) }
    }

    @Test fun textoEmUtf8EUtf16() {
        assertEquals("Olá, mundo", one(NfcRecord(1, s("T"), b(0x02) + s("pt") + s("Olá, mundo"))).detail)
        assertEquals("oi", one(NfcRecord(1, s("T"), b(0x82) + s("pt") + "oi".toByteArray(Charsets.UTF_16))).detail)
        assertTrue(NfcLogic.read(listOf(NfcRecord(1, s("T"), ByteArray(0)))).isEmpty())
        // registro vazio (tag em branco) não vira item
        assertTrue(NfcLogic.read(listOf(NfcRecord(0, ByteArray(0), ByteArray(0)))).isEmpty())
    }

    @Test fun wifiMostraRedeESegurancaMasNaoASenha() {
        fun tlv(t: Int, v: ByteArray) = b(t shr 8, t and 0xFF, v.size shr 8, v.size and 0xFF) + v
        val cred = tlv(0x1045, s("Cafe Gratis")) + tlv(0x1003, b(0x00, 0x20)) + tlv(0x1027, s("segredo123"))
        one(NfcRecord(2, s("application/vnd.wfa.wsc"), tlv(0x100E, cred))).let {
            assertEquals(NfcKind.WIFI, it.kind)
            assertEquals("\"Cafe Gratis\", segurança WPA2, senha de 10 caracteres", it.detail)
            assertFalse("segredo123" in it.detail); assertTrue(it.warn != null)
        }
        val open = tlv(0x100E, tlv(0x1045, s("Livre")) + tlv(0x1003, b(0x00, 0x01)))
        assertEquals("\"Livre\", segurança aberta (sem senha)", one(NfcRecord(2, s("application/vnd.wfa.wsc"), open)).detail)
        // dado cortado no meio não quebra
        assertEquals(NfcKind.WIFI, one(NfcRecord(2, s("application/vnd.wfa.wsc"), b(0x10, 0x0E, 0x00, 0x50, 0x10))).kind)
        // Wi-Fi no formato de QR code guardado como endereço
        assertEquals("\"Casa\", segurança WPA, senha de 5 caracteres", one(uri(0x00, "WIFI:S:Casa;T:WPA;P:12345;;")).detail)
    }

    @Test fun contatoPareamentoEOutros() {
        assertEquals("Maria Silva · +55 11 99999-0000", one(NfcRecord(2, s("text/vcard"), s("BEGIN:VCARD\nVERSION:3.0\nFN:Maria Silva\nTEL;TYPE=CELL:+55 11 99999-0000\nEND:VCARD"))).detail)
        one(NfcRecord(2, s("application/vnd.bluetooth.ep.oob"), ByteArray(8))).let { assertEquals(NfcKind.BLUETOOTH, it.kind); assertTrue(it.warn != null) }
        assertEquals(NfcKind.OTHER, one(NfcRecord(2, s("application/x-coisa"), ByteArray(40))).kind)
        assertEquals(NfcKind.OTHER, one(NfcRecord(4, s("exemplo.com:tipo"), ByteArray(3))).kind)
    }

    @Test fun cartazGuardaOLinkDentro() {
        // mensagem interna: título (T, primeiro) + link (U, último), registros curtos
        val t = b(0x02) + s("pt") + s("Promoção")
        val u = b(0x04) + s("exemplo.com/p")
        val inner = b(0x91, 1, t.size) + s("T") + t + b(0x51, 1, u.size) + s("U") + u
        assertEquals(2, NfcLogic.parseMessage(inner).size)
        NfcLogic.read(listOf(NfcRecord(1, s("Sp"), inner))).single().let { assertEquals("https://exemplo.com/p", it.url) }
        // lixo no lugar da mensagem interna não quebra
        assertTrue(NfcLogic.parseMessage(b(0x91, 5, 200, 1)).isEmpty())
        assertTrue(NfcLogic.parseMessage(ByteArray(0)).isEmpty())
    }

    @Test fun tagsDoHelioSoDisparamConsultas() {
        val rec = NfcLogic.helioRecords("radar", "com.coffeelabs.monitor")!!
        assertEquals("radar", NfcLogic.helioCommand(rec))
        assertEquals(listOf(NfcKind.HELIO, NfcKind.APP), NfcLogic.read(rec).map { it.kind })
        assertEquals("radar wifi", NfcLogic.helioCommand(NfcLogic.helioRecords("redes", "x")!!))
        // comando fora da lista: não grava e, se alguém gravar por fora, não dispara
        assertNull(NfcLogic.helioRecords("panico", "x")); assertNull(NfcLogic.helioRecords("desligar firewall", "x"))
        val forged = listOf(NfcRecord(4, s(NfcLogic.HELIO_TYPE), s("desligar firewall")))
        assertNull(NfcLogic.helioCommand(forged)); assertTrue("não faço nada" in NfcLogic.read(forged).single().detail)
        assertNull(NfcLogic.helioCommand(listOf(uri(0x04, "exemplo.com"))))
        // nenhum comando de tag desliga, libera ou trava nada
        assertTrue(NfcLogic.COMMANDS.values.none { (_, ask) -> Regex("deslig|liber|encerr|panico|pânico|trava|apag").containsMatchIn(ask) })
        assertEquals("redes", NfcLogic.commandFor("gravar tag radar wifi")); assertEquals("radar", NfcLogic.commandFor("gravar tag do radar"))
        assertEquals("firewall", NfcLogic.commandFor("gravar tag firewall")); assertNull(NfcLogic.commandFor("gravar tag"))
    }

    @Test fun tipoDoChipECartoes() {
        fun t(vararg n: String) = n.map { "android.nfc.tech.$it" }
        assertTrue("chip inteligente" in NfcLogic.chip(t("NfcA", "IsoDep")))
        assertTrue("MIFARE Classic" in NfcLogic.chip(t("NfcA", "MifareClassic", "NdefFormatable")))
        assertTrue("NTAG" in NfcLogic.chip(t("NfcA", "MifareUltralight", "Ndef")))
        assertEquals("tag NFC", NfcLogic.chip(t("NfcB")))
        assertTrue(NfcLogic.isCard(NfcTag("04AA", t("NfcA", "IsoDep"), emptyList())))
        assertFalse(NfcLogic.isCard(NfcTag("04AA", t("NfcA", "MifareUltralight", "Ndef"), emptyList())))
        assertFalse(NfcLogic.isCard(NfcTag("04AA", t("NfcA", "IsoDep", "Ndef"), listOf(NfcItem(NfcKind.LINK, "Link", "x", url = "https://x.com")))))
    }
}
