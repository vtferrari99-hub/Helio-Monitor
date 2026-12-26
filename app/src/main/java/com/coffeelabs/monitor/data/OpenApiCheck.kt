package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.DocCheck.Finding
import com.coffeelabs.monitor.data.DocCheck.Level

/**
 * Conferência de um arquivo OpenAPI/Swagger (JSON ou YAML) enviado pelo chat (1.43.0). O Hélio lê a estrutura (não
 * chama a API) e responde: o servidor usa HTTPS? há chave? há operação que muda dado sem chave? a chave vai na URL?
 * CPF ou senha vão na URL? o arquivo traz chave de verdade ou CPF real nos exemplos? webhooks com assinatura?
 * Lógica pura (sem Android). Devolve um [DocCheck.Report] para a conversa mostrar como os outros documentos.
 */
object OpenApiCheck {

    /** Pela extensão ou pelo tipo: é para cá que o arquivo vai (o conteúdo decide se é mesmo OpenAPI). */
    fun isSpecName(name: String?, mime: String?): Boolean {
        val n = name.orEmpty().trim().lowercase()
        val t = mime.orEmpty().trim().lowercase()
        return n.endsWith(".yaml") || n.endsWith(".yml") || n.endsWith(".json") || "yaml" in t || t == "application/json" || t.endsWith("+json")
    }

