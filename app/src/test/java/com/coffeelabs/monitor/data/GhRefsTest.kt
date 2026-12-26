package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.32.0: repositórios do GitHub que um app usa e o que a API do GitHub respondeu. */
class GhRefsTest {

    @Test fun achaORepositorioPeloEndereco() {
        assertEquals(GhRefs.Ref("acmepay", "config", "raw.githubusercontent.com"), GhRefs.ref("raw.githubusercontent.com", "/acmepay/config/main/app.json"))
        assertEquals(GhRefs.Ref("acmepay", "app", "github.com"), GhRefs.ref("github.com", "/acmepay/app.git"))
        assertEquals(GhRefs.Ref("acmepay", null, "github.com"), GhRefs.ref("github.com", "/acmepay"))
        assertEquals(GhRefs.Ref("acmepay", "sdk", "api.github.com"), GhRefs.ref("api.github.com", "/repos/acmepay/sdk/releases/latest"))
        assertEquals(GhRefs.Ref("acmepay", null, "api.github.com"), GhRefs.ref("api.github.com", "/users/acmepay"))
        assertEquals(GhRefs.Ref("acmepay", "acmepay.github.io", "acmepay.github.io"), GhRefs.ref("acmepay.github.io", "/"))
        assertEquals(GhRefs.Ref("acmepay", "docs", "acmepay.github.io"), GhRefs.ref("acmepay.github.io", "/docs/index.html"))
        assertEquals(GhRefs.Ref("fulano", null, "gist.github.com"), GhRefs.ref("gist.github.com", "/fulano/abc123"))
        assertNull(GhRefs.ref("github.com", "/login"))
        assertNull(GhRefs.ref("github.com", "/settings/tokens"))
        assertNull(GhRefs.ref("raw.githubusercontent.com", "/so-dono"))
        assertNull(GhRefs.ref("api.github.com", "/rate_limit"))
        assertNull(GhRefs.ref("raw.githubusercontent.com", "/%s/repo/x"))
        assertNull(GhRefs.ref("objects.githubusercontent.com", "/a/b"))
        assertNull(GhRefs.ref("api.acmepay.com", "/acmepay/config"))
    }

    @Test fun osQueOAppBaixaVemPrimeiro() {
        val m = ApiMap.montar(listOf(
            "https://github.com/square/okhttp/issues/1" to "código",
            "https://github.com/AcmePay" to "código",
            "https://raw.githubusercontent.com/acmepay/config/main/a.json" to "código",
            "https://raw.githubusercontent.com/AcmePay/Config/main/b.json" to "arquivo x.json",
        ), emptyList(), false, "com.acmepay.app")
        val r = GhRefs.refs(m)
        assertEquals(listOf("acmepay/config", "square/okhttp"), r.map { it.nome }) // o mesmo repositório uma vez; a conta sozinha some
    }

    @Test fun oQueORespostaQuerDizer() {
        val ref = GhRefs.Ref("acmepay", "config", "raw.githubusercontent.com")
        assertEquals(GhRefs.Estado.PUBLICO, GhRefs.estado(ref, 200, false, "acmepay/config", null).estado)
        assertEquals("https://github.com/acmepay/config", GhRefs.estado(ref, 200, false, "AcmePay/Config", null).link)
        assertEquals(GhRefs.Estado.PRIVADO, GhRefs.estado(ref, 200, true, "acmepay/config", null).estado)
        // 1.32.1: transferido com o dono antigo existindo é só informação; com o dono antigo sumido, é grave
        GhRefs.estado(ref, 301, false, "acmepay-oficial/config", 200).let {
            assertEquals(GhRefs.Estado.TRANSFERIDO, it.estado); assertEquals("acmepay-oficial/config", it.detalhe)
            assertEquals("https://github.com/acmepay-oficial/config", it.link); assertFalse(it.grave)
        }
        GhRefs.estado(ref, 301, null, null, 404).let { assertEquals(GhRefs.Estado.NOME_LIVRE, it.estado); assertTrue(it.grave) }
        assertEquals(GhRefs.Estado.TRANSFERIDO, GhRefs.estado(ref, 200, false, "acmepay-oficial/config", 200).estado)
        assertEquals(GhRefs.Estado.PRIVADO_OU_APAGADO, GhRefs.estado(ref, 404, null, null, 200).estado)
        GhRefs.estado(ref, 404, null, null, 404).let { assertEquals(GhRefs.Estado.DONO_NAO_EXISTE, it.estado); assertNull(it.link) }
        assertEquals(GhRefs.Estado.NAO_DEU, GhRefs.estado(ref, null, null, null, null, "Internet do Hélio bloqueada.").estado)
        val conta = GhRefs.Ref("fulano", null, "gist.github.com")
        assertEquals(GhRefs.Estado.CONTA_EXISTE, GhRefs.estado(conta, null, null, null, 200).estado)
        assertEquals(GhRefs.Estado.DONO_NAO_EXISTE, GhRefs.estado(conta, null, null, null, 404).estado)
        val (nome, texto) = GhRefs.linha(GhRefs.estado(ref, 200, false, "acmepay/config", null))
        assertEquals("🌐 acmepay/config", nome)
        assertTrue(texto, texto.endsWith("https://github.com/acmepay/config"))
        assertTrue(GhRefs.linha(GhRefs.estado(ref, 404, null, null, 404)).second.contains("sequestro"))
        // link de página do github.com (biblioteca) não é "o app baixa daqui"
        val lib = GhRefs.Ref("react", "react-native", "github.com")
        assertFalse(lib.baixa)
        assertTrue(GhRefs.linha(GhRefs.estado(lib, 200, false, "react/react-native", null)).second.startsWith("Código aberto"))
        assertTrue(GhRefs.linha(GhRefs.estado(GhRefs.Ref("facebook", "react-native", "github.com"), 301, false, "react/react-native", 200)).let {
            it.first == "ℹ️ facebook/react-native" && it.second.startsWith("Transferido para react/react-native. O dono antigo ainda existe")
        })
    }
}
