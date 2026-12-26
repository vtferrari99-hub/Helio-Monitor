package com.coffeelabs.monitor.data

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import com.coffeelabs.monitor.guard.LocalPorts

/**
 * Chamar uma porta de um app (aba APIs › Validar app). Só as portas que o Hélio conhece:
 *  - portas de comando (o que o app aceita de outros apps): abre o app com um pedido de exemplo, nada é enviado sozinho
 *    (compartilhar só preenche "Teste do Hélio"; telefone, SMS e e-mail abrem vazios);
 *  - porta aberta no celular ("Porta 12387 do celular"): só bate e fecha, sem mandar dados.
 * Componentes abertos sem permissão (serviços, receptores) NÃO são chamados: poderiam fazer o app agir sem você ver.
 */
object AppDoors {
    const val PORT_PREFIX = "Porta "
    private const val PORT_SUFFIX = " do celular"

    fun portDoor(port: Int) = "$PORT_PREFIX$port$PORT_SUFFIX"
    fun portOf(door: String): Int? =
        door.takeIf { it.startsWith(PORT_PREFIX) && it.endsWith(PORT_SUFFIX) }?.removePrefix(PORT_PREFIX)?.removeSuffix(PORT_SUFFIX)?.toIntOrNull()

    /** Pedido de exemplo de cada porta de comando (null = o Hélio não sabe chamar essa). */
    private fun intent(ctx: Context, pkg: String, door: String): Intent? {
        val i = when {
            door == "Tocar por busca" -> Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, "")
            door == "Receber texto ou link compartilhado" -> Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Teste do Hélio ✓")
            door == "Abrir número de telefone" -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))
            door == "Escrever mensagem (SMS)" -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
            door == "Escrever e-mail" -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            door == "Abrir endereço no mapa" -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
            // link exato do manifesto ("Link próprio: meuapp://pagar", "Link da web: https://app.com/x"): só abre o app nele
            door.startsWith(PortsLogic.LINK_OWN) && "://" in door || door.startsWith(PortsLogic.LINK_WEB) -> {
                val link = door.removePrefix(PortsLogic.LINK_OWN).removePrefix(PortsLogic.LINK_WEB)
                if (!PortsLogic.callableLink(link)) return null
                Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE)
            }
            door.startsWith("Link próprio: ") -> {
                val s = door.removePrefix("Link próprio: ").removeSuffix(":")
                if (!Regex("^[a-z0-9]{3,20}$").matches(s)) return null
                listOf("$s://helio", "$s:helio").map { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }.firstOrNull { resolves(ctx, it, pkg) }
            }
            else -> null
        } ?: return null
        return i.setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun resolves(ctx: Context, i: Intent, pkg: String): Boolean = runCatching {
        ctx.packageManager.queryIntentActivities(Intent(i).setPackage(pkg), PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
    }.getOrDefault(false)

    /** Dá para chamar essa porta? */
    fun callable(ctx: Context, pkg: String, door: String): Boolean = portOf(door) != null || intent(ctx, pkg, door) != null

    /** Chama. Devolve null se deu certo, ou o motivo. Precisa ser chamado com o Hélio na tela (o Android só deixa abrir app assim). */
    fun call(ctx: Context, pkg: String, door: String): String? {
        portOf(door)?.let { p -> return if (LocalPorts.knock(p, 500)) null else "a porta $p não respondeu (fechou ou o app não está rodando)" }
        val i = intent(ctx, pkg, door) ?: return "o Hélio não sabe chamar essa porta"
        if (!resolves(ctx, i, pkg)) return "o app não aceitou o pedido"
        return runCatching { ctx.startActivity(i); null }.getOrElse { "o Android recusou (${it.javaClass.simpleName})" }
    }
}
