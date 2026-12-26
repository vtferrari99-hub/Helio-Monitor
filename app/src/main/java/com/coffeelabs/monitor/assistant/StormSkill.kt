package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ChatBook
import com.coffeelabs.monitor.brain.CodeReport
import com.coffeelabs.monitor.brain.CodeReview
import com.coffeelabs.monitor.brain.Risk

/**
 * Storm: o chat do revisor de segurança de código.
 *
 * - Dentro do chat Storm: cole o código (Kotlin, Java, manifesto, Gradle) e o Hélio aponta as falhas.
 * - Em qualquer chat: código colado (quando é claramente código) ou "revisar código: <código>" é revisado ali mesmo;
 *   "storm" / "revisar código" abre o chat Storm.
 * - Depois de uma revisão: "corrigir 2" / "explicar 2" detalha o ponto e mostra como arrumar.
 *
 * Só leitura: não altera arquivo, não executa nada e não usa internet. O código colado não fica
 * guardado (pode ter senha ou chave): na tela e na memória do chat entra só "Código para revisar · N linhas".
 */
object StormSkill {
    const val ROOM = "storm"
    private const val SHOWN = 6

    /** Última revisão (só os trechos já mascarados), para "corrigir 2". Fica na memória do app, não em arquivo. */
    @Volatile private var last: CodeReport? = null

    fun forget() { last = null }

    private val askRaw = Regex(
        "(?is)^\\s*(?:h[eé]lio[,:]?\\s+)?(?:storm|revisor\\s+de\\s+c[oó]digo|(?:revis(?:ar|a|e)|analis(?:ar|a|e)|verific(?:ar|a|que)|confer(?:ir|e|a)|chec(?:ar|a|que))\\s+(?:(?:o|a|meu|este|esse|um)\\s+)?(?:seguran[cç]a\\s+d[eo]\\s+)?(?:(?:meu|este|esse)\\s+)?c[oó]digo)\\b\\s*[:\\-]?\\s*(.*)$",
    )
    private val detailRx = Regex("^(storm\\s+)?(?:corrigir|corrige|corrija|como corrigir|como corrijo|arrumar|arruma|detalhar|detalha|detalhe|explicar|explica|explique|ver|mostrar|mostra)\\s+(?:o\\s+|a\\s+)?(?:(?:ponto|item|falha|numero)\\s+)?(\\d{1,2})$")
    private val helpRx = Regex("^(?:ajuda|como funciona|o que voce faz(?: aqui)?|o que e (?:o )?storm|para que serve(?: (?:o )?storm)?|storm ajuda)$")

    fun hello(): Reply = Reply(
        "Storm. Cole um trecho de código e eu aponto as falhas de segurança. Só leio: não altero nem envio nada.",
        null,
        listOf(ChatAction("O que eu confiro?", ChatAction.Kind.ASK, query = "storm ajuda")),
    )

    private fun help(): Reply = Reply(
        "Confiro ${CodeReview.checks} tipos de falha: senha ou chave no código, conexão sem cifra, certificado não conferido, " +
            "criptografia fraca, SQL e comandos montados com texto, WebView aberta, dado sensível em log ou arquivo, e portas expostas no manifesto. " +
            "Aceito Kotlin, Java, manifesto e Gradle. É uma lista de padrões: não achar nada não garante que está seguro.",
    )

    /** O texto que vai para a tela e para a memória do chat no lugar do código colado (null = mostra como você escreveu). */
    fun shownAs(raw: String, roomId: String?): String? {
        val code = codeIn(raw, roomId) ?: return null
        val n = code.lines().count { it.isNotBlank() }
        return "Código para revisar · $n linha" + if (n == 1) "" else "s"
    }

