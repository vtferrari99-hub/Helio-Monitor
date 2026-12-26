package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.util.HelioText
import java.util.UUID

/**
 * Perguntas do Hélio (1.30.0), a partir do `PerguntasHelio.kt` do dono: o Hélio pergunta quando há dúvida de verdade
 * ou quando quer conhecer melhor você. Regras:
 * - nunca pergunta de tema sensível (senha, documentos, dinheiro, saúde, religião, política, Wallet…);
 * - no máximo [PoliticaDePerguntas.LIMITE_DIARIO] perguntas em 24 horas, uma de cada vez;
 * - "não perguntar sobre isso" vale para sempre (fica guardado na memória do Hélio, no celular);
 * - pergunta de conhecer você só uma vez por tema, e só quando o papo está calmo.
 * Lógica pura: o estado vem e volta da [HelioMemory].
 */

enum class Motivo { AMBIGUIDADE, CONFIRMAR_APRENDIZADO, FALTA_DADO, CONHECER_DONO }

data class Pergunta(
    val id: String,
    val texto: String,
    val motivo: Motivo,
    /** Chave usada por "não perguntar sobre isso" e para não repetir a pergunta. */
    val tema: String,
    /** Respostas prontas (viram botões). */
    val opcoes: List<String> = emptyList(),
    /** Aceita resposta curta escrita (além dos botões). */
    val livre: Boolean = false,
    /** No "Entendi: X. Certo?", o X que vai ser guardado se você confirmar. */
    val valor: String? = null,
    val criadaEm: Long = System.currentTimeMillis(),
)

// Temas que o Hélio nunca pergunta. Lista conservadora de propósito.
private val temasBloqueados = listOf(
    "senha", "pin", "chave", "seed", "codigo", "token",
    "cpf", "rg", "passaporte", "cartao", "conta bancaria",
    "saldo", "renda", "salario", "divida", "financ",
    "saude", "doenca", "remedio", "diagnostico",
    "religi", "partido", "vot", "eleic", "politic", "orientacao", "sexual", "gravidez",
    "wallet", "carteira", "cripto", "saque", "transferencia", "ordem de compra",
)

// Só limite à esquerda: "organização" não bloqueia "rg"; "religião" bloqueia "religi". Sem acento, para "código" e "codigo" valerem igual.
private val regexBloqueio = Regex("(?<!\\p{L})(" + temasBloqueados.joinToString("|") { Regex.escape(it) } + ")")

fun temaBloqueado(texto: String): Boolean = regexBloqueio.containsMatchIn(HelioText.plain(texto))

// ---------- fábricas de perguntas ----------

fun perguntaDeAmbiguidade(opcaoA: String, opcaoB: String): Pergunta = Pergunta(
    id = UUID.randomUUID().toString(),
    texto = "Você quis dizer: \"$opcaoA\", ou \"$opcaoB\"?",
    motivo = Motivo.AMBIGUIDADE,
    tema = "ambiguidade:$opcaoA|$opcaoB",
    opcoes = listOf(opcaoA, opcaoB),
)

fun perguntaDeConfirmacao(resumo: String, fonte: String, data: String): Pergunta = Pergunta(
    id = UUID.randomUUID().toString(),
    texto = "Achei isto em $fonte, de $data: \"$resumo\". Guardo no índice?",
    motivo = Motivo.CONFIRMAR_APRENDIZADO,
    tema = "confirmacao:$fonte",
    opcoes = listOf("Sim", "Não"),
)

fun perguntaDeFaltaDado(texto: String, tema: String): Pergunta = Pergunta(
    id = UUID.randomUUID().toString(),
    texto = texto,
    motivo = Motivo.FALTA_DADO,
    tema = tema,
)

/** Só temas de preferência. Nada de dado sensível. */
fun perguntasDeConhecimento(): List<Pergunta> = listOf(
    Triple("Você prefere respostas curtas ou detalhadas?", "estilo", listOf("Curtas", "Detalhadas")),
    Triple("Em quais horários prefere que eu não interrompa?", "silencio", listOf("Depois das 22h", "Durante o trabalho", "Pode sempre")),
    Triple("Quais aparelhos da casa você usa com mais frequência?", "aparelhos", emptyList()),
    Triple("Há algum assunto que você não quer que eu traga?", "assuntos", listOf("Não, pode tudo")),
).map { (texto, tema, opcoes) ->
    Pergunta(UUID.randomUUID().toString(), texto, Motivo.CONHECER_DONO, tema, opcoes, livre = opcoes.size < 3)
}

// ---------- interpretação das suas respostas (2ª parte do PerguntasHelio.kt) ----------
// Ordem: 1) comparação direta, sem modelo; 2) modelo, só para escolher entre opções ou propor um entendimento.
// Nada é guardado sem confirmação, exceto quando a comparação direta não deixa dúvida.

