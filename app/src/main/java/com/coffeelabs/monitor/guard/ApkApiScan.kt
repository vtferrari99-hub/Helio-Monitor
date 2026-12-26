package com.coffeelabs.monitor.guard

import android.content.Context
import android.content.pm.PackageManager
import com.coffeelabs.monitor.data.ApiScanLogic
import java.util.zip.ZipFile

/**
 * Lê o APK instalado de um app (e as partes dele) e procura kits de terceiros e endereços de servidor no código.
 * Só leitura, no próprio celular. Guarda o resultado por versão do app (refaz quando o app atualiza).
 */
object ApkApiScan {

    /** Um .dex maior que isso é pulado (e o resultado fica marcado como parcial). */
    private const val MAX_DEX = 64L * 1024 * 1024
    /** Teto de leitura por app. */
    private const val MAX_TOTAL = 400L * 1024 * 1024

    private val cache = java.util.concurrent.ConcurrentHashMap<String, ApiScanLogic.Result>()

    fun scan(ctx: Context, pkg: String): ApiScanLogic.Result? {
        val pm = ctx.packageManager
        val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return null
        val ai = info.applicationInfo ?: return null
        val key = "$pkg:${info.longVersionCode}:${info.lastUpdateTime}"
        cache[key]?.let { return it }
        val files = listOfNotNull(ai.sourceDir) + ai.splitSourceDirs.orEmpty().toList()
        var total = 0L
        var partial = false
        val dexes = sequence {
            for (path in files) {
                val zip = runCatching { ZipFile(path) }.getOrNull() ?: continue
                zip.use { z ->
                    val entries = z.entries().toList()
                    // código guardado compactado em outro formato (alguns apps grandes): não dá para ler tudo
                    if (entries.any { e -> e.name.endsWith(".spk") || e.name.endsWith(".dex.xz") || e.name.endsWith(".dex.jar") || e.name.contains("secondary-program-dex") }) partial = true
                    for (e in entries.filter { Regex("classes\\d*\\.dex").matches(it.name) }) {
                        val size = e.size
                        if (size <= 0 || size > MAX_DEX || total + size > MAX_TOTAL) { partial = true; continue }
                        total += size
                        val bytes = runCatching { z.getInputStream(e).use { it.readBytes() } }.getOrNull() ?: continue
                        yield(bytes)
                    }
                }
            }
        }
        val r = ApiScanLogic.scan(dexes)
        val out = r.copy(partial = r.partial || partial)
        cache[key] = out
        return out
    }

    /** O app está instalado? (para não ler um pacote que sumiu) */
    fun installed(ctx: Context, pkg: String): Boolean = runCatching { ctx.packageManager.getPackageInfo(pkg, PackageManager.GET_META_DATA); true }.getOrDefault(false)
}
