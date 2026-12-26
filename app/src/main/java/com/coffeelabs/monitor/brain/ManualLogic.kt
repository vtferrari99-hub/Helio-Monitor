package com.coffeelabs.monitor.brain

/** Um comando do manual: o que você diz e o que o Hélio faz. [group] = o grupo dentro da seção (ou a própria seção). */
data class ManualEntry(val say: String, val does: String, val section: String, val group: String)

/** Um grupo de comandos ("Firewall" dentro de "Segurança"). */
data class ManualGroup(val title: String, val intro: String, val entries: List<ManualEntry>)

/** Uma seção do manual ("Segurança"), com o texto de abertura e os grupos. */
data class ManualSection(val title: String, val intro: String, val groups: List<ManualGroup>) {
    val entries: List<ManualEntry> get() = groups.flatMap { it.entries }
}

/** O manual inteiro: a versão do Hélio que ele descreve e as seções. */
data class Manual(val version: String, val sections: List<ManualSection>)

/** O que o chat Manual achou para uma pergunta. */
sealed class ManualHit {
    data class Section(val section: ManualSection) : ManualHit()
    data class Group(val section: ManualSection, val group: ManualGroup) : ManualHit()
    data class Found(val entries: List<ManualEntry>, val sections: List<String>) : ManualHit()
    object None : ManualHit()
}

/**
 * O manual do Hélio (arquivo `assets/helio/manual.md`): ler, achar a seção e procurar o comando.
 * Sem Android (dá para testar). Formato do arquivo:
 * - `versao: X.Y.Z` (a versão do Hélio que o manual descreve);
 * - `## Seção`, `### Grupo`;
 * - `- o que você diz | o que o Hélio faz`;
 * - `# …` = comentário; qualquer outra linha = texto de abertura da seção ou do grupo.
 */
object ManualLogic {
    /** Quantos comandos a busca mostra. */
    const val TOP = 8