sealed interface Interpretacao {
    /** Resolvido sem dúvida. */
    data class Escolheu(val opcao: String) : Interpretacao
    /** Você precisa confirmar ("Entendi: X. Certo?"). */
    data class Propor(val entendimento: String) : Interpretacao
    /** Não guardar; perguntar de outro jeito. */
    object NaoEntendi : Interpretacao
}

/** Quem entende a resposta quando a comparação direta não basta (o Gemma do celular, ou nada). */
interface Classificador {
    fun escolher(pergunta: String, resposta: String, opcoes: List<String>): String?
    fun resumir(pergunta: String, resposta: String): String?
}

/** Instrução da conversa separada do Gemma (não entra no histórico do chat). */
const val INSTRUCAO_CLASSIFICADOR = "Você interpreta respostas curtas do dono de um celular a perguntas do assistente Hélio. " +
    "Responda só o que for pedido, sem explicar e sem repetir a pergunta."

/** O Gemma escolhe a opção ou resume a resposta. [perguntar] = conversa avulsa com o modelo (sem histórico). */
class ClassificadorGemma(private val perguntar: (String) -> String?) : Classificador {
    override fun escolher(pergunta: String, resposta: String, opcoes: List<String>): String? {
        val pedido = "Pergunta feita ao dono: \"$pergunta\"\nResposta do dono: \"$resposta\"\n" +
            "Responda somente com uma destas opções, exatamente como escritas: ${opcoes.joinToString(" | ")}. " +
            "Se não der para decidir, responda NENHUMA."
        val saida = normalizar(perguntar(pedido) ?: return null)
        return opcoes.firstOrNull { normalizar(it) == saida }
    }

    override fun resumir(pergunta: String, resposta: String): String? {
        val pedido = "Pergunta feita ao dono: \"$pergunta\"\nResposta do dono: \"$resposta\"\n" +
            "Escreva em uma frase curta o que o dono quis dizer. Se não estiver claro, responda NENHUMA."
        val saida = (perguntar(pedido) ?: return null).trim().trim('"').take(120)
        return if (saida.isBlank() || normalizar(saida) == "nenhuma" || temaBloqueado(saida)) null else saida
    }
}

/** Sem o modelo: não escolhe entre opções; para resposta livre, propõe o que você escreveu (você confirma). */
object ClassificadorSemModelo : Classificador {
    override fun escolher(pergunta: String, resposta: String, opcoes: List<String>): String? = null
    override fun resumir(pergunta: String, resposta: String): String? =
        resposta.trim().takeIf { it.length in 2..80 && !temaBloqueado(it) }
}

class Interpretador(private val classificador: Classificador) {
    fun interpretar(p: Pergunta, resposta: String): Interpretacao {
        interpretarDireto(p, resposta)?.let { return it }
        if (temaBloqueado(resposta)) return Interpretacao.NaoEntendi // dado sensível não vira lembrança
        if (p.motivo == Motivo.CONHECER_DONO) {
            // "curtas, por favor": parece "Curtas", mas você confirma (pode ter sido "nada de curtas")
            val r = normalizar(resposta).split(" ").toSet()
            val parecidas = p.opcoes.filter { op -> normalizar(op).split(" ").all { it in r } }
            if (parecidas.size == 1) return Interpretacao.Propor(parecidas.first())
        }
        if (p.opcoes.isNotEmpty() && !p.livre) {
            val escolha = classificador.escolher(p.texto, resposta, p.opcoes)
            if (escolha != null) return Interpretacao.Propor(escolha)
            // 1.36.0: pergunta para te conhecer aceita resposta com as suas palavras, fora das opções (você confirma antes de anotar)
            if (p.motivo != Motivo.CONHECER_DONO) return Interpretacao.NaoEntendi
        }
        val entendimento = classificador.resumir(p.texto, resposta)
        return if (entendimento != null) Interpretacao.Propor(entendimento) else Interpretacao.NaoEntendi
    }
}

/** Passo 1: comparação direta, sem modelo. Só devolve algo quando não há dúvida. */
fun interpretarDireto(p: Pergunta, resposta: String): Interpretacao? {
    val r = normalizar(resposta)
    if (r.isEmpty()) return null
    val palavras = r.split(" ").toSet()
    return when (p.motivo) {
        Motivo.CONFIRMAR_APRENDIZADO -> {
            val aceita = palavras.any { it in ACEITAR }
            val recusa = palavras.any { it in RECUSAR }
            when {
                aceita && !recusa -> Interpretacao.Escolheu("Sim")
                recusa && !aceita -> Interpretacao.Escolheu("Não")
                else -> null
            }
        }
        Motivo.AMBIGUIDADE -> {
            val escolhas = p.opcoes.filter { op -> normalizar(op).split(" ").all { it in palavras } }
            if (escolhas.size == 1) Interpretacao.Escolheu(escolhas.first()) else null
        }
        // conhecer você: o botão manda a opção exata (ou você escreveu igual) — sem dúvida
        Motivo.CONHECER_DONO -> p.opcoes.firstOrNull { normalizar(it) == r }?.let { Interpretacao.Escolheu(it) }
        else -> null
    }
}

