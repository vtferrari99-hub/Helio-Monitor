package com.coffeelabs.monitor.guard

import android.content.Context
import com.coffeelabs.monitor.data.AlertDesk
import com.coffeelabs.monitor.data.AppInventory
import com.coffeelabs.monitor.data.SecurityScanner
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.TrustStore
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/**
 * O chat Alertas no aparelho (1.106.0): lê o que o Hélio achou suspeito, monta a lista ([AlertDesk]) e executa o que a
 * chave pede. A lista mora aqui, e não na tela: sair do chat e voltar não perde nada.
 *
 * - Apps: os achados da varredura de segurança (sem os conhecidos) e as perguntas "você conhece?" pendentes.
 * - Arquivos: os recebidos que o vigia de downloads conferiu e achou perigosos ou estranhos (guardados aqui pelo caminho).
 * - Outros avisos: os de atenção e de risco do cartão "Notificações do Hélio".
 *
 * O caderno (arquivos conferidos, conhecidos e silenciados) fica nas preferências "helio_alertas": guarda caminho e nome,
 * nunca conteúdo. Nada sai do celular. Com as memórias trancadas a lista some da tela até a digital destrancar.
 */
object AlertasBus {
    private const val PREFS = "helio_alertas"
    private const val KEY = "book"

    /** A conversa aberta por cima da lista (a faixa de chat embaixo abre; "Voltar para os alertas" recolhe). */
    val showChat = MutableStateFlow(false)

    /** A lista na tela. null = ainda lendo. */
    val items = MutableStateFlow<List<AlertDesk.Item>?>(null)

    /** Os avisos silenciados (para poder voltar atrás). */
    val mutes = MutableStateFlow<List<AlertDesk.Mute>>(emptyList())

    /** A última fala do Hélio sobre uma ação da chave ("Lanterna fica como conhecido…"). */
    val said = MutableStateFlow("")

    /** Itens com uma ação em andamento (a chave fica parada enquanto isso). */
    val busy = MutableStateFlow<Set<String>>(emptySet())

    /** Quem confia num app por inteiro (o Hélio aberto refaz o laudo e a cor da esfera). Sem ele, vale o [TrustStore] direto. */
    @Volatile var trustHook: ((pkg: String) -> Unit)? = null

    @Volatile private var cache: AlertDesk.Book? = null
    /** Pacotes com a desinstalação pedida nesta sessão. */
    private val waiting = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** Os achados dos apps custam caro de ler: valem por [FINDINGS_MS]. */
    @Volatile private var findings: Pair<Long, List<AlertDesk.AppFinding>>? = null
    private const val FINDINGS_MS = 60_000L

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized fun book(ctx: Context): AlertDesk.Book =
        cache ?: AlertDesk.Book.fromJson(prefs(ctx).getString(KEY, null)).also { cache = it; mutes.value = it.mutes }

    @Synchronized private fun update(ctx: Context, change: (AlertDesk.Book) -> AlertDesk.Book): AlertDesk.Book {
        val old = book(ctx)
        val next = runCatching { change(old) }.getOrDefault(old)
        if (next == old) return old
        // commit: um "silenciar" que não gravou não pode valer só até o app fechar
        if (!prefs(ctx).edit().putString(KEY, next.toJson()).commit()) return old
        cache = next
        mutes.value = next.mutes
        return next
    }

    /** O aviso com esta chave está silenciado? Nunca derruba quem avisa. */
    fun muted(ctx: Context, key: String): Boolean = runCatching { AlertDesk.canMute(key) && key in book(ctx).muted }.getOrDefault(false)

    /** O vigia de downloads achou um arquivo perigoso (2) ou estranho (1): entra na lista do chat Alertas. */
    fun flag(ctx: Context, file: File, level: Int, title: String, text: String) {
        if (level < 1) return
        runCatching {
            update(ctx) { it.flagged(AlertDesk.FlaggedFile(file.absolutePath, file.length(), file.lastModified(), level, title, text, System.currentTimeMillis())) }
        }
    }

    private fun appFindings(ctx: Context, force: Boolean): List<AlertDesk.AppFinding> {
        val now = System.currentTimeMillis()
        findings?.takeIf { !force && now - it.first < FINDINGS_MS }?.let { return it.second }
        val app = ctx.applicationContext
        val list = runCatching {
            val apps = AppInventory(app).load()
            val label = apps.associate { it.packageName to it.label }
            SecurityScanner(app).scan(apps).findings.mapNotNull { f ->
                val pkg = f.packageName ?: return@mapNotNull null
                if (pkg == app.packageName) return@mapNotNull null
                val level = when (f.severity) { Severity.HIGH -> 2; Severity.MEDIUM -> 1; else -> 0 }
                if (level == 0) null else AlertDesk.AppFinding(pkg, label[pkg] ?: pkg, f.title, level)
            }
        }.getOrDefault(emptyList())
        findings = now to list
        return list
    }

