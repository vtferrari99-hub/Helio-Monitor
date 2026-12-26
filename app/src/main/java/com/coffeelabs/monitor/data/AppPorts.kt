package com.coffeelabs.monitor.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import com.coffeelabs.monitor.assistant.PortsReport

/**
 * Lê as "portas" de um app instalado: o que ele declara aceitar de outros apps.
 * Só consulta o Android (PackageManager): não abre o app, não manda nada para ele e não usa internet.
 */
object AppPorts {

    /** Portas comuns que o Hélio sabe testar: nome → pedido de exemplo. */
    private fun probes(): List<Pair<String, Intent>> = listOf(
        "Tocar por busca" to Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH),
        "Receber texto ou link compartilhado" to Intent(Intent.ACTION_SEND).setType("text/plain"),
        "Receber imagem compartilhada" to Intent(Intent.ACTION_SEND).setType("image/*"),
        "Abrir número de telefone" to Intent(Intent.ACTION_DIAL, Uri.parse("tel:0")),
        "Escrever mensagem (SMS)" to Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:0")),
        "Escrever e-mail" to Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:a@b.c")),
        "Abrir endereço no mapa" to Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")),
    )

    private val skipWords = setOf("com", "org", "net", "android", "app", "apps", "mobile", "google", "samsung", "www", "the", "for")

    /** Portas abertas lidas do Android + manifesto, com o tamanho de cada lista (-1 = o Android não deixou ler). */
    private data class Open(val list: List<PortsLogic.Open>, val screens: Int, val services: Int, val receivers: Int, val providers: Int)

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Open, List<PortsLogic.Port>>>()

    private fun openOf(ctx: Context, pkg: String): Pair<Open, List<PortsLogic.Port>>? {
        val pm = ctx.packageManager
        val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return null
        val key = "$pkg:${info.lastUpdateTime}"
        cache[key]?.let { return it }
        // cada tipo é lido à parte: em app grande, pedir tudo de uma vez estoura o limite do Android
        fun count(flag: Int, pick: (android.content.pm.PackageInfo) -> Int): Int = runCatching { pick(pm.getPackageInfo(pkg, flag)) }.getOrDefault(-1)
        // quem está aberto: o Android diz (exportado e sem permissão); os filtros de cada um vêm do manifesto
        val open = ArrayList<PortsLogic.Open>()
        val screens = count(PackageManager.GET_ACTIVITIES) { p -> p.activities.orEmpty().filter { it.exported && it.permission == null }.onEach { open += PortsLogic.Open("activity", it.name) }.size }
        val services = count(PackageManager.GET_SERVICES) { p -> p.services.orEmpty().filter { it.exported && it.permission == null }.onEach { open += PortsLogic.Open("service", it.name) }.size }
        val receivers = count(PackageManager.GET_RECEIVERS) { p -> p.receivers.orEmpty().filter { it.exported && it.permission == null }.onEach { open += PortsLogic.Open("receiver", it.name) }.size }
        val providers = count(PackageManager.GET_PROVIDERS) { p ->
            p.providers.orEmpty().filter { it.exported && it.readPermission == null && it.writePermission == null }.onEach { open += PortsLogic.Open("provider", it.name, it.authority) }.size
        }
        if (listOf(screens, services, receivers, providers).all { it < 0 }) return null
        val manifest = runCatching {
            val path = pm.getApplicationInfo(pkg, 0).sourceDir
            java.util.zip.ZipFile(path).use { z -> z.getEntry("AndroidManifest.xml")?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
        }.getOrNull()?.let { runCatching { ManifestLogic.parse(it) }.getOrDefault(emptyList()) }.orEmpty()
        // de fora da loja (nem de fábrica): provedor aberto nele vira 🔴. Atalho de site do Chrome não conta como "de fora".
        val installer = runCatching { installerOf(pm, pkg) }.getOrNull()
        val webApk = isWebApk(pkg, installer)
        val outside = runCatching {
            val ai = pm.getApplicationInfo(pkg, 0)
            val system = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            !system && installer !in Stores.TRUSTED && !webApk
        }.getOrDefault(false)
        val out = Open(open, screens, services, receivers, providers) to PortsLogic.classify(open, manifest, outside, webApk)
        cache[key] = out
        return out
    }

    /** Atalho de site do Chrome ("Adicionar à tela inicial"): pacote gerado pelo Google, instalado pelo Chrome ou pela Play Store. */
    fun isWebApk(pkg: String, installer: String?): Boolean =
        pkg.startsWith(PortsLogic.WEBAPK_PREFIX) && installer in setOf("com.android.chrome", "com.chrome.beta", "com.android.vending")

    /** Instalador do app (null = não sabe). */
    fun installer(ctx: Context, pkg: String): String? = runCatching { installerOf(ctx.packageManager, pkg) }.getOrNull()

    @Suppress("DEPRECATION")
    private fun installerOf(pm: PackageManager, pkg: String): String? =
        if (android.os.Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg)

    /** Só as portas abertas com o risco (para listas com muitos apps, como a aba Segundo plano). Guarda por versão do app. */
    fun ports(ctx: Context, pkg: String): List<PortsLogic.Port> = openOf(ctx, pkg)?.second.orEmpty()

    fun read(ctx: Context, pkg: String, label: String): PortsReport? {
        val pm = ctx.packageManager
        fun accepts(i: Intent): Boolean = runCatching { pm.queryIntentActivities(i.setPackage(pkg), PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty() }.getOrDefault(false)
        val (o, ports) = openOf(ctx, pkg) ?: return null

        val doors = ArrayList<String>()
        probes().forEach { (name, intent) -> if (accepts(intent)) doors += name }
        // links: os exatos do manifesto (dá para chamar); sem manifesto, o Hélio testa os nomes prováveis (nome e pacote)
        val links = PortsLogic.doors(ports)
        if (links.isNotEmpty()) doors += links
        else {
            val guesses = (label.lowercase().split(Regex("[^a-z0-9]+")) + pkg.lowercase().split('.'))
                .filter { it.length in 3..20 && it !in skipWords }.distinct().take(8)
            guesses.filter { s -> accepts(Intent(Intent.ACTION_VIEW, Uri.parse("$s://helio"))) || accepts(Intent(Intent.ACTION_VIEW, Uri.parse("$s:helio"))) }
                .forEach { doors += "Link próprio: $it:" }
        }
        return PortsReport(pkg, label, doors, o.screens, o.services, o.receivers, o.providers, ports)
    }
}
