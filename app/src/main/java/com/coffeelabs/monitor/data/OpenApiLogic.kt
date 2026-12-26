package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * APIs das empresas (1.37.0): o dono sobe o arquivo OpenAPI/Swagger (JSON ou YAML) de uma API e o Hélio guarda
 * só o essencial: o endereço (HTTPS e público), o tipo de chave e as LEITURAS (GET) que dá para chamar sozinho.
 * Tudo o que muda dados (POST, PUT, PATCH, DELETE…) fica de fora e nunca é chamado, e leitura com cara de ação
 * ("/logout", "/cancel") também. Na resposta, o Hélio mostra um resumo e esconde o que parece senha, documento,
 * cartão, conta, e-mail ou telefone. Lógica pura (sem Android).
 */
object OpenApiLogic {

    const val MAX_FILE = 2_000_000
    /** 1.94.0: leituras guardadas por API (era 20). Só GET; as que mudam dados continuam de fora. */
    const val MAX_ENDPOINTS = 60

    enum class AuthType { NONE, API_KEY_HEADER, API_KEY_QUERY, BEARER, BASIC, UNSUPPORTED }

    data class Auth(val type: AuthType, val name: String? = null, val note: String? = null) {
        val label get() = when (type) {
            AuthType.NONE -> "sem chave"
            AuthType.API_KEY_HEADER -> "chave no cabeçalho $name"
            AuthType.API_KEY_QUERY -> "chave no endereço ($name)"
            AuthType.BEARER -> "token Bearer"
            AuthType.BASIC -> "usuário e senha (Basic)"
            AuthType.UNSUPPORTED -> note ?: "tipo de acesso que o Hélio não usa"
        }
    }

    data class Endpoint(val path: String, val summary: String, val query: List<Pair<String, String>> = emptyList())

    data class ApiDef(
        val id: String, val empresa: String, val title: String, val version: String, val base: String, val auth: Auth,
        val endpoints: List<Endpoint>,
        /** Operações que mudam dados (o Hélio nunca chama). */
        val changes: Int,
        /** Leituras deixadas de fora (pedem dados que o arquivo não traz, ou têm cara de ação). */
        val skipped: Int,
        /** A leitura usada para saber se a API está no ar (health/status/ping, ou a primeira). */
        val health: String?,
    ) {
        val host get() = base.substringAfter("://").substringBefore('/').lowercase()
    }

    class SpecError(msg: String) : Exception(msg)

    // ---------- do arquivo para uma árvore ----------

    /** JSON ou YAML → Map/List/String. */
    fun tree(text: String): Any? {
        val t = text.trimStart('﻿', ' ', '\n', '\r', '\t')
        if (t.startsWith("{")) return plainJson(JSONTokener(t).nextValue())
        return MiniYaml.parse(t)
    }

