package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.29.0: o relatório do Raio-X por dentro traz a impressão digital da chave, nunca a chave. */
class DexReportTest {
    @Test fun relatorioComChave() {
        val info = KeyLook.Info("RSA", 2048, false, null, "ab".repeat(32))
        val key = DexXray.KeyFound("código", info, "com.acmepay.app.Config", false, false, "api.acmepay.com")
        val r = DexXray.judge(emptyList(), emptyList(), emptyList()).copy(
            dexFiles = 6, classes = 44608, methods = 330112, keys = listOf(key), trackers = listOf("Firebase Analytics"), hosts = listOf("api.acmepay.com"),
            findings = listOf(DexXray.Finding("key_cert", DexXray.Level.HIGH, "Chave privada do certificado \"api.acmepay.com\" dentro do app", "RSA 2048 bits")),
        )
        val lines = DexReport.lines(DexReport.Doc("AcmePay", "com.acmepay.app", "1.20.0", "app instalado", null, r), now = 0)
        val text = lines.joinToString("\n") { it.text }
        assertEquals("Raio-X por dentro: AcmePay", lines.first().text)
        assertTrue("Impressão digital (SHA-256 da chave pública): " + "ab".repeat(32) in text)
        assertTrue("classe com.acmepay.app.Config (código do próprio app)" in text)
        assertTrue("Combina com o certificado \"api.acmepay.com\"" in text)
        assertTrue("gerar uma chave nova" in text)
        assertFalse("PRIVATE KEY" in text)
        assertEquals("Helio-por-dentro-AcmePay.pdf", DexReport.fileName(DexReport.Doc("AcmePay", "x", null, "", null, r)))
    }

    @Test fun relatorioComAsApis() {
        val m = ApiMap.montar(listOf("https://api.acmepay.com.br/v1/pix?key=zzz999" to "código", "http://cdn.x.net/a" to "nativo libx.so"),
            listOf(ApiMap.Chamada("GET", "v1/saldo", "com.acmepay.api.Conta")), true, "com.acmepay.app")
        val r = DexXray.judge(emptyList(), emptyList(), emptyList()).copy(dexFiles = 1, apis = m)
        val text = DexReport.lines(DexReport.Doc("AcmePay", "com.acmepay.app", null, "app instalado", null, r, tried = listOf("estranho.xyz")), now = 0)
            .joinToString("\n") { it.text }
        assertTrue(text, "APIs do app (2 servidores)" in text && "api.acmepay.com.br: Do próprio app" in text && "⚠️ key no link" in text)
        assertTrue("GET /v1/saldo · com.acmepay.api.Conta" in text)
        assertTrue("estranho.xyz: tentou acessar · não está escrito no app" in text)
        assertTrue("em nativo libx.so" in text)
        assertFalse("zzz999" in text)
    }
}
