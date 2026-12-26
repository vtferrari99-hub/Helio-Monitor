package com.coffeelabs.monitor.work

import android.content.Context
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.data.Baseline
import com.coffeelabs.monitor.optimize.ChargeGuard
import com.coffeelabs.monitor.optimize.DrainWatch
import com.coffeelabs.monitor.data.FileCleaner
import com.coffeelabs.monitor.data.StorageAccess
import com.coffeelabs.monitor.data.HistoryDb
import com.coffeelabs.monitor.data.Sample
import com.coffeelabs.monitor.data.SecurityScanner
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.TrustStore
import com.coffeelabs.monitor.data.SystemReader
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt
import com.coffeelabs.monitor.util.HOUR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Roda a cada ~15 min em segundo plano:
 * 1. grava uma amostra (bateria, temperatura, RAM, armazenamento, térmico);
 * 2. dispara alertas de saúde (calor, pouco espaço, bateria gastando rápido) e vigia a carga;
 * 3. compara o estado de segurança com o anterior e avisa sobre mudanças;
 * 4. guarda de rastreadores, se estiver ligada.
 */
class MonitorWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val reader = SystemReader(ctx)
        val db = HistoryDb.get(ctx)
        val alerts = Alerts(ctx)

        try {
            val b = reader.battery()
            val m = reader.memory()
            val s = reader.storage()
            val t = reader.thermal()
            val now = System.currentTimeMillis()

            db.insertSample(
                Sample(now, b.level, b.temperatureC, b.charging, m.usedBytes, m.totalBytes, s.freeBytes, s.totalBytes, t.level)
            )

            // Storage: a mesma amostra entra no histórico longo (cifrada; depois de 30 dias vira um resumo por dia)
            runCatching {
                val ramPct = if (m.totalBytes > 0) m.usedBytes * 100.0 / m.totalBytes else 0.0
                com.coffeelabs.monitor.store.HelioStore.record(
                    com.coffeelabs.monitor.store.StoreLogic.SISTEMA, com.coffeelabs.monitor.store.StoreLogic.KIND_SAMPLE, 0,
                    "Bateria ${b.level}% · ${Fmt.dec(b.temperatureC)} °C · RAM ${Fmt.dec(ramPct, 0)}%",
                    mapOf(
                        "bat" to b.level.toString(), "temp" to String.format(java.util.Locale.US, "%.1f", b.temperatureC),
                        "ram" to String.format(java.util.Locale.US, "%.1f", ramPct), "livre" to s.freeBytes.toString(),
                        "carga" to (if (b.charging) "1" else "0"), "termico" to t.level.toString(),
                    ),
                    now,
                )
            }

            // guarda de rastreadores (só se você ligou): escuta uns 6 s os anúncios de rastreador e avisa se um continua com você
            runCatching { com.coffeelabs.monitor.guard.BtGuard.sweep(ctx) }

            // rotina: hora, tela e total de internet, para aprender o normal e apontar o que foge dele
            runCatching { com.coffeelabs.monitor.guard.RoutineWatch.record(ctx, now) }

            // internet em segundo plano: quem gasta com o app fora da tela (avisa no chat Firewall)
            runCatching { com.coffeelabs.monitor.guard.BgNetWatch.record(ctx, now) }
            // raio-X de rede esquecido (o firewall caiu no meio): termina e devolve o app como estava
            runCatching { com.coffeelabs.monitor.guard.XRay.tick(ctx, now) }
            // portas abertas dentro do celular (a cada 6 h, sem internet) e relatório da madrugada (depois das 6 h)
            runCatching { com.coffeelabs.monitor.guard.LocalPorts.tick(ctx, now) }
            runCatching { com.coffeelabs.monitor.guard.BgScan.tick(ctx, now) }
            // o processo pode ter sido recriado pelo monitor: a vigia de câmera/microfone volta junto
            runCatching { com.coffeelabs.monitor.guard.CamMicWatch.start(ctx) }

            // RAM e apps ativos: base da estimativa de quais apps pesam na memória
            runCatching { com.coffeelabs.monitor.optimize.RamWatch.record(ctx, m.usedBytes, m.totalBytes, now) }

            // carga saudável: começa a vigiar quando está na tomada
            if (b.charging) ChargeGuard.start(ctx)

            // consumo fora do normal
            val drain = DrainWatch.status(ctx)
            if (drain.abnormal) {
                val who = if (drain.suspects.isEmpty()) "" else " Suspeitos: ${drain.suspects.joinToString { it.label }}."
                alerts.raise(
                    "drain", Severity.MEDIUM, "Bateria gastando rápido",
                    "Caindo ${Fmt.dec(drain.nowRate ?: 0.0)}%/h" +
                        (drain.normalRate?.let { ", seu normal é ${Fmt.dec(it)}%/h" } ?: "") + ".$who Abra Otimizar para ver.",
                    cooldownMs = 3 * HOUR,
                )
            }

            val limit = ctx.getSharedPreferences("assistant", Context.MODE_PRIVATE).getInt("temp_alert", 45)
            if (b.temperatureC >= limit) {
                alerts.raise(
                    "temp", Severity.HIGH, "Bateria quente",
                    "Temperatura em ${Fmt.dec(b.temperatureC)} °C. Tire da capinha, pare jogos/carregamento rápido e deixe esfriar."
                )
            }
            // alertas que você criou conversando com o Hélio
            for (r in HelioMemory.get(ctx).rules()) {
                val now = when (r.metric) {
                    "ram" -> if (m.totalBytes > 0) m.usedBytes * 100.0 / m.totalBytes else continue
                    "bateria" -> b.level.toDouble()
                    "espaco" -> if (r.unit == "%") (if (s.totalBytes > 0) s.freeBytes * 100.0 / s.totalBytes else continue) else s.freeBytes / 1_073_741_824.0
                    else -> continue
                }
                val hit = if (r.op == ">") now > r.value else now < r.value
                if (hit) {
                    alerts.raise(
                        "rule:${r.id}", Severity.MEDIUM, "Seu alerta: ${r.describe()}",
                        "Agora: ${Fmt.dec(now)}${r.unit}. Pergunte ao Hélio para ver o gráfico.",
                        cooldownMs = 3 * HOUR,
                    )
                }
            }

            if (t.level >= PowerManager.THERMAL_STATUS_SEVERE) {
                alerts.raise("thermal", Severity.HIGH, "Aparelho superaquecendo", "Estado térmico: ${t.status}. O sistema já está reduzindo desempenho.")
            }
            if (s.totalBytes > 0 && s.freeBytes * 100 / s.totalBytes < 10) {
                alerts.raise(
                    "storage", Severity.MEDIUM, "Armazenamento quase cheio",
                    "Restam ${Fmt.bytes(s.freeBytes)}. Veja a aba Otimizar para liberar espaço.",
                    cooldownMs = DAY
                )
            }
            if (m.lowMemory) {
                alerts.raise("ram", Severity.LOW, "Pouca RAM livre", "Disponível: ${Fmt.bytes(m.availBytes)}.", cooldownMs = HOUR, notify = false)
            }

            val changes = Baseline(ctx).diffAndSave(SecurityScanner(ctx).currentState()) +
                TrustStore.checkChanges(ctx)
            for (c in changes) {
                alerts.raise(c.key, c.severity, c.title, c.message, cooldownMs = 0)
                // app ganhou acesso poderoso: o Hélio pergunta no chat se você conhece
                TrustStore.askFromChange(ctx, c)
                // guarda de instalação ligada: app novo vira aviso forte com "Desinstalar"
                if (c.key.startsWith("install:")) com.coffeelabs.monitor.guard.InstallGuard.onInstalled(ctx, c.key.removePrefix("install:"))
            }

            // backup das memórias no Drive: só fala com a internet se estiver conectado e algo tiver mudado
            runCatching { com.coffeelabs.monitor.brain.DriveBackup.auto(ctx) }
            // Wallet (1.2.0): chegou SOL ou USDC na sua carteira? (só com o conector Rede Solana ligado)
            com.coffeelabs.monitor.store.WalletWatch.check(ctx, alerts)
            // Wallet (1.4.0): o preço do SOL bateu um alvo da regra do bot? (só avisa; trocar é com a digital, na tela)
            com.coffeelabs.monitor.store.WalletBotStore.check(ctx, alerts)
            com.coffeelabs.monitor.store.BotStrategyStore.check(ctx, alerts) // 1.7.0: bots que compram (só lê velas; nunca assina)

            db.prune(now)
            com.coffeelabs.monitor.store.HelioStore.maintain(now)
            if (StorageAccess.granted(ctx)) {
                FileCleaner(ctx).purge(FileCleaner.TRASH_DAYS * DAY)
                // monitor de arquivos: compara com a última foto (a cada 3 h) e avisa se algo estranho apareceu
                runCatching { com.coffeelabs.monitor.guard.FileWatch.maybeScan(ctx) }
            }
            // quarentena: o que passou de 7 dias some de vez
            com.coffeelabs.monitor.guard.FileWatch.purgeOld(ctx)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