    private fun plainJson(v: Any?): Any? = when (v) {
        is JSONObject -> LinkedHashMap<String, Any?>().apply { v.keys().forEach { k -> put(k, plainJson(v.opt(k))) } }
        is JSONArray -> (0 until v.length()).map { plainJson(v.opt(it)) }
        JSONObject.NULL, null -> null
        else -> v.toString()
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.m(): Map<String, Any?>? = this as? Map<String, Any?>
    private fun Any?.l(): List<Any?>? = this as? List<Any?>
    private fun Any?.s(): String? = (this as? String)?.trim()?.takeIf { it.isNotEmpty() }

    /** "#/components/parameters/Id" → o objeto apontado (só referência dentro do mesmo arquivo). */
    private fun resolve(root: Map<String, Any?>, v: Any?, depth: Int = 0): Map<String, Any?>? {
        val o = v.m() ?: return null
        val ref = o["\$ref"].s() ?: return o
        if (depth > 8 || !ref.startsWith("#/")) return null
        var cur: Any? = root
        ref.removePrefix("#/").split('/').forEach { part -> cur = cur.m()?.get(part.replace("~1", "/").replace("~0", "~")) }
        return resolve(root, cur, depth + 1)
    }

    // ---------- o arquivo vira a API ----------

    private val healthRx = Regex("(?i)(^|/)(health|healthz|healthcheck|status|ping|ready|readiness|live|liveness|alive|uptime)(/|$)")
    /** Leitura com cara de ação: o Hélio não chama, mesmo sendo GET. */
    /** Caminho com cara de ação (logout, cancelar, transferir…): o Hélio não chama. */
    fun looksLikeAction(path: String): Boolean = actionRx.containsMatchIn(path)

    private val actionRx = Regex("(?i)(^|/|[-_])(logout|signout|delete|remove|cancel|reset|revoke|send|pay|payment|transfer|withdraw|approve|reject|execute|exec|trigger|run|confirm|activate|deactivate|disable|enable|unsubscribe|purge|clear|apagar|cancelar|pagar|transferir|enviar|aprovar|excluir|remover)($|/|[-_])")
    private val methods = setOf("get", "put", "post", "delete", "options", "head", "patch", "trace")

    fun parse(text: String, empresa: String? = null, limit: Int = MAX_ENDPOINTS): ApiDef {
        if (text.length > MAX_FILE) throw SpecError("O arquivo passa de 2 MB.")
        val root = runCatching { tree(text) }.getOrElse { throw SpecError("Não consegui ler o arquivo (${it.message ?: "formato"}). Mande o OpenAPI em JSON ou YAML.") }.m()
            ?: throw SpecError("O arquivo não é um OpenAPI.")
        val oas3 = root["openapi"].s()?.startsWith("3") == true
        val swagger2 = root["swagger"].s() == "2.0"
        if (!oas3 && !swagger2) throw SpecError("Não parece um OpenAPI/Swagger (falta \"openapi: 3…\" ou \"swagger: 2.0\").")
        val info = root["info"].m().orEmpty()
        val title = info["title"].s()?.take(60) ?: "API"
        val version = info["version"].s()?.take(20) ?: ""

        val base = (if (oas3) baseOas3(root) else baseSwagger2(root))?.trimEnd('/')
            ?: throw SpecError("O arquivo não diz o endereço completo do servidor (ex.: https://api.empresa.com/v1).")
        if (!base.startsWith("https://")) throw SpecError("O servidor da API não usa HTTPS ($base). O Hélio só fala com HTTPS.")
        if (!com.coffeelabs.monitor.brain.DeepLogic.safeUrl("$base/", files = true)) throw SpecError("O endereço $base não é de um servidor público na internet (o Hélio não chama rede interna, IP nem porta diferente).")

        val auth = auth(root, oas3)
        var changes = 0; var skipped = 0
        val eps = ArrayList<Endpoint>()
        root["paths"].m().orEmpty().forEach { (path, item0) ->
            val item = resolve(root, item0) ?: return@forEach
            val common = item["parameters"].l().orEmpty()
            item.forEach { (method, op0) ->
                val mth = method.lowercase()
                if (mth !in methods) return@forEach
                if (mth != "get") { changes++; return@forEach }
                val op = resolve(root, op0) ?: return@forEach
                val built = endpoint(root, path, op, common, auth)
                if (built == null) skipped++ else eps += built
            }
        }
        val sorted = eps.sortedWith(compareBy({ !healthRx.containsMatchIn(it.path) }, { it.path.count { c -> c == '/' } }, { it.path }))
        if (sorted.size > limit) skipped += sorted.size - limit
        val chosen = sorted.take(limit)
        val health = chosen.firstOrNull { healthRx.containsMatchIn(it.path) }?.path ?: chosen.firstOrNull()?.path
        val id = AwsSig.hex(java.security.MessageDigest.getInstance("SHA-256").digest("$base|$title".toByteArray())).take(12)
        return ApiDef(id, empresa?.trim()?.takeIf { it.isNotEmpty() }?.take(40) ?: title, title, version, base, auth, chosen, changes, skipped, health)
    }

    private fun baseOas3(root: Map<String, Any?>): String? {
        val s = root["servers"].l()?.mapNotNull { it.m() }.orEmpty()
        // prefere o servidor HTTPS; troca {variavel} pelo valor padrão
        val pick = s.firstOrNull { it["url"].s()?.startsWith("https://") == true } ?: s.firstOrNull() ?: return null
        var url = pick["url"].s() ?: return null
        pick["variables"].m()?.forEach { (k, v) -> v.m()?.get("default").s()?.let { url = url.replace("{$k}", it) } }
        if ('{' in url || !url.contains("://")) return null
        return url
    }

    private fun baseSwagger2(root: Map<String, Any?>): String? {
        val host = root["host"].s() ?: return null
        val schemes = root["schemes"].l()?.mapNotNull { it.s() }.orEmpty()
        val scheme = if (schemes.isEmpty() || "https" in schemes) "https" else schemes.first()
        return "$scheme://$host" + (root["basePath"].s()?.let { if (it.startsWith("/")) it else "/$it" } ?: "")
    }

    private fun auth(root: Map<String, Any?>, oas3: Boolean): Auth {
        val schemes = (if (oas3) root["components"].m()?.get("securitySchemes") else root["securityDefinitions"]).m().orEmpty()
        val wanted = root["security"].l()?.firstNotNullOfOrNull { it.m()?.keys?.firstOrNull() }
            ?: root["paths"].m()?.values?.firstNotNullOfOrNull { p -> p.m()?.values?.firstNotNullOfOrNull { op -> op.m()?.get("security").l()?.firstNotNullOfOrNull { it.m()?.keys?.firstOrNull() } } }
            ?: return Auth(AuthType.NONE)
        val sc = resolve(root, schemes[wanted]) ?: return Auth(AuthType.UNSUPPORTED, note = "o arquivo pede o acesso \"$wanted\", que não está descrito")
        val type = sc["type"].s()?.lowercase()
        return when {
            type == "apikey" && sc["in"].s() == "header" -> Auth(AuthType.API_KEY_HEADER, sc["name"].s() ?: "X-API-Key")
            type == "apikey" && sc["in"].s() == "query" -> Auth(AuthType.API_KEY_QUERY, sc["name"].s() ?: "api_key")
            type == "apikey" -> Auth(AuthType.UNSUPPORTED, note = "chave em cookie (o Hélio não usa)")
            type == "http" && sc["scheme"].s()?.lowercase() == "bearer" -> Auth(AuthType.BEARER)
            type == "http" && sc["scheme"].s()?.lowercase() == "basic" -> Auth(AuthType.BASIC)
            type == "basic" -> Auth(AuthType.BASIC) // Swagger 2.0
            type == "oauth2" || type == "openidconnect" -> Auth(AuthType.UNSUPPORTED, note = "OAuth: o Hélio não faz login OAuth. Se a API aceitar um token de acesso fixo, use \"token Bearer\"")
            else -> Auth(AuthType.UNSUPPORTED, note = "tipo de acesso \"$type\" que o Hélio não usa")
        }
    }

    /** Exemplo ou valor padrão de um parâmetro (null = o arquivo não traz). */
    private fun example(p: Map<String, Any?>): String? {
        val schema = p["schema"].m()
        return p["example"].s() ?: p["default"].s() ?: schema?.get("example").s() ?: schema?.get("default").s()
            ?: p["examples"].m()?.values?.firstNotNullOfOrNull { it.m()?.get("value").s() }
            ?: (schema?.get("enum") ?: p["enum"]).l()?.firstNotNullOfOrNull { it.s() }
    }

    private fun endpoint(root: Map<String, Any?>, path: String, op: Map<String, Any?>, common: List<Any?>, auth: Auth): Endpoint? {
        if (actionRx.containsMatchIn(path) || actionRx.containsMatchIn(op["operationId"].s() ?: "")) return null
        val params = (common + op["parameters"].l().orEmpty()).mapNotNull { resolve(root, it) }
            .associateBy { (it["in"].s() ?: "") + ":" + (it["name"].s() ?: "") }.values
        var p = path
        val query = ArrayList<Pair<String, String>>()
        for (prm in params) {
            val name = prm["name"].s() ?: continue
            val where = prm["in"].s()
            val required = prm["required"].s() == "true" || where == "path"
            when (where) {
                "path" -> { val v = example(prm) ?: return null; p = p.replace("{$name}", AwsSig.enc(v)) }
                "query" -> if (required) { if (auth.type == AuthType.API_KEY_QUERY && name == auth.name) continue; query += name to (example(prm) ?: return null) }
                "header" -> if (required && !(auth.type == AuthType.API_KEY_HEADER && name.equals(auth.name, true))) return null
                "body", "formData" -> if (required) return null
            }
        }
        if ('{' in p) return null
        val summary = (op["summary"].s() ?: op["operationId"].s() ?: "").take(80)
        return Endpoint(p, summary, query)
    }

    // ---------- guardar (só o essencial; o arquivo não fica) ----------

    fun toJson(defs: List<ApiDef>): String = JSONArray().apply {
        defs.forEach { d ->
            put(JSONObject().apply {
                put("id", d.id); put("empresa", d.empresa); put("title", d.title); put("version", d.version); put("base", d.base)
                put("auth", d.auth.type.name); d.auth.name?.let { put("authName", it) }; d.auth.note?.let { put("authNote", it) }
                put("changes", d.changes); put("skipped", d.skipped); d.health?.let { put("health", it) }
                put("endpoints", JSONArray().apply {
                    d.endpoints.forEach { e -> put(JSONObject().apply {
                        put("path", e.path); put("summary", e.summary)
                        put("query", JSONArray().apply { e.query.forEach { (k, v) -> put(JSONArray().put(k).put(v)) } })
                    }) }
                })
            })
        }
    }.toString()

    fun fromJson(text: String?): List<ApiDef> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val eps = o.optJSONArray("endpoints") ?: JSONArray()
            ApiDef(
                o.getString("id"), o.getString("empresa"), o.optString("title"), o.optString("version"), o.getString("base"),
                Auth(runCatching { AuthType.valueOf(o.getString("auth")) }.getOrDefault(AuthType.UNSUPPORTED), o.optString("authName").takeIf { it.isNotEmpty() }, o.optString("authNote").takeIf { it.isNotEmpty() }),
                (0 until eps.length()).mapNotNull { j ->
                    val e = eps.optJSONObject(j) ?: return@mapNotNull null
                    val q = e.optJSONArray("query") ?: JSONArray()
                    Endpoint(e.getString("path"), e.optString("summary"), (0 until q.length()).mapNotNull { k -> q.optJSONArray(k)?.let { it.optString(0) to it.optString(1) } })
                },
                o.optInt("changes"), o.optInt("skipped"), o.optString("health").takeIf { it.isNotEmpty() },
            )
        }
    }.getOrDefault(emptyList())

    // ---------- chamar ----------

    /** O endereço de uma leitura (a chave em query entra aqui só se a API pede assim). */
    fun url(def: ApiDef, e: Endpoint, apiKeyQuery: String? = null): String {
        val q = e.query + listOfNotNull(if (def.auth.type == AuthType.API_KEY_QUERY && apiKeyQuery != null) def.auth.name!! to apiKeyQuery else null)
        return def.base + (if (e.path.startsWith("/")) e.path else "/" + e.path) + if (q.isEmpty()) "" else "?" + q.joinToString("&") { AwsSig.enc(it.first) + "=" + AwsSig.enc(it.second) }
    }

    /** Cabeçalhos da leitura (a chave só vai no que a API pede). */
    fun headers(def: ApiDef, secret: String?): Map<String, String> = buildMap {
        put("Accept", "application/json")
        if (secret.isNullOrEmpty()) return@buildMap
        when (def.auth.type) {
            AuthType.API_KEY_HEADER -> put(def.auth.name!!, secret)
            AuthType.BEARER -> put("Authorization", "Bearer $secret")
            AuthType.BASIC -> put("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString(secret.toByteArray()))
            else -> Unit
        }
    }

    // ---------- resposta ----------

    enum class Level { GREEN, YELLOW, RED }

    data class Result(val path: String, val code: Int, val ms: Long, val bytes: Int, val level: Level, val note: String, val preview: List<String>)

    fun level(code: Int, ms: Long): Pair<Level, String> = when {
        code == -1 -> Level.RED to "não respondeu"
        code == 401 || code == 403 -> Level.RED to "a API recusou a chave ($code)"
        code == 429 -> Level.YELLOW to "a API pediu calma (429)"
        code >= 500 -> Level.RED to "erro no servidor ($code)"
        code >= 400 -> Level.YELLOW to "a API recusou o pedido ($code)"
        code in 300..399 -> Level.YELLOW to "redirecionou ($code): o Hélio não segue"
        ms >= 3000 -> Level.YELLOW to "lenta (${ms} ms)"
        else -> Level.GREEN to "ok"
    }

    private val sensitiveWords = setOf(
        "senha", "password", "passwd", "pwd", "secret", "segredo", "token", "apikey", "key", "chave", "auth", "authorization",
        "cpf", "cnpj", "rg", "document", "documento", "card", "cartao", "cvv", "pan", "iban", "account", "conta", "agencia",
        "pix", "email", "mail", "phone", "telefone", "celular", "birth", "birthdate", "nascimento", "address", "endereco",
        "ssn", "cookie", "session", "credential", "credentials", "private", "signature", "pin",
    )

    /** "accessToken" → access, token; "api_key" → api, key. */
    fun words(key: String): List<String> =
        key.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    private val emailVal = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val longDigits = Regex("\\d[\\d .\\-/]{9,}\\d")

    /** Valor que parece dado pessoal ou financeiro some, mesmo com nome inocente. */
    fun mask(key: String, value: String): String = when {
        words(key).any { it in sensitiveWords } -> "•••"
        emailVal.containsMatchIn(value) -> "•••"
        longDigits.containsMatchIn(value) && value.count { it.isDigit() } >= 10 -> "•••"
        value.length > 60 -> value.take(57) + "…"
        else -> value
    }

    /** Resumo da resposta, em até 12 linhas, sem guardar nada. */
    fun preview(body: String): List<String> {
        val t = body.trimStart()
        if (t.isEmpty()) return listOf("(resposta vazia)")
        val v = runCatching { if (t.startsWith("{") || t.startsWith("[")) JSONTokener(t).nextValue() else null }.getOrNull()
        fun show(k: String, x: Any?): String = when (x) {
            is JSONObject -> "$k: {${x.length()} campos}"
            is JSONArray -> "$k: lista com ${x.length()}"
            null, JSONObject.NULL -> "$k: vazio"
            else -> "$k: ${mask(k, x.toString())}"
        }
        return when (v) {
            is JSONObject -> v.keys().asSequence().take(12).map { show(it, v.opt(it)) }.toList() + listOfNotNull(if (v.length() > 12) "… mais ${v.length() - 12} campos" else null)
            is JSONArray -> listOf("lista com ${v.length()} ${if (v.length() == 1) "item" else "itens"}") +
                ((v.opt(0) as? JSONObject)?.let { o -> o.keys().asSequence().take(8).map { "  ${show(it, o.opt(it))}" }.toList() } ?: emptyList())
            else -> if (t.startsWith("<")) listOf("página HTML, não JSON") else listOf(mask("", t.take(120).replace(Regex("\\s+"), " ")))
        }
    }
}
