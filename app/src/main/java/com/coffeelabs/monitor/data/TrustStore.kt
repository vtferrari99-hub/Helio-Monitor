package com.coffeelabs.monitor.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Apps que você disse que conhece ("pode manter").
 *
 * - O que o Hélio já tinha visto nesse app no momento em que você confirmou vira
 *   "conhecido": continua na lista, mas sem alerta e sem tirar pontos.
 * - Qualquer coisa NOVA nesse app continua gerando aviso: permissão nova,
 *   virar acessibilidade/administrador, ler notificações, sobrepor a tela...
 * - Se a assinatura do app mudar (sinal de versão falsa) ou ele passar a vir de
 *   outra origem, o Hélio tira o app da lista de conhecidos e avisa na hora.
 */
object TrustStore {

    data class Record(
        val pkg: String,
        val label: String,
        /** Ids dos achados que você já aceitou (ex.: "acc:pacote", "sms:pacote"). */
        val known: Set<String>,
        /** SHA-256 do certificado de assinatura quando você confirmou. */
        val cert: String?,
        val installer: String?,
        val time: Long,
    )

    /** Pergunta que o Hélio vai fazer no chat ("Você conhece o X?"). */
    data class Question(val pkg: String, val label: String, val reason: String, val trusted: Boolean)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_trust", Context.MODE_PRIVATE)

    // ---------- lista de conhecidos ----------

