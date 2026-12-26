package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.ConnTestLogic.Probe
import com.coffeelabs.monitor.data.ConnTestLogic.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnTestLogicTest {
    @Test fun notaDeSeguranca() {
        // atalho do Chrome: provedor da imagem de abertura respondeu vazio, serviço recusou, um link
        val web = ConnTestLogic.report("Zenite", listOf(
            Probe("provider", "org.chromium.webapk.x.SplashContentProvider", Result.EMPTY),
            Probe("service", "WebApkServiceImplWrapper", Result.REFUSED),
            Probe("link", "https://app.acmepay.download/*", Result.COUNTED),
        ), outside = false, webApk = true)
        assertEquals(93, web.score)
        assertEquals(ConnTestLogic.Level.HIGH, web.level)
        assertTrue(ConnTestLogic.headline(web), ConnTestLogic.headline(web).startsWith("🟢 Nível de segurança do Zenite: ALTO (93/100)."))
        assertTrue(ConnTestLogic.headline(web).endsWith("É um atalho de site criado pelo Chrome."))
        // app de fora da loja com provedor que entrega dados e serviços que aceitam conexão
        val bad = ConnTestLogic.report("App X", listOf(
            Probe("provider", "com.x.dados", Result.RESPONDED, rows = 12),
            Probe("provider", "com.x.fotos", Result.RESPONDED, rows = 3),
            Probe("service", "Sync", Result.ACCEPTS),
            Probe("receiver", "APAGAR_TUDO", Result.COUNTED),
        ), outside = true, webApk = false)
        assertEquals(100 - 60 - 8 - 4 - 15, bad.score)
        assertEquals(ConnTestLogic.Level.LOW, bad.level)
        assertTrue(ConnTestLogic.headline(bad).contains("2 provedor(es) entregaram dados"))
        assertEquals("🔴 Provedor com.x.dados" to "entregou 12 linha(s)", ConnTestLogic.row(bad.probes[0]))
        assertEquals("🟡 Serviço Sync" to "aceita conexão de qualquer app", ConnTestLogic.row(bad.probes[2]))
        // porta de rastreio aberta pesa muito
        assertEquals(60, ConnTestLogic.score(listOf(Probe("port", "12387", Result.OPEN)), false, false))
    }
}
