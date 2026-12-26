package com.coffeelabs.monitor.brain

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import com.coffeelabs.monitor.util.HelioText

/**
 * Laço de raciocínio do Hélio (1.25.0), a partir do esqueleto do dono (`RaciocinioLaco.kt`):
 * gerador, verificador, memória associativa e controlador.
 *
 * Primeiro uso: contas. "quanto é 3 + 4 × 2?" vira passos ("4 × 2 = 8", "3 + 8 = 11"); cada passo só entra
 * se o verificador conferir a conta E a ordem das operações. A resposta final ainda é conferida por um
 * segundo caminho (outra forma de calcular), e só sai se os dois baterem.
 *
 * O gerador daqui é por regras (não chuta). Ele lê as regras na memória: sem elas, tenta a operação da
 * esquerda e o verificador rejeita, como no esqueleto. A interface [Gerador] deixa trocar por um modelo
 * (o Gemma do celular) sem mexer no verificador: o modelo propõe, o verificador decide.
 *
 * Lógica pura: sem Android, sem internet. Limites para não travar: 40 operações, 18 dígitos por número.
 */

sealed interface Proposta {
    /** Um passo: [texto] para mostrar, [alvo] = posição do operador na expressão atual. */
    data class Passo(val texto: String, val alvo: Int = -1) : Proposta
    data class Final(val resposta: String) : Proposta
}

sealed interface Veredito {
    object Aprovado : Veredito
    data class Reprovado(val motivo: String) : Veredito
}

/** Pedaço da conta: número, operador (+ - * /) ou parêntese. */
sealed interface Tok {
    data class Num(val v: BigDecimal) : Tok
    data class Op(val c: Char) : Tok
    object Abre : Tok
    object Fecha : Tok
}

class Estado(val problema: String, val original: List<Tok>) {
    var expr: List<Tok> = original
    val passos = mutableListOf<String>()
    val rejeicoes = mutableListOf<String>()
}

fun interface Gerador {
    fun propor(estado: Estado, contexto: List<String>): List<Proposta>
}

fun interface Verificador {
    fun verificar(proposta: Proposta, estado: Estado): Veredito
}

/** Memória associativa simples: recupera fatos por sobreposição de termos (sem acento). */
class MemoriaAssociativa(private val fatos: List<String>) {
    private val separador = Regex("[^\\p{L}\\p{N}]+")
    private fun termos(s: String) = HelioText.plain(s).split(separador).filter { it.length > 2 }.toSet()

    fun buscar(consulta: String, limite: Int = 3): List<String> {
        val t = termos(consulta)
        return fatos
            .map { fato -> fato to termos(fato).count { it in t } }
            .filter { (_, pontos) -> pontos > 0 }
            .sortedByDescending { (_, pontos) -> pontos }
            .take(limite)
            .map { (fato, _) -> fato }
    }
}

/** O que saiu do laço: a resposta (ou null), os passos aceitos, as rejeições e se o segundo caminho bateu. */
data class Raciocinio(
    val expressao: String,
    val resposta: String?,
    val passos: List<String>,
    val rejeicoes: List<String>,
    val contexto: List<String>,
    val conferido: Boolean,
    val problema: String? = null,
)

