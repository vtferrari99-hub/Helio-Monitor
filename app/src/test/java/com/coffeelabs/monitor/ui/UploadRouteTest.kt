package com.coffeelabs.monitor.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.42.0: enviar arquivo pelo chat (para onde vai cada tipo). */
class UploadRouteTest {

    @Test fun documentoVaiParaAConferencia() {
        assertEquals(UploadRoute.To.DOC, UploadRoute.of("text/html", "manual.html"))
        assertEquals(UploadRoute.To.DOC, UploadRoute.of("application/xhtml+xml", "pagina"))
        assertEquals(UploadRoute.To.DOC, UploadRoute.of("application/pdf", "contrato.pdf"))
        assertEquals(UploadRoute.To.DOC, UploadRoute.of("text/plain", "notas.txt"))
        // o app que entregou não disse o tipo: vale o nome
        assertEquals(UploadRoute.To.DOC, UploadRoute.of(null, "Manual API.HTM"))
        assertEquals(UploadRoute.To.DOC, UploadRoute.of("application/octet-stream", "boleto.PDF"))
    }

    @Test fun apkVaiParaAAnaliseDeApk() {
        assertEquals(UploadRoute.To.APK, UploadRoute.of("application/vnd.android.package-archive", "app"))
        // muitos apps entregam o APK como "arquivo qualquer": vale o nome
        assertEquals(UploadRoute.To.APK, UploadRoute.of("application/octet-stream", "Helio.apk"))
        // nome de APK vence o tipo (um "texto" chamado .apk é tratado com o rigor do APK)
        assertEquals(UploadRoute.To.APK, UploadRoute.of("text/plain", "jogo.apk"))
    }

    @Test fun openApiVaiParaAConferenciaDeApi() {
        // 1.43.0: YAML ou JSON (o conteúdo decide se é mesmo OpenAPI)
        assertEquals(UploadRoute.To.API, UploadRoute.of("application/octet-stream", "acme-openapi.yaml"))
        assertEquals(UploadRoute.To.API, UploadRoute.of(null, "api.yml"))
        assertEquals(UploadRoute.To.API, UploadRoute.of("application/json", "swagger"))
        assertEquals(UploadRoute.To.API, UploadRoute.of("text/yaml", "x"))
        assertTrue("OpenAPI" in UploadRoute.refusal("foto.jpg"))
    }

    @Test fun oQueOHelioNaoSabeConferirNaoEntra() {
        assertEquals(UploadRoute.To.NO, UploadRoute.of("image/jpeg", "foto.jpg"))
        assertEquals(UploadRoute.To.NO, UploadRoute.of("application/zip", "pacote.zip"))
        assertEquals(UploadRoute.To.NO, UploadRoute.of("application/octet-stream", "programa.exe"))
        assertEquals(UploadRoute.To.NO, UploadRoute.of(null, null))
        assertEquals(UploadRoute.To.NO, UploadRoute.of("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "carta.docx"))
        // a recusa diz o nome, o que ele confere e que nada foi guardado
        val no = UploadRoute.refusal("foto.jpg")
        assertTrue("foto.jpg" in no && "HTML" in no && "PDF" in no && "APK" in no && "Não guardei" in no)
        assertFalse("()" in UploadRoute.refusal(null))
    }

    @Test fun seletorSoMostraOQueOHelioConfere() {
        // tudo o que o seletor mostra com tipo certo tem destino; "octet-stream" depende do nome
        UploadRoute.pickerTypes.filter { it != "application/octet-stream" }.forEach {
            assertTrue(it, UploadRoute.of(it, "arquivo") != UploadRoute.To.NO)
        }
        assertEquals(UploadRoute.To.NO, UploadRoute.of("application/octet-stream", "arquivo"))
    }
}
