package com.coffeelabs.monitor.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Arquivo conferido enviado ao Drive (permissão drive.file): raiz do Drive, nunca a pasta escondida, só tipos conferidos. */
class DriveFileUploadTest {

    private class Sent(var url: String = "", var body: String = "", var calls: Int = 0)

    private fun client(sent: Sent, code: Int = 200) = DriveClient(DriveClient.Http { _, url, _, body ->
        sent.url = url
        sent.body = String(body ?: ByteArray(0), Charsets.ISO_8859_1)
        sent.calls++
        DriveClient.Resp(
            code,
            """{"id":"abcdefghij12","name":"manual.html","createdTime":"2026-12-03T00:00:00Z","size":"123"}""".toByteArray(Charsets.UTF_8),
        )
    })

    @Test
    fun sobeNaRaizDoDriveNaoNaPastaEscondida() {
        val sent = Sent()
        val r = client(sent).uploadFile("manual.html", "text/html", "<p>oi</p>".toByteArray())
        assertTrue(sent.url.contains("uploadType=multipart"))
        assertFalse(sent.body.contains("appDataFolder"))
        assertTrue(sent.body.contains("\"name\":\"manual.html\""))
        assertTrue(sent.body.contains("text/html"))
        assertEquals("manual.html", r.name)
    }

    @Test
    fun recusaTipoQueOHelioNaoConfere() {
        val sent = Sent()
        val falhou = runCatching { client(sent).uploadFile("programa.exe", "application/x-msdownload", ByteArray(4)) }.isFailure
        assertTrue(falhou)
        assertEquals(0, sent.calls)
    }

    @Test
    fun recusaNomeComBarra() {
        val sent = Sent()
        val falhou = runCatching { client(sent).uploadFile("pasta/manual.pdf", "application/pdf", ByteArray(4)) }.isFailure
        assertTrue(falhou)
        assertEquals(0, sent.calls)
    }

    @Test
    fun erroDoDriveViraErroDeNegocio() {
        val sent = Sent()
        val e = runCatching { client(sent, code = 403).uploadFile("manual.pdf", "application/pdf", ByteArray(4)) }.exceptionOrNull()
        assertTrue(e is DriveClient.DriveError)
    }
}
