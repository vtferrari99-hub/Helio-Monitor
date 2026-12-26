package com.coffeelabs.monitor.web

import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/** 0.92.0: conexão que, na hora H, foi parar na rede interna (troca de endereço) é cortada antes de enviar qualquer coisa. */
class PublicOnlySocketsTest {

    @Test fun conexaoParaORedeInternaECortada() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val s = Socket(InetAddress.getLoopbackAddress(), server.localPort)
            try {
                PublicOnlySockets.checkPeer(s)
                fail("devia ter recusado o próprio celular (127.0.0.1)")
            } catch (e: PublicOnlySockets.Internal) {
                assertTrue(e.message!!.contains("rede interna"))
            }
            assertTrue("a conexão tem que ficar fechada", s.isClosed)
        }
    }

    @Test fun socketSemConexaoTambemERecusado() {
        val s = Socket()
        try {
            PublicOnlySockets.checkPeer(s)
            fail("socket sem endereço não pode passar")
        } catch (e: PublicOnlySockets.Internal) {
            assertTrue(s.isClosed)
        }
    }
}
