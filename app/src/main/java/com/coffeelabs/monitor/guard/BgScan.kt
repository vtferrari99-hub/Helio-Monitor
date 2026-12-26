package com.coffeelabs.monitor.guard

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.PowerManager
import android.os.Process
import com.coffeelabs.monitor.data.BgLogic
import com.coffeelabs.monitor.data.BgNetLogic
import com.coffeelabs.monitor.data.CamMicLogic
import com.coffeelabs.monitor.data.LocalPortsLogic
import com.coffeelabs.monitor.data.Perms
import java.util.Calendar

/**
 * Junta o que cada app fez fora da tela (aba "Segundo plano"). Só lê o que o Android já anota: nada sai do celular.
 *  - internet fora da tela: contadores de rede (mesma leitura da vigia [BgNetWatch]);
 *  - tempo escondido: serviços em primeiro plano registrados no acesso ao uso;
 *  - última vez aberto, liga com o celular, sem limite de bateria, portas conhecidas do teste de portas.
 */
object BgScan {
    /** Pergunta fixa que os avisos podem mandar (abre a aba). */
    const val ASK_OPEN = "abrir segundo plano"

    // tipos de evento do acesso ao uso (constantes públicas a partir do Android 10)
    private const val FGS_START = 19
    private const val FGS_STOP = 20

    private fun sixAm(now: Long) = Calendar.getInstance().apply {
        timeInMillis = now; set(Calendar.HOUR_OF_DAY, 6); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Tempo de serviço em primeiro plano por pacote entre [start] e [end]: (total, parte de 0–6 h). */
    private fun fgs(ctx: Context, start: Long, end: Long, nightEnd: Long): Map<String, Pair<Long, Long>> {
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val ev = runCatching { usm.queryEvents(start, end) }.getOrNull() ?: return emptyMap()
        val open = HashMap<String, Long>()
        val total = HashMap<String, Long>()
        val night = HashMap<String, Long>()
        fun add(pkg: String, a: Long, b: Long) {
            if (b <= a) return
            total[pkg] = (total[pkg] ?: 0L) + (b - a)
            val n = minOf(b, nightEnd) - a
            if (n > 0) night[pkg] = (night[pkg] ?: 0L) + n
        }
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            when (e.eventType) {
                FGS_START -> if (e.packageName !in open) open[e.packageName] = e.timeStamp
                FGS_STOP -> open.remove(e.packageName)?.let { add(e.packageName, it, e.timeStamp) }
            }
        }
        // ainda rodando agora
        open.forEach { (p, t) -> add(p, t, end) }
        return total.mapValues { (p, t) -> t to (night[p] ?: 0L) }
    }

    /** Última vez que cada app esteve na tela (60 dias). */
    private fun lastUsed(ctx: Context, now: Long): Map<String, Long> {
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        return runCatching {
            usm.queryAndAggregateUsageStats(now - 60 * BgLogic.DAY, now).mapValues { (_, s) ->
                if (android.os.Build.VERSION.SDK_INT >= 29 && s.lastTimeVisible > 0) s.lastTimeVisible else s.lastTimeUsed
            }
        }.getOrDefault(emptyMap())
    }

