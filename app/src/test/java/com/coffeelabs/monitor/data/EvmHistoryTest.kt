package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger

class EvmHistoryTest {

    private val me = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"
    private val other = "0x6Fac4D18c912343BF86fa7049364Dd4E424Ab9C0"
    private val h1 = "0x" + "a".repeat(64)
    private val h2 = "0x" + "b".repeat(64)
    private val h3 = "0x" + "c".repeat(64)
    private val h4 = "0x" + "d".repeat(64)

    private fun tx(hash: String, from: String, to: String?, value: String, status: String = "ok", fee: String = "21000000000000") =
        """{"hash":"$hash","timestamp":"2026-11-20T12:30:00.000000Z","from":{"hash":"$from"},"to":${to?.let { "{\"hash\":\"$it\"}" } ?: "null"},"value":"$value","status":"$status","result":"${if (status == "ok") "success" else "Reverted"}","fee":{"type":"actual","value":"$fee"}}"""

    private fun tt(hash: String, from: String, to: String, value: String, token: String, decimals: String = "6", oldShape: Boolean = false) =
        if (oldShape) """{"tx_hash":"$hash","timestamp":"2026-11-21T08:00:00Z","from":{"hash":"$from"},"to":{"hash":"$to"},"total":{"decimals":"$decimals","value":"$value"},"token":{"address":"$token","symbol":"USDC"},"type":"token_transfer"}"""
        else """{"transaction_hash":"$hash","timestamp":"2026-11-21T08:00:00Z","from":{"hash":"$from"},"to":{"hash":"$to"},"total":{"decimals":"$decimals","value":"$value"},"token":{"address_hash":"$token","symbol":"USDC","type":"ERC-20"},"type":"token_transfer"}"""

    @Test fun enderecoDoPedidoLevaSoOSeuEnderecoEOContratoOficial() {
        assertEquals("https://eth.blockscout.com/api/v2/addresses/$me/transactions", EvmHistory.url(EvmNet.ETHEREUM, EvmAsset.ETH, me))
        val u = EvmHistory.url(EvmNet.BASE, EvmAsset.USDC, me, "block_number=1&index=2")
        assertEquals("https://base.blockscout.com/api/v2/addresses/$me/token-transfers?type=ERC-20&token=${EvmNet.BASE.usdc}&block_number=1&index=2", u)
        try { EvmHistory.url(EvmNet.BASE, EvmAsset.ETH, "0x123"); fail() } catch (e: IllegalArgumentException) { }
        assertEquals("https://basescan.org/tx/$h1", EvmHistory.txLink(EvmNet.BASE, h1))
    }

    @Test fun extratoDeEth() {
        val json = """{"items":[
            ${tx(h1, other, me, "1500000000000000000")},
            ${tx(h2, me, other, "250000000000000000")},
            ${tx(h3, me, EvmNet.ETHEREUM.usdc, "0")},
            ${tx(h4, me, other, "100", status = "error")},
            ${tx("0x" + "e".repeat(64), other, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "999")},
            {"hash":"nao-e-hash","from":{"hash":"$me"},"to":{"hash":"$other"},"value":"1"}
          ],"next_page_params":{"block_number":22566361,"fee":"19206937428000","hash":"$h4","index":103,"inserted_at":"2025-05-26T10:00:00.000000Z","value":"0","items_count":50}}"""
        val (list, more) = EvmHistory.parse(EvmNet.ETHEREUM, EvmAsset.ETH, me, json)
        assertEquals(4, list.size)
        val inn = list[0]
        assertEquals(FlowDir.IN, inn.dir); assertEquals(BigInteger("1500000000000000000"), inn.units); assertEquals(BigInteger.ZERO, inn.feeWei)
        assertEquals("Recebido de 0x6Fac…b9C0", EvmHistory.title(inn)); assertEquals("1,5 ETH", EvmHistory.amount(inn))
        assertEquals(1_795_177_800_000L, inn.at)
        val out = list[1]
        assertEquals(FlowDir.OUT, out.dir); assertEquals(BigInteger("21000000000000"), out.feeWei); assertFalse(out.feeOnly)
        // envio de USDC: no extrato do ETH aparece só a taxa
        assertTrue(list[2].feeOnly); assertEquals(BigInteger("21000000000000"), list[2].units); assertTrue(EvmHistory.title(list[2]).startsWith("Taxa da rede"))
        assertTrue(list[3].failed); assertEquals("Transação que falhou (só a taxa)", EvmHistory.title(list[3]))
        val (i, o) = EvmHistory.totals(list)
        assertEquals(BigInteger("1500000000000000000"), i)
        assertEquals(BigInteger("250000000000000000") + BigInteger("21000000000000") * BigInteger.valueOf(3), o)
        assertTrue(more!!.contains("block_number=22566361") && more.contains("inserted_at=2025-05-26T10%3A00%3A00.000000Z") && more.contains("items_count=50"))
    }

