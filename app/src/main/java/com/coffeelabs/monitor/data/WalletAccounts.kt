package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject

/** As carteiras que saem da MESMA frase: a do dia a dia (transacional), o Estoque (secreto) e os endereços de uso único para receber. */
enum class WalletRole(val label: String) { TRANSACIONAL("Transacional"), ESTOQUE("Estoque"), RECEBIMENTO("Recebimento") }

/** Vida de um endereço de uso único: livre, entregue a alguém, com valor dentro, esvaziado. Nunca volta para livre. */
/** CANCELED (1.17.0): entregue, nunca pago e tirado da lista pelo dono. Nunca é entregue de novo; se pagarem mesmo assim, volta como "recebeu". */
enum class SlotState { FREE, WAITING, RECEIVED, SWEPT, CANCELED }

/**
 * Um endereço de uso único. [index] é a ordem dele na frase (o endereço é sempre recalculável a partir dela);
 * [label] é a anotação do dono ("aluguel do João"), que fica só no celular.
 */
data class ReceiveSlot(
    val index: Int, val address: String, val state: SlotState = SlotState.FREE, val label: String = "", val givenAt: Long = 0L,
    /** 1.17.0: SOL que a sua carteira pôs nele ao gerar (para a taxa do repasse automático). Isso não conta como pagamento. */
    val funded: Long = 0L,
)

/**
 * Carteira transacional, Estoque e recebimento de uso único (1.16.0). Tudo sai da frase que já existe, então o
 * backup continua um só:
 *  - Transacional: m/44'/501'/0'/0', o endereço de hoje (nada muda para quem já usa);
 *  - Estoque: m/44'/501'/1'/0', a "conta 2" do padrão da Phantom (dá para abrir lá com a mesma frase, se um dia
 *    o Hélio faltar). Guarda os ativos e nunca aparece no histórico da transacional;
 *  - Recebimento n: m/44'/501'/(1000+n)'/0', um endereço por pagador, usado uma vez só. Desde a 1.17.0 (escolha do
 *    dono), o que chega nele volta sozinho para a transacional; a sua carteira põe 0,003 SOL nele ao gerar, para a
 *    taxa, e isso liga os dois em público desde o começo.
 *
 * O que isto protege: um pagador não vê os outros recebimentos nem o seu total. O que NÃO protege: a rede é pública,
 * então quem pagou continua vendo o endereço para onde mandou e para onde o valor foi depois. Por isso o Hélio avisa
 * antes de qualquer envio que ligue duas carteiras suas em público ([linkWarning]).
 *
 * O ed25519 só deriva com a frase em mãos (não existe "chave pública mestra"), então endereço novo pede a digital.
 * Para não pedir a toda hora, o Hélio calcula um lote ([BATCH]) de uma vez e guarda só os endereços, que são públicos.
 * Conta pura: dá para testar sem Android.
 */
object WalletAccounts {

    const val RECEIVE_BASE = 1000
    /** Endereços calculados por digital. */
    const val BATCH = 20
    /** Com menos livres que isto, o Hélio pede a digital para calcular mais um lote. */
    const val LOW = 3
    /** Teto de endereços de uso único (cada um é vigiado na rede; mais que isso vira chamada demais). */
    const val MAX = 400

    fun path(role: WalletRole, n: Int = 0): IntArray = when (role) {
        WalletRole.TRANSACIONAL -> intArrayOf(44, 501, 0, 0)
        WalletRole.ESTOQUE -> intArrayOf(44, 501, 1, 0)
        WalletRole.RECEBIMENTO -> { require(n in 0 until MAX) { "endereço de uso único fora da faixa" }; intArrayOf(44, 501, RECEIVE_BASE + n, 0) }
    }

    fun pathText(role: WalletRole, n: Int = 0): String = path(role, n).joinToString("/", prefix = "m/") { "$it'" }

    /** Endereço de uma carteira a partir da semente (64 bytes). Apaga a chave privada assim que tira a pública. */
    fun address(seed: ByteArray, role: WalletRole, n: Int = 0): String {
        val k = WalletKeys.derive(seed, path(role, n))
        return try { WalletKeys.base58(WalletKeys.publicKey(k)) } finally { k.fill(0) }
    }

