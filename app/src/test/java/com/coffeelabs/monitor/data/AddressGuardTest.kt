package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class AddressGuardTest {
    // endereços com cara de Solana (base58, 44 letras)
    private val real = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
    private val fake44 = "7xKXa9QpLmNo3RsTuVwXyZ2bCdEfGhJkMnPqRstgAsU" // 4 no começo + 4 no fim (o golpe clássico)
    private val fake33 = "7xKa9QpLmNo3RsTuVwXyZ2bCdEfGhJkMnPqRsTuvAsU" // 3 + 3
    private val fake22 = "7xa9QpLmNo3RsTuVwXyZ2bCdEfGhJkMnPqRsTuvwxsU" // 2 + 2 (pode ser acaso): não barra
    private val other = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
    private val evmReal = "0xAb5801a7D398351b8bE11C439e05C5B3259aeC9B"
    private val evmFake = "0xab58ffffffffffffffffffffffffffffff9aec9b" // mesmo começo e fim, minúsculas

    @Test fun pegaOEnderecoParecido() {
        assertEquals(real, AddressGuard.lookAlike(fake44, listOf(other, real)))
        assertEquals(real, AddressGuard.lookAlike(fake33, listOf(real)))
        assertNull(AddressGuard.lookAlike(fake22, listOf(real)))
        assertNull(AddressGuard.lookAlike(real, listOf(real))) // o próprio
        assertNull(AddressGuard.lookAlike(other, listOf(real)))
        // Solana: maiúscula conta (é outra letra)
        assertNull(AddressGuard.lookAlike("7XKXa9QpLmNo3RsTuVwXyZ2bCdEfGhJkMnPqRstgASU", listOf(real)))
        // EVM: maiúscula não conta; e nunca compara rede com rede diferente
        assertEquals(evmReal, AddressGuard.lookAlike(evmFake, listOf(evmReal, real)))
        assertNull(AddressGuard.lookAlike(evmReal.lowercase(), listOf(evmReal)))
        assertNull(AddressGuard.lookAlike(real, listOf(evmReal)))
        assertEquals(4 to 4, AddressGuard.match(fake44, real))
    }

    @Test fun parecidoSoNumaPontaViraAviso() {
        val start = "7xKXzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"
        assertEquals(real, AddressGuard.partlyLike(start, listOf(real)))
        assertNull(AddressGuard.lookAlike(start, listOf(real)))
        assertNull(AddressGuard.partlyLike(other, listOf(real)))
    }

    @Test fun marcaAsLinhasDoExtrato() {
        val known = listOf(real)
        // poeira do golpista imitando um conhecido
        assertEquals(MoveFlag.POISON, AddressGuard.flag(FlowDir.IN, fake44, dust = true, zero = false, known, emptyList()))
        // "envio" de zero para o endereço falso
        assertEquals(MoveFlag.POISON, AddressGuard.flag(FlowDir.OUT, other, dust = true, zero = true, known, emptyList()))
        // poeira de desconhecido: esconde
        assertEquals(MoveFlag.DUST, AddressGuard.flag(FlowDir.IN, other, dust = true, zero = false, known, emptyList()))
        // valor de verdade de desconhecido: normal
        assertNull(AddressGuard.flag(FlowDir.IN, other, dust = false, zero = false, known, emptyList()))
        // poeira de quem você conhece: normal
        assertNull(AddressGuard.flag(FlowDir.IN, real, dust = true, zero = false, known, emptyList()))
        // já marcado como golpe antes: continua marcado mesmo com valor
        assertEquals(MoveFlag.POISON, AddressGuard.flag(FlowDir.IN, other, dust = false, zero = false, known, listOf(other)))
        assertNull(AddressGuard.flag(FlowDir.IN, null, dust = true, zero = false, known, emptyList()))
    }

    @Test fun soViraConhecidoQuemMoveuValorDeVerdade() {
        val lines = listOf(
            Triple<String?, Boolean, MoveFlag?>(other, false, null),
            Triple<String?, Boolean, MoveFlag?>(fake44, true, MoveFlag.POISON),
            Triple<String?, Boolean, MoveFlag?>("Dust1111111111111111111111111111111111111111", true, MoveFlag.DUST),
            Triple<String?, Boolean, MoveFlag?>(other, false, null),
            Triple<String?, Boolean, MoveFlag?>(null, false, null),
        )
        assertEquals(listOf(other), AddressGuard.peers(lines))
    }

    @Test fun poeiraPorMoeda() {
        assertTrue(AddressGuard.dustSol(SendAsset.SOL, 999_999)); assertFalse(AddressGuard.dustSol(SendAsset.SOL, 1_000_000))
        assertTrue(AddressGuard.dustSol(SendAsset.USDC, 9_999)); assertFalse(AddressGuard.dustSol(SendAsset.USDC, 10_000))
        assertTrue(AddressGuard.dustEvm(EvmAsset.ETH, BigInteger.ONE)); assertFalse(AddressGuard.dustEvm(EvmAsset.ETH, BigInteger.TEN.pow(15)))
        assertTrue(AddressGuard.dustEvm(EvmAsset.USDC, BigInteger.ZERO))
    }

    @Test fun barraNoEnvio() {
        // o plano do envio usa o escudo: o parecido é barrado antes de qualquer coisa
        val (plan, why) = WalletSend.plan(
            SendAsset.SOL, other, fake44, 10_000_000, 1_000_000_000, emptyList(), DestInfo(false, null, true), false, 5.0, listOf(real),
        )
        assertNull(plan); assertTrue(why!!.contains("golpe do endereço parecido"))
        val (plan2, why2) = WalletSend.plan(
            SendAsset.SOL, real, other, 10_000_000, 1_000_000_000, emptyList(), DestInfo(false, null, true), false, 5.0, emptyList(), poison = listOf(other),
        )
        assertNull(plan2); assertTrue(why2!!.contains("já apareceu no seu extrato como golpe"))
    }
}