    @Test fun extratoDeUsdcSoContaOContratoOficial() {
        val fake = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"
        val json = """{"items":[
            ${tt(h1, other, me, "25000000", EvmNet.BASE.usdc)},
            ${tt(h2, me, other, "10500000", EvmNet.BASE.usdc.lowercase(), oldShape = true)},
            ${tt(h3, other, me, "999000000", fake)},
            ${tt(h4, other, me, "5000000", EvmNet.ETHEREUM.usdc)},
            ${tt("0x" + "f".repeat(64), other, me, "1", EvmNet.BASE.usdc, decimals = "18")}
          ],"next_page_params":null}"""
        val (list, more) = EvmHistory.parse(EvmNet.BASE, EvmAsset.USDC, me, json)
        assertNull(more)
        // o falso (outro contrato), o USDC de outra rede e o de casas erradas ficam de fora
        assertEquals(2, list.size)
        assertEquals("25 USDC", EvmHistory.amount(list[0])); assertEquals(FlowDir.IN, list[0].dir)
        assertEquals("10,5 USDC", EvmHistory.amount(list[1])); assertEquals(FlowDir.OUT, list[1].dir)
        assertEquals("Enviado para 0x6Fac…b9C0", EvmHistory.title(list[1]))
    }

    @Test fun verMaisRecusaParametroEstranho() {
        assertNull(EvmHistory.nextPage(null))
        assertNull(EvmHistory.nextPage(org.json.JSONObject("""{"block_number":"1&x=evil"}""")))
        assertNull(EvmHistory.nextPage(org.json.JSONObject("""{"Block":1}""")))
        assertNull(EvmHistory.nextPage(org.json.JSONObject("""{"url":"https://evil.com/x"}""")))
        assertEquals("block_number=5&index=0", EvmHistory.nextPage(org.json.JSONObject("""{"block_number":5,"index":0,"nada":null}""")))
    }

    @Test fun respostaRuimDaErro() {
        try { EvmHistory.parse(EvmNet.BASE, EvmAsset.ETH, me, "<html>"); fail() } catch (e: IllegalStateException) { }
        try { EvmHistory.parse(EvmNet.BASE, EvmAsset.ETH, me, "{}"); fail() } catch (e: IllegalStateException) { }
        assertTrue(EvmHistory.parse(EvmNet.BASE, EvmAsset.ETH, me, """{"items":[],"next_page_params":null}""").first.isEmpty())
    }
}

class EvmHistoryRpcTest {

    private val me = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"
    private val other = "0x6Fac4D18c912343BF86fa7049364Dd4E424Ab9C0"
    private val pad = { a: String -> "0x" + "0".repeat(24) + a.substring(2).lowercase() }
    private val h1 = "0x" + "a".repeat(64)
    private val h2 = "0x" + "b".repeat(64)

    private fun log(hash: String, from: String, to: String, value: String, contract: String = EvmNet.BASE.usdc, block: String = "0x1000", removed: Boolean = false, ts: String? = null) =
        """{"address":"${contract.lowercase()}","topics":["${EvmHistory.TRANSFER_TOPIC}","${pad(from)}","${pad(to)}"],"data":"$value","blockNumber":"$block","transactionHash":"$hash","removed":$removed${ts?.let { ",\"blockTimestamp\":\"$it\"" } ?: ""}}"""