/** Laço principal: gera candidatos, verifica, aceita ou rejeita, e decide quando parar. */
class ControladorRaciocinio(
    private val gerador: Gerador,
    private val verificador: Verificador,
    private val memoria: MemoriaAssociativa,
    private val orcamento: Int = 120,
) {
    fun resolver(estado: Estado, consulta: String): Raciocinio {
        val contexto = memoria.buscar(consulta)
        repeat(orcamento) {
            var avancou = false
            for (candidato in gerador.propor(estado, contexto)) {
                when (val veredito = verificador.verificar(candidato, estado)) {
                    is Veredito.Reprovado -> estado.rejeicoes += veredito.motivo
                    Veredito.Aprovado -> {
                        when (candidato) {
                            is Proposta.Final -> return Raciocinio(
                                Contas.mostrar(estado.original), candidato.resposta,
                                estado.passos.toList(), estado.rejeicoes.toList(), contexto, conferido = true,
                            )
                            is Proposta.Passo -> {
                                estado.passos += candidato.texto
                                estado.expr = Contas.aplicar(estado.expr, candidato.alvo)
                            }
                        }
                        avancou = true
                        break
                    }
                }
            }
            // nenhum candidato passou: o gerador não tem mais o que propor
            if (!avancou) return falhou(estado, contexto)
        }
        return falhou(estado, contexto) // orçamento esgotado sem resposta final
    }

    private fun falhou(e: Estado, ctx: List<String>) = Raciocinio(
        Contas.mostrar(e.original), null, e.passos.toList(), e.rejeicoes.toList(), ctx,
        conferido = false, problema = e.rejeicoes.lastOrNull(),
    )
}

/** Contas: ler a frase, achar a operação da vez, aplicar e calcular por um segundo caminho. */
object Contas {
    const val MAX_OPS = 40
    private const val MAX_DIGITS = 18
    private val MC = MathContext(20, RoundingMode.HALF_EVEN)

    /** As regras que o gerador busca na memória (as mesmas que o verificador sempre aplica). */
    val REGRAS = listOf(
        "Parênteses primeiro: resolva de dentro para fora.",
        "Multiplicação e divisão antes de adição e subtração.",
        "Mesma prioridade: da esquerda para a direita.",
        "Porcentagem: 15% é 15 dividido por 100.",
        "Divisão por zero não existe.",
    )

    fun prec(c: Char) = if (c == '*' || c == '/') 2 else 1
    fun nome(c: Char) = when (c) { '+' -> "adição"; '-' -> "subtração"; '*' -> "multiplicação"; else -> "divisão" }
    private fun sinal(c: Char) = when (c) { '*' -> "×"; '/' -> "÷"; '-' -> "−"; else -> "+" }

