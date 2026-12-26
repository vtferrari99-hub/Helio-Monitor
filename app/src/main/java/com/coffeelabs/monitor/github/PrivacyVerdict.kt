package com.coffeelabs.monitor.github

/**
 * 1.46.0: "está privado?" vira uma resposta de sim ou não, numa view própria. Aqui fica só a conta (sem tela e sem
 * internet), para poder ser testada: entender se a frase é uma PERGUNTA (e não um pedido de travar) e decidir o
 * SIM / NÃO a partir da lista de repositórios.
 */
object PrivacyVerdict {

    /** "está privado?", "é público?", "meus repositórios estão públicos?", "ficou aberto?" */
    private val ask = Regex("\\b(?:esta|ta|e|eh|ficou|continua|segue|ainda e|ainda esta|sao|estao|tao|virou)\\s+(?:\\w+\\s+)?(?:privad[oa]s?|public[oa]s?|abert[oa]s?|fechad[oa]s?|visive(?:l|is))\\b")

    /** Pedido de mudar (isso é a trava, que leva às Configurações do GitHub), não pergunta. */
    private val order = Regex("\\b(?:deix\\w*|torn\\w*|coloc\\w*|mud\\w*|troc\\w*|trav\\w*|bloque\\w*|fecha|feche|esconde\\w*|como (?:faco|deixo|coloco|torno|mudo))\\b")

    /** [q] já normalizado (minúsculo e sem acento). */
    fun isQuestion(q: String): Boolean {
        val s = q.replace(Regex("[!?.,;:]+"), " ").replace(Regex("\\s+"), " ").trim()
        return ask.containsMatchIn(s) && !order.containsMatchIn(s)
    }

    /**
     * A resposta. [yes] = true (SIM, privado), false (NÃO, tem coisa pública) ou null (não dá para saber).
     * [rows] = cada repositório com "privado" ou "público" (só quando a pergunta é do GitHub inteiro).
     */
    data class Result(val yes: Boolean?, val subject: String, val text: String, val rows: List<Pair<String, String>>)

    const val QUESTION = "Está privado?"

    /**
     * [repos] = (nome, privado?) que o Hélio enxerga; [target] = o repositório da pergunta (null = o GitHub inteiro);
     * [seesPrivate] = tem o token (sem ele o GitHub só mostra os públicos).
     */
    fun of(repos: List<Pair<String, Boolean>>, target: String?, seesPrivate: Boolean): Result {
        if (target != null) {
            val hit = repos.firstOrNull { it.first.equals(target, ignoreCase = true) }
            return when {
                hit?.second == true -> Result(true, hit.first, "Sim, o ${hit.first} está privado. 🔒", emptyList())
                hit?.second == false -> Result(false, hit.first, "Não, o ${hit.first} está público: qualquer pessoa vê o código.", emptyList())
                !seesPrivate -> Result(null, target, "Não sei: sem o token só enxergo os públicos, e o $target não está entre eles.", emptyList())
                else -> Result(null, target, "Não achei o $target entre os seus repositórios.", emptyList())
            }
        }
        val rows = repos.sortedWith(compareBy<Pair<String, Boolean>> { it.second }.thenBy { it.first.lowercase() })
            .map { (name, priv) -> name to if (priv) "privado" else "público" }
        val open = repos.filterNot { it.second }.map { it.first }
        return when {
            repos.isEmpty() -> Result(null, "Seu GitHub", if (seesPrivate) "Não achei repositórios no seu GitHub." else "Não sei: sem o token só enxergo os públicos, e não vi nenhum.", emptyList())
            open.isNotEmpty() -> Result(
                false, "Seu GitHub",
                if (open.size == 1) "Não: o ${open[0]} está público." else "Não: ${open.size} repositórios estão públicos.",
                rows,
            )
            !seesPrivate -> Result(null, "Seu GitHub", "Não sei: sem o token só enxergo os públicos.", rows)
            else -> Result(true, "Seu GitHub", if (repos.size == 1) "Sim, está tudo privado. 🔒" else "Sim, os ${repos.size} estão privados. 🔒", rows)
        }
    }
}