    private fun installed(ctx: Context, pkg: String) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /** Lê tudo e atualiza a lista. Chamar fora da tela principal (lê os apps instalados). [force] = refaz a varredura dos apps. */
    fun refresh(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        runCatching {
            // com as memórias trancadas, o cartão de avisos não é lido nem mostrado
            val locked = com.coffeelabs.monitor.brain.ChatVault.locked(app)
            val b = book(app)
            waiting.removeAll { !installed(app, it) }
            val asks = TrustStore.questions(app).filter { installed(app, it.pkg) }.map { AlertDesk.Ask(it.pkg, it.label, it.reason) }
            val notices = if (locked) emptyList() else HelioNotices.load(app).items.map { AlertDesk.Notice(it.id, it.key, it.title, it.text, it.tone, it.time) }
            val gone = b.files.filter { !File(it.path).isFile }.map { it.path }
            val live = if (gone.isEmpty()) b else update(app) { book -> gone.fold(book) { acc, p -> acc.dropFile(p) } }
            items.value = AlertDesk.build(
                appFindings(app, force).filter { installed(app, it.pkg) }, asks, live.files, live.known, notices, live.muted, waiting.toSet(),
            ) { File(it).isFile }
        }.onFailure { if (items.value == null) items.value = emptyList() }
    }

    private inline fun working(id: String, block: () -> Unit) {
        busy.value = busy.value + id
        try { block() } finally { busy.value = busy.value - id }
    }

    /** "Conheço": o alerta para. Chamar fora da tela principal. */
    fun known(ctx: Context, item: AlertDesk.Item) = working(item.id) {
        val app = ctx.applicationContext
        val plan = AlertDesk.known(item)
        runCatching {
            plan.trustPkg?.let { pkg ->
                val hook = trustHook
                if (hook != null) hook(pkg) else {
                    val ids = SecurityScanner(app).scan(AppInventory(app).load()).findings.filter { it.packageName == pkg }.map { it.id }.toSet()
                    TrustStore.trust(app, pkg, item.title, ids)
                }
                TrustStore.dropQuestion(app, pkg)
                waiting.remove(pkg)
                // o app deixa de ter achado aberto: sai da lista na hora, sem esperar a próxima varredura
                findings = findings?.let { (t, l) -> t to l.filter { it.pkg != pkg } }
            }
            plan.knowFile?.let { path -> update(app) { it.knowFile(path) } }
            plan.mute?.let { key -> update(app) { it.mute(key, item.title, System.currentTimeMillis()) } }
            plan.removeNotices.forEach { HelioNotices.remove(app, it) }
            said.value = plan.said
        }.onFailure { said.value = "Não consegui guardar agora. Tente de novo." }
        refresh(app)
    }

    /** "Voltar a avisar" de um aviso silenciado. */
    fun unmute(ctx: Context, key: String) {
        runCatching { update(ctx.applicationContext) { it.unmute(key) } }
        said.value = "Voltei a avisar disso."
    }

    /** "Não conheço" num app: a tela já abriu a desinstalação do Android; o item fica "esperando" até o app sair. */
    fun uninstalling(ctx: Context, item: AlertDesk.Item) {
        item.pkg?.let { waiting.add(it) }
        said.value = AlertDesk.unknown(item).said
        refresh(ctx)
    }

    /** "Não conheço" num aviso que não é app nem arquivo: nada a excluir; o Hélio diz o que fazer. */
    fun explain(item: AlertDesk.Item) { said.value = AlertDesk.unknown(item).said }

    /**
     * "Não conheço" num arquivo, com a digital já confirmada: vai para a quarentena cifrada (dá para restaurar).
     * Só mexe em arquivo que o próprio Hélio pôs na lista e que está no armazenamento compartilhado.
     */
    fun deleteFile(ctx: Context, item: AlertDesk.Item) = working(item.id) {
        val app = ctx.applicationContext
        val path = item.path
        val listed = path != null && book(app).files.any { it.path == path }
        val rel = path?.let { p -> runCatching { File(p).canonicalPath.removePrefix(FileWatch.root().canonicalPath + File.separator) }.getOrNull() }
        if (!listed || rel == null || FileWatch.target(rel) == null) {
            said.value = "Não excluí: esse arquivo não está mais lá, ou está numa pasta em que eu não mexo."
        } else {
            val done = runCatching { FileWatch.delete(app, listOf(rel)) }.getOrNull()
            when {
                done != null && done.ok.isNotEmpty() -> {
                    update(app) { it.dropFile(path) }
                    item.noticeIds.forEach { HelioNotices.remove(app, it) }
                    said.value = "${item.title} saiu do celular e está trancado na quarentena por ${com.coffeelabs.monitor.data.Quarantine.DAYS} dias. Para trazer de volta, diga \"quarentena\" e escolha pelo número."
                }
                done?.noSpace == true -> said.value = "Não excluí: falta espaço para a cópia da quarentena. Libere espaço e tente de novo."
                else -> said.value = "Não consegui excluir ${item.title}: ${done?.failed?.firstOrNull()?.second ?: "erro"}. O arquivo continua lá."
            }
        }
        refresh(app)
    }
}