    fun fmt(v: BigDecimal): String {
        val s = v.round(MathContext(12, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        val plain = (if (s.scale() < 0) s.setScale(0) else s).toPlainString()
        return plain.replace('.', ',')
    }

    fun mostrar(t: List<Tok>): String = buildString {
        for (k in t) when (k) {
            is Tok.Num -> { if (isNotEmpty() && last() != '(') append(' '); append(fmt(k.v)) }
            is Tok.Op -> append(' ').append(sinal(k.c))
            Tok.Abre -> { if (isNotEmpty() && last() != '(') append(' '); append('(') }
            Tok.Fecha -> append(')')
        }
    }

    // ---------- ler ----------

    private val palavras = listOf(
        Regex("\\bmultiplicad[oa] por\\b") to " * ", Regex("\\bdividid[oa] por\\b") to " / ", Regex("\\bdivid[oa] por\\b") to " / ",
        Regex("\\bvezes\\b") to " * ", Regex("\\bmais\\b") to " + ", Regex("\\bmenos\\b") to " - ",
        Regex("(?<=[\\d)\\s])x(?=[\\s\\d(])") to " * ", Regex("\\bpor cento\\b") to "%",
    )

    /**
     * A conta da frase, ou null se não for só uma conta. Aceita 3,5 e 3.5, ×, ÷, x, "vezes", "mais", "menos",
     * "dividido por", parênteses e "15% de 200". Precisa de pelo menos uma operação.
     */
    fun parse(text: String): List<Tok>? {
        var s = HelioText.plain(text).replace('×', '*').replace('÷', '/').replace('−', '-').replace('–', '-')
        palavras.forEach { (rx, to) -> s = s.replace(rx, to) }
        s = s.replace(Regex("%\\s*(?:de|do|da)\\b"), "% *")
        // milhar com ponto ("1.000") vira número; vírgula decimal vira ponto
        s = s.replace(Regex("(?<=\\d)\\.(?=\\d{3}(?!\\d))"), "").replace(Regex("(?<=\\d),(?=\\d)"), ".")
        val out = mutableListOf<Tok>()
        var i = 0
        fun prevIsValue() = out.lastOrNull().let { it is Tok.Num || it == Tok.Fecha }
        while (i < s.length) {
            val ch = s[i]
            when {
                ch.isWhitespace() -> i++
                ch.isDigit() || (ch == '.' && i + 1 < s.length && s[i + 1].isDigit()) ||
                    (ch == '-' && !prevIsValue() && i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] == '.')) -> {
                    val start = i
                    if (ch == '-') i++
                    while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                    val raw = s.substring(start, i)
                    if (raw.count { it.isDigit() } > MAX_DIGITS || raw.count { it == '.' } > 1) return null
                    var v = raw.toBigDecimalOrNull() ?: return null
                    if (i < s.length && s[i] == '%') { v = v.divide(BigDecimal(100), MC); i++ }
                    if (prevIsValue()) return null
                    out += Tok.Num(v)
                }
                ch in "+-*/" -> {
                    if (ch == '-' && !prevIsValue() && i + 1 < s.length && s[i + 1] == '(') { out += Tok.Num(BigDecimal(-1)); out += Tok.Op('*'); i++; continue }
                    if (!prevIsValue()) return null
                    out += Tok.Op(ch); i++
                }
                ch == '(' -> { if (prevIsValue()) { out += Tok.Op('*') }; out += Tok.Abre; i++ }
                ch == ')' -> { if (!prevIsValue()) return null; out += Tok.Fecha; i++ }
                else -> return null
            }
        }
        if (out.isEmpty() || !prevIsValue()) return null
        var depth = 0
        for (t in out) { if (t == Tok.Abre) depth++; if (t == Tok.Fecha) depth--; if (depth < 0) return null }
        if (depth != 0) return null
        val ops = out.count { it is Tok.Op }
        if (ops == 0 || ops > MAX_OPS) return null
        return tidy(out)
    }

    private val gatilho = Regex("^(?:h[eé]lio,?\\s+)?(?:quanto (?:e|da|fica|vale|seria)|calcul[ae]r?|resolv[ae]r?|faz(?: a| essa)? conta(?: de)?|conta:|qual (?:e )?o resultado de|me diz quanto (?:e|da))\\s+")
    private val cauda = Regex("(?:,\\s*(?=[a-z])|\\s+(?:considerando|seguindo|usando|por favor|pra mim|para mim)\\b).*$")

    /**
     * O trecho da conta numa frase: "quanto é 3 + 4 × 2, considerando a ordem?" → "3 + 4 × 2".
     * Sem palavra de pedido ("quanto é", "calcula", "resolve"…), só vale se a frase inteira for a conta.
     */
    fun extrair(frase: String): String? {
        val n = HelioText.plain(frase).trim().trimEnd('?', '!', '.', '=', ' ')
        val m = gatilho.find(n)
        val resto = if (m != null) n.substring(m.range.last + 1) else n
        if (parse(resto) != null) return resto
        if (m == null) return null
        return cauda.replace(resto, "").trim().trimEnd('?', '!', '.', '=', ' ').takeIf { parse(it) != null }
    }

    /** "(5)" vira "5" (sem passo: não há conta). */
    fun tidy(t: List<Tok>): List<Tok> {
        var cur = t
        while (true) {
            val k = cur.indices.firstOrNull { it + 2 < cur.size && cur[it] == Tok.Abre && cur[it + 1] is Tok.Num && cur[it + 2] == Tok.Fecha } ?: return cur
            cur = cur.subList(0, k) + cur[k + 1] + cur.subList(k + 3, cur.size)
        }
    }

    // ---------- a vez de cada operação ----------

