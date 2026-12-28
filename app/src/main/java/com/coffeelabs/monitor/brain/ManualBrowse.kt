package com.coffeelabs.monitor.brain

/**
 * O Manual aberto ali mesmo, no painel dele (1.3.0): os assuntos, depois os grupos de cada assunto e, por fim, os
 * comandos. Antes, tocar num assunto mandava "manual X" para a conversa. Lógica pura, para dar para testar.
 */
object ManualBrowse {
    /** Uma linha que leva a outro lugar do manual. */
    data class Row(val title: String, val sub: String, val section: String, val group: String?)

    /** Onde você está: [section] e [group] (null = ainda não escolheu). */
    data class Place(val section: String? = null, val group: String? = null)

    /**
     * Uma página do manual: o título grande e a linha de baixo, o texto de abertura, as linhas que levam adiante
     * ([rows]) ou os comandos da página ([entries]), e para onde o "voltar" leva ([up]; null = já é o começo).
     */
    data class Page(val big: String, val sub: String, val intro: String, val rows: List<Row>, val entries: List<ManualEntry>, val up: Place?)

    private fun count(n: Int) = if (n == 1) "1 comando" else "$n comandos"

    fun page(m: Manual, at: Place): Page {
        val sec = m.sections.firstOrNull { it.title == at.section }
        if (sec == null) {
            val body = m.sections.filter { it.title != ManualLogic.NEWS }
            val rows = body.map { Row(it.title, count(it.entries.size), it.title, null) } +
                m.sections.filter { it.title == ManualLogic.NEWS }.map { Row("Novidades", "O que mudou nas últimas versões", it.title, null) }
            return Page(count(body.sumOf { it.entries.size }), "Abra um assunto ou procure embaixo", "", rows, emptyList(), null)
        }
        val news = sec.title == ManualLogic.NEWS
        val grp = sec.groups.firstOrNull { it.title == at.group }
        // assunto com um grupo só (e as Novidades): os comandos aparecem direto, sem uma página no meio
        if (grp == null && (news || sec.groups.size <= 1)) {
            val sub = if (news) "Da versão mais nova para a mais antiga" else count(sec.entries.size)
            return Page(sec.title, sub, listOf(sec.intro, sec.groups.singleOrNull()?.intro.orEmpty()).filter { it.isNotBlank() }.joinToString(" "), emptyList(), sec.entries, Place())
        }
        if (grp == null) return Page(sec.title, count(sec.entries.size), sec.intro, sec.groups.map { Row(it.title, count(it.entries.size), sec.title, it.title) }, emptyList(), Place())
        return Page(grp.title, "${sec.title} · ${count(grp.entries.size)}", grp.intro, emptyList(), grp.entries, Place(sec.title))
    }

    /** O lugar depois de tocar numa linha. */
    fun open(r: Row): Place = Place(r.section, r.group)
}
