package com.coffeelabs.monitor.guard

import android.content.Context
import android.content.pm.ApplicationInfo
import android.database.ContentObserver
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import com.coffeelabs.monitor.BuildConfig
import com.coffeelabs.monitor.data.Baseline
import com.coffeelabs.monitor.data.IntegrityFacts
import com.coffeelabs.monitor.data.PowerApp
import com.coffeelabs.monitor.data.SecurityScanner
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.ShieldLogic
import com.coffeelabs.monitor.data.Threat
import com.coffeelabs.monitor.data.TrustStore
import com.coffeelabs.monitor.work.Alerts
import java.io.File

/**
 * Escudo da Wallet (1.14.0), o lado Android de [ShieldLogic].
 *
 * - [gate]: chamado antes de abrir a frase secreta (assinar, trocar, ligar rede, ver as palavras). Com ameaça, não abre.
 * - [allow]: "conheço este app" para a Wallet. Quem chama já pediu a digital: um app de acessibilidade consegue tocar
 *   num botão por você, mas não passa na sua digital.
 * - [watch]: acessibilidade ou leitor de notificações ligado → o Hélio confere NA HORA (antes só a cada ~15 min),
 *   avisa e, se for ameaça para a Wallet, tranca a Wallet aberta.
 * - [checkSelf]: ao abrir o app, o Hélio confere a si mesmo; se não estiver inteiro, tranca a Wallet e as Gavetas e avisa.
 */
object WalletShield {
    private const val PREFS = "helio_wallet_shield"
    @Volatile private var hooksCache: List<String>? = null
    @Volatile private var hooksAt = 0L
    private const val HOOKS_TTL = 60_000L
    @Volatile private var observer: ContentObserver? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun allowed(ctx: Context): Set<String> = prefs(ctx).getStringSet("allowed", emptySet()).orEmpty().toSet()

    /** Libera o app para a Wallet (quem chama já pediu a digital). */
    fun allow(ctx: Context, t: Threat) {
        val k = t.allowKey ?: return
        prefs(ctx).edit().putStringSet("allowed", (allowed(ctx) + k).toList().takeLast(40).toSet()).apply()
    }

    private fun label(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).loadLabel(ctx.packageManager).toString() }.getOrDefault(pkg)

    private fun power(ctx: Context, pkgs: Set<String>): List<PowerApp> = pkgs.map { pkg ->
        val sys = runCatching { (ctx.packageManager.getApplicationInfo(pkg, 0).flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0 }.getOrDefault(false)
        PowerApp(pkg, label(ctx, pkg), sys, TrustStore.certHash(ctx, pkg))
    }

    /** Ganchos dentro do Hélio (lê o mapa de memória e as threads; guarda por 1 minuto). */
    fun hooks(force: Boolean = false): List<String> {
        val now = System.currentTimeMillis()
        hooksCache?.let { if (!force && now - hooksAt < HOOKS_TTL) return it }
        val maps = runCatching { File("/proc/self/maps").readText() }.getOrDefault("")
        val threads = runCatching {
            File("/proc/self/task").listFiles().orEmpty().mapNotNull { runCatching { File(it, "comm").readText().trim() }.getOrNull() }
        }.getOrDefault(emptyList())
        val classes = listOf("de.robv.android.xposed.XposedBridge", "de.robv.android.xposed.XposedHelpers").filter { n ->
            runCatching { Class.forName(n, false, ClassLoader.getSystemClassLoader()); true }.getOrDefault(false)
        }
        val stack = Throwable().stackTrace.map { it.className }
        return ShieldLogic.hooks(maps, threads, classes, stack).also { hooksCache = it; hooksAt = now }
    }

    fun facts(ctx: Context, forceHooks: Boolean = false): IntegrityFacts = IntegrityFacts(
        certSha256 = TrustStore.certHash(ctx, ctx.packageName),
        release = !BuildConfig.DEBUG,
        debugger = Debug.isDebuggerConnected() || Debug.waitingForDebugger(),
        debuggable = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        hooks = hooks(forceHooks),
    )

    fun threats(ctx: Context, forceHooks: Boolean = false): List<Threat> = runCatching {
        val sc = SecurityScanner(ctx)
        ShieldLogic.threats(ctx.packageName, power(ctx, sc.accessibilityPackages()), power(ctx, sc.adminPackages()), allowed(ctx), facts(ctx, forceHooks))
    }.getOrDefault(emptyList())

    /** null = pode abrir a frase. Senão, a frase do porquê (vira a mensagem na tela). */
    fun gate(ctx: Context): String? = ShieldLogic.gateText(threats(ctx))

    /** Integridade do Hélio para as Gavetas (só assinatura, depurador e ganchos). null = pode abrir. */
    fun integrityProblem(ctx: Context): String? =
        ShieldLogic.integrityOnly(threats(ctx)).firstOrNull()?.let { "Gavetas trancadas: ${it.title.replaceFirstChar { c -> c.lowercase() }}. ${it.detail}" }

    /** Ao abrir o app (fora da thread principal): Hélio não inteiro → tranca Wallet e Gavetas e avisa. */
    fun checkSelf(ctx: Context) {
        runCatching {
            val bad = ShieldLogic.integrityOnly(threats(ctx, forceHooks = true))
            if (bad.isEmpty()) return
            com.coffeelabs.monitor.assistant.WalletBus.lock()
            com.coffeelabs.monitor.store.HelioVault.lock()
            runCatching { com.coffeelabs.monitor.store.SubWalletStore.init(ctx); com.coffeelabs.monitor.store.SubWalletStore.lockAll("o Hélio não está inteiro") }
            runCatching { com.coffeelabs.monitor.store.ReceiveSlotStore.init(ctx); com.coffeelabs.monitor.store.ReceiveSlotStore.dropKeys() }
            val a = Alerts(ctx)
            bad.forEach { t -> a.raise("shield:${t.kind.name}", Severity.HIGH, t.title, t.detail + " Tranquei a Wallet e as Gavetas.", cooldownMs = 6 * 3_600_000L) }
        }
    }

    /**
     * Fica de olho, enquanto o Hélio estiver vivo, nos ajustes de Acessibilidade e de leitores de notificação.
     * Mudou → confere na hora pelo mesmo caminho do monitor (Baseline), avisa e, se for ameaça, tranca a Wallet.
     */
    fun watch(ctx: Context) {
        if (observer != null) return
        val app = ctx.applicationContext
        val th = HandlerThread("helio-shield").apply { start() }
        val h = Handler(th.looper)
        val run = Runnable { onSettingsChanged(app) }
        val o = object : ContentObserver(h) {
            override fun onChange(selfChange: Boolean) { h.removeCallbacks(run); h.postDelayed(run, 1_500) }
        }
        runCatching {
            app.contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, o)
            app.contentResolver.registerContentObserver(Settings.Secure.getUriFor("enabled_notification_listeners"), false, o)
            observer = o
        }
    }

    private fun onSettingsChanged(ctx: Context) {
        runCatching {
            val changes = Baseline(ctx).diffAndSave(SecurityScanner(ctx).currentState())
            if (changes.isNotEmpty()) {
                val a = Alerts(ctx)
                for (c in changes) {
                    a.raise(c.key, c.severity, c.title, c.message, cooldownMs = 0)
                    TrustStore.askFromChange(ctx, c)
                }
            }
            if (threats(ctx).isNotEmpty()) com.coffeelabs.monitor.assistant.WalletBus.lock()
        }
    }
}
