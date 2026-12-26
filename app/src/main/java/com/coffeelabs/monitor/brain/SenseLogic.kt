package com.coffeelabs.monitor.brain

import kotlin.math.sqrt

/**
 * Um exemplo do "cérebro" (EmbeddingGemma): uma forma de dizer ([text]) e o pedido que o Hélio sabe responder ([target]).
 * [mine] = veio das suas frases (correções, 👍, palpites): some quando as memórias estão trancadas pela trava de pânico.
 */
data class SenseExample(val text: String, val target: String, val mine: Boolean)

/** O pedido mais parecido com a sua frase e o quanto parece (0 a 1). [via] = o exemplo que mais se pareceu. */
data class SenseGuess(val target: String, val score: Float, val via: String)

/** O que fazer com a frase que as regras não entenderam. */
sealed class SenseDecision {
    /** Muito parecido com um pedido só: segue ele. */
    data class Run(val target: String, val score: Float) : SenseDecision()
    /** Meio parecido: mostra até 3 palpites como botões. */
    data class Offer(val targets: List<String>) : SenseDecision()
    /** Nada parecido: não é comando (vai para a biblioteca ou para a busca). */
    data object Nothing : SenseDecision()
}

/**
 * Regras do entendimento pelo sentido (camada 1 do cérebro). Lógica pura, sem Android: dá para testar com vetores falsos.
 * O modelo transforma cada frase num vetor; frases que querem dizer a mesma coisa ficam com vetores parecidos
 * (cosseno perto de 1). O Hélio compara a sua frase com os exemplos e decide entre seguir, oferecer palpites ou deixar passar.
 */
object SenseLogic {
    /** Prefixos de tarefa do EmbeddingGemma 2 (sem eles o vetor fica pior para comparar). */
    const val CLASSIFY = "task: classification | text: "
    const val QUERY = "task: search query | text: "
    const val DOC = "task: search result | text: "

    /** Tamanho do vetor (o modelo permite cortar em 128/256/512/768 sem perder muito). */
    const val DIM = 256

    /** Segue sozinho a partir daqui, se o segundo pedido mais parecido ficar bem atrás. */
    const val RUN_AT = 0.86f
    /** Distância mínima para o segundo colocado (senão vira palpite, para você escolher). */
    const val MARGIN = 0.04f
    /** Abaixo disso não é palpite: não parece com nada que o Hélio sabe fazer. */
    const val OFFER_AT = 0.70f
    /** Pesquisa da biblioteca parecida o bastante para responder dela. */
    const val STUDY_AT = 0.72f
    const val MAX_OFFERS = 3
    /** Frases maiores que isso não viram exemplo nem pergunta para o cérebro. */
    const val MAX_LEN = 160

    // ---------- vetores ----------

    fun norm(v: FloatArray): FloatArray {
        var s = 0.0
        for (x in v) s += x * x
        val n = sqrt(s).toFloat()
        return if (n <= 1e-6f) v.copyOf() else FloatArray(v.size) { v[it] / n }
    }

    /** Corta no tamanho [dim] (Matryoshka) e normaliza. */
    fun fit(v: FloatArray, dim: Int = DIM): FloatArray = norm(if (v.size > dim) v.copyOf(dim) else v)