    @Synchronized
    fun all(ctx: Context): List<Record> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("apps", "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val k = o.optJSONArray("known") ?: JSONArray()
            Record(
                o.getString("pkg"), o.optString("label"),
                (0 until k.length()).map { k.getString(it) }.toSet(),
                o.optString("cert").ifBlank { null }, o.optString("inst").ifBlank { null }, o.optLong("t"),
            )
        }
    }

    fun get(ctx: Context, pkg: String): Record? = all(ctx).firstOrNull { it.pkg == pkg }

    fun isTrusted(ctx: Context, pkg: String) = get(ctx, pkg) != null

    @Synchronized
    private fun save(ctx: Context, list: List<Record>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().put("pkg", r.pkg).put("label", r.label).put("known", JSONArray(r.known.toList()))
                    .put("cert", r.cert ?: "").put("inst", r.installer ?: "").put("t", r.time),
            )
        }
        prefs(ctx).edit().putString("apps", arr.toString()).apply()
    }

    /** Marca como conhecido (ou atualiza o que já era conhecido com os achados de agora). */
    fun trust(ctx: Context, pkg: String, label: String, findingIds: Set<String>) {
        val old = get(ctx, pkg)
        val rec = Record(
            pkg, label, (old?.known.orEmpty() + findingIds),
            certHash(ctx, pkg), installerOf(ctx, pkg), System.currentTimeMillis(),
        )
        save(ctx, all(ctx).filter { it.pkg != pkg } + rec)
    }

    fun untrust(ctx: Context, pkg: String): Boolean {
        val list = all(ctx)
        if (list.none { it.pkg == pkg }) return false
        save(ctx, list.filter { it.pkg != pkg })
        return true
    }

    /** Achados já aceitos viram informação (sem alerta, sem tirar pontos). */
    fun applyTo(ctx: Context, findings: List<Finding>): List<Finding> {
        val trusted = all(ctx).associateBy { it.pkg }
        if (trusted.isEmpty()) return findings
        return findings.map { f ->
            val r = f.packageName?.let { trusted[it] }
            if (r != null && f.id in r.known && f.severity != Severity.INFO) {
                f.copy(severity = Severity.INFO, title = "✓ Conhecido · ${f.title}")
            } else f
        }
    }

    /**
     * Confere os apps conhecidos: assinatura trocada ou origem diferente
     * = suspeito. Tira da lista e devolve o aviso.
     */
    fun checkChanges(ctx: Context): List<Change> {
        val out = mutableListOf<Change>()
        val pm = ctx.packageManager
        for (r in all(ctx)) {
            val installed = runCatching { pm.getPackageInfo(r.pkg, 0); true }.getOrDefault(false)
            if (!installed) { untrust(ctx, r.pkg); continue }
            val cert = certHash(ctx, r.pkg)
            if (r.cert != null && cert != null && cert != r.cert) {
                untrust(ctx, r.pkg)
                out += Change(
                    "sig:${r.pkg}:$cert", Severity.HIGH, "Assinatura trocada: ${r.label}",
                    "${r.label} agora tem outra assinatura digital. Isso acontece quando uma versão falsa substitui a original. Tirei dos conhecidos. Se não foi você que reinstalou, remova e use a trava.",
                )
                ask(ctx, Question(r.pkg, r.label, "a assinatura digital mudou (pode ser uma versão falsa)", trusted = false))
                continue
            }
            val inst = installerOf(ctx, r.pkg)
            if (r.installer != null && inst != r.installer) {
                untrust(ctx, r.pkg)
                out += Change(
                    "orig:${r.pkg}:$inst", Severity.MEDIUM, "Origem mudou: ${r.label}",
                    "${r.label} agora veio de ${Stores.name(inst)} (antes: ${Stores.name(r.installer)}). Tirei dos conhecidos até você confirmar.",
                )
                ask(ctx, Question(r.pkg, r.label, "agora veio de ${Stores.name(inst)}", trusted = false))
            }
        }
        return out
    }

    // ---------- perguntas do Hélio ----------

    /** Prefixos de mudanças que fazem o Hélio perguntar "você conhece?". */
    private val askPrefixes = listOf("acc:", "adm:", "lis:", "ovl:", "inst:", "spy:")

    /** Vira pergunta no chat quando uma mudança de segurança envolve um app. */
    fun askFromChange(ctx: Context, c: Change) {
        val prefix = askPrefixes.firstOrNull { c.key.startsWith(it) } ?: return
        val pkg = c.key.removePrefix(prefix).substringBefore(':')
        if (pkg.isBlank() || pkg == ctx.packageName) return
        val label = runCatching {
            ctx.packageManager.getApplicationInfo(pkg, 0).loadLabel(ctx.packageManager).toString()
        }.getOrDefault(pkg)
        ask(ctx, Question(pkg, label, c.message.removePrefix(label).trim().trimEnd('.'), isTrusted(ctx, pkg)))
    }

    @Synchronized
    fun ask(ctx: Context, q: Question) {
        // Hélio fechado: pergunta em pop-up no topo da tela (dá para responder ali mesmo)
        com.coffeelabs.monitor.guard.HelioPopup.question(ctx, q)
        enqueueOnly(ctx, q)
    }

    /** Só coloca na fila do chat (sem pop-up). */
    @Synchronized
    fun enqueueOnly(ctx: Context, q: Question) {
        val list = questions(ctx).filter { it.pkg != q.pkg } + q
        val arr = JSONArray()
        list.takeLast(10).forEach {
            arr.put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("why", it.reason).put("tr", it.trusted))
        }
        prefs(ctx).edit().putString("ask", arr.toString()).apply()
    }

    @Synchronized
    fun questions(ctx: Context): List<Question> {
        val arr = runCatching { JSONArray(prefs(ctx).getString("ask", "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Question(o.getString("pkg"), o.optString("label"), o.optString("why"), o.optBoolean("tr"))
        }
    }

    /** Respondida pelo pop-up: tira da fila do chat. */
    @Synchronized
    fun dropQuestion(ctx: Context, pkg: String) {
        val arr = JSONArray()
        questions(ctx).filter { it.pkg != pkg }.forEach {
            arr.put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("why", it.reason).put("tr", it.trusted))
        }
        prefs(ctx).edit().putString("ask", arr.toString()).apply()
    }

    /** Devolve as perguntas pendentes e limpa a fila. */
    @Synchronized
    fun takeQuestions(ctx: Context): List<Question> {
        val q = questions(ctx)
        if (q.isNotEmpty()) prefs(ctx).edit().putString("ask", "[]").apply()
        return q
    }

    // ---------- utilidades ----------

    @Suppress("DEPRECATION")
    fun certHash(ctx: Context, pkg: String): String? = runCatching {
        val pm = ctx.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return null
            if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
        } else {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
        }
        val first = sigs?.firstOrNull() ?: return null
        MessageDigest.getInstance("SHA-256").digest(first.toByteArray()).joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun installerOf(ctx: Context, pkg: String): String? = AppInventory(ctx).installer(pkg)
}
