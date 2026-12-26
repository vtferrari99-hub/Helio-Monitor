package com.coffeelabs.monitor.guard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import com.coffeelabs.monitor.data.AppPorts
import com.coffeelabs.monitor.data.ConnTestLogic
import com.coffeelabs.monitor.data.ConnTestLogic.Probe
import com.coffeelabs.monitor.data.ConnTestLogic.Result
import com.coffeelabs.monitor.data.LocalPortsLogic
import com.coffeelabs.monitor.data.PortsLogic
import com.coffeelabs.monitor.data.Stores
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * "Testar conexão com o app X": o Hélio tenta se conectar às portas abertas do app, sem fazer o app agir.
 * - Provedor de dados: uma leitura (só conta as linhas; não lê, não mostra e não guarda o conteúdo).
 * - Serviço: pede a conexão ao Android sem acordar o serviço (sem BIND_AUTO_CREATE) e solta na hora; nada é enviado.
 * - Porta conhecida no celular: bate e fecha.
 * Receptores e telas não são acionados. Precisa ser chamado com o Hélio na tela.
 */
object AppConnect {

    private const val TIMEOUT_MS = 3_000L

    /** Leitura de um provedor, com tempo máximo (um provedor travado não segura o Hélio). */
    private fun read(ctx: Context, authority: String): Probe {
        val name = authority.take(60)
        val pool = Executors.newSingleThreadExecutor()
        return try {
            pool.submit<Probe> {
                try {
                    val c = ctx.contentResolver.query(Uri.parse("content://$authority"), null, null, null, null)
                    if (c == null) Probe("provider", name, Result.EMPTY)
                    else c.use { Probe("provider", name, if (it.count > 0 || it.columnCount > 0) Result.RESPONDED else Result.EMPTY, rows = it.count) }
                } catch (e: SecurityException) {
                    Probe("provider", name, Result.REFUSED)
                } catch (e: Exception) {
                    Probe("provider", name, Result.ERROR, note = e.javaClass.simpleName)
                }
            }.get(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            Probe("provider", name, Result.ERROR, note = "sem resposta")
        } finally {
            pool.shutdownNow()
        }
    }

    /** Pede a conexão a um serviço e solta na hora. Sem BIND_AUTO_CREATE: o serviço não é acordado por causa do teste. */
    private fun bind(ctx: Context, pkg: String, cls: String): Probe {
        val name = cls.substringAfterLast('.')
        val conn = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName?, b: IBinder?) {}
            override fun onServiceDisconnected(n: ComponentName?) {}
        }
        return try {
            val ok = ctx.bindService(Intent().setComponent(ComponentName(pkg, cls)), conn, 0)
            runCatching { ctx.unbindService(conn) }
            Probe("service", name, if (ok) Result.ACCEPTS else Result.REFUSED)
        } catch (e: SecurityException) {
            Probe("service", name, Result.REFUSED)
        } catch (e: Exception) {
            Probe("service", name, Result.REFUSED, note = e.javaClass.simpleName)
        }
    }

    fun run(ctx: Context, pkg: String, label: String): ConnTestLogic.Report? {
        val pm = ctx.packageManager
        val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        val installer = AppPorts.installer(ctx, pkg)
        val webApk = AppPorts.isWebApk(pkg, installer)
        val system = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
        val outside = !system && installer !in Stores.TRUSTED && !webApk
        val probes = ArrayList<Probe>()

        // provedores de dados abertos sem permissão: uma leitura em cada endereço
        runCatching { pm.getPackageInfo(pkg, PackageManager.GET_PROVIDERS).providers.orEmpty() }.getOrDefault(emptyArray())
            .filter { it.exported && it.readPermission == null }
            .flatMap { p -> p.authority.orEmpty().split(';').filter { it.isNotBlank() } }
            .take(8).forEach { probes += read(ctx, it) }
        // serviços abertos sem permissão: conecta e solta
        runCatching { pm.getPackageInfo(pkg, PackageManager.GET_SERVICES).services.orEmpty() }.getOrDefault(emptyArray())
            .filter { it.exported && it.permission == null }
            .take(8).forEach { probes += bind(ctx, pkg, it.name) }
        // receptores, telas sem filtro e links: só entram na conta (não aciono)
        AppPorts.ports(ctx, pkg).forEach { p ->
            when {
                p.kind == "Receptor" && p.risk != PortsLogic.Risk.LOW -> probes += Probe("receiver", p.detail, Result.COUNTED)
                p.what == "Tela aberta sem filtro" -> probes += Probe("screen", p.detail, Result.COUNTED)
                p.what == "Abre por link próprio" || p.what == "Abre por link da web" || p.what == "Páginas do site no atalho" -> probes += Probe("link", p.detail, Result.COUNTED)
            }
        }
        // porta conhecida aberta no celular, se o dono for esse app
        val installed = runCatching { pm.getInstalledApplications(0).map { it.packageName } }.getOrDefault(emptyList())
        LocalPorts.last(ctx).first.filter { LocalPortsLogic.owner(it, installed) == pkg }.forEach { port ->
            probes += Probe("port", port.toString(), if (LocalPorts.knock(port, 500)) Result.OPEN else Result.CLOSED)
        }
        return ConnTestLogic.report(label, probes, outside, webApk)
    }
}
