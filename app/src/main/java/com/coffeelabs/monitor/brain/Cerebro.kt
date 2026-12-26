package com.coffeelabs.monitor.brain

import com.coffeelabs.monitor.util.HelioText
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Cérebro em trechos (1.26.0), a partir do esqueleto `helio.cerebro` do dono: roteador (o neurônio), memória de trechos
 * por cosseno e portão de saída. O resto do esqueleto o Hélio já tinha (Gemma no celular pelo LiteRT-LM, EmbeddingGemma,
 * regras que executam e pedem confirmação), então aqui entra só o que faltava, ligado no que existe:
 *
 * - quando nenhuma regra entendeu e a conversa livre vai responder, o [Roteador] decide o caminho:
 *   COMANDO (parece ordem que as regras não pegaram: o modelo só sugere o comando), BUSCA (pergunta com trecho
 *   parecido: o modelo recebe os 3 melhores trechos) ou CONVERSA (papo: sem trechos);
 * - os trechos são do manual do Hélio e do que você ensinou nos chats ("a TV é o aparelho 6"), com vetor do
 *   EmbeddingGemma, guardados cifrados como os outros vetores. Com a trava, só o manual;
 * - o [Portao] limpa a saída do modelo: corta o tamanho e esconde o que parecer senha, código ou token.
 *
 * Tudo no celular. O modelo continua sem executar nada.
 */

enum class Caminho { COMANDO, BUSCA, CONVERSA }

/** O neurônio do esqueleto: soma ponderada + viés, passada pela sigmoide (0 a 1). */
class Neuronio(private val pesos: DoubleArray, private val vies: Double) {
    fun ativar(x: DoubleArray): Double {
        var soma = vies
        for (i in pesos.indices) soma += pesos[i] * x[i]
        return 1.0 / (1.0 + exp(-soma))
    }
}

/**
 * O roteador: três sinais (parece comando, é pergunta, quanto o melhor trecho parece) e dois neurônios, com os pesos
 * do esqueleto. Pergunta é "?" no fim ou começo de pergunta ("como", "qual", "onde"…), porque no celular quase ninguém
 * digita o "?".
 */
class Roteador(
    private val neuronioComando: Neuronio = Neuronio(doubleArrayOf(4.0, -2.0, -1.0), -2.0),
    private val neuronioBusca: Neuronio = Neuronio(doubleArrayOf(-1.0, 2.0, 3.0), -2.5),
) {
    private val regexComando = Regex("(?<!\\p{L})(liga|desliga|abre|abrir|fecha|fechar|ativa|desativa|bloqueia|desbloqueia|apaga|apagar|instala|desinstala|trava|destrava|manda|envia)(?!\\p{L})")
    private val regexPergunta = Regex("^(?:h[eé]lio,?\\s+)?(?:como|qual|quais|quando|onde|aonde|quem|o que|oque|por que|porque|pq|quanto|quantos|quantas|pode|posso|da pra|tem como|existe|e possivel|voce sabe|sabe)\\b")

    fun sinais(texto: String, score: Double): DoubleArray {
        val t = HelioText.plain(texto).trim()
        return doubleArrayOf(
            if (regexComando.containsMatchIn(t)) 1.0 else 0.0,
            if (t.endsWith("?") || regexPergunta.containsMatchIn(t)) 1.0 else 0.0,
            score.coerceIn(0.0, 1.0),
        )
    }

    /**
     * Perguntas do Hélio (1.30.0): o roteador está em dúvida? (algum neurônio perto de 0,5, a menos de 0,1)
     * Aí, se houver duas opções de verdade, o Hélio pergunta em vez de chutar.
     */
    fun ambiguo(texto: String, score: Double): Boolean {
        val x = sinais(texto, score)
        val pc = neuronioComando.ativar(x)
        val pb = neuronioBusca.ativar(x)
        return kotlin.math.abs(pc - 0.5) < 0.1 || kotlin.math.abs(pb - 0.5) < 0.1
    }

    fun escolher(texto: String, score: Double): Caminho {
        val x = sinais(texto, score)
        return when {
            neuronioComando.ativar(x) > 0.5 -> Caminho.COMANDO
            neuronioBusca.ativar(x) > 0.5 -> Caminho.BUSCA
            else -> Caminho.CONVERSA
        }
    }
}

