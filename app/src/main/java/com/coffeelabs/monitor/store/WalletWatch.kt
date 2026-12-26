package com.coffeelabs.monitor.store

import android.content.Context
import android.util.Base64
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.WalletAccounts
import com.coffeelabs.monitor.data.WalletBalance
import com.coffeelabs.monitor.data.WalletLogic
import com.coffeelabs.monitor.web.NetGate
import com.coffeelabs.monitor.web.WalletClient
import com.coffeelabs.monitor.work.Alerts

/**
 * Aviso de recebimento (1.2.0). Junto da vigia de ~15 min do Hélio, lê o saldo da SUA carteira
 * (só o endereço público vai para a rede Solana) e avisa quando entra SOL ou USDC.
 * O aviso não mostra o valor (a tela travada não conta quanto você tem). Conector desligado ou modo offline: não olha.
 */
object WalletWatch {
    private const val PREFS = "helio_wallet_watch"
    private val aad = "helio-wallet-last-v1".toByteArray()
    private val sealer by lazy { KeystoreSealer("helio_wallet") }
    @Volatile private var app: Context? = null

    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun last(): WalletBalance? = runCatching {
        val b64 = prefs()?.getString("last", null) ?: return null
        val parts = String(sealer.open(Base64.decode(b64, Base64.NO_WRAP), aad), Charsets.UTF_8).split('|')
        // 1.85.0: o USDT entrou depois; leitura antiga (sem ele) vale -1 = "não sei", para não avisar o saldo que já tinha
        WalletBalance(parts[0].toDouble(), parts[1].toDouble(), parts.getOrNull(2)?.toDoubleOrNull() ?: -1.0)
    }.getOrNull()

    private fun save(b: WalletBalance) {
        val sealed = sealer.seal("${b.sol}|${b.usdc}|${b.usdt}".toByteArray(Charsets.UTF_8), aad)
        prefs()?.edit()?.putString("last", Base64.encodeToString(sealed, Base64.NO_WRAP))?.apply()
    }

    fun init(ctx: Context) { app = ctx.applicationContext }

    fun reset() { prefs()?.edit()?.clear()?.apply() }

    /** Chamado em segundo plano (vigia do Hélio). Nunca lança erro. */
    fun check(ctx: Context, alerts: Alerts) {
        runCatching {
            app = ctx.applicationContext
            SeedVault.init(ctx)
            val address = SeedVault.address() ?: return
            NetGate.init(ctx)
            if (NetGate.offline() || !NetGate.enabled(NetGate.Conn.SOLANA)) return
            val now = WalletClient.balance(address)
            WalletLogic.arrived(last(), now)?.let { alerts.raise("wallet:in", Severity.INFO, "Chegou cripto na Wallet", it, cooldownMs = 0) }
            save(now)
            slots(alerts)
        }
    }

    /**
     * Endereços de uso único (1.16.0): os entregues, até [SLOTS_PER_ROUND] por rodada, numa leitura em lote.
     * 1.17.0: o que chegou é repassado sozinho para a sua carteira. Avisa sem o valor e sem o nome de quem pagou.
     */
    private fun slots(alerts: Alerts) {
        // esperando e recebidos primeiro; sobrando vaga, os já esvaziados e os excluídos (pagamento atrasado)
        val watch = WalletAccounts.watchOrder(ReceiveSlotStore.slots()).take(SLOTS_PER_ROUND)
        val m = runCatching { WalletClient.balances(watch.map { it.address }) }.getOrDefault(emptyMap())
        val fresh = mutableSetOf<Int>()
        for (s in watch) m[s.address]?.let { b ->
            val (_, isNew) = ReceiveSlotStore.onBalance(s.index, b.lamports, b.usdcUnits)
            if (isNew) fresh += s.index
        }
        // 1.17.0: o que chegou vai sozinho para a sua carteira (e avisa); sem a chave guardada, pede a digital
        ReceiveAuto.runAll(alerts, fresh)
    }

    private const val SLOTS_PER_ROUND = 50

    /** A tela da Wallet leu o saldo: vira o novo ponto de partida (o aviso não repete o que você já viu). */
    fun seen(ctx: Context, b: WalletBalance) {
        runCatching { app = ctx.applicationContext; save(b) }
    }
}
