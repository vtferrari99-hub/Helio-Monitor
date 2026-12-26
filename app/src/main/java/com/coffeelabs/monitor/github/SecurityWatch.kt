package com.coffeelabs.monitor.github

import android.content.Context

/**
 * Liga o Hélio aos alertas de segurança do GitHub:
 * Dependabot (biblioteca com falha), Secret scanning (senha/chave no código)
 * e CodeQL (falha no seu código). A cada ~1 h confere cada repositório e,
 * para cada alerta NOVO, mostra um pop-up explicando o que é e o que fazer.
 */
object SecurityWatch {
    private const val PREFS = "github_security"
    private const val EVERY = 60 * 60_000L

    val KINDS = listOf("dependabot", "secret-scanning", "code-scanning")

    fun kindName(kind: String) = when (kind) {
        "dependabot" -> "Dependabot"
        "secret-scanning" -> "Secret scanning"
        else -> "CodeQL"
    }

    /** Permissão do token que libera cada tipo. */
    fun permissionName(kind: String) = when (kind) {
        "dependabot" -> "Dependabot alerts"
        "secret-scanning" -> "Secret scanning alerts"
        else -> "Code scanning alerts"
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Chamado pelo GitHubWatcher; só roda de hora em hora (ou sempre, se [force]). */
    fun check(ctx: Context, gh: GitHubClient, repos: List<GhRepo>, notify: Boolean, force: Boolean = false) {
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        if (!force && now - p.getLong("last", 0L) < EVERY) return
        p.edit().putLong("last", now).apply()
        val events = mutableListOf<VisitEvent>()
        for (r in repos) for (kind in KINDS) {
            val list = gh.securityAlerts(r.fullName, kind) ?: continue
            val k = "seen_${kind}_${r.fullName}"
            val primed = p.contains(k)
            val seen = p.getStringSet(k, emptySet()).orEmpty()
            val keys = list.map { it.key }.toSet()
            if (primed) list.filter { it.key !in seen }.forEach { events += eventFor(r, it) }
            p.edit().putStringSet(k, keys).apply()
        }
        VisitGuard.enqueue(ctx, events, notify)
    }

    /** Transforma o alerta em linguagem simples: o que é, onde está e o que fazer. */
    fun eventFor(r: GhRepo, a: GhAlert): VisitEvent {
        val (title, advice, button) = when (a.kind) {
            "secret-scanning" -> Triple(
                "🚨 Chave exposta em ${r.name}",
                "O GitHub achou um(a) ${a.subject} no código. Troque essa chave AGORA no serviço dela (gere uma nova e apague a antiga). Só tirar do código não basta: ela fica no histórico." +
                    if (!r.private) " O repositório é público, então qualquer pessoa pode ter visto." else "",
                "Ver alerta",
            )
            "dependabot" -> Triple(
                (if (a.serious) "⚠️ " else "🔎 ") + "Biblioteca com falha em ${r.name}",
                "${a.subject} tem uma falha de gravidade ${a.severityPt}" + (a.summary.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "") + ". " +
                    (a.fixedIn?.let { "Atualize para a versão $it ou mais nova (o Claude pode fazer isso para você)." } ?: "Ainda não tem versão corrigida; veja se dá para trocar de biblioteca."),
                "Ver alerta",
            )
            else -> Triple(
                (if (a.serious) "⚠️ " else "🔎 ") + "Falha no código de ${r.name}",
                "O CodeQL achou: ${a.subject.ifBlank { a.summary }} (gravidade ${a.severityPt})" + (a.where?.let { " em $it" } ?: "") + ". Peça ao Claude para corrigir esse trecho.",
                "Ver alerta",
            )
        }
        return VisitEvent(
            id = "sec:${r.fullName}:${a.key}",
            repo = r.name,
            fullName = r.fullName,
            newViews = 0, newPeople = 0, newClones = 0,
            origin = SecurityWatch.kindName(a.kind),
            page = a.where,
            level = VisitLevel.SECURITY,
            title = title,
            advice = advice,
            time = System.currentTimeMillis(),
            isPublic = !r.private,
            link = a.url,
            button = button,
        )
    }
}
