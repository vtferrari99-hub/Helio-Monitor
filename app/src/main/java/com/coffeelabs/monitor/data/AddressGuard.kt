package com.coffeelabs.monitor.data

import java.math.BigInteger

/** O que o escudo achou numa linha do extrato. */
enum class MoveFlag {
    /** Endereço que imita um que você conhece: é o golpe do endereço parecido. Não copie. */
    POISON,
    /** Valor quase zero vindo de quem você não conhece: costuma ser a "isca" do golpe. Fica escondido. */
    DUST,
}

/**
 * Escudo contra o golpe do endereço parecido (1.14.0). Lógica pura, testada.
 *
 * O golpe: alguém gera um endereço com o começo e o fim iguais a um endereço que você usa e manda para você um valor
 * quase zero (ou um "envio" de zero) a partir dele. O endereço falso aparece no seu extrato, no Solscan ou no
 * Etherscan logo ao lado do verdadeiro, e quem copia do histórico manda o dinheiro para o golpista. Conferir só as
 * 4 primeiras e as 4 últimas letras não basta: é exatamente isso que o golpista imita.
 *
 * O escudo compara o endereço INTEIRO com todos os que você já usou (envios, endereços da lista do Saldo e quem já
 * mandou valor de verdade para você). Mesmo começo e mesmo fim, mas outro endereço = barrado no envio e marcado
 * no extrato. Na Solana as letras maiúsculas contam; na Ethereum e na Base, não (o endereço é hexadecimal).
 */
object AddressGuard {
    /** Letras iguais somadas (começo + fim) a partir das quais é golpe, desde que haja pelo menos 2 em cada ponta. */
    const val STRONG_TOTAL = 6
    const val STRONG_EACH = 2
    /** Começo OU fim com 4 letras iguais: só aviso na revisão do envio. */
    const val PARTLY = 4

    /** Abaixo disso, entrada vinda de desconhecido é "poeira". */
    const val DUST_LAMPORTS = 1_000_000L // 0,001 SOL
    const val DUST_USDC_UNITS = 10_000L // 0,01 USDC (6 casas, Solana e EVM)
    val DUST_WEI: BigInteger = BigInteger.TEN.pow(14) // 0,0001 ETH

    private fun evm(a: String) = a.length == 42 && (a.startsWith("0x") || a.startsWith("0X"))

    /** O endereço como ele é comparado: EVM sem o "0x" e em minúsculas; Solana como está. */
    fun norm(a: String): String = a.trim().let { if (evm(it)) it.substring(2).lowercase() else it }

    /** Letras iguais no começo e no fim (nunca contando a mesma letra duas vezes). */
    fun match(a: String, b: String): Pair<Int, Int> {
        val x = norm(a); val y = norm(b)
        val n = minOf(x.length, y.length)
        var pre = 0
        while (pre < n && x[pre] == y[pre]) pre++
        var suf = 0
        while (suf < n - pre && x[x.length - 1 - suf] == y[y.length - 1 - suf]) suf++
        return pre to suf
    }

    /** Mesma família de endereço (os dois da Solana, ou os dois da EVM)? Endereços de redes diferentes nunca se imitam. */
    private fun sameKind(a: String, b: String) = evm(a.trim()) == evm(b.trim())

    /** Um endereço conhecido que [to] imita (mesmo começo e mesmo fim, mas outro). null = não imita nenhum. */
    fun lookAlike(to: String, known: Collection<String>): String? {
        val t = norm(to)
        if (t.length < 20) return null
        return known.firstOrNull { k ->
            if (!sameKind(to, k) || norm(k) == t) return@firstOrNull false
            val (pre, suf) = match(to, k)
            pre >= STRONG_EACH && suf >= STRONG_EACH && pre + suf >= STRONG_TOTAL
        }
    }

    /** Parecido só no começo ou só no fim (4 letras): vira aviso na revisão, não bloqueio. */
    fun partlyLike(to: String, known: Collection<String>): String? {
        val t = norm(to)
        return known.firstOrNull { k ->
            if (!sameKind(to, k) || norm(k) == t) return@firstOrNull false
            val (pre, suf) = match(to, k)
            pre >= PARTLY || suf >= PARTLY
        }
    }

    fun contains(set: Collection<String>, a: String): Boolean { val t = norm(a); return set.any { norm(it) == t } }

    fun dustSol(asset: SendAsset, units: Long): Boolean = when (asset) {
        SendAsset.SOL -> units < DUST_LAMPORTS
        SendAsset.USDC, SendAsset.USDT -> units < DUST_USDC_UNITS
    }

    fun dustEvm(asset: EvmAsset, units: BigInteger): Boolean = when (asset) {
        EvmAsset.ETH -> units < DUST_WEI
        EvmAsset.USDC, EvmAsset.USDT -> units < BigInteger.valueOf(DUST_USDC_UNITS)
    }

    /**
     * A marca de uma linha do extrato.
     * - Contraparte que imita um endereço conhecido, ou que já foi marcada como golpe: [MoveFlag.POISON].
     * - Envio de ZERO (o golpista "manda" zero da sua carteira para o endereço falso, coisa que a rede deixa): golpe.
     * - Entrada de poeira vinda de quem você não conhece: [MoveFlag.DUST] (fica escondida).
     */
    fun flag(dir: FlowDir, counterpart: String?, dust: Boolean, zero: Boolean, known: Collection<String>, poison: Collection<String>): MoveFlag? {
        val cp = counterpart?.takeIf { it.isNotBlank() } ?: return null
        if (contains(poison, cp)) return MoveFlag.POISON
        if (contains(known, cp)) return null
        if (lookAlike(cp, known) != null) return MoveFlag.POISON
        if (zero) return MoveFlag.POISON
        if (dir == FlowDir.IN && dust) return MoveFlag.DUST
        return null
    }

    /** Linha que virou golpe: quem ela imita (para a frase "imita X"). */
    fun imitates(counterpart: String?, known: Collection<String>): String? = counterpart?.let { lookAlike(it, known) }

    /**
     * Endereços que viram "conhecidos" depois de ler o extrato: só quem moveu valor de verdade com você
     * (nem poeira, nem zero, nem marcado como golpe). Assim o golpista não entra na lista pela isca.
     */
    fun peers(lines: List<Triple<String?, Boolean, MoveFlag?>>): List<String> =
        lines.filter { (cp, dust, flag) -> cp != null && !dust && flag == null }.mapNotNull { it.first }.distinct()

    /** A frase do bloqueio no envio. */
    fun blockText(to: String, real: String?, short: (String) -> String): String =
        if (real != null) "Barrei: esse endereço começa e termina igual a ${short(real)}, que você já usou, mas é outro. É o golpe do endereço parecido. Copie o endereço de novo direto de quem vai receber."
        else "Barrei: esse endereço já apareceu no seu extrato como golpe do endereço parecido (mandou poeira ou um envio de zero imitando um endereço seu). Não envie para ele."
}