    /** Um lote de endereços de uso único, a partir de [from]. Só sai texto público daqui. */
    fun batch(seed: ByteArray, from: Int, count: Int = BATCH): List<ReceiveSlot> =
        (from until (from + count).coerceAtMost(MAX)).map { ReceiveSlot(it, address(seed, WalletRole.RECEBIMENTO, it)) }

    /** Junta um lote novo aos que já existem, sem repetir ordem nem endereço. */
    fun merge(have: List<ReceiveSlot>, fresh: List<ReceiveSlot>): List<ReceiveSlot> =
        (have + fresh.filter { f -> have.none { it.index == f.index || it.address == f.address } }).sortedBy { it.index }

    fun nextIndex(slots: List<ReceiveSlot>): Int = (slots.maxOfOrNull { it.index } ?: -1) + 1

    fun free(slots: List<ReceiveSlot>): Int = slots.count { it.state == SlotState.FREE }

    /** Está na hora de calcular mais endereços (pede a digital)? */
    fun needsBatch(slots: List<ReceiveSlot>): Boolean = free(slots) < LOW && nextIndex(slots) < MAX

    /**
     * Entrega o próximo endereço livre para um pagador. Volta a lista nova e o endereço entregue, ou null se acabou
     * (aí é calcular mais um lote). Um endereço entregue nunca é entregue de novo, mesmo que ninguém pague.
     */
    fun give(slots: List<ReceiveSlot>, label: String, now: Long): Pair<List<ReceiveSlot>, ReceiveSlot?> {
        val pick = slots.filter { it.state == SlotState.FREE }.minByOrNull { it.index } ?: return slots to null
        val given = pick.copy(state = SlotState.WAITING, label = label.trim().take(60), givenAt = now)
        return slots.map { if (it.index == pick.index) given else it } to given
    }

    /**
     * O que a rede mostrou num endereço: com valor dentro, vira "recebeu" (inclusive um já esvaziado que recebeu de
     * novo, o pagamento atrasado); vazio depois de ter recebido, vira "esvaziado". Endereço livre que recebeu sem ter
     * sido entregue também é marcado, para o dinheiro nunca ficar esquecido.
     */
    /** Chegou pagamento? USDC ou SOL acima do que a sua carteira pôs para a taxa ([ReceiveSlot.funded]). */
    fun paid(slot: ReceiveSlot, lamports: Long, usdcUnits: Long): Boolean =
        usdcUnits >= DUST_USDC_UNITS || lamports > slot.funded + DUST_LAMPORTS

    /**
     * 1.17.2: poeira não é pagamento. Golpistas mandam frações mínimas para endereços novos (para "envenenar" o
     * histórico); sem esta régua, isso disparava o repasse e queimava a chave do endereço antes do pagamento de verdade.
     */
    const val DUST_USDC_UNITS = 10_000L        // 0,01 USDC
    const val DUST_LAMPORTS = 100_000L         // 0,0001 SOL

    /** SOL que a sua carteira põe em cada endereço ao gerar: paga a taxa do repasse (e a abertura da conta USDC, se faltar) e volta junto. */
    const val PREFUND_LAMPORTS = 3_000_000L

    fun onBalance(slot: ReceiveSlot, lamports: Long, usdcUnits: Long): ReceiveSlot {
        val has = paid(slot, lamports, usdcUnits)
        return when {
            has -> slot.copy(state = SlotState.RECEIVED)
            slot.state == SlotState.RECEIVED -> slot.copy(state = SlotState.SWEPT)
            else -> slot
        }
    }

    /**
     * Pode tirar da lista (1.17.0)? Só o que está esperando e que a rede acabou de mostrar vazio ([lamports] e
     * [usdcUnits] lidos agora; null = não deu para ler). O endereço nunca volta a ser entregue.
     */
    fun cancelProblem(slot: ReceiveSlot, lamports: Long?, usdcUnits: Long?): String? = when {
        slot.state != SlotState.WAITING -> "Só dá para excluir um endereço que ainda está esperando o pagamento."
        lamports == null || usdcUnits == null -> "Não consegui conferir na rede se ele está vazio. Ligue a Rede Solana na aba Conectores e tente de novo."
        paid(slot, lamports, usdcUnits) -> "Já chegou pagamento neste endereço: ele vai para a sua carteira."
        else -> null
    }

