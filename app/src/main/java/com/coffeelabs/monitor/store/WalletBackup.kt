package com.coffeelabs.monitor.store

import android.content.Context
import com.coffeelabs.monitor.brain.DriveBackup
import com.coffeelabs.monitor.web.DriveClient
import com.coffeelabs.monitor.web.NetGate

/**
 * Backup da Wallet no Drive (1.2.0): a mesma pasta escondida do Hélio ("appDataFolder"), arquivos "helio-wallet-…".
 * O arquivo já sai do celular cifrado com a senha do backup da Wallet (WalletKeys.seal). O Google só vê bytes.
 * Toda cópia nova é baixada de volta e comparada byte a byte antes de a carteira valer.
 * Nunca apaga cópia antiga sozinho.
 */
object WalletBackup {
    const val PREFIX = "helio-wallet-"

    private fun why(e: Throwable): String = if (e is IllegalStateException) e.message ?: "erro no Drive" else DriveBackup.explain(e)

    /** Por que não dá para falar com o Drive agora? null = dá. */
    fun problem(ctx: Context): String? {
        NetGate.init(ctx)
        return when {
            !DriveBackup.connected(ctx) -> "o Drive ainda não está conectado"
            NetGate.offline() -> "o modo offline do Hélio está ligado"
            !NetGate.enabled(NetGate.Conn.DRIVE) -> "o conector do Drive está desligado na aba Conectores"
            else -> null
        }
    }

    private fun client(ctx: Context): DriveClient {
        problem(ctx)?.let { error(it) }
        val t = DriveBackup.freshToken(ctx) ?: error("o Google pediu para confirmar o acesso de novo (diga \"conectar drive\")")
        return DriveClient(DriveBackup.http(NetGate.Conn.DRIVE, t), PREFIX)
    }

    /** Envia e confere. Devolve a hora da cópia. */
    fun upload(ctx: Context, sealed: ByteArray): Result<Long> = runCatching {
        val d = client(ctx)
        val now = System.currentTimeMillis()
        val r = d.upload(sealed, now)
        val back = d.download(r.id)
        check(back.contentEquals(sealed)) { "a cópia no Drive não bateu com a do celular; tente de novo" }
        now
    }.recoverCatching { throw IllegalStateException(why(it)) }

    /** Cópias da Wallet no Drive, da mais nova para a mais velha. */
    fun list(ctx: Context): Result<List<DriveClient.Remote>> = runCatching { client(ctx).list() }
        .recoverCatching { throw IllegalStateException(why(it)) }

    fun download(ctx: Context, id: String): Result<ByteArray> = runCatching { client(ctx).download(id) }
        .recoverCatching { throw IllegalStateException(why(it)) }
}