    /** O código dentro do pedido: tudo o que foi colado no Storm, ou o que vem depois de "revisar código:". */
    private fun codeIn(raw: String, roomId: String?): String? {
        askRaw.find(raw)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && CodeReview.looksLikeCode(it) }?.let { return it }
        if (askRaw.find(raw) != null) return null
        // no Storm basta parecer código; nos outros chats só quando é código com certeza (mensagem com link segue para a checagem de golpe)
        return raw.takeIf { if (roomId == ROOM) CodeReview.looksLikeCode(it) else CodeReview.surelyCode(it) }
    }

    fun answer(raw: String, rooms: RoomsAccess?): Reply? {
        val book = rooms?.book()
        val here = book?.room?.id
        val inStorm = here == ROOM
        codeIn(raw, here)?.let { return report(CodeReview.review(it).also { r -> last = r }) }

        val q = ChatBook.norm(raw)
        detailRx.find(q)?.let { m ->
            if (m.groupValues[1].isEmpty() && !inStorm) return null
            return detail(m.groupValues[2].toInt())
        }
        if (q == "storm ajuda" || (inStorm && helpRx.matches(q))) return help()
        // "de novo" depois de uma revisão: o código não ficou guardado, então não dá para repetir sozinho
        if (q.startsWith("codigo para revisar")) return Reply("Eu não guardo o código que você cola. Cole de novo e eu reviso.")
        if (askRaw.find(raw)?.groupValues?.get(1)?.isBlank() == true) {
            val exists = book?.rooms?.any { it.id == ROOM } == true
            return when {
                inStorm -> hello()
                exists -> hello().copy(room = ROOM)
                // o chat Storm foi apagado: a revisão continua valendo em qualquer chat
                else -> Reply("Diga \"revisar código:\" e cole o código em seguida, que eu aponto as falhas de segurança. Só leio: não altero nem envio nada.")
            }
        }
        return null
    }

    private fun where(line: Int) = if (line > 0) "L$line · " else ""

    private fun report(r: CodeReport): Reply {
        val size = "${r.lines} linha" + (if (r.lines == 1) "" else "s") + " (${r.lang})"
        val cut = if (r.truncated) " O código era longo: conferi só o começo." else ""
        if (r.findings.isEmpty()) return Reply(
            "Não achei falha conhecida em $size. Isso não garante que está seguro: confiro uma lista de padrões.$cut",
            ChatCard("Storm · revisão", listOf("Pontos achados" to "0", "Tipos conferidos" to CodeReview.checks.toString()), Tone.GOOD),
        )
        val parts = Risk.values().mapNotNull { k -> r.count(k).takeIf { it > 0 }?.let { n -> "$n ${k.label}" + if (n > 1) "s" else "" } }
        val n = r.findings.size
        return Reply(
            "Achei $n ponto" + (if (n == 1) "" else "s") + " em $size: ${parts.joinToString(", ")}.$cut",
            ChatCard(
                "Storm · revisão",
                r.findings.mapIndexed { i, f -> "${i + 1}. ${where(f.line)}${f.title}" to f.risk.label },
                if (r.count(Risk.ALTO) > 0) Tone.BAD else Tone.NEUTRAL,
                limit = SHOWN,
            ),
            // um botão por ponto (os primeiros): mostra o porquê e a correção
            (1..minOf(n, 3)).map { i -> ChatAction("Corrigir $i", ChatAction.Kind.ASK, query = "storm corrigir $i") },
        )
    }

    private fun detail(n: Int): Reply {
        val r = last ?: return Reply("Ainda não revisei nenhum código nesta sessão. Cole o código no chat Storm e eu aponto os pontos.")
        val f = r.findings.getOrNull(n - 1) ?: return Reply(
            if (r.findings.isEmpty()) "A última revisão não teve pontos." else "A última revisão tem ${r.findings.size} ponto(s). Diga um número de 1 a ${r.findings.size}.",
        )
        val text = buildString {
            append("$n. ${f.title} · ${f.risk.label}")
            if (f.line > 0) append(" · linha ${f.line}")
            append("\n\n").append(f.snippet)
            append("\n\nPor quê: ").append(f.why)
            append("\n\nComo corrigir: ").append(f.fix)
            if (f.example.isNotBlank()) append("\n\nExemplo:\n").append(f.example)
        }
        val next = if (n < r.findings.size) listOf(ChatAction("Corrigir ${n + 1}", ChatAction.Kind.ASK, query = "storm corrigir ${n + 1}")) else emptyList()
        return Reply(text, null, next)
    }
}