    fun cancel(slots: List<ReceiveSlot>, index: Int): List<ReceiveSlot> =
        slots.map { if (it.index == index && it.state == SlotState.WAITING) it.copy(state = SlotState.CANCELED) else it }

    /** Os que aparecem na lista "Entregues": tudo que já saiu, menos os excluídos (que continuam vigiados por trás). */
    fun shown(slots: List<ReceiveSlot>): List<ReceiveSlot> =
        slots.filter { it.state != SlotState.FREE && it.state != SlotState.CANCELED }.sortedByDescending { it.givenAt }

    /** Ordem de vigia: esperando e recebidos primeiro (mais novos antes), depois os esvaziados e os excluídos. */
    fun watchOrder(slots: List<ReceiveSlot>): List<ReceiveSlot> =
        slots.filter { it.state != SlotState.FREE }
            .sortedWith(compareBy<ReceiveSlot> { if (it.state == SlotState.WAITING || it.state == SlotState.RECEIVED) 0 else 1 }.thenByDescending { it.givenAt })

    /** Endereços que o Hélio precisa vigiar: os entregues, os com valor e os já esvaziados (pagamento atrasado). */
    fun watched(slots: List<ReceiveSlot>): List<ReceiveSlot> = slots.filter { it.state != SlotState.FREE }

    /** De quem é este endereço, entre os seus? */
    fun roleOf(address: String, transacional: String?, estoque: String?, slots: List<ReceiveSlot>): WalletRole? = when {
        address == transacional -> WalletRole.TRANSACIONAL
        address == estoque -> WalletRole.ESTOQUE
        slots.any { it.address == address } -> WalletRole.RECEBIMENTO
        else -> null
    }

    /**
     * Aviso antes de um envio que liga duas carteiras suas em público. Esvaziar um recebimento no Estoque ou na
     * Transacional é o caminho normal (sem aviso). Ligação direta entre a Transacional e o Estoque avisa: é o Estoque
     * que não deve ser encontrado por quem olha a sua carteira do dia a dia.
     */
    fun linkWarning(from: WalletRole, to: WalletRole?): String? = when {
        to == null || from == to -> null
        // o caminho de entrada do Estoque: recebimento de uso único → Estoque, sem a transacional no meio
        from == WalletRole.RECEBIMENTO && to == WalletRole.ESTOQUE -> null
        from == WalletRole.ESTOQUE || to == WalletRole.ESTOQUE ->
            "Este envio liga a ${if (from == WalletRole.TRANSACIONAL) "sua carteira" else from.label} ao ${if (to == WalletRole.ESTOQUE) "Estoque" else to.label} em público: " +
                "quem olha uma passa a encontrar a outra. Para manter o Estoque escondido, passe o valor por uma corretora."
        from == WalletRole.TRANSACIONAL && to == WalletRole.RECEBIMENTO ->
            "Este endereço é de uso único, para receber de fora. Mandar da Transacional liga os dois em público."
        else -> null
    }

    /** Para onde vai o valor de um recebimento de uso único: a transacional, sozinho (1.17.0, escolha do dono). */
    fun sweepTarget(): WalletRole = WalletRole.TRANSACIONAL

    /**
     * Esvaziar um recebimento de uso único no destino (1.17.0: a sua carteira), numa transação só:
     *  - USDC: vai para a conta USDC do destino (abre se não houver) e a conta USDC do recebimento é fechada; o aluguel
     *    dela (0,00204 SOL, pago por quem mandou) vai junto;
     *  - SOL: tudo, e o endereço de uso único fica zerado.
     * Quem paga a taxa: o próprio recebimento, se tiver SOL (o normal, com os 0,003 SOL postos ao gerar; aí só a
     * chave dele assina e o repasse sai sozinho); senão o destino, com duas assinaturas e a digital
     * ([destCanSign] = false no repasse automático). Quem paga precisa continuar com o mínimo da rede depois da taxa.
     */
    data class Sweep(val feePayerIsDest: Boolean, val usdcUnits: Long, val createAta: Boolean, val solLamports: Long, val closeUsdc: Boolean)

