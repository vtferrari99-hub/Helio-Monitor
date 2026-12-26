package com.coffeelabs.monitor.web

import com.coffeelabs.monitor.brain.DeepLogic
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import javax.net.ssl.SSLSocketFactory

/**
 * 0.92.0: trava contra a "troca de endereço" (DNS rebinding) na pesquisa profunda e no baixar APK.
 *
 * O [NetGate] já confere, antes de abrir, que o nome do site aponta para a internet pública. Mas o Android
 * pergunta o endereço de novo na hora de conectar, e um site malicioso pode responder diferente na segunda vez
 * (ex.: o endereço do seu roteador). Esta camada confere o endereço REAL da conexão, já aberta, antes de mandar
 * qualquer byte: se for a sua rede, o próprio celular ou rede interna, a conexão é cortada ali.
 */
class PublicOnlySockets(private val d: SSLSocketFactory) : SSLSocketFactory() {

    class Internal(message: String) : IOException(message)

    companion object {
        /** A conexão [s] foi para um endereço público? Senão fecha e recusa. */
        fun checkPeer(s: Socket): Socket {
            val a: InetAddress? = s.inetAddress
            if (a == null || !DeepLogic.publicAddress(a.address)) {
                runCatching { s.close() }
                throw Internal("o site trocou para um endereço da rede interna na hora de conectar; cortei a conexão")
            }
            return s
        }
    }

    override fun getDefaultCipherSuites(): Array<String> = d.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = d.supportedCipherSuites

    // o Android abre a conexão comum e depois pede a camada segura por cima: confere a de baixo antes de cifrar
    override fun createSocket(s: Socket, host: String?, port: Int, autoClose: Boolean): Socket =
        d.createSocket(checkPeer(s), host, port, autoClose)

    override fun createSocket(host: String?, port: Int): Socket = checkPeer(d.createSocket(host, port))
    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        checkPeer(d.createSocket(host, port, localHost, localPort))
    override fun createSocket(host: InetAddress?, port: Int): Socket = checkPeer(d.createSocket(host, port))
    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        checkPeer(d.createSocket(address, port, localAddress, localPort))
}