    /** null = não é OpenAPI/Swagger (nem dá para ler como um). */
    fun analyze(name: String, text: String, sizeBytes: Long): DocCheck.Report? {
        val root = runCatching { OpenApiLogic.tree(text) }.getOrNull().m() ?: return null
        val oasVer = root["openapi"].s()
        val swagger = root["swagger"].s()
        val oas3 = oasVer?.startsWith("3") == true
        if (!oas3 && swagger != "2.0") return null
        val f = ArrayList<Finding>()
        val info = root["info"].m().orEmpty()
        val title = info["title"].s() ?: "API"

        // ---------- operações ----------
        data class Op(val method: String, val path: String, val op: Map<String, Any?>, val params: List<Map<String, Any?>>)
        val ops = ArrayList<Op>()
        root["paths"].m().orEmpty().forEach { (path, item0) ->
            val item = resolve(root, item0) ?: return@forEach
            val common = item["parameters"].l().orEmpty().mapNotNull { resolve(root, it) }
            item.forEach { (m, op0) ->
                val mth = m.lowercase()
                if (mth !in methods) return@forEach
                val op = resolve(root, op0) ?: return@forEach
                ops += Op(mth.uppercase(), path, op, common + op["parameters"].l().orEmpty().mapNotNull { resolve(root, it) })
            }
        }
        val reads = ops.count { it.method == "GET" }
        val writes = ops.count { it.method in setOf("POST", "PUT", "PATCH", "DELETE") }
        f += Finding(Level.INFO, "${if (oas3) "OpenAPI $oasVer" else "Swagger 2.0"} \"${title.take(50)}\": ${ops.size} operações ($reads leituras, $writes que mudam dados).")

        // ---------- servidores ----------
        val servers = if (oas3) root["servers"].l().orEmpty().mapNotNull { it.m()?.get("url").s() }
        else root["host"].s()?.let { h ->
            val schemes = root["schemes"].l()?.mapNotNull { it.s() }.orEmpty().ifEmpty { listOf("https") }
            schemes.map { "$it://$h${root["basePath"].s().orEmpty()}" }
        }.orEmpty()
        val hosts = servers.mapNotNull { DocCheck.host(it) }.distinct()
        val publicHttp = servers.filter { it.startsWith("http://", true) }.mapNotNull { DocCheck.host(it) }.filterNot { local(it) }
        when {
            servers.isEmpty() -> f += Finding(Level.INFO, "O arquivo não diz o endereço do servidor.")
            publicHttp.isNotEmpty() -> f += Finding(Level.WARN, "Servidor sem HTTPS (${publicHttp.first()}): a chave e os dados passariam abertos pela rede. Exija https.")
            servers.all { it.startsWith("https://", true) } -> f += Finding(Level.GOOD, "Os servidores usam HTTPS (${hosts.take(2).joinToString(", ")}).")
        }
        hosts.filter { local(it) }.takeIf { it.isNotEmpty() }?.let { f += Finding(Level.INFO, "Tem servidor de rede interna ou de teste (${it.first()}).") }

        // ---------- autenticação ----------
        val schemes = (if (oas3) root["components"].m()?.get("securitySchemes") else root["securityDefinitions"]).m().orEmpty()
            .mapValues { resolve(root, it.value).orEmpty() }
        val global = root["security"].l()
        fun open(op: Op): Boolean {
            val sec = op.op["security"]?.let { it.l() } ?: global
            // sem lista, lista vazia ou um item vazio ({}) = dá para chamar sem chave
            return sec == null || sec.isEmpty() || sec.any { it.m()?.isEmpty() == true }
        }
        if (schemes.isEmpty()) {
            f += Finding(if (writes > 0) Level.BAD else Level.WARN, "Nenhuma forma de autenticação descrita: qualquer pessoa com o endereço chamaria a API" + if (writes > 0) ", inclusive $writes operação(ões) que mudam dados." else ".")
        } else {
            val openWrites = ops.filter { it.method != "GET" && it.method != "HEAD" && it.method != "OPTIONS" && open(it) }
            val openReads = ops.filter { it.method == "GET" && open(it) && !healthRx.containsMatchIn(it.path) }
            if (openWrites.isNotEmpty()) f += Finding(Level.BAD, "${openWrites.size} operação(ões) que mudam dados sem chave: ${openWrites.take(3).joinToString(", ") { "${it.method} ${it.path}" }}.")
            if (openReads.isNotEmpty()) f += Finding(Level.WARN, "${openReads.size} leitura(s) sem chave: ${openReads.take(3).joinToString(", ") { "GET ${it.path}" }}. Confira se é de propósito.")
            if (openWrites.isEmpty() && openReads.isEmpty()) f += Finding(Level.GOOD, "Todas as operações pedem chave (${schemes.keys.take(3).joinToString(", ")}).")
            schemes.forEach { (k, sc) ->
                val type = sc["type"].s()?.lowercase()
                when {
                    type == "apikey" && sc["in"].s() == "query" -> f += Finding(Level.WARN, "A chave \"$k\" vai na URL (?${sc["name"].s() ?: "key"}=…): fica gravada em históricos e registros. O certo é no cabeçalho.")
                    (type == "http" && sc["scheme"].s()?.lowercase() == "basic") || type == "basic" -> f += Finding(Level.INFO, "\"$k\" usa usuário e senha (Basic) em toda chamada: prefira token com validade.")
                    type == "oauth2" -> {
                        val flows = (sc["flows"].m()?.keys ?: listOfNotNull(sc["flow"].s())).map { it.lowercase() }
                        if ("implicit" in flows) f += Finding(Level.WARN, "\"$k\" usa OAuth implícito: modo antigo, o token aparece no endereço. O certo é authorizationCode com PKCE ou clientCredentials.")
                        val urls = (sc["flows"].m()?.values?.mapNotNull { it.m() }.orEmpty() + sc).flatMap { listOfNotNull(it["tokenUrl"].s(), it["authorizationUrl"].s()) }
                        urls.firstOrNull { it.startsWith("http://", true) && DocCheck.host(it)?.let { h -> local(h) } != true }
                            ?.let { f += Finding(Level.WARN, "O login OAuth de \"$k\" usa endereço sem HTTPS (${DocCheck.host(it)}).") }
                    }
                }
            }
        }

        // ---------- dado sensível na URL ----------
        val inUrl = ops.flatMap { o -> o.params.filter { it["in"].s() in setOf("query", "path") && sensitiveParam(it["name"].s().orEmpty()) }.map { "${o.method} ${o.path} (${it["name"].s()})" } }.distinct()
        if (inUrl.isNotEmpty()) f += Finding(Level.WARN, "Dado sensível no endereço: ${inUrl.take(3).joinToString(", ")}. CPF, senha e token na URL ficam em registros; o certo é no corpo ou no cabeçalho.")

        // ---------- o que o arquivo traz escrito ----------
        val secrets = listOf(
            Regex("-----BEGIN (RSA |EC |OPENSSH |)PRIVATE KEY-----") to "uma chave privada",
            Regex("\\bAKIA[0-9A-Z]{16}\\b") to "uma chave de acesso da AWS",
            Regex("\\beyJ[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{10,}") to "um token JWT completo",
            Regex("\\b(sk|pk|rk)_live_[A-Za-z0-9]{16,}") to "uma chave de produção",
            Regex("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b") to "um token do GitHub",
            Regex("(?i)(client[_-]?secret|api[_-]?key|secret[_-]?key|password|senha)[\"']?\\s*[:=]\\s*[\"']?([A-Za-z0-9+/_\\-]{24,})") to "uma chave/senha que parece de verdade",
        ).filter { (rx, _) -> rx.findAll(text).any { m -> !placeholder(m.value) } }.map { it.second }
        if (secrets.isNotEmpty()) f += Finding(if ("uma chave privada" in secrets || "uma chave de acesso da AWS" in secrets) Level.BAD else Level.WARN,
            "O arquivo traz ${secrets.first()}. Se for real, quem tiver o arquivo pode usar: avise quem enviou para trocar e não repasse.")
        val cpfs = Regex("\\b\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}\\b").findAll(text).map { it.value }.filter { cpfValid(it) }.distinct().count()
        if (cpfs > 0) f += Finding(Level.WARN, "Os exemplos têm $cpfs CPF(s) válido(s). Se forem de clientes de verdade, é vazamento: exemplo deve usar dado inventado.")
        // 1.55.0: número de cartão válido (bandeira + tamanho + Luhn) escrito no arquivo
        CardCheck.find(text).let { cards ->
            val real = cards.filter { !it.test }
            if (real.isNotEmpty()) f += Finding(Level.WARN, "O arquivo traz ${real.size} número(s) de cartão válido(s) (${CardCheck.brands(real)}). Se for de cliente, é vazamento: exemplo deve usar cartão de teste.")
            else if (cards.isNotEmpty()) f += Finding(Level.GOOD, "Os exemplos usam cartões de teste públicos (${CardCheck.brands(cards)}), não de clientes.")
        }
        val emails = Regex("[A-Za-z0-9._%+-]+@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})").findAll(text).map { it.groupValues[1].lowercase() }
            .filterNot { exampleMail.containsMatchIn(it) }.distinct().toList()
        if (emails.isNotEmpty()) f += Finding(Level.INFO, "Tem e-mail de verdade escrito no arquivo (@${emails.first()}${if (emails.size > 1) " e mais ${emails.size - 1}" else ""}): confira se é só o contato da equipe.")
        val externalRefs = Regex("\\\$ref[\"']?\\s*:\\s*[\"']?(https?://[^\"'\\s]+)").findAll(text).mapNotNull { DocCheck.host(it.groupValues[1]) }.distinct().toList()
        if (externalRefs.isNotEmpty()) f += Finding(Level.INFO, "Puxa partes de outro site (${externalRefs.first()}): o Hélio não baixa; confira se é da empresa.")

        // ---------- boas práticas de API de dinheiro ----------
        val low = text.lowercase()
        val hooks = (root["webhooks"].m()?.size ?: 0) + ops.count { it.op["callbacks"] != null }
        if (hooks > 0) {
            if (listOf("signature", "assinatura", "hmac", "x-signature", "signing").none { it in low })
                f += Finding(Level.WARN, "Tem $hooks webhook(s)/callback(s) sem dizer como validar que o aviso veio da empresa (assinatura/HMAC). Sem isso, qualquer um finge um pagamento.")
            else f += Finding(Level.GOOD, "Webhook com validação de assinatura.")
        }
        val money = ops.filter { it.method == "POST" && moneyRx.containsMatchIn(it.path + " " + (it.op["operationId"].s() ?: "")) }
        if (money.isNotEmpty()) {
            val withIdem = money.count { o -> o.params.any { it["in"].s() == "header" && it["name"].s().orEmpty().lowercase().contains("idempot") } }
            if (withIdem == money.size) f += Finding(Level.GOOD, "As ${money.size} operação(ões) de dinheiro pedem chave de idempotência (não cobra em dobro).")
            else if ("idempot" !in low) f += Finding(Level.INFO, "${money.size} operação(ões) de dinheiro (${money.first().method} ${money.first().path}) sem chave de idempotência: pergunte como evitam operação em dobro se a conexão cair.")
        }
        val has429 = ops.any { it.op["responses"].m()?.containsKey("429") == true }
        if (!has429 && "rate limit" !in low && "ratelimit" !in low) f += Finding(Level.INFO, "Não descreve limite de requisições (resposta 429).")
        val has401 = ops.any { o -> o.op["responses"].m()?.keys?.any { it == "401" || it == "403" } == true }
        if (schemes.isNotEmpty() && !has401) f += Finding(Level.INFO, "Não descreve a resposta 401/403 (sem chave ou chave errada).")

        if (f.none { it.level == Level.BAD || it.level == Level.WARN }) f.add(0, Finding(Level.GOOD, "Não achei falha de segurança na descrição da API."))
        return DocCheck.Report(name, (sizeBytes / 1024).toInt(), false, 0, hosts.take(40), ops.size, true, f.sortedByDescending { it.level.ordinal }, openApi = if (oas3) "OpenAPI $oasVer" else "Swagger 2.0")
    }

