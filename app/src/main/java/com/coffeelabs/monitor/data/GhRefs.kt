package com.coffeelabs.monitor.data

/**
 * Repositórios do GitHub que um app usa (1.32.0): sai das APIs do app ([ApiMap]) — raw.githubusercontent.com,
 * github.com, api.github.com, codeload, gist e *.github.io — e vira dono + repositório. A conferência (público,
 * privado, dono que não existe mais, nome trocado) é feita só com o seu toque, pela conexão GitHub do Hélio, sem o
 * seu token e só com os dados do repositório: o Hélio nunca baixa os arquivos que o app usa e nunca escreve no GitHub.
 * Lógica pura (sem Android).
 */
object GhRefs {

    /** [repo] null = só a conta (gist, /users/x). [onde] = o endereço de onde saiu ("raw.githubusercontent.com"). */
    data class Ref(val owner: String, val repo: String?, val onde: String) {
        val nome get() = if (repo != null) "$owner/$repo" else owner
        val link get() = "https://github.com/$nome"
        /**
         * true = endereço de onde o app BAIXA algo (raw, api, codeload, github.io, gist em arquivo). false = link de
         * página do github.com, quase sempre referência de biblioteca em mensagem de erro ou documentação (1.32.1).
         */
        val baixa get() = onde != "github.com" && onde != "www.github.com" && onde != "gist.github.com"
    }

    /**
     * TRANSFERIDO = mudou de nome ou de dono e o dono antigo ainda existe (ninguém de fora pega o nome; só informação).
     * NOME_LIVRE = mudou e o dono antigo não existe mais: qualquer pessoa pode criar a conta e pegar o nome antigo.
     */
    enum class Estado { PUBLICO, PRIVADO, PRIVADO_OU_APAGADO, DONO_NAO_EXISTE, NOME_LIVRE, TRANSFERIDO, CONTA_EXISTE, NAO_DEU }

    /** [detalhe] = o nome novo (transferido) ou o motivo (não deu). */
    data class Visto(val ref: Ref, val estado: Estado, val detalhe: String? = null) {
        val grave get() = estado == Estado.DONO_NAO_EXISTE || estado == Estado.NOME_LIVRE
        /** Link para você conferir no GitHub (não há para dono que não existe). */
        val link: String? get() = when (estado) {
            Estado.DONO_NAO_EXISTE, Estado.NAO_DEU -> null
            Estado.PRIVADO_OU_APAGADO -> "https://github.com/${ref.owner}"
            Estado.TRANSFERIDO, Estado.NOME_LIVRE -> detalhe?.let { "https://github.com/$it" } ?: ref.link
            else -> ref.link
        }
    }

    const val MAX_POR_TOQUE = 10

    private val donoRx = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")
    private val repoRx = Regex("^[A-Za-z0-9._-]{1,100}$")

    /** Primeiros pedaços de github.com que não são um dono. */
    private val reservados = setOf(
        "login", "logout", "join", "settings", "features", "about", "pricing", "apps", "marketplace", "sponsors", "topics",
        "explore", "site", "security", "contact", "enterprise", "notifications", "search", "new", "organizations", "collections",
        "trending", "customer-stories", "readme", "team", "home", "dashboard", "issues", "pulls", "codespaces", "account", "blog",
    )

    private fun dono(s: String?) = s?.takeIf { donoRx.matches(it) && !it.contains("--") }
    private fun repo(s: String?) = s?.removeSuffix(".git")?.takeIf { repoRx.matches(it) && it != "." && it != ".." }

    /** De um servidor e um caminho do app, o repositório (ou a conta). null = não é do GitHub ou não deu para ler. */
    fun ref(host: String, caminho: String): Ref? {
        val h = host.lowercase()
        val p = caminho.trim('/').split('/').filter { it.isNotBlank() }
        fun two(a: Int) = dono(p.getOrNull(a))?.let { o -> Ref(o, repo(p.getOrNull(a + 1)), h) }
        return when {
            h == "raw.githubusercontent.com" || h == "codeload.github.com" -> two(0)?.takeIf { it.repo != null }
            h == "api.github.com" -> when (p.getOrNull(0)) {
                "repos" -> two(1)?.takeIf { it.repo != null }
                "users", "orgs" -> dono(p.getOrNull(1))?.let { Ref(it, null, h) }
                else -> null
            }
            h == "github.com" || h == "www.github.com" -> when {
                p.isEmpty() -> null
                p[0] == "orgs" || p[0] == "users" -> dono(p.getOrNull(1))?.let { Ref(it, null, h) }
                p[0].lowercase() in reservados -> null
                else -> two(0)
            }
            h == "gist.github.com" || h == "gist.githubusercontent.com" -> dono(p.getOrNull(0))?.let { Ref(it, null, h) }
            h.endsWith(".github.io") -> dono(h.removeSuffix(".github.io").substringAfterLast('.'))?.let { o ->
                Ref(o, repo(p.getOrNull(0)) ?: "$o.github.io", h)
            }
            else -> null
        }
    }

