package com.coffeelabs.monitor.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkLinkTest {
    @Test fun achaOLinkEOPedido() {
        assertEquals("https://site.com/app.apk", ApkLink.urlIn("baixa isso: https://site.com/app.apk."))
        assertEquals("https://github.com/x/y/releases/download/v1/App.APK?raw=1", ApkLink.urlIn("(https://github.com/x/y/releases/download/v1/App.APK?raw=1)"))
        assertNull(ApkLink.urlIn("sem link aqui"))
        listOf("https://site.com/app.apk", "baixar apk https://site.com/download?id=5", "esse app é seguro? https://loja.com/baixar/jogo", "analisa o apk https://x.com/d", "https://x.com/a/B.APK?token=abc#x")
            .forEach { assertTrue(it, ApkLink.wants(it)) }
        listOf("https://g1.globo.com/noticia.html", "esse link é seguro? https://banco.com/login", "baixar apk", "veja https://site.com/foto.png", "pesquisa profunda sobre apk")
            .forEach { assertFalse(it, ApkLink.wants(it)) }
        assertEquals("app-release.apk", ApkLink.fileName("https://site.com/a/app-release.apk?x=1"))
        assertEquals("arquivo", ApkLink.fileName("https://site.com/"))
    }

    @Test fun soBaixaDeEnderecoSeguro() {
        assertNull(ApkLink.refuse("https://github.com/x/y/releases/download/v1/app.apk"))
        assertNull(ApkLink.refuse("https://cdn.exemplo.com.br/baixar?id=5"))
        assertTrue(ApkLink.refuse("http://site.com/app.apk")!!.contains("http"))
        listOf("https://192.168.0.10/app.apk", "https://localhost/app.apk", "https://roteador.local/a.apk", "https://site.com:8443/a.apk", "https://u:p@site.com/a.apk", "ftp://site.com/a.apk", "https://10.0.0.1/a.apk")
            .forEach { assertNotNull(it, ApkLink.refuse(it)) }
        // a pesquisa profunda continua sem baixar arquivo
        assertFalse(DeepLogic.safeUrl("https://site.com/app.apk"))
        assertTrue(DeepLogic.safeUrl("https://site.com/app.apk", files = true))
    }

    @Test fun confereSeEArquivoDeApk() {
        assertTrue(ApkLink.isZip(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 0)))
        assertFalse(ApkLink.isZip("<!DOCTYPE html>".toByteArray()))
        assertFalse(ApkLink.isZip(byteArrayOf('P'.code.toByte(), 'K'.code.toByte())))
        assertEquals("12 MB", ApkLink.mb(12L * 1024 * 1024 + 5))
        assertEquals("300 KB", ApkLink.mb(300 * 1024))
    }
}