    // ---------- ajudas ----------

    private val methods = setOf("get", "put", "post", "delete", "options", "head", "patch", "trace")
    private val healthRx = Regex("(?i)(^|/)(health|healthz|healthcheck|status|ping|ready|live|liveness|alive|uptime|version)(/|$)")
    private val moneyRx = Regex("(?i)(pix|payment|pagamento|transfer|transferencia|withdraw|saque|charge|cobranca|payout|order)")
    private val exampleMail = Regex("(^|\\.)(example\\.(com|org|net)|exemplo\\.com(\\.br)?|email\\.com|test\\.com|teste\\.com(\\.br)?|domain\\.com|dominio\\.com(\\.br)?|empresa\\.com(\\.br)?|company\\.com|acme\\.com|swagger\\.io|openapis\\.org)$")
    private val sensitiveWords = setOf("cpf", "cnpj", "password", "senha", "passwd", "pwd", "token", "secret", "segredo", "apikey", "card", "cartao", "cvv", "pin", "rg", "document", "documento", "email", "phone", "telefone", "celular")

    private fun sensitiveParam(name: String): Boolean = OpenApiLogic.words(name).let { w -> w.any { it in sensitiveWords } || w.joinToString("") in sensitiveWords }

    private fun local(h: String) = h == "localhost" || h.endsWith(".local") || h.endsWith(".internal") || h.startsWith("127.") || LanLogic.isPrivate(h)

