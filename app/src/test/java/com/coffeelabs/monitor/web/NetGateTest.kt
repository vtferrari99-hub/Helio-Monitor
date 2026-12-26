package com.coffeelabs.monitor.web

import com.coffeelabs.monitor.web.NetGate.Conn
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NetGateTest {
    private fun chk(c: Conn, url: String, token: Boolean = false, offline: Boolean = false, on: Boolean = true) = NetGate.check(c, url, token, offline, on)

    @Test fun chamadasNormaisPassam() {
        assertNull(chk(Conn.CLIMA, "https://api.open-meteo.com/v1/forecast?latitude=-23.55&longitude=-46.63&current=temperature_2m"))
        assertNull(chk(Conn.CLIMA, "https://geocoding-api.open-meteo.com/v1/search?name=S%C3%A3o%20Paulo&count=1"))
        assertNull(chk(Conn.COTACAO, "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=brl,usd,eur&include_24hr_change=true"))
        assertNull(chk(Conn.WIKIPEDIA, "https://pt.wikipedia.org/api/rest_v1/page/summary/Santos_Dumont"))
        assertNull(chk(Conn.GITHUB, "https://api.github.com/repos/exemplo-hub/Helio-Monitor/actions/runs?per_page=1", token = true))
        assertNull(chk(Conn.ATUALIZACAO, "https://api.github.com/repos/a/b/releases/assets/123456789012", token = true))
        assertNull(chk(Conn.ATUALIZACAO, "https://release-assets.githubusercontent.com/github-production-release-asset/1/abc?sig=x"))
    }
    @Test fun walletBtcSoOServidorSalvo() {
        // 1.71.0: sem servidor salvo, não fala com ninguém; com ele, só com ele, e o token só vai para ele
        NetGate.btcHost = ""
        assertNotNull(chk(Conn.BTC, "https://api.suawallet.com/v1/wallets/w1/btc/balance", token = true))
        NetGate.btcHost = "api.suawallet.com"
        try {
            assertNull(chk(Conn.BTC, "https://api.suawallet.com/v1/wallets/w1/btc/balance", token = true))
            assertNull(chk(Conn.BTC, "https://api.suawallet.com/v1/wallets/1234567890123/btc/transactions?limit=20", token = true))
            assertNotNull(chk(Conn.BTC, "https://outro.com/v1/wallets/w1/btc/balance", token = true))
            assertNotNull(chk(Conn.BTC, "http://api.suawallet.com/v1/wallets/w1/btc/balance", token = true))
            // o token nunca no endereço
            assertNotNull(chk(Conn.BTC, "https://api.suawallet.com/v1/wallets/w1/btc/balance?bearer%20abc", token = true))
            // desligado de fábrica: o "on" de fábrica é falso
            org.junit.Assert.assertFalse(Conn.BTC.defaultOn)
            assertNotNull(NetGate.check(Conn.BTC, "https://api.suawallet.com/v1/wallets/w1/btc/balance", true, false, false))
        } finally { NetGate.btcHost = "" }
    }

    @Test fun soHttps() { assertNotNull(chk(Conn.CLIMA, "http://api.open-meteo.com/v1/forecast")) }
    @Test fun siteForaDaLista() {
        assertNotNull(chk(Conn.CLIMA, "https://evil.com/v1/forecast"))
        assertNotNull(chk(Conn.CLIMA, "https://api.open-meteo.com.evil.com/x"))
        assertNotNull(chk(Conn.CLIMA, "https://api.open-meteo.com@evil.com/x"))
        assertNotNull(chk(Conn.ATUALIZACAO, "https://githubusercontent.com.evil.com/x"))
        assertNotNull(chk(Conn.ATUALIZACAO, "https://evilgithubusercontent.com/x"))
        // conector não usa o site do outro
        assertNotNull(chk(Conn.CLIMA, "https://api.github.com/user"))
        assertNotNull(chk(Conn.WIKIPEDIA, "https://api.coingecko.com/api/v3/ping"))
    }
    @Test fun tokenSoParaOGitHub() {
        assertNotNull(chk(Conn.ATUALIZACAO, "https://objects.githubusercontent.com/x", token = true))
        assertNotNull(chk(Conn.CLIMA, "https://api.open-meteo.com/v1/forecast", token = true))
    }
    @Test fun dadoSensivelNaoSai() {
        assertNotNull(chk(Conn.WIKIPEDIA, "https://pt.wikipedia.org/api/rest_v1/page/summary/ghp_abcdefghijklmnop"))
        assertNotNull(chk(Conn.CLIMA, "https://geocoding-api.open-meteo.com/v1/search?name=192.168.0.41"))
        assertNotNull(chk(Conn.WIKIPEDIA, "https://pt.wikipedia.org/api/rest_v1/page/summary/fulano%40gmail.com"))
        assertNotNull(chk(Conn.WIKIPEDIA, "https://pt.wikipedia.org/api/rest_v1/page/summary/11987654321"))
        assertNotNull(chk(Conn.GITHUB, "https://api.github.com/search?q=senha=123"))
    }
    @Test fun offlineEDesligado() {
        assertNotNull(chk(Conn.CLIMA, "https://api.open-meteo.com/v1/forecast", offline = true))
        assertNotNull(chk(Conn.CLIMA, "https://api.open-meteo.com/v1/forecast", on = false))
    }
    @Test fun driveSoAPastaDoHelioEDesligadoDeFabrica() {
        // conector novo nasce desligado: só liga quando você conecta o backup
        org.junit.Assert.assertFalse(Conn.DRIVE.defaultOn)
        org.junit.Assert.assertFalse(Conn.GAVETAS.defaultOn)
        org.junit.Assert.assertFalse(Conn.GOOGLE.defaultOn)
        org.junit.Assert.assertFalse(Conn.OUVIDO.defaultOn)
        org.junit.Assert.assertFalse(Conn.CEREBRO.defaultOn)
        org.junit.Assert.assertTrue(Conn.values().filter { it != Conn.DRIVE && it != Conn.GAVETAS && it != Conn.GOOGLE && it != Conn.OUVIDO && it != Conn.PESQUISA && it != Conn.CEREBRO && it != Conn.APK && it != Conn.MERCADO && it != Conn.SOLANA && it != Conn.JUPITER && it != Conn.ONCHAIN && it != Conn.ETHEREUM && it != Conn.BITCOIN && it != Conn.SITES && it != Conn.SUPERFICIE && it != Conn.MACRO && it != Conn.AWS && it != Conn.EMPRESAS && it != Conn.BTC && it != Conn.IP_PUBLICO }.all { it.defaultOn })
        // cérebro do Hélio: só o Hugging Face (página e servidores de arquivo), sem token
        assertNull(chk(Conn.CEREBRO, "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/9be6e8b90982095dc05c2bd162e4b954ee4dbac7/embeddinggemma-2-text-270m.litertlm", on = true))
        assertNull(chk(Conn.CEREBRO, "https://cas-bridge.xethub.hf.co/xet-bridge-us/abc/def?X-Amz-Signature=9f2c1a7b3e8d4f6a0b5c9e2d7f1a3b8c6e0d4f9a2b7c5e1d8f3a6b0c4e9d2f7a&X-Amz-Credential=AKIA" + "1234567890123456", on = true))
        assertNotNull(chk(Conn.CEREBRO, "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/9be6e8b90982095dc05c2bd162e4b954ee4dbac7/embeddinggemma-2-text-270m.litertlm", on = false))
        assertNotNull(chk(Conn.CEREBRO, "https://huggingface.co.evil.com/model.litertlm", on = true))
        assertNotNull(chk(Conn.CEREBRO, "https://evilhf.co/model.litertlm", on = true))
        // ouvido do Hélio: só o site do pacote, sem token
        assertNull(chk(Conn.OUVIDO, "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip", on = true))
        assertNotNull(chk(Conn.OUVIDO, "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip", on = false))
        assertNotNull(chk(Conn.OUVIDO, "https://evil.example.com/vosk-model-small-pt-0.3.zip", on = true))
        assertNull(chk(Conn.GOOGLE, "https://www.googleapis.com/oauth2/v3/userinfo", token = true))
        assertNotNull(chk(Conn.GOOGLE, "https://www.googleapis.com/oauth2/v3/userinfo", token = true, offline = true))
        assertNotNull(chk(Conn.GOOGLE, "https://accounts.evil.com/oauth2/v3/userinfo", token = true))
        assertNotNull(chk(Conn.DRIVE, "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder", token = true, on = false))
        assertNull(chk(Conn.DRIVE, "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&orderBy=createdTime%20desc&fields=files%28id%2Cname%2CcreatedTime%2Csize%29", token = true))
        assertNull(chk(Conn.DRIVE, "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart", token = true))
        assertNull(chk(Conn.DRIVE, "https://www.googleapis.com/drive/v3/files/1AbC0123456789012345xyz?alt=media", token = true))
        // o token do Google não vai para outro site, e o do GitHub não vai para o Google
        assertNotNull(chk(Conn.DRIVE, "https://googleapis.com.evil.com/drive/v3/files", token = true))
        // backup das Gavetas: só o Drive, com o envio em partes (o endereço da sessão vem do Google)
        assertNull(chk(Conn.GAVETAS, "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&upload_id=ADPycdu5551234567890Xyz_-", token = true))
        assertNotNull(chk(Conn.GAVETAS, "https://www.googleapis.com/upload/drive/v3/files", token = true, on = false))
        assertNotNull(chk(Conn.GAVETAS, "https://storage.googleapis.com/x", token = true))
        assertNotNull(chk(Conn.DRIVE, "https://api.github.com/user", token = true))
        assertNotNull(chk(Conn.GITHUB, "https://www.googleapis.com/drive/v3/files", token = true))
        assertNotNull(chk(Conn.DRIVE, "http://www.googleapis.com/drive/v3/files", token = true))
        // modo offline (e a trava de pânico, que liga o modo offline) corta o backup
        assertNotNull(chk(Conn.DRIVE, "https://www.googleapis.com/drive/v3/files", token = true, offline = true))
    }

    @Test fun pesquisaProfundaNasceDesligadaESoAbreSitePublico() {
        org.junit.Assert.assertFalse(Conn.PESQUISA.defaultOn)
        assertNotNull(chk(Conn.PESQUISA, "https://pt.wikipedia.org/wiki/Energia_solar", on = false))
        // busca e páginas de resultado
        assertNull(chk(Conn.PESQUISA, "https://html.duckduckgo.com/html/?q=energia+solar"))
        assertNull(chk(Conn.PESQUISA, "https://www.exemplo.com.br/noticia/2026/11/22/energia-solar-12345678901.html"))
        assertNull(chk(Conn.PESQUISA, "https://medium.com/@autor/texto-sobre-energia"))
        // nunca a sua rede, endereço numérico, http, arquivo, porta estranha
        listOf("http://exemplo.com/", "https://192.168.0.1/", "https://10.0.0.5/admin", "https://localhost/", "https://roteador.local/", "https://site.com:8080/", "https://site.com/app.apk", "https://u:p@site.com/")
            .forEach { assertNotNull(it, chk(Conn.PESQUISA, it)) }
        // o tema que VOCÊ digita não sai com e-mail, telefone, token ou endereço da rede
        assertNotNull(chk(Conn.PESQUISA, "https://html.duckduckgo.com/html/?q=fulano%40gmail.com"))
        assertNotNull(chk(Conn.PESQUISA, "https://html.duckduckgo.com/html/?q=dono+do+11987654321"))
        assertNotNull(chk(Conn.PESQUISA, "https://pt.wikipedia.org/w/api.php?srsearch=ghp_" + "abcdefghijklmnopqrstuvwxyz0123"))
        assertNotNull(chk(Conn.PESQUISA, "https://www.exemplo.com.br/ver?ip=192.168.0.10"))
        // token nunca vai junto
        assertNotNull(chk(Conn.PESQUISA, "https://pt.wikipedia.org/wiki/X", token = true))
        // os outros conectores continuam presos às suas listas
        assertNotNull(chk(Conn.WIKIPEDIA, "https://www.exemplo.com.br/"))
    }

    @Test fun baixarApkNasceDesligadoESoDeSitePublico() {
        org.junit.Assert.assertFalse(Conn.APK.defaultOn)
        assertNotNull(chk(Conn.APK, "https://github.com/x/y/releases/download/v1/app.apk", on = false))
        assertNull(chk(Conn.APK, "https://github.com/x/y/releases/download/v1/app.apk"))
        assertNull(chk(Conn.APK, "https://objects.githubusercontent.com/github-production-release-asset/123456789012/abc?X-Amz-Signature=0123456789abcdef"))
        listOf("http://site.com/app.apk", "https://192.168.0.1/app.apk", "https://localhost/a.apk", "https://nas.local/a.apk", "https://site.com:8443/a.apk", "https://u:p@site.com/a.apk")
            .forEach { assertNotNull(it, chk(Conn.APK, it)) }
        assertNotNull(chk(Conn.APK, "https://site.com/app.apk", token = true))
        // a pesquisa profunda continua sem baixar arquivo
        assertNotNull(chk(Conn.PESQUISA, "https://site.com/app.apk"))
    }

    @Test fun redeEthereumNasceDesligadaESoFalaComOsDoisServidores() {
        org.junit.Assert.assertFalse(Conn.ETHEREUM.defaultOn)
        for (n in com.coffeelabs.monitor.data.EvmNet.values()) {
            assertNull(chk(Conn.ETHEREUM, n.rpc, on = true))
            assertNotNull(chk(Conn.ETHEREUM, n.rpc, on = false))
            assertNotNull(chk(Conn.ETHEREUM, n.rpc, on = true, offline = true))
            assertNotNull(chk(Conn.ETHEREUM, n.rpc, token = true, on = true))
            assertNotNull(chk(Conn.ETHEREUM, n.rpc.replace("https://", "http://"), on = true))
            assertNotNull(chk(Conn.SOLANA, n.rpc, on = true))
            // o pedido de saldo (endereço em hexadecimal) não é confundido com segredo
            assertNull(NetGate.leak(Conn.ETHEREUM, "https://x/" + java.net.URLEncoder.encode(com.coffeelabs.monitor.data.EvmLogic.usdcBody(n, "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"), "UTF-8"))?.takeIf { it != "um número de telefone" })
        }
        // extrato (1.12.2): Blockscout das duas redes, com o "ver mais" cheio de números longos
        for (n in com.coffeelabs.monitor.data.EvmNet.values()) for (a in com.coffeelabs.monitor.data.EvmAsset.values())
            assertNull(chk(Conn.ETHEREUM, com.coffeelabs.monitor.data.EvmHistory.url(n, a, "0x9858EfFD232B4033E47d90003D41EC34EcaEda94", "block_number=22566361&fee=19206937428&index=103"), on = true))
        assertNotNull(chk(Conn.SOLANA, com.coffeelabs.monitor.data.EvmHistory.url(com.coffeelabs.monitor.data.EvmNet.BASE, com.coffeelabs.monitor.data.EvmAsset.ETH, "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"), on = true))
        assertNotNull(chk(Conn.ETHEREUM, "https://blockscout.com.evil.com/api/v2", on = true))
        assertNotNull(chk(Conn.ETHEREUM, "https://ethereum-rpc.publicnode.com.evil.com", on = true))
        assertNotNull(chk(Conn.ETHEREUM, "https://api.mainnet-beta.solana.com", on = true))
    }

    @Test fun redeBitcoinNasceDesligadaESoFalaComOMempool() {
        org.junit.Assert.assertFalse(Conn.BITCOIN.defaultOn)
        val url = com.coffeelabs.monitor.data.BtcChain.balanceUrl("bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu")
        assertNull(chk(Conn.BITCOIN, url, on = true))
        assertNotNull(chk(Conn.BITCOIN, url, on = false))
        assertNotNull(chk(Conn.BITCOIN, url, on = true, offline = true))
        assertNotNull(chk(Conn.BITCOIN, url, token = true, on = true))
        assertNotNull(chk(Conn.BITCOIN, url.replace("https://", "http://"), on = true))
        // endereço bc1q… com muitos dígitos não é confundido com telefone
        assertNull(NetGate.leak(Conn.BITCOIN, "https://mempool.space/api/address/bc1q0123456789023456789023456789023456789"))
        assertNotNull(chk(Conn.BITCOIN, "https://mempool.space.evil.com/api/address/x", on = true))
        assertNotNull(chk(Conn.BITCOIN, "https://ethereum-rpc.publicnode.com", on = true))
        assertNotNull(chk(Conn.ETHEREUM, url, on = true))
        // o chat BTC (API sua, com token) e a rede Bitcoin (pública, sem token) são conectores separados
        assertNotNull(chk(Conn.BTC, url, on = true))
    }

    @Test fun precoOnchainDosBotsNasceDesligadoESoFalaComOPool() {
        org.junit.Assert.assertFalse(Conn.ONCHAIN.defaultOn)
        val url = com.coffeelabs.monitor.data.OnchainMarket.url(com.coffeelabs.monitor.data.OnchainMarket.POOLS[0])
        assertNull(chk(Conn.ONCHAIN, url, on = true))
        assertNull(chk(Conn.ONCHAIN, com.coffeelabs.monitor.data.OnchainMarket.url(com.coffeelabs.monitor.data.OnchainMarket.POOLS[1], 450), on = true))
        assertNotNull(chk(Conn.ONCHAIN, url, on = false))
        assertNotNull(chk(Conn.ONCHAIN, url, on = true, offline = true))
        assertNotNull(chk(Conn.ONCHAIN, url, token = true, on = true))
        assertNotNull(chk(Conn.ONCHAIN, url.replace("api.geckoterminal.com", "api.geckoterminal.com.evil.com"), on = true))
        assertNotNull(chk(Conn.ONCHAIN, url.replace("https://", "http://"), on = true))
        // os outros conectores da Wallet não alcançam esse site, nem ele alcança os deles
        assertNotNull(chk(Conn.MERCADO, url, on = true))
        assertNotNull(chk(Conn.ONCHAIN, "https://api.jup.ag/swap/v2/order", on = true))
    }

    @Test fun walletSoLeEDesligadaDeFabrica() {
        // os dois conectores da Wallet (1.1.0) nascem desligados
        org.junit.Assert.assertFalse(Conn.MERCADO.defaultOn)
        org.junit.Assert.assertFalse(Conn.SOLANA.defaultOn)
        // velas públicas: início e fim são horas UNIX (10 dígitos), não telefone
        val url = com.coffeelabs.monitor.data.WalletLogic.candlesUrl(com.coffeelabs.monitor.data.WalletPeriod.H4, 1_764_250_000L)
        assertNull(chk(Conn.MERCADO, url, on = true))
        assertNotNull(chk(Conn.MERCADO, url, on = false))
        assertNotNull(chk(Conn.MERCADO, "https://api.coinbase.com.evil.com/candles", on = true))
        assertNotNull(chk(Conn.MERCADO, url.replace("https://", "http://"), on = true))
        // token nunca vai para a Coinbase nem para a rede Solana
        assertNotNull(chk(Conn.MERCADO, url, token = true, on = true))
        assertNull(chk(Conn.SOLANA, com.coffeelabs.monitor.data.WalletLogic.RPC_URL, on = true))
        assertNotNull(chk(Conn.SOLANA, "https://rpc.evil.com", on = true))
        assertNotNull(chk(Conn.SOLANA, com.coffeelabs.monitor.data.WalletLogic.RPC_URL, on = true, offline = true))
    }

    @Test fun jupiterDoBotSoNaListaEDesligadaDeFabrica() {
        // 1.4.0: a cotação da troca nasce desligada e só vai para api.jup.ag
        org.junit.Assert.assertFalse(Conn.JUPITER.defaultOn)
        // 10 SOL em lamports tem 11 dígitos: não é telefone
        val url = com.coffeelabs.monitor.data.JupiterSwap.orderUrl(10_000_000_000L, "9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj", 50)
        assertNull(chk(Conn.JUPITER, url, on = true))
        assertNotNull(chk(Conn.JUPITER, url, on = false))
        assertNotNull(chk(Conn.JUPITER, url, on = true, offline = true))
        assertNotNull(chk(Conn.JUPITER, url, token = true, on = true))
        assertNotNull(chk(Conn.JUPITER, url.replace("api.jup.ag", "api.jup.ag.evil.com"), on = true))
        assertNotNull(chk(Conn.JUPITER, "https://ultra-api.jup.ag/order", on = true))
        // o preço do bot (velas de 1 minuto) sai pelo Mercado
        assertNull(chk(Conn.MERCADO, com.coffeelabs.monitor.data.WalletBot.priceUrl(1_764_250_000L), on = true))
    }

    @Test fun erroDeInternetEmPortugues() {
        // 1.50.0: o "Unable to resolve host…" do print vira uma frase em português
        val dns = NetGate.explain(java.net.UnknownHostException("Unable to resolve host \"api.github.com\": No address associated with hostname"))
        org.junit.Assert.assertFalse("Unable" in dns || "hostname" in dns)
        org.junit.Assert.assertTrue("internet" in dns)
        org.junit.Assert.assertTrue("demorou" in NetGate.explain(java.net.SocketTimeoutException("timeout")))
        org.junit.Assert.assertTrue("conectar" in NetGate.explain(java.net.ConnectException("failed to connect")))
        org.junit.Assert.assertTrue("segura" in NetGate.explain(javax.net.ssl.SSLHandshakeException("x")))
        // o portão e os erros já em português continuam como estão
        org.junit.Assert.assertEquals("Internet do Hélio: x.", NetGate.explain(NetGate.Blocked("Internet do Hélio: x.")))
        org.junit.Assert.assertEquals("o token do GitHub expirou", NetGate.explain(IllegalStateException("o token do GitHub expirou")))
        org.junit.Assert.assertEquals("erro desconhecido", NetGate.explain(RuntimeException()))
    }
}