    /**
     * Os repositórios do GitHub nas APIs do app. Primeiro os que o app tende a BAIXAR (raw, api, codeload, github.io,
     * gist); links de github.com costumam ser só referência de biblioteca e vêm por último.
     */
    fun refs(m: ApiMap.Mapa): List<Ref> {
        val todos = m.servidores.flatMap { s -> s.caminhos.ifEmpty { listOf("/") }.mapNotNull { ref(s.host, it) } }
        val peso = { r: Ref -> when { r.onde == "raw.githubusercontent.com" -> 0; r.onde == "api.github.com" || r.onde == "codeload.github.com" -> 1; r.onde.endsWith(".github.io") -> 2; r.onde.startsWith("gist.") -> 3; else -> 4 } }
        // o mesmo repositório (sem diferença de maiúsculas) uma vez só; repositório ganha da conta sozinha
        val porNome = LinkedHashMap<String, Ref>()
        todos.sortedWith(compareBy({ peso(it) }, { it.repo == null })).forEach { r -> porNome.putIfAbsent(r.nome.lowercase(), r) }
        val comRepo = porNome.values.filter { it.repo != null }.map { it.owner.lowercase() }.toSet()
        return porNome.values.filter { it.repo != null || it.owner.lowercase() !in comRepo }
    }

    /**
     * O que a API do GitHub respondeu → estado. [repoCode] = código de /repos/dono/repo (null quando é só a conta;
     * 301 = mudou, com o nome novo em [nomeCompleto] quando deu para ler); [userCode] = código de /users/dono
     * (quando o repositório deu 404 ou mudou, ou quando é só a conta).
     */
    fun estado(ref: Ref, repoCode: Int?, privado: Boolean?, nomeCompleto: String?, userCode: Int?, erro: String? = null): Visto = when {
        erro != null -> Visto(ref, Estado.NAO_DEU, erro)
        ref.repo == null -> when (userCode) {
            200 -> Visto(ref, Estado.CONTA_EXISTE)
            404 -> Visto(ref, Estado.DONO_NAO_EXISTE)
            else -> Visto(ref, Estado.NAO_DEU, "o GitHub respondeu $userCode")
        }
        repoCode == 301 || (repoCode == 200 && nomeCompleto != null && !nomeCompleto.equals(ref.nome, ignoreCase = true)) ->
            Visto(ref, if (userCode == 404) Estado.NOME_LIVRE else Estado.TRANSFERIDO, nomeCompleto?.takeIf { !it.equals(ref.nome, ignoreCase = true) })
        repoCode == 200 -> Visto(ref, if (privado == true) Estado.PRIVADO else Estado.PUBLICO)
        repoCode == 404 && userCode == 404 -> Visto(ref, Estado.DONO_NAO_EXISTE)
        repoCode == 404 && userCode == 200 -> Visto(ref, Estado.PRIVADO_OU_APAGADO)
        else -> Visto(ref, Estado.NAO_DEU, "o GitHub respondeu ${repoCode ?: userCode}")
    }

    /** Linha do cartão: nome e o que isso quer dizer, com o link quando há. */
    fun linha(v: Visto): Pair<String, String> {
        val ref = v.ref.baixa
        val icone = when (v.estado) {
            Estado.PUBLICO, Estado.CONTA_EXISTE -> "🌐"; Estado.PRIVADO, Estado.PRIVADO_OU_APAGADO -> "🔒"
            Estado.DONO_NAO_EXISTE, Estado.NOME_LIVRE -> "🚨"; Estado.TRANSFERIDO -> "ℹ️"; Estado.NAO_DEU -> "❔"
        }
        val novo = v.detalhe?.let { " para $it" } ?: ""
        val texto = when (v.estado) {
            Estado.PUBLICO -> if (ref) "Público: qualquer pessoa vê o que o app baixa daqui" else "Código aberto · link de referência no código (normal ser público; o app não baixa daqui)"
            Estado.CONTA_EXISTE -> "Conta pública no GitHub"
            Estado.PRIVADO -> "Privado"
            Estado.PRIVADO_OU_APAGADO -> if (ref) "Privado ou apagado: de fora não dá para saber. Se o app acessa, a chave de acesso está dentro dele" else "Privado ou apagado (link de referência no código)"
            Estado.DONO_NAO_EXISTE -> "O dono NÃO existe mais: qualquer pessoa pode criar essa conta e entregar o que quiser ao app (sequestro de repositório)"
            Estado.NOME_LIVRE -> "Mudou$novo e o dono antigo NÃO existe mais: qualquer pessoa pode criar a conta e pegar o nome antigo"
            Estado.TRANSFERIDO -> "Transferido$novo. O dono antigo ainda existe, então ninguém de fora pega esse nome"
            Estado.NAO_DEU -> "Não deu para conferir" + (v.detalhe?.let { ": $it" } ?: "")
        }
        return "$icone ${v.ref.nome}" to (texto + " · em ${v.ref.onde}" + (v.link?.let { " · $it" } ?: ""))
    }
}