    private fun placeholder(s: String): Boolean {
        val l = s.lowercase()
        return listOf("xxxx", "your", "seu_", "sua_", "example", "exemplo", "<", "{", "0000000", "abcdef", "123456", "token_aqui", "aqui", "placeholder", "changeme", "akiaiosfodnn7example").any { it in l }
    }

    fun cpfValid(v: String): Boolean {
        val d = v.filter { it.isDigit() }
        if (d.length != 11 || d.all { it == d[0] }) return false
        fun dv(n: Int): Int { var s = 0; for (i in 0 until n) s += (d[i] - '0') * (n + 1 - i); val r = s * 10 % 11; return if (r == 10) 0 else r }
        return dv(9) == d[9] - '0' && dv(10) == d[10] - '0'
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.m(): Map<String, Any?>? = this as? Map<String, Any?>
    private fun Any?.l(): List<Any?>? = this as? List<Any?>
    private fun Any?.s(): String? = (this as? String)?.trim()?.takeIf { it.isNotEmpty() }

    private fun resolve(root: Map<String, Any?>, v: Any?, depth: Int = 0): Map<String, Any?>? {
        val o = v.m() ?: return null
        val ref = o["\$ref"].s() ?: return o
        if (depth > 8 || !ref.startsWith("#/")) return null
        var cur: Any? = root
        ref.removePrefix("#/").split('/').forEach { part -> cur = cur.m()?.get(part.replace("~1", "/").replace("~0", "~")) }
        return resolve(root, cur, depth + 1)
    }
}
