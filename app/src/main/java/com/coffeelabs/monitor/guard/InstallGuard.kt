package com.coffeelabs.monitor.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.coffeelabs.monitor.data.Stores
import com.coffeelabs.monitor.data.TrustStore

/**
 * Guarda de instalação: com ela ligada, cada app novo instalado vira aviso na hora,
 * com botão para desinstalar, e o Hélio pergunta se foi você.
 *
 * Observação honesta: o Android não deixa um app comum PROIBIR instalações.
 * Quem bloqueia de verdade é o "Bloqueador automático" da Samsung (o Hélio abre a tela dele),
 * que barra apps de fora da Play Store / Galaxy Store.
 */
object InstallGuard {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_install_guard", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", false)

    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("on", on).apply()
    }

    @Volatile private var receiver: BroadcastReceiver? = null

    /** Ouve instalações enquanto o Hélio está vivo (o monitor de 15 min cobre o resto). */
    fun listen(ctx: Context) {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val pkg = i.data?.schemeSpecificPart ?: return
                // app que você aprovou na análise do APK: lembrete do Bloqueador, sem alarme
                if (ApkCheck.onInstalled(c.applicationContext, pkg)) return
                if (i.action == Intent.ACTION_PACKAGE_REPLACED || i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                onInstalled(c.applicationContext, pkg)
            }
        }
        val f = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(ctx.applicationContext, r, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = r
    }

    /** Já avisado por este caminho? (para o monitor de 15 min não repetir) */
    fun alreadyWarned(ctx: Context, pkg: String) = prefs(ctx).getStringSet("warned", emptySet()).orEmpty().contains(pkg)

    fun onInstalled(ctx: Context, pkg: String) {
        if (ApkCheck.onInstalled(ctx, pkg)) return // você aprovou na análise do APK
        if (!enabled(ctx) || pkg == ctx.packageName || alreadyWarned(ctx, pkg)) return
        val set = prefs(ctx).getStringSet("warned", emptySet()).orEmpty().toMutableSet().apply { add(pkg) }
        prefs(ctx).edit().putStringSet("warned", set.toList().takeLast(50).toSet()).apply()
        val pm = ctx.packageManager
        val label = runCatching { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() }.getOrDefault(pkg)
        val source = runCatching { pm.getInstallSourceInfo(pkg).installingPackageName }.getOrNull()
        // instalado pelo próprio Hélio: fala "pelo Hélio", não o nome interno dele
        val byHelio = source == ctx.packageName
        val from = if (byHelio) "Hélio" else Stores.name(source)
        // pop-up do Hélio (aparece no topo mesmo com o app fechado) + pergunta no chat
        HelioPopup.show(
            ctx, "ask:$pkg",
            "📲 App novo: $label",
            if (byHelio) "Instalado agora pelo Hélio. Foi você que pediu? Se não foi, desinstale." else "Instalado agora (de $from). Foi você? Se não foi, desinstale.",
            HelioPopup.Tone.BAD,
            listOf(HelioPopup.Btn.Trust("Foi eu", pkg), HelioPopup.Btn.Uninstall("Desinstalar", pkg), HelioPopup.Btn.Panic("🔒 Travar")),
            force = true,
        )
        TrustStore.enqueueOnly(ctx, TrustStore.Question(pkg, label, if (byHelio) "acabou de ser instalado pelo Hélio" else "acabou de ser instalado (veio de $from)", false))
    }
}
