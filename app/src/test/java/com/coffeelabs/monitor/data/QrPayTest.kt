package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayTest {

    private val addr = "HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"
    private val usdc = WalletLogic.USDC_MINT

    private fun ok(s: String): QrPayment { val (q, why) = QrPay.parse(s); assertNull(why); return q!! }
    private fun bad(s: String) { val (q, why) = QrPay.parse(s); assertNull(q); assertNotNull(why) }

    @Test fun enderecoPuro() {
        val q = ok("  $addr\n")
        assertEquals(addr, q.to); assertNull(q.asset); assertNull(q.amount); assertNull(q.note)
    }

    @Test fun solanaPayComValorEMoeda() {
        val q = ok("solana:$addr?amount=1.50&label=Padaria%20do%20Z%C3%A9&message=Pedido+12")
        assertEquals(addr, q.to); assertEquals(SendAsset.SOL, q.asset); assertEquals("1,5", q.amount)
        assertEquals("Padaria do Zé · Pedido 12", q.note)
        val u = ok("SOLANA:$addr?spl-token=$usdc&amount=25")
        assertEquals(SendAsset.USDC, u.asset); assertEquals("25", u.amount)
        val bare = ok("solana:$addr")
        assertEquals(SendAsset.SOL, bare.asset); assertNull(bare.amount)
        // o valor preenchido passa na conferência do formulário
        assertNull(WalletSend.parseAmount(SendAsset.SOL, q.amount!!).second)
        assertTrue(QrPay.summary(q).contains("1,5 SOL") && QrPay.summary(q).contains("Confira"))
    }

    @Test fun recusaLinkParaAssinar() {
        bad("solana:https://loja.exemplo/pagar?id=1")
        bad("solana:https%3A%2F%2Floja.exemplo%2Fpagar")
        bad("solana://loja.exemplo/pagar")
        bad("https://solscan.io/account/$addr")
    }

    @Test fun recusaOutraRedeOutraMoedaEValorEstranho() {
        bad("ethereum:0x52908400098527886E0F7030069857D2E4169EE7")
        bad("0x52908400098527886E0F7030069857D2E4169EE7")
        bad("bitcoin:bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq")
        bad("00020126580014br.gov.bcb.pix")
        bad("solana:$addr?spl-token=So11111111111111111111111111111111111111112")
        bad("solana:nao-e-endereco?amount=1")
        bad("solana:$addr?amount=-1")
        bad("solana:$addr?amount=1e9")
        bad("solana:$addr?amount=0")
        bad("solana:$addr?amount=1,5")
        bad("solana:$addr?amount=0.0000000001")
        bad("solana:$addr?spl-token=$usdc&amount=0.0000001")
        // campo repetido para confundir
        bad("solana:$addr?amount=1&amount=1000")
        bad("solana:$addr?spl-token=$usdc&spl-token=$usdc")
        bad("")
        bad("olá, me paga aí")
        bad("solana:$addr?message=" + "a".repeat(700))
    }

    @Test fun recadoDoQrELimpoECortado() {
        val q = ok("solana:$addr?message=" + "linha1%0Alinha2%00" + "x".repeat(200))
        assertTrue(q.note!!.length <= QrPay.NOTE_LEN)
        assertTrue(q.note!!.none { it.isISOControl() })
        assertTrue(q.note!!.startsWith("linha1 linha2"))
    }

    private fun pix(amount: String?): String {
        fun f(id: String, v: String) = id + "%02d".format(v.length) + v
        val body = f("00", "01") + f("26", f("00", "br.gov.bcb.pix") + f("01", "loja@exemplo.com.br")) + f("52", "0000") + f("53", "986") +
            (amount?.let { f("54", it) } ?: "") + f("58", "BR") + f("59", "PADARIA DO ZE") + f("60", "SAO PAULO") + f("62", f("05", "***")) + "6304"
        return body + GlassesLogic.crc16(body)
    }

    @Test fun qualquerQrDizQualPagamentoE() {
        // Pix com valor: diz quanto, para quem, e que é no banco
        val p = QrPay.explain(pix("120.50"))
        assertTrue(p, p.contains("Pix") && p.contains("R$ 120,50") && p.contains("PADARIA DO ZE") && p.contains("SAO PAULO") && p.contains("banco"))
        assertTrue(QrPay.explain(pix(null)).contains("sem valor fixo"))
        // Pix adulterado (um caractere trocado): não manda pagar
        val broken = pix("120.50").replace("PADARIA", "PADARIO")
        assertTrue(QrPay.explain(broken).contains("não bate"))
        // o leitor do Enviar não preenche nada com Pix, mas explica
        val (q, why) = QrPay.parse(pix("10.00"))
        assertNull(q); assertTrue(why!!.contains("Pix de R$ 10,00"))

        // Ethereum: ETH com valor em wei, na Base
        val eth = QrPay.explain("ethereum:0x9858EfFD232B4033E47d90003D41EC34EcaEda94@8453?value=1.5e16")
        assertTrue(eth, eth.contains("Base") && eth.contains("0,015 ETH") && eth.contains("0x9858…da94") && eth.contains("ainda não envia"))
        // USDC oficial da Ethereum para um destino
        val usdcEth = QrPay.explain("ethereum:${EvmNet.ETHEREUM.usdc}@1/transfer?address=0x6Fac4D18c912343BF86fa7049364Dd4E424Ab9C0&uint256=25000000")
        assertTrue(usdcEth, usdcEth.contains("rede Ethereum") && usdcEth.contains("25 USDC") && usdcEth.contains("0x6Fac…b9C0"))
        // token desconhecido não é chamado de USDC
        val other = QrPay.explain("ethereum:0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed@1/transfer?address=0x6Fac4D18c912343BF86fa7049364Dd4E424Ab9C0&uint256=5")
        assertTrue(other, other.contains("não conhece") && !other.contains(" USDC,"))
        // endereço puro, sem rede: pede para confirmar a rede
        assertTrue(QrPay.explain("0x9858EfFD232B4033E47d90003D41EC34EcaEda94").contains("confirme"))
        // conferência do endereço quebrada, função estranha e rede desconhecida
        assertTrue(QrPay.explain("ethereum:0x9858effD232B4033E47d90003D41EC34EcaEda94").contains("não passa na conferência"))
        assertTrue(QrPay.explain("ethereum:${EvmNet.ETHEREUM.usdc}@1/approve?address=0x6Fac4D18c912343BF86fa7049364Dd4E424Ab9C0&uint256=1").contains("não é um pagamento simples"))
        assertTrue(QrPay.explain("ethereum:0x9858EfFD232B4033E47d90003D41EC34EcaEda94@56").contains("nº 56"))

        // Bitcoin
        val btc = QrPay.explain("bitcoin:bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq?amount=0.01")
        assertTrue(btc, btc.contains("Bitcoin") && btc.contains("0,01 BTC"))
        // o que não é pagamento
        assertTrue(QrPay.explain("https://exemplo.com/pagar").contains("não é um pagamento"))
        assertTrue(QrPay.explain("olá, me paga aí").contains("não é um pagamento"))
        assertTrue(QrPay.explain(" ").contains("vazio"))
    }
}
