package com.coffeelabs.monitor.store

import android.content.Context
import com.coffeelabs.monitor.data.ReceiveSlot
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.SlotState
import com.coffeelabs.monitor.data.WalletAccounts
import com.coffeelabs.monitor.data.WalletKeys
import com.coffeelabs.monitor.data.WalletTx
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import com.coffeelabs.monitor.work.Alerts

/**
 * Repasse automático do uso único (1.17.0, escolha do dono): quando chega pagamento num endereço de uso único, o Hélio
 * manda tudo para a SUA carteira sozinho, sem digital, com a chave só daquele endereço (guardada ao gerar).
 *
 * Travas:
 *  - o destino é sempre a sua carteira ([SeedVault.address]); não há outro destino neste caminho;
 *  - só esvazia (USDC para a sua conta USDC, a conta USDC dele fechada, todo o SOL); nada de troca;
 *  - só com pagamento de verdade (o SOL que a sua carteira pôs para a taxa não conta);
 *  - modo seguro da Wallet: não assina e apaga as chaves guardadas (aí levar pede a digital);
 *  - depois do repasse a chave daquele endereço é apagada.
 * Chamar fora da thread principal.
 */
object ReceiveAuto {
    @Volatile private var app: Context? = null
    fun init(ctx: Context) { app = ctx.applicationContext }

    private fun ready(): String? {
        if (SeedVault.address() == null) return "sem carteira"
        app?.let { com.coffeelabs.monitor.guard.WalletShield.gate(it) }?.let { ReceiveSlotStore.dropKeys(); return "Wallet em modo seguro" }
        if (NetGate.offline() || !NetGate.enabled(NetGate.Conn.SOLANA)) return "sem a Rede Solana"
        return null
    }

    /**
     * Repassa um endereço. null = não havia pagamento (nada feito). Erro sobe com a frase pronta.
     * Devolve o id da transação.
     */
    @Synchronized fun sweepOne(slot: ReceiveSlot): String? {
        ready()?.let { error(it) }
        val main = SeedVault.address() ?: error("sem carteira")
        if (!ReceiveSlotStore.hasKey(slot.index)) error("sem a chave guardada deste endereço (leve com a digital)")
        val lam = WalletClient.lamports(slot.address)
        val accs = WalletClient.usdcAccounts(slot.address)
        val top = accs.maxByOrNull { it.units }
        val usdc = top?.units ?: 0L
        if (!WalletAccounts.paid(slot, lam, usdc)) return null
        ReceiveSlotStore.onBalance(slot.index, lam, usdc)
        val mainAta = WalletKeys.base58(WalletTx.ata(WalletTx.key(main)))
        val ataExists = WalletClient.accountInfo(mainAta).exists
        val (plan, why) = WalletAccounts.sweepPlan(lam, usdc, top != null, 0L, ataExists, destCanSign = false)
        plan ?: error(why ?: "nada para repassar")
        val ixs = WalletAccounts.sweepInstructions(plan, slot.address, main, top?.address)
        val bh = WalletClient.blockhash()
        val (tx, sig) = ReceiveSlotStore.withKey(slot) { k -> WalletTx.signed(WalletTx.message(WalletTx.key(slot.address), ixs, WalletTx.key(bh)), k) }
        val id = WalletClient.send(tx).ifBlank { sig }
        WalletClient.forgetBalances(slot.address, main)
        // 1.17.1: só apaga a chave depois que a rede confirma; sem confirmação, fica para a próxima rodada
        var state = com.coffeelabs.monitor.data.WalletSend.TxState.PENDING
        repeat(10) {
            if (state != com.coffeelabs.monitor.data.WalletSend.TxState.PENDING) return@repeat
            Thread.sleep(2_000)
            state = runCatching { WalletClient.status(id) }.getOrDefault(com.coffeelabs.monitor.data.WalletSend.TxState.PENDING)
        }
        if (state == com.coffeelabs.monitor.data.WalletSend.TxState.FAILED) error("a rede recusou o repasse (id ${id.take(6)}…)")
        if (state != com.coffeelabs.monitor.data.WalletSend.TxState.CONFIRMED) error("o repasse ainda não confirmou (id ${id.take(6)}…); confiro de novo na próxima rodada")
        ReceiveSlotStore.onBalance(slot.index, 0, 0)
        ReceiveSlotStore.setFunded(slot.index, 0)
        ReceiveSlotStore.dropKey(slot.index)
        WalletBotStore.event("Pagamento de \"${slot.label.ifBlank { "sem nome" }}\" repassado sozinho do endereço de uso único para a sua carteira (id ${id.take(6)}…).")
        return id
    }

