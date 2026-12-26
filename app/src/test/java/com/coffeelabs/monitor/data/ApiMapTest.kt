package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiMapTest {

    @Test fun separaAsPartesDoLink() {
        val p = ApiMap.partes("https://joao:segredo@api.acmepay.com.br:8443/v1/pix/?api_key=XYZ&page=2#topo")!!
        assertEquals("api.acmepay.com.br", p.host)
        assertEquals("/v1/pix", p.caminho)
        assertEquals(listOf("usuário e senha", "api_key"), p.segredos)
        assertFalse(p.semCadeado)
        assertTrue(ApiMap.partes("ws://chat.x.com/s")!!.let { it.semCadeado && it.tempoReal })
        assertNull(ApiMap.partes("https://45.33.12.7/painel")) // IP fixo fica com o Raio-X
        assertNull(ApiMap.partes("http://schemas.android.com/apk/res/android"))
        assertNull(ApiMap.partes("ftp://arquivos.x.com/a"))
        assertNull(ApiMap.partes("https://%s/v1"))
    }

    @Test fun pedacoQueParecechaveFicaMascarado() {
        assertEquals("/v1/users/{id}", ApiMap.limpar("/v1/users/{id}/"))
        assertEquals("/", ApiMap.limpar(""))
        val c = ApiMap.limpar("/hook/9f8e7d6c5b4a39281706f5e4d3c2b1a0")
        assertTrue(c, c.startsWith("/hook/9f8e7d…") && "5b4a3928" !in c)
    }

    @Test fun reconheceOServico() {
        assertEquals(ApiMap.Servico.PROPRIO, ApiMap.servico("api.acmepay.com.br", "com.acmepay.app"))
        assertEquals(ApiMap.Servico.OUTRO, ApiMap.servico("api.acmepay.com.br", "com.outro.app"))
        assertEquals(ApiMap.Servico.MENSAGEM, ApiMap.servico("api.telegram.org", null))
        assertEquals(ApiMap.Servico.GOOGLE, ApiMap.servico("meuapp-123.firebaseio.com", "com.acmepay.app"))
        assertEquals(ApiMap.Servico.RASTREIO, ApiMap.servico("t.appsflyer.com", null))
        assertEquals(ApiMap.Servico.NUVEM, ApiMap.servico("bucket.s3.amazonaws.com", null))
        assertEquals(setOf("acmepay"), ApiMap.marcas("com.acmepay.app"))
    }

    @Test fun achaEnderecoEmArquivoBinario() {
        val b = byteArrayOf(0, 1, 2) + "xxhttps://a.b.com/v1\u0000http://c.d.org/z\"fim ://nada".toByteArray(Charsets.ISO_8859_1)
        assertEquals(listOf("https://a.b.com/v1", "http://c.d.org/z"), ApiMap.urlsIn(b))
        assertEquals(1, ApiMap.urlsIn(b, max = 1).size)
        assertEquals(listOf("http://x.com/a"), ApiMap.urlsIn("Ahttp://x.com/a".toByteArray()))
    }

    @Test fun cruzaComOFirewall() {
        val m = ApiMap.montar(listOf("https://api.acmepay.com.br/v1" to "código"), emptyList(), false, "com.acmepay.app")
        val c = ApiMap.cruzar(m, listOf("api.acmepay.com.br", "edge.api.acmepay.com.br", "estranho.xyz", "estranho.xyz"))
        assertEquals(listOf("estranho.xyz" to false, "api.acmepay.com.br" to true, "edge.api.acmepay.com.br" to true), c) // o que não está no app primeiro
        assertTrue(ApiMap.cruzar(m, emptyList()).isEmpty())
    }

    @Test fun juntaPorServidor() {
        val m = ApiMap.montar(
            List(15) { "https://api.acmepay.com.br/v1/r$it" to "código" } + ("https://api.acmepay.com.br/v1/r0" to "arquivo a.json"),
            listOf(ApiMap.Chamada("GET", "v1/a", "X"), ApiMap.Chamada("GET", "v1/a", "Y")), true, "com.acmepay.app",
        )
        val s = m.servidores.single()
        assertEquals(ApiMap.MAX_CAMINHOS, s.caminhos.size)
        assertEquals(listOf("código", "arquivo a.json"), s.onde)
        assertEquals(1, m.chamadas.size)
        assertEquals("GET /v1/a", ApiMap.linha(m.chamadas.single()))
        assertTrue(ApiMap.resumo(s).startsWith("Do próprio app · /v1/r0"))
    }
}