    fun parse(text: String): Manual {
        var version = ""
        val sections = ArrayList<ManualSection>()
        var secTitle: String? = null
        var secIntro = StringBuilder()
        val groups = ArrayList<ManualGroup>()
        var grpTitle: String? = null
        var grpIntro = StringBuilder()
        val entries = ArrayList<ManualEntry>()

        fun closeGroup() {
            val sec = secTitle ?: return
            if (grpTitle != null || entries.isNotEmpty()) groups += ManualGroup(grpTitle ?: sec, grpIntro.toString().trim(), entries.toList())
            grpTitle = null; grpIntro = StringBuilder(); entries.clear()
        }
        fun closeSection() {
            closeGroup()
            secTitle?.let { sections += ManualSection(it, secIntro.toString().trim(), groups.toList()) }
            secTitle = null; secIntro = StringBuilder(); groups.clear()
        }

        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> {}
                line.startsWith("versao:") -> version = line.removePrefix("versao:").trim()
                line.startsWith("### ") -> { closeGroup(); grpTitle = line.removePrefix("### ").trim() }
                line.startsWith("## ") -> { closeSection(); secTitle = line.removePrefix("## ").trim() }
                line.startsWith("#") -> {}
                line.startsWith("- ") && secTitle != null -> {
                    val body = line.removePrefix("- ")
                    val cut = body.indexOf(" | ")
                    val (say, does) = if (cut >= 0) body.substring(0, cut).trim() to body.substring(cut + 3).trim() else body.trim() to ""
                    entries += ManualEntry(say, does, secTitle!!, grpTitle ?: secTitle!!)
                }
                secTitle != null -> (if (grpTitle != null || entries.isNotEmpty()) grpIntro else secIntro).append(line).append(' ')
            }
        }
        closeSection()
        return Manual(version, sections)
    }

    private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim().replace(Regex("\\bwi fi\\b"), "wifi")

    private val stop = setOf(
        "manual", "comando", "comandos", "do", "da", "de", "dos", "das", "o", "a", "os", "as", "um", "uma", "e", "como", "eu", "que",
        "qual", "quais", "para", "pra", "no", "na", "nos", "nas", "meu", "minha", "meus", "minhas", "helio", "com", "sobre", "faz",
        "fazer", "faco", "posso", "tem", "ter", "ver", "mostra", "mostrar", "me", "se", "em", "por", "isso", "esse", "essa", "voce",
        "ajuda", "lista", "mais", "algum", "alguma", "onde", "quero", "queria", "saber", "uso", "usar", "funciona", "abrir", "quem", "esta", "estao", "tudo", "vejo",
    )

    /** Seção das novidades por versão (fica fora da busca). */
    const val NEWS = "Novidades"

    /** Palavras que querem dizer a mesma coisa (pelas raízes): "verificação de app" acha "valide o app". */
    private val synonyms: List<Set<String>> = listOf(
        setOf("verif", "valid", "anali", "checa", "check", "exami", "confe", "testa", "inspe", "audit"),
        setOf("bloqu", "trava", "corta", "barra", "imped", "proib"),
        setOf("liber", "desbl", "destr", "solta"),
        setOf("apaga", "delet", "exclu", "remov", "limpa"),
        setOf("wifi", "rede"),
        setOf("celul", "telef"),
        setOf("vigia", "monit", "acomp"),
        setOf("perig", "golpe", "malic", "suspe", "virus", "risco"),
        setOf("energ", "bater", "carga"),
        setOf("quent", "esque", "tempe", "calor"),
    )

    /** A palavra e os sinônimos dela. */
    private fun alike(w: String): Set<String> = synonyms.firstOrNull { w in it }?.let { it + w } ?: setOf(w)

    /** Raiz curta da palavra, para "bloqueio" achar "bloquear" e "baterias" achar "bateria". */
    private fun stem(w: String) = if (w.length <= 5) w.trimEnd('s') else w.take(5)

    private fun words(s: String): List<String> = norm(s).split(' ').filter { it.length >= 3 && it !in stop }.map(::stem).distinct()

    /** Procura no manual: seção pelo nome, grupo pelo nome, ou os comandos que mais batem com as palavras. */
    fun find(m: Manual, question: String): ManualHit {
        val q = norm(question).removePrefix("manual ").removePrefix("do helio ").removePrefix("comandos ").removePrefix("de ").removePrefix("do ").removePrefix("da ").trim()
        if (q.isEmpty()) return ManualHit.None
        for (s in m.sections) {
            if (norm(s.title) == q) return ManualHit.Section(s)
            for (g in s.groups) if (norm(g.title) == q && g.title != s.title) return ManualHit.Group(s, g)
        }
        val ws = words(q)
        if (ws.isEmpty()) return ManualHit.None
        // a frase é só o nome do grupo ("como uso o firewall?" → firewall)
        for (s in m.sections) for (g in s.groups) {
            if (g.title == s.title) continue
            val gw = words(g.title)
            if (gw.isNotEmpty() && ws.size == gw.size && gw.all { it in ws }) return ManualHit.Group(s, g)
        }
        // Novidades não entram na busca (são as mesmas coisas, contadas por versão)
        val pool = m.sections.filter { it.title != NEWS }.flatMap { it.entries }.map { e ->
            val say = words(e.say).toSet()
            Triple(e, say, say + words(e.does) + words(e.group))
        }
        // palavra rara pesa mais que palavra comum ("valide" vale mais que "app")
        val df = HashMap<String, Int>()
        pool.forEach { (_, _, all) -> all.forEach { df[it] = (df[it] ?: 0) + 1 } }
        fun idf(w: String) = df[w]?.let { kotlin.math.ln((pool.size + 1.0) / it) } ?: 0.0
        val scored = pool.map { (e, say, all) ->
            // cada palavra sua conta uma vez, pelo melhor sinônimo (a palavra exata vale mais); no que você diz vale mais que no que o Hélio faz
            e to ws.sumOf { w -> alike(w).maxOf { v -> (if (v == w) 1.0 else 0.6) * idf(v) * ((if (v in say) 3 else 0) + (if (v in all) 1 else 0)) } }
        }.filter { it.second > 0.0 }.sortedByDescending { it.second }
        if (scored.isEmpty()) return ManualHit.None
        val best = scored.first().second
        val top = scored.filter { it.second * 2 >= best }.take(TOP).map { it.first }
        return ManualHit.Found(top, top.map { it.section }.distinct())
    }
}