    /** Apps que se registram para ligar junto com o celular. */
    private fun bootApps(ctx: Context): Set<String> = runCatching {
        ctx.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), 0).mapNotNull { it.activityInfo?.packageName }.toSet()
    }.getOrDefault(emptySet())

    /**
     * O retrato de agora, um item por app com algum sinal fora da tela. [system] = incluir apps do sistema.
     * Vazio sem acesso ao uso (a tela explica).
     */
    fun collect(ctx: Context, system: Boolean = false, now: Long = System.currentTimeMillis()): List<BgLogic.App> {
        if (!Perms.hasUsageAccess(ctx)) return emptyList()
        val pm = ctx.packageManager
        val day0 = BgNetWatch.dayStart(now)
        val six = minOf(sixAm(now), now)
        val today = BgNetWatch.background(ctx, day0, now)
        val night = if (six > day0) BgNetWatch.background(ctx, day0, six) else emptyMap()
        val fg = fgs(ctx, day0, now, six)
        val used = lastUsed(ctx, now)
        val boot = bootApps(ctx)
        val power = ctx.getSystemService(PowerManager::class.java)
        val cut = HelioFirewall.blocked(ctx) + HelioFirewall.bgOnly(ctx)
        // média dos dias anteriores (o que a vigia de internet guardou)
        val days = BgNetLogic.decode(BgNetWatch.prefs(ctx).getString("days", null))
        val todayKey = Calendar.getInstance().apply { timeInMillis = now }.let { it.get(Calendar.YEAR) * 10_000 + (it.get(Calendar.MONTH) + 1) * 100 + it.get(Calendar.DAY_OF_MONTH) }
        val prevDays = days[""].orEmpty().keys.filter { it != todayKey }
        // portas conhecidas do último teste, com dono instalado
        val installed = runCatching { pm.getInstalledApplications(0).map { it.packageName } }.getOrDefault(emptyList())
        val portsOf = HashMap<String, MutableList<Int>>()
        LocalPorts.last(ctx).first.forEach { p -> LocalPortsLogic.owner(p, installed)?.let { portsOf.getOrPut(it) { mutableListOf() } += p } }

        val uids = (today.keys + night.keys).filter { it >= Process.FIRST_APPLICATION_UID }
        val pkgs = LinkedHashSet<String>()
        uids.forEach { uid -> pm.getPackagesForUid(uid)?.firstOrNull()?.let { pkgs += it } }
        pkgs += fg.keys
        pkgs += portsOf.keys
        pkgs += days.keys.filter { it.isNotEmpty() }
        pkgs.remove(ctx.packageName)

        return pkgs.mapNotNull { pkg ->
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            val sys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (sys && !system) return@mapNotNull null
            if (info.uid < Process.FIRST_APPLICATION_UID) return@mapNotNull null
            val avg = if (prevDays.isEmpty()) 0L else prevDays.sumOf { days[pkg]?.get(it) ?: 0L } / prevDays.size
            val f = fg[pkg]
            val a = BgLogic.App(
                pkg = pkg,
                label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(pkg),
                system = sys,
                bgToday = today[info.uid] ?: 0L,
                bgAvg = avg,
                night = night[info.uid] ?: 0L,
                fgsMs = f?.first ?: 0L,
                nightFgsMs = f?.second ?: 0L,
                lastUsed = used[pkg] ?: 0L,
                boot = pkg in boot,
                noLimit = runCatching { power?.isIgnoringBatteryOptimizations(pkg) == true }.getOrDefault(false),
                ports = portsOf[pkg].orEmpty(),
                cut = pkg in cut,
            )
            // portas abertas a outros apps (manifesto), só para quem aparece na aba
            a.takeIf { BgLogic.relevant(it) }?.let { r -> r.copy(openPorts = runCatching { com.coffeelabs.monitor.data.AppPorts.ports(ctx, pkg) }.getOrDefault(emptyList())) }
        }
    }

    // ---------- relatório da madrugada: uma vez por dia, na primeira rodada depois das 6 h ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("bgscan", Context.MODE_PRIVATE)

    /** Último relatório (para o topo da aba): (dia yyyyMMdd, texto). */
    fun lastReport(ctx: Context): Pair<Int, String>? {
        val p = prefs(ctx)
        val t = p.getString("report", null) ?: return null
        return p.getInt("reportDay", 0) to t
    }

    /** Chamado pelo monitor a cada rodada: depois das 6 h, uma vez por dia, monta e avisa (se houver algo). */
    fun tick(ctx: Context, now: Long = System.currentTimeMillis()) {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        if (c.get(Calendar.HOUR_OF_DAY) < 6) return
        val key = c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
        val p = prefs(ctx)
        if (p.getInt("doneDay", 0) == key) return
        p.edit().putInt("doneDay", key).apply()
        if (!Perms.hasUsageAccess(ctx)) return
        val day0 = BgNetWatch.dayStart(now)
        val six = sixAm(now)
        val camMic = CamMicWatch.events(ctx, now).count { it.time in day0 until six && it.level == CamMicLogic.Level.BAD }
        val newPorts = LocalPorts.freshSince(ctx, day0)
        val text = BgLogic.nightReport(collect(ctx, system = false, now = now), camMic, newPorts)
        p.edit().putInt("reportDay", key).putString("report", text ?: "Madrugada tranquila: nenhum app mexeu escondido entre 0 h e 6 h.").apply()
        if (text == null) return
        HelioFirewall.noteRoom(ctx, "🌅 $text")
        // 1.86.0: madrugada calma fica só no chat Firewall; com câmera/microfone escondidos ou porta nova, vai para a barra
        val kind = com.coffeelabs.monitor.data.FwAlert.madrugada(camMic, newPorts.size)
        HelioFirewall.alert(
            ctx, kind, "bgscan:noite", "🌅 Relatório da madrugada", text,
            if (kind.risk) HelioPopup.Tone.WARN else HelioPopup.Tone.INFO,
            listOf(HelioPopup.Btn.Ask("Ver segundo plano", ASK_OPEN)),
        )
    }
}