data class Trecho(val texto: String, val vetor: FloatArray)

/** Memória de trechos: os [k] mais parecidos com a consulta, pelo cosseno. */
class IndiceVetorial(private val trechos: MutableList<Trecho> = mutableListOf()) {
    fun adicionar(trecho: Trecho) { trechos += trecho }

    fun melhores(consulta: FloatArray, k: Int = 3): List<Pair<String, Double>> =
        trechos.map { it.texto to cosseno(consulta, it.vetor) }
            .sortedByDescending { it.second }
            .take(k)

    companion object {
        fun cosseno(a: FloatArray, b: FloatArray): Double {
            if (a.size != b.size) return 0.0
            var dot = 0.0; var na = 0.0; var nb = 0.0
            for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
            return if (na == 0.0 || nb == 0.0) 0.0 else dot / (sqrt(na) * sqrt(nb))
        }
    }
}

/** Os trechos que o Hélio pode mostrar ao modelo, e quais deles entram. */
object Trechos {
    /** Trecho abaixo disso não entra, mesmo no caminho BUSCA (parecido de longe só confunde o modelo). */
    const val MIN_SCORE = 0.55
    const val K = 3
    private const val MAX_FACTS = 120

    /** Uma linha por comando do manual: "No Hélio, "firewall" (Segurança › Firewall): Abre o firewall." */
    fun doManual(m: Manual?): List<String> = m?.sections.orEmpty().flatMap { s ->
        s.groups.flatMap { g -> g.entries.map { e -> "No Hélio, \"${e.say}\" (${s.title} › ${g.title}): ${e.does}".take(300) } }
    }

    /** O que você ensinou em cada chat ("Casa: a TV é o aparelho 6"). Com a trava, nada. */
    fun dosChats(rooms: List<Pair<String, List<String>>>, locked: Boolean): List<String> =
        if (locked) emptyList()
        else rooms.flatMap { (name, facts) -> facts.map { "Você me ensinou no chat $name: $it".take(300) } }.take(MAX_FACTS)

    /**
     * O comando de um trecho do manual ("No Hélio, "firewall, abrir firewall" (…)" → "firewall"). null = não é do manual.
     * 1.76.0: linha do manual entre parênteses ("(ouvido com o vocabulário do Hélio)") é descrição, não comando: null.
     */
    fun comando(trecho: String): String? =
        Regex("^No Hélio, \"(.+?)\" \\(").find(trecho)?.groupValues?.get(1)?.split(", ", " / ")?.firstOrNull()?.trim()
            ?.takeIf { it.isNotBlank() && "…" !in it && !it.startsWith("(") }

    /** O que você me contou nas perguntas do Hélio (1.30.0) vira trecho também: "Você me disse: respostas, curtas". */
    fun doPerfil(perfil: Map<String, String>, locked: Boolean): List<String> =
        if (locked) emptyList() else perfil.map { (k, v) -> "Você me disse (${when (k) { "estilo" -> "prefere respostas"; "silencio" -> "não interromper"; "aparelhos" -> "aparelhos que mais usa"; "assuntos" -> "assunto para eu não trazer"; else -> k }}): $v" }

    /** Os trechos que vão para o modelo: só no caminho BUSCA, só os parecidos o bastante, no máximo [K]. */
    fun escolhidos(caminho: Caminho, achados: List<Pair<String, Double>>): List<String> =
        if (caminho != Caminho.BUSCA) emptyList() else achados.filter { it.second >= MIN_SCORE }.take(K).map { it.first }
}

/** Portão de saída: regras finais antes de a resposta do modelo aparecer. */
object Portao {
    const val MAX = 2000
    private val segredo = Regex("(?i)\\b(senha|password|token|codigo de verificacao|código de verificação|pin)\\b\\s*[:=]\\s*\\S{4,}|\\b\\d{6,}\\b|gh[pousr]_[A-Za-z0-9]{20,}")

    /** Corta o tamanho e troca por [oculto] o que parecer senha, código ou token. */
    fun saida(texto: String): String = segredo.replace(texto.take(MAX)) { "[oculto]" }
}
