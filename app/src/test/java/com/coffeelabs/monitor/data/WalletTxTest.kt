package com.coffeelabs.monitor.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Vetores gerados com a biblioteca oficial da Solana em Python (solders 0.29): endereços das contas USDC,
 * mensagem e transação assinada byte a byte. Se o Hélio montar diferente, a rede recusaria o envio.
 */
class WalletTxTest {
    private val b64 = Base64.getDecoder()
    private val seed = ByteArray(32) { (it + 1).toByte() } // chave de teste fixa (0x01..0x20), sem dinheiro
    private val blockhash = WalletTx.key("4sGjMW1sUnHzSxGspuhpqLDx6wiyjNtZAMdL4VZHirAn")
    private val to = "Gvwz67eYCF4yjHWmvXWnHZQGvXGL4z1Z5kgVfwHhUeXZ"

    @Test fun contaUsdcIgualAOficial() {
        // o primeiro cai no bump 254: testa o "fora da curva"
        assertEquals("5N3f1tj9v1vc5TUZ8S7mCAnVmjVKrfnzXWhxLaxyZAgt", WalletKeys.base58(WalletTx.ata(WalletTx.key("HAgk14JpMQLgt6rVgv7cBQFJWFto5Dqxi472uT3DKpqk"))))
        assertEquals("DVzExN61F5LA4AQ8GPucUqWs3y5MMKDuagtDvAMCHpgP", WalletKeys.base58(WalletTx.ata(WalletTx.key("3Cy3YNTFywCmxoxt8n7UH6hg6dLo5uACowX3CFceaSnx"))))
        assertEquals("EFrCLnhk89GWjd63TpgRoXWvpKX6YedBxXfknUK6EqAf", WalletKeys.base58(WalletTx.ata(WalletTx.key(to))))
        // chave pública de carteira está na curva; endereço derivado não
        assertTrue(WalletTx.onCurve(WalletTx.key(to)))
        assertFalse(WalletTx.onCurve(WalletTx.key("EFrCLnhk89GWjd63TpgRoXWvpKX6YedBxXfknUK6EqAf")))
    }

    @Test fun envioDeSolByteABytes() {
        val payer = WalletKeys.publicKey(seed)
        assertEquals("9C6hybhQ6Aycep9jaUnP6uL9ZYvDjUp1aSkFWPUFJtpj", WalletKeys.base58(payer))
        val msg = WalletTx.message(payer, listOf(WalletTx.transferSol(payer, WalletTx.key(to), 30_000_000)), blockhash)
        assertArrayEquals(b64.decode("AQABA3m1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZk7LFB+IuU04zX/jYbJnmkbfBreEzFOgg0kfgLSfUqMlgAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADlz4zDCm4MfP8sOSTdO2NA4j0EKI+Tr8jMoUFA2770DAQICAAEMAgAAAIDDyQEAAAAA"), msg)
        val (tx, sig) = WalletTx.signed(msg, seed)
        assertArrayEquals(b64.decode("Ab3dS6E1cAjvcb1FehH40+vYCTq4j6T17xfq0+hp2Ew+kSKoyF3BqJ2Y1eBfmd5lVj1AKneIld6a2yAIJiAPfwkBAAEDebVWLo/mVPlAeLES6KmLp5AfhTrmlb7X4OORC60ElmTssUH4i5TTjNf+NhsmeaRt8Gt4TMU6CDSR+AtJ9SoyWAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAOXPjMMKbgx8/yw5JN07Y0DiPQQoj5OvyMyhQUDbvvQMBAgIAAQwCAAAAgMPJAQAAAAA="), tx)
        assertEquals("4oAjoKTeNavxRLdQGvDFUw8WRiFUkrkyU2nQiJrotTZ3fmxD1JeoEVyHgdVcHQAmuMQsaPqnTzLx1FQobhRx15mJ", sig)
    }

    @Test fun envioDeUsdcComContaNovaNoDestino() {
        val payer = WalletKeys.publicKey(seed)
        val mint = WalletTx.key(WalletLogic.USDC_MINT)
        val dest = WalletTx.key(to)
        val src = WalletTx.ata(payer)
        assertEquals("FjCjyojZLVYVQ2dEdDKQx76msks96TdH9xqvc8BQ9UUx", WalletKeys.base58(src))
        val dstAta = WalletTx.ata(dest)
        val msg = WalletTx.message(
            payer,
            listOf(
                WalletTx.createAtaIdempotent(payer, dstAta, dest, mint),
                WalletTx.transferChecked(src, mint, dstAta, payer, 2_500_000, WalletTx.USDC_DECIMALS),
            ),
            blockhash,
        )
        assertArrayEquals(b64.decode("AQAFCHm1Vi6P5lT5QHixEuipi6eQH4U65pW+1+DjkQutBJZkxPWv22A7YA6OYWiNh9fcGg5zf54SBI5UoBhY63MXK8ja00lcjxcJ4BjhwUamMLX4DpWt5anSBkya9lniH/FrUQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABt324ddloZPZy+FGzut5rBy0he1fWzeROoz1hX7/AKmMlyWPTiSJ8bs9ECkUjg2DC1oTmdr/EIQEjnvY2+n4Wcb6evO+2606PWXzaqvJdDGxu+TC0vbg5HymAgNFL11h7LFB+IuU04zX/jYbJnmkbfBreEzFOgg0kfgLSfUqMlg5c+MwwpuDHz/LDkk3TtjQOI9BCiPk6/IzKFBQNu+9AwIFBgABBwYDBAEBBAQCBgEACgygJSYAAAAAAAY="), msg)
    }

    @Test fun tamanhoCompacto() {
        assertArrayEquals(byteArrayOf(0), WalletTx.compact(0))
        assertArrayEquals(byteArrayOf(0x7f), WalletTx.compact(127))
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x01), WalletTx.compact(128))
        assertArrayEquals(byteArrayOf(0xff.toByte(), 0xff.toByte(), 0x03), WalletTx.compact(0xffff))
    }
}