/** Confirmação de um entendimento proposto pelo modelo. */
fun perguntaDeEntendimento(entendimento: String, tema: String): Pergunta = Pergunta(
    id = UUID.randomUUID().toString(),
    texto = "Entendi: $entendimento. Certo?",
    motivo = Motivo.CONFIRMAR_APRENDIZADO,
    tema = tema,
    opcoes = listOf("Sim", "Não"),
    valor = entendimento,
)

private val ACEITAR = setOf("sim", "s", "pode", "guarda", "guardar", "ok", "bora", "isso", "claro", "aceito", "certo", "exato")
private val RECUSAR = setOf("nao", "n", "nem", "nope", "negativo", "errado")

/** Tira maiúsculas, acentos e pontuação, para comparar "Não!" com "nao". */
fun normalizar(texto: String): String =
    HelioText.plain(texto).replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

// ---------- regras: quando perguntar ----------

/**
 * Política das perguntas, com o estado que fica guardado ([Estado]). [agora] é injetável para os testes.
 * Pergunta pendente: enquanto você não responde, a próxima é a mesma (uma por vez).
 */
class PoliticaDePerguntas(
    estado: Estado = Estado(),
    private val limiteDiario: Int = LIMITE_DIARIO,
    private val agora: () -> Long = { System.currentTimeMillis() },
) {
    /** O que sobrevive ao fechar o app: temas recusados, quando perguntou e os temas já perguntados. */
    data class Estado(
        val naoPerguntar: Set<String> = emptySet(),
        val enviadasEm: List<Long> = emptyList(),
        val perguntados: Set<String> = emptySet(),
    )

    /** Tema sem acento e minúsculo ("Ambiguidade:Câmera" e "ambiguidade:camera" são o mesmo). */
    private fun key(t: String) = HelioText.plain(t).trim()
    private val naoPerguntar = estado.naoPerguntar.map(::key).toMutableSet()
    private val enviadasEm = estado.enviadasEm.toMutableList()
    private val perguntados = estado.perguntados.toMutableSet()
    private val fila = ArrayDeque<Pergunta>()
    private var pendente: Pergunta? = null

    fun exportar() = Estado(naoPerguntar.toSet(), enviadasEm.toList(), perguntados.toSet())

    /** "parar de perguntar": nenhuma pergunta de conhecer você, nunca mais (até você pedir). */
    val calado get() = TODAS in naoPerguntar

    /** Enfileira só se o tema não for bloqueado, nem recusado por você, nem (para conhecer você) já perguntado. */
    fun enfileirar(p: Pergunta): Boolean {
        if (temaBloqueado(p.texto) || temaBloqueado(p.tema)) return false
        if (key(p.tema) in naoPerguntar) return false
        if (p.motivo == Motivo.CONHECER_DONO && (calado || p.tema in perguntados)) return false
        fila.addLast(p)
        return true
    }

    /** A próxima pergunta, se a regra deixar agora: uma por vez e no máximo [limiteDiario] nas últimas 24 horas. */
    fun proxima(): Pergunta? {
        pendente?.let { return it }
        val inicioJanela = agora() - 24L * 60 * 60 * 1000
        enviadasEm.removeAll { it < inicioJanela }
        if (enviadasEm.size >= limiteDiario) return null
        val p = fila.removeFirstOrNull() ?: return null
        pendente = p
        enviadasEm += agora()
        if (p.motivo == Motivo.CONHECER_DONO) perguntados += p.tema
        return p
    }

    /** Chame quando você responder à pergunta pendente. */
    fun respondida(id: String) {
        if (pendente?.id == id) pendente = null
    }

    /** "Não perguntar sobre isso": registra o tema (da pendente ou o que veio) e limpa a pergunta atual. */
    fun recusarTema(tema: String) {
        naoPerguntar += key(tema)
        if (pendente?.let { key(it.tema) } == key(tema)) pendente = null
    }

    fun pararDePerguntar() { naoPerguntar += TODAS }
    fun voltarAPerguntar() { naoPerguntar -= TODAS }

    companion object {
        const val LIMITE_DIARIO = 3
        const val TODAS = "*conhecer*"
    }
}
