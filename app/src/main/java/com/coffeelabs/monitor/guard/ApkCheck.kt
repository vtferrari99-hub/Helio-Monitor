package com.coffeelabs.monitor.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller as P
import androidx.core.content.FileProvider
import com.coffeelabs.monitor.data.TrustStore
import java.io.File

/**
 * Depois da análise do APK: o Hélio guarda o que você aprovou, abre o instalador do Android
 * e, quando o app terminar de instalar, lembra de religar o Bloqueador automático.
 */
object ApkCheck {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_apkcheck", Context.MODE_PRIVATE)

    /** Você aprovou instalar este pacote (vale por 2 h). */
    fun expect(ctx: Context, pkg: String, label: String) {
        prefs(ctx).edit().putString("pkg", pkg).putString("label", label).putLong("t", System.currentTimeMillis()).apply()
    }

    fun expected(ctx: Context, pkg: String): String? {
        val p = prefs(ctx)
        if (p.getString("pkg", null) != pkg) return null
        if (System.currentTimeMillis() - p.getLong("t", 0L) > 2 * 3600_000L) return null
        return p.getString("label", pkg)
    }

    /** O Android já deixa o Hélio instalar apps? (liga uma vez em "Instalar apps desconhecidos") */
    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    const val ACTION_RESULT = "com.coffeelabs.monitor.INSTALL_RESULT"

    /**
     * Instala pelo próprio Hélio (PackageInstaller): aparece só a confirmação do Android,
     * por cima do Hélio. Em apps que o Hélio instalou, o Android 12+ pode atualizar sem perguntar.
     */
    /** [quiet] = só a atualização do próprio Hélio (mesma assinatura, depois da digital) dispensa a tela do Android. */
    fun installInside(ctx: Context, file: File, pkg: String?, quiet: Boolean = false): Boolean = runCatching {
        val pi = ctx.packageManager.packageInstaller
        val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        pkg?.let { params.setAppPackageName(it) }
        params.setSize(file.length())
        // 1.20.1: APK de fora sempre passa pela confirmação do Android; só a atualização do Hélio pode ir direto
        if (quiet && android.os.Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            file.inputStream().use { input ->
                s.openWrite("app.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    s.fsync(out)
                }
            }
            val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                (if (android.os.Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
            val back = android.app.PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, InstallResultReceiver::class.java).setAction(ACTION_RESULT).putExtra("pkg", pkg), flags,
            )
            s.commit(back.intentSender)
        }
        true
    }.getOrDefault(false)

    /** Mensagens sobre a instalação: entram no cartão "Notificações do Hélio" (1.56.0), até você apagar. */
    fun note(ctx: Context, text: String) {
        HelioNotices.note(ctx, "apk", text)
    }

    /** Recados guardados pelas versões antes da 1.56.0 (a primeira abertura leva para o cartão). */
    fun takeNotes(ctx: Context): List<String> {
        val n = prefs(ctx).getString("notes", "").orEmpty()
        if (n.isBlank()) return emptyList()
        prefs(ctx).edit().remove("notes").apply()
        return n.split("\n").filter { it.isNotBlank() }
    }