    fun sweepPlan(slotLamports: Long, slotUsdcUnits: Long, hasUsdcAccount: Boolean, destLamports: Long, destAtaExists: Boolean, destCanSign: Boolean = true): Pair<Sweep?, String?> {
        val one = WalletTx.FEE_LAMPORTS
        val two = 2 * WalletTx.FEE_LAMPORTS
        val create = slotUsdcUnits > 0 && !destAtaExists
        val rent = if (create) WalletTx.TOKEN_ACCOUNT_RENT else 0L
        if (slotUsdcUnits <= 0 && slotLamports <= 0) return null to "Nada chegou neste endereço ainda."
        // o próprio recebimento paga: uma assinatura só, a dele
        if (slotLamports - one - rent >= WalletTx.RENT_MIN_LAMPORTS || (slotUsdcUnits <= 0 && slotLamports - one >= WalletTx.RENT_MIN_LAMPORTS)) {
            val sol = slotLamports - one - rent
            return Sweep(false, slotUsdcUnits, create, sol, hasUsdcAccount && slotUsdcUnits > 0) to null
        }
        if (slotUsdcUnits > 0) {
            if (!destCanSign) return null to "Chegou USDC, mas o endereço não tem SOL para a taxa. Toque nele e leve com a digital (a sua carteira paga a taxa)."
            if (destLamports - two - rent < WalletTx.RENT_MIN_LAMPORTS)
                return null to "Chegou USDC, mas falta SOL para a taxa na carteira de destino (uns 0,005 SOL). Ponha um pouco de SOL nela e tente de novo."
            return Sweep(true, slotUsdcUnits, create, slotLamports.coerceAtLeast(0), hasUsdcAccount) to null
        }
        return null to "O SOL que chegou é pequeno demais para pagar a taxa da rede."
    }

    /** As instruções do [sweepPlan]. [usdcSource] = conta USDC do recebimento. Quem chama fixa o [dest] (a sua carteira). */
    fun sweepInstructions(plan: Sweep, slot: String, dest: String, usdcSource: String?): List<WalletTx.Instruction> {
        require(slot != dest)
        val s = WalletTx.key(slot); val e = WalletTx.key(dest); val mint = WalletTx.key(WalletLogic.USDC_MINT)
        val payer = if (plan.feePayerIsDest) e else s
        val out = mutableListOf<WalletTx.Instruction>()
        if (plan.usdcUnits > 0) {
            val src = WalletTx.key(usdcSource ?: error("sem conta USDC no recebimento"))
            val dst = WalletTx.ata(e)
            if (plan.createAta) out += WalletTx.createAtaIdempotent(payer, dst, e, mint)
            out += WalletTx.transferChecked(src, mint, dst, s, plan.usdcUnits, WalletTx.USDC_DECIMALS)
            if (plan.closeUsdc) out += WalletTx.closeAccount(src, e, s)
        }
        if (plan.solLamports > 0) out += WalletTx.transferSol(s, e, plan.solLamports)
        return out
    }

    fun encode(slots: List<ReceiveSlot>): String = JSONArray().also { a ->
        slots.forEach { a.put(JSONObject().put("i", it.index).put("a", it.address).put("s", it.state.name).put("l", it.label).put("t", it.givenAt).put("f", it.funded)) }
    }.toString()

    fun decode(json: String): List<ReceiveSlot> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val addr = o.optString("a")
            val idx = o.optInt("i", -1)
            if (idx !in 0 until MAX || !WalletLogic.validAddress(addr)) return@mapNotNull null
            ReceiveSlot(idx, addr, runCatching { SlotState.valueOf(o.optString("s")) }.getOrDefault(SlotState.WAITING), o.optString("l"), o.optLong("t", 0L), o.optLong("f", 0L).coerceIn(0L, 1_000_000_000L))
        }.distinctBy { it.index }.sortedBy { it.index }
    }.getOrDefault(emptyList())
}