    @Test fun explorador403OuPaginaDeDesafioViraPlanoB() {
        assertTrue(EvmHistory.blocked("o serviço respondeu 403"))
        assertTrue(EvmHistory.blocked("o serviço respondeu 429"))
        assertTrue(EvmHistory.blocked(null, "<!DOCTYPE html><title>Just a moment...</title>"))
        assertFalse(EvmHistory.blocked("o serviço respondeu 500"))
        assertFalse(EvmHistory.blocked(null, """{"items":[]}"""))
        assertTrue(EvmHistory.ExplorerBlocked(EvmNet.BASE).message!!.contains("Base"))
    }

    @Test fun pedidoDeRegistrosLevaSoOContratoOficialEOSeuEndereco() {
        val inn = EvmHistory.logsBody(EvmNet.BASE, me, true, 100, 200)
        assertTrue(inn, inn.contains("\"eth_getLogs\"") && inn.contains(EvmNet.BASE.usdc) && inn.contains("\"0x64\"") && inn.contains("\"0xc8\""))
        assertTrue(inn.contains("""["${EvmHistory.TRANSFER_TOPIC}",null,"${pad(me)}"]"""))
        val out = EvmHistory.logsBody(EvmNet.ETHEREUM, me, false, 0, 5)
        assertTrue(out.contains("""["${EvmHistory.TRANSFER_TOPIC}","${pad(me)}"]""") && out.contains(EvmNet.ETHEREUM.usdc))
        try { EvmHistory.logsBody(EvmNet.BASE, me, true, 300, 200); fail() } catch (e: IllegalArgumentException) { }
    }

    @Test fun leRegistrosEConfereTudo() {
        val latest = 0x2000L to 1_795_000_000L
        val json = """{"jsonrpc":"2.0","id":8,"result":[
            ${log(h1, other, me, "0x" + "0".repeat(56) + "017d7840")},
            ${log(h2, me, other, "0x989680", ts = "0x6a000000")},
            ${log("0x" + "c".repeat(64), other, me, "0x5f5e100", contract = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed")},
            ${log("0x" + "d".repeat(64), other, me, "0x5f5e100", removed = true)},
            ${log("0x" + "e".repeat(64), other, "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed", "0x5f5e100")}
          ]}"""
        val list = EvmHistory.parseLogs(EvmNet.BASE, me, json, latest)
        assertEquals(2, list.size)
        assertEquals(FlowDir.IN, list[0].dir); assertEquals("25 USDC", EvmHistory.amount(list[0])); assertEquals(other, list[0].counterpart)
        // hora pelo número do bloco: (0x2000 − 0x1000) blocos × 2 s antes do mais novo
        assertEquals((1_795_000_000L - 4096L * 2) * 1000, list[0].at)
        assertEquals(FlowDir.OUT, list[1].dir); assertEquals("10 USDC", EvmHistory.amount(list[1])); assertEquals(0x6a000000L * 1000, list[1].at)
        try { EvmHistory.parseLogs(EvmNet.BASE, me, """{"error":{"code":-32005,"message":"x"}}""", latest); fail() } catch (e: IllegalStateException) { }
    }

    @Test fun janelaGrandeDemaisEPaginas() {
        assertTrue(EvmHistory.tooWide("""{"error":{"code":-32005,"message":"block range too large, max 10000"}}"""))
        assertTrue(EvmHistory.tooWide("""{"error":{"code":-32602,"message":"query exceeds max results"}}"""))
        assertFalse(EvmHistory.tooWide("""{"result":[]}"""))
        val p = EvmHistory.rpcPage(12345, 5000)
        assertTrue(EvmHistory.isRpcPage(p)); assertFalse(EvmHistory.isRpcPage("block_number=1"))
        assertEquals(12345L to 5000L, EvmHistory.parseRpcPage(p))
        assertEquals(1L to EvmHistory.SPAN_START, EvmHistory.parseRpcPage("rpc:1:99999999"))
        assertNull(EvmHistory.parseRpcPage("rpc:x:1"))
        assertEquals(0x1234L to 1_700_000_000L, EvmHistory.parseLatest("""{"result":{"number":"0x1234","timestamp":"0x6553f100"}}"""))
    }
}
