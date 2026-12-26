package com.coffeelabs.monitor.guard

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.coffeelabs.monitor.data.LinkGate

/**
 * 1.58.0: a parte Android do Hélio como "App de navegação". Acha o navegador de verdade (para onde os links seguem),
 * guarda o modo (só suspeitos / sempre perguntar) e garante que link aberto de dentro do Hélio nunca volte para o próprio Hélio.
 * Só guarda duas coisas, neste celular: o modo e qual era o navegador padrão. Nenhum link é guardado.
 */
object LinkOut {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_links", Context.MODE_PRIVATE)

    /** Um link qualquer da web, só para perguntar ao Android quem abre links (nada é aberto com ele). */
    private fun probe() = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)

    fun mode(ctx: Context): LinkGate.Mode = if (prefs(ctx).getBoolean("ask", false)) LinkGate.Mode.ASK else LinkGate.Mode.SMART

    fun setMode(ctx: Context, m: LinkGate.Mode) { prefs(ctx).edit().putBoolean("ask", m == LinkGate.Mode.ASK).apply() }

    /** Avisos de link barrado no cartão: no máximo [NOTICE_MAX] a cada 10 minutos (a tela dos links é aberta por qualquer app). */
    private const val NOTICE_MAX = 5
    fun noticeAllowed(ctx: Context): Boolean {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        val start = p.getLong("n_start", 0L)
        val fresh = now - start > 10 * 60_000L || now < start
        val count = if (fresh) 0 else p.getInt("n_count", 0)
        if (count >= NOTICE_MAX) return false
        p.edit().putLong("n_start", if (fresh) now else start).putInt("n_count", count + 1).apply()
        return true
    }

    /** Apps que abrem qualquer link da web (navegadores: o filtro deles não é preso a um site), com o Hélio no meio. */
    private fun installed(ctx: Context): List<String> = runCatching {
        ctx.packageManager.queryIntentActivities(probe(), PackageManager.MATCH_ALL or PackageManager.GET_RESOLVED_FILTER)
            .filter { ri ->
                val f = ri.filter
                ri.activityInfo?.exported == true &&
                    (f == null || (f.countDataAuthorities() == 0 && (f.hasDataScheme("https") || f.hasDataScheme("http"))))
            }
            .mapNotNull { it.activityInfo?.packageName }.distinct()
    }.getOrDefault(emptyList())

    /** O app que o Android usa hoje para abrir links (null = nenhum escolhido; aparece a lista para escolher). */
    private fun defaultPkg(ctx: Context): String? = runCatching {
        ctx.packageManager.resolveActivity(probe(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it != "android" }
    }.getOrNull()

    /** O Hélio é o "App de navegação" do celular? */
    fun isDefault(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_BROWSER) == true
    }.getOrDefault(false) || defaultPkg(ctx) == ctx.packageName

    /** O navegador de verdade (pacote), para onde os links seguem. Enquanto outro é o padrão, o Hélio guarda qual é. */
    fun real(ctx: Context): String? {
        val def = defaultPkg(ctx)
        val list = installed(ctx)
        val p = prefs(ctx)
        if (def != null && def != ctx.packageName && def in list && p.getString("browser", null) != def) p.edit().putString("browser", def).apply()
        return LinkGate.pick(list, def, p.getString("browser", null), ctx.packageName)
    }

    /** O nome do app como aparece na tela inicial ("Chrome"). */
    fun label(ctx: Context, pkg: String): String = runCatching {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault("navegador")

    /**
     * Link que o próprio Hélio abre (botões "Abrir site", Solscan, página do roteador…): se o Android fosse entregar
     * de volta ao Hélio (porque ele é o App de navegação), vai direto para o navegador de verdade. Link que tem app
     * próprio (Play Store, GitHub…) continua abrindo no app dele.
     */
    fun out(ctx: Context, i: Intent): Intent {
        val scheme = i.scheme?.lowercase()
        if (i.action != Intent.ACTION_VIEW || (scheme != "http" && scheme != "https") || i.`package` != null || i.component != null) return i
        val browser = real(ctx) // também guarda o padrão de agora
        val target = runCatching { ctx.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
        if (target == ctx.packageName && browser != null) i.setPackage(browser)
        return i
    }

    /** Entrega o link ao navegador de verdade (só o endereço: nada do pedido original vai junto). false = não há outro navegador. */
    fun forward(ctx: Context, url: String): Boolean {
        val pkg = real(ctx) ?: return false
        return runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    /** Tela "Apps padrão" do Android (para escolher ou devolver o App de navegação). */
    fun openSettings(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    /** Pede ao Android para o Hélio ser o App de navegação (a pergunta é do próprio Android). Sem a pergunta, abre os Apps padrão. */
    fun requestRole(ctx: Context) {
        real(ctx) // guarda o navegador de agora antes da troca
        val act = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
        val asked = runCatching {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (act != null && rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                @Suppress("DEPRECATION")
                act.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 4158)
                true
            } else false
        }.getOrDefault(false)
        if (!asked) openSettings(ctx)
    }
}