    /** Cosseno entre dois vetores (0 se o tamanho não bate). */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        if (na <= 0.0 || nb <= 0.0) return 0f
        return (dot / (sqrt(na) * sqrt(nb))).toFloat()
    }

    /** Chave do cache de vetores: o texto como o modelo recebe (prefixo + frase limpa). */
    fun key(prefix: String, text: String): String = prefix + clean(text)

    fun clean(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    // ---------- exemplos ----------

    /**
     * Junta os exemplos. Os de fábrica: cada pedido que o Hélio conhece com as palavras dele.
     * Os seus: correções ("não era isso", palpite tocado) e frases que ele entendeu e você aprovou.
     * Frase perigosa (senha, token, número longo), longa ou repetida não entra.
     */
    fun examples(
        builtIn: List<Pair<String, String>>,
        fixes: List<Fix>,
        train: List<TrainPair>,
        locked: Boolean,
    ): List<SenseExample> {
        val out = LinkedHashMap<String, SenseExample>()
        fun put(text: String, target: String, mine: Boolean) {
            val t = clean(text)
            val g = clean(target)
            if (t.length < 2 || t.length > MAX_LEN || g.isEmpty() || g.length > MAX_LEN) return
            if (PhraseFix.unsafe(t) || PhraseFix.unsafe(g)) return
            // o seu exemplo vence o de fábrica com a mesma frase
            val k = ChatBook.norm(t)
            if (!mine && out.containsKey(k)) return
            out[k] = SenseExample(t, g, mine)
        }
        builtIn.forEach { (text, target) -> put(text, target, false) }
        if (!locked) {
            // frase que as regras entenderam e você aprovou (👍): ela mesma é o pedido. As que ele só "entendeu" ficam de fora:
            // tinham erro de digitação e pedaços soltos ("de sol"), que viravam palpites estranhos
            train.filter { it.source == "joinha" && it.phrase.trim().split(Regex("\\s+")).size >= 2 }.forEach { put(it.phrase, it.phrase, true) }
            // correções: o que você disse → o que queria dizer
            fixes.forEach { put(it.said, it.meant, true) }
        }
        return out.values.toList()
    }

    // ---------- decisão ----------

    /** Os pedidos mais parecidos com [q] (um por pedido, do mais parecido para o menos). */
    fun rank(q: FloatArray, vectors: List<Pair<SenseExample, FloatArray>>, max: Int = 5): List<SenseGuess> {
        val best = HashMap<String, SenseGuess>()
        for ((ex, v) in vectors) {
            val s = cosine(q, v)
            val k = ChatBook.norm(ex.target)
            val old = best[k]
            if (old == null || s > old.score) best[k] = SenseGuess(ex.target, s, ex.text)
        }
        return best.values.sortedByDescending { it.score }.take(max)
    }

    fun decide(guesses: List<SenseGuess>): SenseDecision {
        val first = guesses.firstOrNull() ?: return SenseDecision.Nothing
        if (first.score < OFFER_AT) return SenseDecision.Nothing
        val second = guesses.getOrNull(1)?.score ?: 0f
        if (first.score >= RUN_AT && first.score - second >= MARGIN) return SenseDecision.Run(first.target, first.score)
        return SenseDecision.Offer(guesses.filter { it.score >= OFFER_AT }.take(MAX_OFFERS).map { it.target })
    }

    // ---------- cache de vetores (cifrado por quem grava) ----------

    /** Vetor ↔ bytes (float32, little-endian) para o cache. */
    fun toBytes(v: FloatArray): ByteArray {
        val b = java.nio.ByteBuffer.allocate(v.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        v.forEach { b.putFloat(it) }
        return b.array()
    }

    fun fromBytes(b: ByteArray): FloatArray {
        val buf = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return FloatArray(b.size / 4) { buf.getFloat() }
    }

    /**
     * Cache inteiro em bytes: [n][ (tamanho da chave)(chave UTF-8)(tamanho do vetor)(floats) ]...
     * Só guarda vetores do tamanho [DIM]; entrada estragada para a leitura no ponto em que estragou.
     */
    fun pack(cache: Map<String, FloatArray>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(out)
        val ok = cache.filter { it.value.size == DIM }
        d.writeInt(ok.size)
        ok.forEach { (k, v) ->
            val kb = k.toByteArray(Charsets.UTF_8)
            d.writeInt(kb.size); d.write(kb)
            d.writeInt(v.size); v.forEach { d.writeFloat(it) }
        }
        d.flush()
        return out.toByteArray()
    }

    fun unpack(b: ByteArray): Map<String, FloatArray> {
        val out = LinkedHashMap<String, FloatArray>()
        runCatching {
            val d = java.io.DataInputStream(java.io.ByteArrayInputStream(b))
            val n = d.readInt()
            require(n in 0..200_000)
            repeat(n) {
                val kl = d.readInt(); require(kl in 1..4096)
                val kb = ByteArray(kl); d.readFully(kb)
                val vl = d.readInt(); require(vl == DIM)
                out[String(kb, Charsets.UTF_8)] = FloatArray(vl) { d.readFloat() }
            }
        }
        return out
    }
}
