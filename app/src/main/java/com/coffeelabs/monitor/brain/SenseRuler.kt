package com.coffeelabs.monitor.brain

import kotlin.math.ceil
import kotlin.math.floor

/**
 * Régua do cérebro (0.98.0): mede no SEU celular se os cortes do cérebro (seguir sozinho ≥ 0,86, palpite ≥ 0,70)
 * estão bons. Pergunta ao cérebro frases de prova que NÃO estão nos exemplos e confere se o pedido mais parecido
 * é o certo. Só sugere os cortes: nada muda sozinho. Tudo no celular; as frases de prova são fixas (não são suas).
 */
object SenseRuler {
    const val ASK = "régua do cérebro"

    /** Frases de prova: (frase, pedido esperado). Ficam fora dos exemplos de fábrica (o teste confere). */
    val probes: List<Pair<String, String>> = listOf(
        "a bateria ainda dura quanto tempo hoje" to "Como está a bateria?",
        "meu celular está quase descarregado?" to "Como está a bateria?",
        "a porcentagem cai rápido demais" to "Velocidade de descarga",
        "minha bateria já está velha?" to "Saúde da bateria",
        "quanto sobrou de memória ram" to "Abra RAM",
        "qual aplicativo come mais memória" to "Quais apps usam mais RAM?",
        "o armazenamento do telefone está no limite?" to "Abra memória",
        "preciso abrir espaço para tirar fotos" to "Liberar espaço",
        "tem fotos iguais repetidas?" to "Arquivos duplicados",
        "o telefone está arrastando" to "Otimizar o celular",
        "o celular está muito quente agora" to "Temperatura do celular",
        "qual app comeu minha internet do plano" to "Uso de dados",
        "quanto tempo eu gastei no celular hoje" to "Tempo de tela",
        "instalaram algum app novo aqui?" to "Apps instalados recentes",
        "acho que meu celular tem algum espião" to "Tem algo suspeito?",
        "faz uma busca por ameaças agora" to "Varredura agora",
        "que app pode ouvir o que eu falo" to "Quem usa microfone e câmera?",
        "meu bloqueio de tela está bom?" to "Proteções do aparelho",
        "qual android está instalado" to "Sistema",
        "a internet está funcionando bem?" to "Rede e Wi-Fi",
        "esse wi-fi aberto do shopping é perigoso?" to "Esse Wi-Fi é seguro?",
        "quem está usando o wi-fi de casa agora" to "Quem está no meu Wi-Fi?",
        "me avisa se aparecer aparelho estranho na rede" to "Vigiar minha rede",
        "quem conectou no wi-fi ontem à noite" to "Histórico da rede",
        "o roteador tem alguma porta exposta?" to "Checar roteador",
        "esse link que me mandaram é golpe?" to "Isso é golpe?",
        "quero ver a câmera do portão" to "Minhas câmeras",
        "tem algum rastreador me seguindo agora?" to "Guarda",
        "quero que ninguém veja meu celular" to "Modo discreto",
        "vai esfriar hoje?" to "Como está o clima?",
        "amanhã chove?" to "Vai chover amanhã?",
        "teve alguma novidade nos repositórios?" to "O que aconteceu no GitHub?",
        "alguém entrou no meu repositório?" to "Visitas do GitHub",
        "quais alertas você me deu hoje" to "Meus alertas",
        "como está o celular de modo geral" to "Resumo do celular",
        "por que você ficou amarelo?" to "qual o alerta?",
    )

    /** O que o cérebro respondeu para uma frase de prova: o esperado e os pedidos mais parecidos (do maior para o menor). */
    data class Result(val expected: String, val guesses: List<SenseGuess>)

    data class Report(
        val total: Int,
        val right: Int,
        /** Menor e maior nota dos acertos (o pedido certo em 1º); null = nenhum acerto. */
        val rightMin: Float?,
        val rightMax: Float?,
        /** Maior nota de um erro (o pedido errado em 1º); null = nenhum erro. */
        val wrongMax: Float?,
        /** Corte sugerido para seguir sozinho e para mostrar palpites. */
        val runAt: Float,
        val offerAt: Float,
    )

    private fun same(a: String, b: String) = ChatBook.norm(a) == ChatBook.norm(b)

    /**
     * Mede os resultados e sugere os cortes:
     * - seguir sozinho: a menor nota em que, daí para cima, no máximo 5% dos 1ºs lugares estão errados (entre 0,75 e 0,95);
     * - palpites: um pouco abaixo da menor nota que o pedido certo teve entre os 5 primeiros (entre 0,55 e o corte de seguir − 0,05).
     */
    fun measure(results: List<Result>): Report {
        val tops = results.mapNotNull { r -> r.guesses.firstOrNull()?.let { g -> g.score to same(g.target, r.expected) } }
        val right = tops.filter { it.second }.map { it.first }
        val wrong = tops.filterNot { it.second }.map { it.first }
        var run = SenseLogic.RUN_AT
        if (tops.isNotEmpty()) {
            run = tops.map { it.first }.distinct().sorted().firstOrNull { t ->
                val above = tops.filter { it.first >= t }
                above.isNotEmpty() && above.count { !it.second } <= above.size * 0.05
            } ?: 0.95f
        }
        run = (ceil(run.coerceIn(0.75f, 0.95f) * 100f - 0.001f) / 100f)
        val found = results.mapNotNull { r -> r.guesses.firstOrNull { same(it.target, r.expected) }?.score }
        val offer = if (found.isEmpty()) SenseLogic.OFFER_AT
        else (floor((found.minOrNull()!! - 0.01f) * 100f + 0.001f) / 100f).coerceIn(0.55f, run - 0.05f)
        return Report(results.size, right.size, right.minOrNull(), right.maxOrNull(), wrong.maxOrNull(), run, offer)
    }

    private fun f(x: Float) = String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.2f", x)

    /** O relatório em poucas linhas. [pending] = exemplos que ainda não têm vetor (a medida ainda não vale inteira). */
    fun text(r: Report, pending: Int): String {
        if (r.total == 0) return "Não consegui medir: o cérebro não respondeu às frases de prova."
        val pct = r.right * 100 / r.total
        val spread = buildList {
            if (r.rightMin != null) add("acertos de ${f(r.rightMin)} a ${f(r.rightMax ?: r.rightMin)}")
            add(if (r.wrongMax != null) "erros até ${f(r.wrongMax)}" else "nenhum erro")
        }.joinToString(" · ")
        return buildString {
            append("Régua do cérebro: acertei ${r.right} de ${r.total} frases de prova ($pct%). ")
            append("$spread.\n")
            append("Seguir sozinho: hoje ${f(SenseLogic.RUN_AT)} → sugiro ${f(r.runAt)}.\n")
            append("Palpites: hoje ${f(SenseLogic.OFFER_AT)} → sugiro ${f(r.offerAt)}.\n")
            append("Eu só sugiro: os cortes não mudam sozinhos.")
            if (pending > 0) append(" Ainda faltam $pending exemplo(s) com vetor; rode de novo daqui a pouco para a medida valer inteira.")
        }
    }
}