    /**
     * Excluir um endereço que ninguém pagou: devolve para a sua carteira o SOL posto para a taxa e apaga a chave.
     * Sem chave guardada, devolve false (quem chama pede a digital).
     */
    @Synchronized fun refund(slot: ReceiveSlot): Boolean {
        val main = SeedVault.address() ?: return false
        if (!ReceiveSlotStore.hasKey(slot.index)) return false
        ready()?.let { error(it) }
        val lam = WalletClient.lamports(slot.address)
        if (WalletAccounts.paid(slot, lam, 0L) || WalletClient.usdcAccounts(slot.address).any { it.units > 0 }) error("chegou pagamento neste endereço")
        if (lam > 0) {
            val (plan, why) = WalletAccounts.sweepPlan(lam, 0L, false, 0L, true, destCanSign = false)
            plan ?: error(why ?: "nada para devolver")
            val ixs = WalletAccounts.sweepInstructions(plan, slot.address, main, null)
            val bh = WalletClient.blockhash()
            val (tx, _) = ReceiveSlotStore.withKey(slot) { k -> WalletTx.signed(WalletTx.message(WalletTx.key(slot.address), ixs, WalletTx.key(bh)), k) }
            WalletClient.send(tx)
            WalletClient.forgetBalances(slot.address, main)
        }
        ReceiveSlotStore.setFunded(slot.index, 0)
        ReceiveSlotStore.dropKey(slot.index)
        return true
    }

    /**
     * Vigia (a cada ~15 min) e tela: repassa os que receberam e têm a chave guardada. Avisa o que foi e o que precisa
     * da digital. [fresh] = índices que acabaram de virar "recebeu" nesta rodada (para não repetir o aviso de falha).
     */
    /** 1.17.1: última tentativa por endereço; a tela e a vigia não insistem mais que uma vez a cada [RETRY_MS]. */
    private val lastTry = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private const val RETRY_MS = 5 * 60_000L

    /** Algum endereço com pagamento e chave guardada pronto para tentar agora? (a tela só chama [runAll] se sim) */
    fun due(now: Long = System.currentTimeMillis()): Boolean = ReceiveSlotStore.slots().any {
        it.state == SlotState.RECEIVED && ReceiveSlotStore.hasKey(it.index) && now - (lastTry[it.index] ?: 0L) >= RETRY_MS
    }

    /** Devolve quantos foram repassados agora. */
    fun runAll(alerts: Alerts?, fresh: Set<Int> = emptySet(), now: Long = System.currentTimeMillis()): Int {
        val all = ReceiveSlotStore.slots()
        // chave que sobrou de um repasse que confirmou depois (ou de um excluído): o endereço já está vazio, apaga
        all.filter { (it.state == SlotState.SWEPT || it.state == SlotState.CANCELED) && ReceiveSlotStore.hasKey(it.index) }
            .forEach { ReceiveSlotStore.dropKey(it.index); if (it.funded != 0L) ReceiveSlotStore.setFunded(it.index, 0) }
        var done = 0
        val todo = all.filter { it.state == SlotState.RECEIVED }
        for (s in todo) {
            if (ReceiveSlotStore.hasKey(s.index) && now - (lastTry[s.index] ?: 0L) < RETRY_MS && s.index !in fresh) continue
            lastTry[s.index] = now
            if (!ReceiveSlotStore.hasKey(s.index)) {
                if (s.index in fresh) alerts?.raise("wallet:slot:${s.index}", Severity.INFO, "Chegou num endereço de uso único",
                    "Toque nele na Wallet, aba Receber, e leve para a sua carteira com a digital.", cooldownMs = 0)
                continue
            }
            runCatching { sweepOne(s) }
                .onSuccess { id -> if (id != null) { done++; lastTry.remove(s.index); alerts?.raise("wallet:slot:${s.index}", Severity.INFO, "Pagamento recebido", "Chegou num endereço de uso único e já foi para a sua carteira.", cooldownMs = 0) } }
                .onFailure { e ->
                    if (s.index in fresh) alerts?.raise("wallet:slot:${s.index}", Severity.MEDIUM, "Chegou, mas não repassei",
                        "Chegou num endereço de uso único e o repasse automático falhou (${e.message}). O Hélio tenta de novo; você também pode levar com a digital.", cooldownMs = 0)
                }
        }
        return done
    }
}
