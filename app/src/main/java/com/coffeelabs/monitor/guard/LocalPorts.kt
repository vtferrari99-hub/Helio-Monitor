package com.coffeelabs.monitor.guard

import android.content.Context
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.data.LocalPortsLogic
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Teste de portas do celular: tenta conectar em 127.0.0.1, porta por porta (1024 a 65535), e fecha na hora.
 * Não manda nenhum dado e não usa internet (é tudo dentro do aparelho). Leva alguns segundos.
 * Só testa TCP: porta UDP não responde a um teste assim.
 */
object LocalPorts {
    private const val SCAN_EVERY_MS = 6 * 3600_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("localports", Context.MODE_PRIVATE)

    /** Portas abertas no último teste e quando foi (0 = nunca). */
    fun last(ctx: Context): Pair<List<Int>, Long> =
        LocalPortsLogic.decode(prefs(ctx).getString("open", null)) to prefs(ctx).getLong("time", 0L)

    /** Portas que apareceram desde [since] (do registro "nova porta" de cada teste). */
    fun freshSince(ctx: Context, since: Long): List<Int> {
        val p = prefs(ctx)
        return if (p.getLong("freshTime", 0L) >= since) LocalPortsLogic.decode(p.getString("fresh", null)) else emptyList()
    }

    /** Bate numa porta: conectou = tem alguém escutando. */
    fun knock(port: Int, timeoutMs: Int = 200): Boolean = runCatching {
        Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", port), timeoutMs); true }
    }.getOrDefault(false)

    @Volatile var running = false
        private set

    /** Teste completo. [progress] recebe 0–100. Um por vez. */
    @Synchronized fun scan(ctx: Context, progress: (Int) -> Unit = {}): List<Int> {
        running = true
        try {
            val ports = LocalPortsLogic.RANGE
            val total = ports.last - ports.first + 1
            val open = ConcurrentLinkedQueue<Int>()
            val done = AtomicInteger()
            val pool = Executors.newFixedThreadPool(48)
            ports.chunked(256).forEach { chunk ->
                pool.execute {
                    chunk.forEach { p ->
                        if (knock(p)) open += p
                        val d = done.incrementAndGet()
                        if (d % 2048 == 0) progress(d * 100 / total)
                    }
                }
            }
            pool.shutdown()
            pool.awaitTermination(3, TimeUnit.MINUTES)
            val found = open.sorted()
            val p = prefs(ctx)
            val before = LocalPortsLogic.decode(p.getString("open", null))
            val first = p.getLong("time", 0L) == 0L
            val fresh = if (first) emptyList() else LocalPortsLogic.fresh(before, found)
            val now = System.currentTimeMillis()
            p.edit().putString("open", LocalPortsLogic.encode(found)).putLong("time", now).apply()
            if (fresh.isNotEmpty()) p.edit().putString("fresh", LocalPortsLogic.encode(fresh)).putLong("freshTime", now).apply()
            alert(ctx, fresh)
            progress(100)
            return found
        } finally {
            running = false
        }
    }

    /** Porta nova que é de rastreio conhecido (ou ADB pela rede): aviso vermelho. As outras ficam na aba. */
    private fun alert(ctx: Context, fresh: List<Int>) {
        val bad = fresh.filter { LocalPortsLogic.known(it)?.danger == true }
        if (bad.isEmpty()) return
        val installed = runCatching { ctx.packageManager.getInstalledApplications(0).map { it.packageName } }.getOrDefault(emptyList())
        val lines = bad.map { port ->
            val owner = LocalPortsLogic.owner(port, installed)?.let { pkg ->
                runCatching { ctx.packageManager.let { pm -> pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)
            }
            "Porta $port aberta" + (owner?.let { " (provável: $it)" } ?: "") + ": ${LocalPortsLogic.known(port)!!.what}."
        }
        val text = lines.joinToString(" ")
        HelioFirewall.noteRoom(ctx, "🚪 $text")
        HelioPopup.show(
            ctx, "localports:${bad.first()}", "🚪 Porta aberta no celular", text, HelioPopup.Tone.BAD,
            listOf(HelioPopup.Btn.Ask("Ver segundo plano", BgScan.ASK_OPEN)),
            channel = MonitorApp.CHANNEL_CONN,
        )
    }

    /** Pelo monitor: um teste a cada 6 h (rápido e sem internet). */
    fun tick(ctx: Context, now: Long = System.currentTimeMillis()) {
        if (running || now - prefs(ctx).getLong("time", 0L) < SCAN_EVERY_MS) return
        scan(ctx)
    }
}
