package com.coffeelabs.monitor.optimize

import android.content.Context
import android.os.PowerManager
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.CleanScan
import com.coffeelabs.monitor.data.Perms
import com.coffeelabs.monitor.data.SystemReader
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt

/** O que tocar para resolver um passo. */
enum class OptAction { NONE, USAGE_ACCESS, APP_BATTERY, CHARGE_ON, BACKGROUND, REVIEW_UNUSED, APP_STORAGE, OPEN_CLEANER }

data class OptStep(
    val id: String,
    val title: String,
    val ok: Boolean,
    val detail: String,
    val action: OptAction = OptAction.NONE,
    val actionLabel: String = "",
    val packageName: String? = null,
)

data class OptReport(val steps: List<OptStep>, val unused: List<AppEntry>) {
    val okCount get() = steps.count { it.ok }
}

/**
 * "Otimizar agora": passa por bateria, carga, apps parados, cache e arquivos
 * e diz o que está bom e o que dá para melhorar, com um toque em cada item.
 * O Android não deixa um app mexer em outros sozinho, então cada ação abre a tela certa.
 */
object Optimizer {

    fun unusedApps(ctx: Context, apps: List<AppEntry>): List<AppEntry> {
        val now = System.currentTimeMillis()
        return apps.filter { a ->
            val last = a.lastUsed ?: 0L
            !a.isSystem && a.packageName != ctx.packageName &&
                now - a.firstInstall > 30 * DAY && (last == 0L || now - last > 30 * DAY)
        }.sortedByDescending { it.sizeBytes ?: 0L }
    }

    fun run(ctx: Context, apps: List<AppEntry>, clean: CleanScan?): OptReport {
        val steps = mutableListOf<OptStep>()
        val usage = Perms.hasUsageAccess(ctx)

        // 1. consumo de bateria
        val drain = DrainWatch.status(ctx)
        steps += when {
            drain.abnormal -> {
                val top = drain.suspects.firstOrNull()
                OptStep(
                    "drain", "Consumo de bateria", false,
                    "Caindo ${Fmt.dec(drain.nowRate ?: 0.0)}%/h" +
                        (drain.normalRate?.let { " (seu normal é ${Fmt.dec(it)}%/h)" } ?: "") +
                        (if (drain.suspects.isNotEmpty()) ". Suspeitos: ${drain.suspects.joinToString { it.label }}." else "."),
                    if (top != null) OptAction.APP_BATTERY else if (!usage) OptAction.USAGE_ACCESS else OptAction.NONE,
                    if (top != null) "Restringir ${top.label}" else if (!usage) "Liberar acesso ao uso" else "",
                    top?.packageName,
                )
            }
            drain.nowRate == null && drain.normalRate == null ->
                OptStep("drain", "Consumo de bateria", true, "Ainda juntando histórico. Em algumas horas eu sei o seu normal.")
            else -> OptStep(
                "drain", "Consumo de bateria", true,
                "Normal" + ((drain.nowRate ?: drain.normalRate)?.let { ": ${Fmt.dec(it)}%/h" } ?: "") + ".",
            )
        }

        // 2. carga saudável
        steps += if (ChargeGuard.enabled(ctx)) {
            OptStep("charge", "Carga saudável", true, "Aviso para tirar da tomada em ${ChargeGuard.limit(ctx)}%.")
        } else {
            OptStep("charge", "Carga saudável", false, "Ligue o aviso de 80%: carregar sempre até 100% gasta a bateria mais rápido.", OptAction.CHARGE_ON, "Ligar aviso")
        }

        // 3. Monitor Hub livre para rodar em segundo plano (senão os avisos atrasam)
        val pmgr = ctx.getSystemService(PowerManager::class.java)
        val free = pmgr?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        steps += OptStep(
            "bg", "Avisos em segundo plano", free,
            if (free) "O Hélio pode checar o celular mesmo fechado." else "O Android pode atrasar os avisos. Libere o Hélio para rodar em segundo plano.",
            if (free) OptAction.NONE else OptAction.BACKGROUND, if (free) "" else "Liberar",
        )

        // 4. apps parados
        val unused = if (usage) unusedApps(ctx, apps) else emptyList()
        steps += when {
            !usage -> OptStep("unused", "Apps parados", false, "Libere o acesso ao uso para eu achar apps que você não abre.", OptAction.USAGE_ACCESS, "Liberar acesso")
            unused.isEmpty() -> OptStep("unused", "Apps parados", true, "Nenhum app esquecido há mais de 30 dias.")
            else -> OptStep(
                "unused", "Apps parados", false,
                "${unused.size} apps sem uso há 30+ dias ocupando ${Fmt.bytes(unused.sumOf { it.sizeBytes ?: 0L })}.",
                OptAction.REVIEW_UNUSED, "Revisar",
            )
        }

        // 5. cache
        val cached = apps.filter { (it.cacheBytes ?: 0L) > 0 }.sortedByDescending { it.cacheBytes ?: 0L }
        val cacheTotal = cached.sumOf { it.cacheBytes ?: 0L }
        val topCache = cached.firstOrNull()
        steps += if (topCache != null && cacheTotal > 1L * 1024 * 1024 * 1024) {
            OptStep(
                "cache", "Cache dos apps", false,
                "${Fmt.bytes(cacheTotal)} em cache. O maior é ${topCache.label} (${Fmt.bytes(topCache.cacheBytes)}).",
                OptAction.APP_STORAGE, "Limpar ${topCache.label}", topCache.packageName,
            )
        } else {
            OptStep("cache", "Cache dos apps", true, if (cached.isEmpty()) "Nada acumulado (ou sem acesso ao uso)." else "${Fmt.bytes(cacheTotal)} no total, tudo bem.")
        }

        // 6. armazenamento e arquivos
        val st = SystemReader(ctx).storage()
        val freePct = if (st.totalBytes > 0) st.freeBytes * 100 / st.totalBytes else 100
        val extra = clean?.let { it.dupBytes + it.oldBytes } ?: 0L
        steps += when {
            clean == null -> OptStep(
                "files", "Arquivos duplicados e antigos", freePct >= 15,
                "Livre: ${Fmt.bytes(st.freeBytes)} ($freePct%). Ainda não procurei duplicados.",
                OptAction.OPEN_CLEANER, "Procurar",
            )
            extra > 200L * 1024 * 1024 -> OptStep(
                "files", "Arquivos duplicados e antigos", false,
                "Dá para liberar até ${Fmt.bytes(extra)}. Livre agora: ${Fmt.bytes(st.freeBytes)}.",
                OptAction.OPEN_CLEANER, "Revisar",
            )
            else -> OptStep("files", "Arquivos duplicados e antigos", freePct >= 15, "Pouca coisa repetida. Livre: ${Fmt.bytes(st.freeBytes)} ($freePct%).")
        }

        // 7. RAM: o Android cuida sozinho; só explicamos
        val m = SystemReader(ctx).memory()
        steps += OptStep(
            "ram", "Memória RAM", !m.lowMemory,
            if (m.lowMemory) "Pouca RAM livre agora. Feche jogos ou apps pesados que não está usando."
            else "Uso normal. O Android gerencia a RAM sozinho; \"limpar RAM\" só faria os apps abrirem de novo e gastar mais bateria.",
        )
        return OptReport(steps, unused)
    }
}
