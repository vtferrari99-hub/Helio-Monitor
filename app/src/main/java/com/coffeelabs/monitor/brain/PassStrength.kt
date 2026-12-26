package com.coffeelabs.monitor.brain

import java.security.SecureRandom
import kotlin.math.log2

/**
 * Força da senha do backup (a da Wallet e a dos chats/Gavetas). Lógica pura, para dar para testar.
 *
 * O arquivo do backup fica no Drive. Quem pegar esse arquivo (um vazamento, por exemplo) só precisa adivinhar a senha,
 * e quem ataca começa pelas listas de senhas comuns e pelos padrões ("abcdef123456", "senha1234567", "qwertyuiop12").
 * Por isso contar caracteres não basta: aqui se estima quantos "bits de sorte" a senha tem de verdade, descontando
 * sequências, linhas do teclado, repetições, anos, palavras comuns e frases de palavras normais.
 *
 * Régua: pelo menos [MIN_BITS] bits, o mesmo que 5 palavras sorteadas da lista de 2048 (11 bits cada).
 * [generate] sorteia essas 5 palavras com o gerador seguro do celular.
 */
object PassStrength {
    const val MIN_BITS = 55.0
    const val WORDS = 5

    /** Senhas e palavras que toda lista de ataque testa primeiro (já sem acento). Valem só [COMMON_BITS] cada. */
    private val COMMON = setOf(
        "senha", "password", "passw0rd", "admin", "root", "login", "teste", "test", "secret", "segredo", "acesso",
        "qwerty", "azerty", "abc", "iloveyou", "teamo", "amor", "amore", "love", "deus", "jesus", "cristo", "familia", "mae", "pai",
        "brasil", "brazil", "flamengo", "corinthians", "palmeiras", "santos", "gremio", "vasco", "botafogo", "cruzeiro", "saopaulo",
        "futebol", "football", "soccer", "princesa", "princess", "dragon", "monkey", "master", "shadow", "sunshine", "superman",
        "batman", "starwars", "pokemon", "minecraft", "freedom", "whatever", "welcome", "hello", "ola", "bemvindo", "trustno1",
        "helio", "wallet", "carteira", "bitcoin", "crypto", "solana", "ethereum", "backup", "google", "drive", "samsung", "galaxy",
        "android", "iphone", "celular", "casa", "carro", "gato", "cachorro", "vida", "feliz", "felicidade", "sucesso", "dinheiro",
        "cafe", "leite", "azul", "verde", "preto", "branco", "cavalo", "maria", "joao", "jose", "ana", "pedro", "lucas", "gabriel",
        "rafael", "daniel", "bruno", "felipe", "vinicius", "janeiro", "fevereiro", "marco", "abril",
        "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro", "verao", "inverno", "mudar", "trocar",
    )
    private const val COMMON_BITS = 8.0
    private val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm", "1234567890", "abcdefghijklmnopqrstuvwxyz")
    private val LEET = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's', '!' to 'i')
    private val YEAR = Regex("(19|20)\\d\\d")
    private val SEP = Regex("[\\s\\-_.,;:/]+")
    private val VOWELS = "aeiouy".toSet()

    /** Sorteia [n] palavras diferentes da lista (2048 palavras = 11 bits cada), separadas por espaço. */
    fun generate(words: List<String>, n: Int = WORDS, rnd: SecureRandom = SecureRandom()): String {
        require(words.size >= 1024) { "lista curta demais para sortear senha" }
        // sem repetir palavra (repetida não soma força)
        val picked = LinkedHashSet<Int>()
        while (picked.size < n) picked += rnd.nextInt(words.size)
        return picked.joinToString(" ") { words[it] }
    }

    /** Bits estimados. [wordList] = a lista de 2048 (as palavras dela valem 11 bits quando a senha é só palavras). */
    fun bits(pass: String, wordList: Set<String> = emptySet()): Double {
        if (pass.isEmpty()) return 0.0
        // frase de palavras sorteadas da lista (o formato do "Gerar senha")
        val tokens = pass.lowercase().trim().split(SEP).filter { it.isNotEmpty() }
        if (wordList.isNotEmpty() && tokens.size >= 4 && tokens.all { it in wordList } && tokens.toSet().size == tokens.size) {
            return tokens.size * log2(wordList.size.toDouble())
        }
        val raw = pass
        val low = raw.lowercase()
        val norm = String(CharArray(low.length) { LEET[low[it]] ?: low[it] })
        val used = BooleanArray(raw.length)
        var bits = 0.0
        // 1) palavras comuns (também em l33t: s3nh4), das maiores para as menores
        for (w in COMMON.sortedByDescending { it.length }) {
            var from = 0
            while (true) {
                val i = norm.indexOf(w, from)
                if (i < 0) break
                if ((i until i + w.length).none { used[it] }) {
                    bits += COMMON_BITS
                    for (k in i until i + w.length) used[k] = true
                }
                from = i + 1
            }
        }
        // 2) anos (1990, 2026...)
        YEAR.findAll(raw).forEach { m ->
            if (m.range.none { used[it] }) { bits += 7.0; m.range.forEach { used[it] = true } }
        }
        // 3) sequências, linhas do teclado e repetições de 3 ou mais
        var i = 0
        while (i < raw.length) {
            if (used[i]) { i++; continue }
            var j = i + 1
            while (j < raw.length && !used[j] && step(low[j - 1], low[j], if (j - i >= 2) low[j - 2] else null)) j++
            val len = j - i
            if (len >= 3) {
                bits += log2(classSize(low[i]).toDouble()) + log2(len.toDouble())
                for (k in i until j) used[k] = true
                i = j
            } else i++
        }
        // 4) o resto, por pedaço do mesmo tipo
        var k = 0
        while (k < raw.length) {
            if (used[k]) { k++; continue }
            val type = kind(raw[k])
            var e = k
            while (e < raw.length && !used[e] && kind(raw[e]) == type) e++
            val seg = raw.substring(k, e)
            bits += when (type) {
                0 -> letters(seg)
                1 -> seg.length * log2(10.0)
                // separador sozinho entre palavras ("cafe-com-leite") quase não soma
                else -> if (seg.length == 1 && (seg[0].isWhitespace() || seg[0] in "-_.")) 1.0 else seg.length * log2(33.0)
            }
            k = e
        }
        return bits
    }

    /** null = a senha serve; senão, o motivo em português simples. */
    fun problem(pass: String, minLen: Int, wordList: Set<String> = emptySet()): String? = when {
        pass.length < minLen -> "A senha precisa de pelo menos $minLen caracteres."
        bits(pass, wordList) < MIN_BITS ->
            "Senha fácil de adivinhar (sequência, palavra comum, ano ou frase curta). Toque em \"Gerar senha\" para 5 palavras sorteadas, ou use uma senha longa e sem padrão."
        else -> null
    }

    // letras: palavra pronunciável vale ~2 bits por letra (é o que ataque com dicionário explora); letras soltas valem o alfabeto inteiro
    private fun letters(seg: String): Double {
        val l = seg.lowercase()
        val vowels = l.count { it in VOWELS }
        val mixed = seg.any { it.isUpperCase() } && seg.drop(1).any { it.isUpperCase() }
        val alphabet = if (mixed) 52.0 else 26.0
        val wordy = seg.length >= 3 && vowels * 10 >= seg.length * 3
        return if (wordy) seg.length * 2.0 + (if (mixed) seg.length * 0.5 else 0.0) else seg.length * log2(alphabet)
    }

    private fun kind(c: Char): Int = when {
        c.isLetter() -> 0
        c.isDigit() -> 1
        else -> 2
    }

    private fun classSize(c: Char): Int = when (kind(c)) { 0 -> 26; 1 -> 10; else -> 33 }

    /** [b] continua o padrão que vinha de [a] (e de [before])? Mesma letra, +1/-1 no alfabeto ou vizinha numa linha do teclado. */
    private fun step(a: Char, b: Char, before: Char?): Boolean {
        if (kind(a) != kind(b) || kind(a) == 2) return a == b
        if (a == b) return before == null || before == a
        val d = b.code - a.code
        if (d == 1 || d == -1) return before == null || (a.code - before.code) == d
        for (r in ROWS) {
            val x = r.indexOf(a); val y = r.indexOf(b)
            if (x >= 0 && y >= 0 && (y - x == 1 || y - x == -1)) {
                if (before == null) return true
                val z = r.indexOf(before)
                return z >= 0 && (x - z) == (y - x)
            }
        }
        return false
    }
}