    /** Plano B: abre o instalador do Android com o APK analisado. */
    fun install(ctx: Context, file: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.apkcheck", file)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)

    /** O app aprovado terminou de instalar: vira conhecido e o Hélio lembra do Bloqueador. */
    @Synchronized fun onInstalled(ctx: Context, pkg: String): Boolean {
        // O Android avisa da mesma instalação por mais de um caminho. O primeiro aviso consome a aprovação;
        // os seguintes (por 10 min) também contam como "você aprovou", para a guarda não tratar como app desconhecido.
        val p = prefs(ctx)
        if (p.getString("donePkg", null) == pkg && System.currentTimeMillis() - p.getLong("doneT", 0L) < 10 * 60_000L) return true
        val label = expected(ctx, pkg) ?: return false
        p.edit().remove("pkg").putString("remind", label).putString("donePkg", pkg).putLong("doneT", System.currentTimeMillis()).apply()
        if (pkg != ctx.packageName) TrustStore.trust(ctx, pkg, label, emptySet())
        File(ctx.cacheDir, "apk-check").listFiles()?.forEach { it.delete() }
        HelioPopup.show(
            ctx, "installed:$pkg",
            "✓ $label instalado",
            "Se você desligou o Bloqueador automático para instalar, religue agora: Segurança e privacidade → Bloqueador automático.",
            HelioPopup.Tone.GOOD,
            listOf(
                if (HelioTouch.enabled(ctx)) HelioPopup.Btn.Touch("Religar Bloqueador", "AUTO_BLOCKER_ON") else HelioPopup.Btn.Security("Religar Bloqueador"),
                HelioPopup.Btn.OpenHelio("Abrir Hélio"),
            ),
            force = true,
        )
        return true
    }

    /** A atualização do próprio Hélio não terminou: guarda o motivo para a conversa oferecer saídas. */
    fun updateFailed(ctx: Context, why: String) { prefs(ctx).edit().putString("updFail", why).apply() }

    fun takeUpdateFail(ctx: Context): String? {
        val r = prefs(ctx).getString("updFail", null) ?: return null
        prefs(ctx).edit().remove("updFail").apply()
        return r
    }

    /** Lembrete para mostrar no chat na próxima vez que abrir o Hélio. */
    fun takeReminder(ctx: Context): String? {
        val r = prefs(ctx).getString("remind", null) ?: return null
        prefs(ctx).edit().remove("remind").apply()
        return r
    }
}

/** O próprio Hélio foi atualizado (o Android avisa mesmo com o app fechado). */
class SelfUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        ApkCheck.onInstalled(ctx.applicationContext, ctx.packageName)
        // o arquivo da atualização já foi instalado: não fica ocupando espaço
        runCatching { com.coffeelabs.monitor.github.SelfUpdate.clean(ctx.applicationContext) }
        // 0.91.0: a atualização derruba a VPN do Hélio; se o firewall estava ligado, ele volta sozinho
        runCatching { HelioFirewall.restore(ctx, "a atualização do Hélio") }
    }
}

/** 0.91.0: o celular terminou de ligar (depois do primeiro desbloqueio). Se o firewall estava ligado, ele volta sozinho. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        runCatching { HelioFirewall.restore(ctx, "o celular reiniciar") }
    }
}

/** Resposta do instalador do Android para a instalação feita pelo Hélio. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ApkCheck.ACTION_RESULT) return
        val app = ctx.applicationContext
        val pkg = intent.getStringExtra("pkg") ?: intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_PACKAGE_NAME)
        val status = intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999)
        val msg = intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        // atualização do próprio Hélio que não terminou: a conversa mostra o motivo e as saídas
        if (pkg == app.packageName && status != P.STATUS_PENDING_USER_ACTION && status != P.STATUS_SUCCESS) {
            val why = when (status) {
                P.STATUS_FAILURE_ABORTED -> "a instalação foi interrompida depois da confirmação"
                P.STATUS_FAILURE_BLOCKED -> "o Android barrou a instalação"
                P.STATUS_FAILURE_CONFLICT -> "conflito com a versão instalada"
                P.STATUS_FAILURE_STORAGE -> "falta espaço"
                else -> "código $status"
            } + (if (msg.isNotBlank()) " — Android: ${msg.take(120)}" else "")
            ApkCheck.updateFailed(app, why)
            if (!HelioPopup.appVisible) HelioPopup.show(app, "upd-fail", "A atualização do Hélio não terminou", "Abra o Hélio para tentar de novo.", HelioPopup.Tone.WARN, listOf(HelioPopup.Btn.OpenHelio("Abrir Hélio")), force = true)
            return
        }
        when (status) {
            // o Android precisa da sua confirmação: mostra por cima do Hélio
            P.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.let { runCatching { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            }
            P.STATUS_SUCCESS -> {
                if (pkg == null || !ApkCheck.onInstalled(app, pkg)) ApkCheck.note(app, "✓ Instalado.")
            }
            P.STATUS_FAILURE_ABORTED -> ApkCheck.note(app, "Instalação cancelada." + (if (msg.isNotBlank()) " (Android: ${msg.take(120)})" else "") + " Se você confirmou e mesmo assim cancelou, o Bloqueador automático pode estar barrando: diga \"desligar bloqueador automático\".")
            P.STATUS_FAILURE_BLOCKED -> ApkCheck.note(app, "O Android barrou a instalação. Se o Bloqueador automático estiver ligado, desligue e tente de novo.")
            P.STATUS_FAILURE_CONFLICT -> ApkCheck.note(app, "Não deu para instalar: conflita com o app que já existe (assinatura diferente?).")
            P.STATUS_FAILURE_INCOMPATIBLE -> ApkCheck.note(app, "Esse APK não é compatível com este celular.")
            P.STATUS_FAILURE_STORAGE -> ApkCheck.note(app, "Falta espaço para instalar. Peça \"liberar espaço\".")
            else -> ApkCheck.note(app, "A instalação não terminou ($msg).")
        }
    }
}