    /** Operadores com número dos dois lados (podem ser calculados agora, se a ordem deixar). */
    fun redexes(t: List<Tok>): List<Int> = t.indices.filter { t[it] is Tok.Op && t.getOrNull(it - 1) is Tok.Num && t.getOrNull(it + 1) is Tok.Num }

    /** A operação [i] é a da vez? null = sim; senão, o motivo (é o que o verificador diz). */
    fun porQueNao(t: List<Tok>, i: Int): String? {
        val op = (t.getOrNull(i) as? Tok.Op)?.c ?: return "não é uma operação"
        if (t.getOrNull(i - 1) !is Tok.Num || t.getOrNull(i + 1) !is Tok.Num) return "falta número de um dos lados"
        // o trecho entre os parênteses que envolvem [i]
        var l = i - 1; var depth = 0
        while (l >= 0) { if (t[l] == Tok.Fecha) depth++; if (t[l] == Tok.Abre) { if (depth == 0) break; depth-- }; l-- }
        var r = i + 1; depth = 0
        while (r < t.size) { if (t[r] == Tok.Abre) depth++; if (t[r] == Tok.Fecha) { if (depth == 0) break; depth-- }; r++ }
        val inside = t.subList(l + 1, r)
        if (inside.any { it == Tok.Abre }) return "os parênteses de dentro vêm primeiro"
        val first = (l + 1 until r).filter { t[it] is Tok.Op }
        val top = first.maxOf { prec((t[it] as Tok.Op).c) }
        if (prec(op) < top) return "a ${nome((t[first.first { prec((t[it] as Tok.Op).c) == top }] as Tok.Op).c)} vem antes da ${nome(op)}"
        val leftmost = first.first { prec((t[it] as Tok.Op).c) == top }
        if (leftmost != i) return "com a mesma prioridade, vale a da esquerda"
        return null
    }

    fun calcular(a: BigDecimal, op: Char, b: BigDecimal): BigDecimal? = when (op) {
        '+' -> a.add(b, MC)
        '-' -> a.subtract(b, MC)
        '*' -> a.multiply(b, MC)
        else -> if (b.signum() == 0) null else a.divide(b, MC)
    }

    fun passoTexto(t: List<Tok>, i: Int): String? {
        val a = (t[i - 1] as Tok.Num).v; val op = (t[i] as Tok.Op).c; val b = (t[i + 1] as Tok.Num).v
        val c = calcular(a, op, b) ?: return null
        return "${fmt(a)} ${sinal(op)} ${fmt(b)} = ${fmt(c)}"
    }

    fun aplicar(t: List<Tok>, i: Int): List<Tok> {
        val a = (t[i - 1] as Tok.Num).v; val op = (t[i] as Tok.Op).c; val b = (t[i + 1] as Tok.Num).v
        val c = calcular(a, op, b) ?: return t
        return tidy(t.subList(0, i - 1) + Tok.Num(c) + t.subList(i + 2, t.size))
    }

    // ---------- segundo caminho (para conferir a resposta) ----------

    /** Calcula a conta inteira de outro jeito (descida recursiva). null = divisão por zero ou conta quebrada. */
    fun avaliar(t: List<Tok>): BigDecimal? = runCatching { Descida(t).tudo() }.getOrNull()

    private class Descida(val t: List<Tok>) {
        var p = 0
        fun tudo(): BigDecimal? = expr()?.takeIf { p == t.size }
        fun expr(): BigDecimal? {
            var v = term() ?: return null
            while (p < t.size && (t[p] as? Tok.Op)?.c.let { it == '+' || it == '-' }) {
                val op = (t[p++] as Tok.Op).c
                v = Contas.calcular(v, op, term() ?: return null) ?: return null
            }
            return v
        }
        fun term(): BigDecimal? {
            var v = factor() ?: return null
            while (p < t.size && (t[p] as? Tok.Op)?.c.let { it == '*' || it == '/' }) {
                val op = (t[p++] as Tok.Op).c
                v = Contas.calcular(v, op, factor() ?: return null) ?: return null
            }
            return v
        }
        fun factor(): BigDecimal? = when (val k = t[p++]) {
            is Tok.Num -> k.v
            Tok.Abre -> expr()?.takeIf { p < t.size && t[p] == Tok.Fecha }?.also { p++ }
            else -> null
        }
    }
}

/** Gerador por regras: com as regras na memória, propõe a operação da vez; sem elas, tenta a da esquerda primeiro. */
class GeradorContas : Gerador {
    override fun propor(estado: Estado, contexto: List<String>): List<Proposta> {
        val t = estado.expr
        if (t.size == 1 && t[0] is Tok.Num) return listOf(Proposta.Final(Contas.fmt((t[0] as Tok.Num).v)))
        val reds = Contas.redexes(t)
        val sabeAOrdem = contexto.any { "antes" in HelioText.plain(it) }
        val ordem = if (sabeAOrdem) reds.sortedBy { if (Contas.porQueNao(t, it) == null) 0 else 1 } else reds
        return ordem.map { i -> Proposta.Passo(Contas.passoTexto(t, i) ?: "${Contas.mostrar(t.subList(i - 1, i + 2))} = ?", i) }
    }
}

/** Verificador: confere a ordem e a conta de cada passo; a resposta final é conferida por um segundo caminho. */
class VerificadorContas : Verificador {
    override fun verificar(proposta: Proposta, estado: Estado): Veredito = when (proposta) {
        is Proposta.Passo -> {
            val t = estado.expr
            val i = proposta.alvo
            val motivo = if (i !in t.indices) "passo fora da conta" else Contas.porQueNao(t, i)
            when {
                motivo != null -> Veredito.Reprovado("${proposta.texto.substringBefore(" =")}: $motivo")
                Contas.passoTexto(t, i) == null -> Veredito.Reprovado("${proposta.texto.substringBefore(" =")}: divisão por zero não existe")
                Contas.passoTexto(t, i) != proposta.texto -> Veredito.Reprovado("${proposta.texto}: a conta dá ${Contas.passoTexto(t, i)!!.substringAfter("= ")}")
                else -> Veredito.Aprovado
            }
        }
        is Proposta.Final -> {
            val atual = (estado.expr.singleOrNull() as? Tok.Num)?.v
            val outroCaminho = Contas.avaliar(estado.original)
            when {
                atual == null -> Veredito.Reprovado("a conta ainda não terminou")
                Contas.fmt(atual) != proposta.resposta -> Veredito.Reprovado("resposta final não bate com o último passo aceito")
                outroCaminho == null || Contas.fmt(outroCaminho) != proposta.resposta -> Veredito.Reprovado("o segundo caminho deu outro resultado")
                else -> Veredito.Aprovado
            }
        }
    }
}

/** Ponto de entrada: a conta da frase resolvida passo a passo e conferida. null = a frase não é uma conta. */
object Raciocinar {
    fun conta(pergunta: String, memoria: MemoriaAssociativa = MemoriaAssociativa(Contas.REGRAS), gerador: Gerador = GeradorContas()): Raciocinio? {
        val trecho = Contas.extrair(pergunta) ?: return null
        val expr = Contas.parse(trecho) ?: return null
        val consulta = buildString {
            append(pergunta)
            expr.filterIsInstance<Tok.Op>().map { Contas.nome(it.c) }.distinct().forEach { append(' ').append(it) }
            if (expr.any { it == Tok.Abre }) append(" parênteses")
            if ('%' in pergunta) append(" porcentagem")
            if (expr.filterIsInstance<Tok.Op>().map { Contas.prec(it.c) }.distinct().size > 1 || expr.count { it is Tok.Op } > 1) append(" prioridade antes")
        }
        val estado = Estado(pergunta, expr)
        return ControladorRaciocinio(gerador, VerificadorContas(), memoria).resolver(estado, consulta)
    }
}
