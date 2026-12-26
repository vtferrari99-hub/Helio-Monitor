package com.coffeelabs.monitor.store

import org.json.JSONObject

/**
 * Senhas das Gavetas (1.68.0): o gerador e o formato guardado. Conta pura, sem Android, para dar para testar.
 *
 * Cada senha é um arquivo das Gavetas (cifrado com a chave mestra, como as fotos), na gaveta Senhas. O nome que você
 * dá fica no índice cifrado; a senha só existe dentro do arquivo, e só é aberta com a digital, na hora de ver ou copiar.
 */
object PasswordLogic {
    /** Tipo dos arquivos de senha nas Gavetas (nunca vira foto, vídeo ou documento). */
    const val MIME = "application/x-helio-senha"
    const val MAX_SECRET = 256

    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"
    /** Símbolos aceitos pela maioria dos sites; sem aspas, barra invertida e espaço, que quebram formulários. */
    private const val SYMBOLS = "!#$%&*+-=?@^_~"

    /**
     * 1.73.0: o alfabeto dos endereços de Bitcoin (Base58): letras e números sem os que se confundem na leitura
     * (0 e O, I e l). 58 caracteres = ~5,86 bits cada. Sem símbolo: entra em qualquer campo de senha.
     */
    const val BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    private const val LOWER58 = "abcdefghijkmnopqrstuvwxyz"
    private const val UPPER58 = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val DIGITS58 = "123456789"

    /** Estilo do sorteio: com símbolos, só letras e números, ou Base58 (estilo Bitcoin). */
    enum class Style(val label: String) { SYMBOLS("Com símbolos"), PLAIN("Sem símbolos"), BASE58("Base58 (Bitcoin)") }

    /** Tamanhos do Base58: de 16 (o mínimo que muitos sites aceitam) a 34 (o tamanho de um endereço de Bitcoin). */
    val LENGTHS_BASE58 = listOf(16, 20, 22, 28, 34)
    const val DEFAULT_BASE58 = 22

    fun lengths(style: Style): List<Int> = if (style == Style.BASE58) LENGTHS_BASE58 else LENGTHS
    fun defaultLength(style: Style): Int = if (style == Style.BASE58) DEFAULT_BASE58 else DEFAULT_LENGTH

    /** Próximo estilo no botão (com símbolos → sem símbolos → Base58 → com símbolos). */
    fun next(style: Style): Style = Style.entries[(style.ordinal + 1) % Style.entries.size]

    /** Tamanhos que o gerador oferece (24 é o padrão). */
    val LENGTHS = listOf(16, 24, 32)
    const val DEFAULT_LENGTH = 24

    fun pool(symbols: Boolean): String = LOWER + UPPER + DIGITS + if (symbols) SYMBOLS else ""

    fun pool(style: Style): String = when (style) {
        Style.SYMBOLS -> pool(true)
        Style.PLAIN -> pool(false)
        Style.BASE58 -> BASE58
    }

    /** Senha no [style] pedido. Base58: de 16 a 34 caracteres. */
    fun generate(rnd: java.util.Random, length: Int, style: Style): String = when (style) {
        Style.SYMBOLS -> generate(rnd, length, true)
        Style.PLAIN -> generate(rnd, length, false)
        Style.BASE58 -> pick(rnd, length.coerceIn(16, 34), listOf(LOWER58, UPPER58, DIGITS58), BASE58)
    }

    /** Força de uma senha sorteada no [style], em bits. */
    fun generatedBits(length: Int, style: Style): Int = (length * log2(pool(style).length.toDouble())).toInt()

    /**
     * Senha nova sorteada com [rnd] (no app, SecureRandom). Garante pelo menos uma letra minúscula, uma maiúscula,
     * um número (e um símbolo, se pedido), porque muitos sites exigem; o resto é sorteado do conjunto inteiro e a ordem
     * é embaralhada no fim. [rnd.nextInt(n)] é uniforme, então nenhum caractere sai mais que outro.
     */
    fun generate(rnd: java.util.Random, length: Int = DEFAULT_LENGTH, symbols: Boolean = true): String =
        pick(rnd, length.coerceIn(12, 64), listOfNotNull(LOWER, UPPER, DIGITS, SYMBOLS.takeIf { symbols }), pool(symbols))

    /** Um de cada conjunto de [sets] (os sites exigem), o resto de [all], e a ordem embaralhada. */
    private fun pick(rnd: java.util.Random, n: Int, sets: List<String>, all: String): String {
        val chars = CharArray(n)
        sets.forEachIndexed { i, s -> chars[i] = s[rnd.nextInt(s.length)] }
        for (i in sets.size until n) chars[i] = all[rnd.nextInt(all.length)]
        // Fisher-Yates: a letra obrigatória não fica sempre no começo
        for (i in n - 1 downTo 1) {
            val j = rnd.nextInt(i + 1)
            val t = chars[i]; chars[i] = chars[j]; chars[j] = t
        }
        return String(chars)
    }

    /** Força de uma senha sorteada pelo gerador, em bits (tamanho × log2 do conjunto). */
    fun generatedBits(length: Int, symbols: Boolean): Int = (length * log2(pool(symbols).length.toDouble())).toInt()

    /**
     * Estimativa grosseira da força de uma senha qualquer (a que você digitou ou colou): tamanho × log2 dos tipos de
     * caractere que aparecem. Senha com palavra ou padrão comum vale menos do que isso; por isso é só um teto.
     */
    fun estimateBits(pw: String): Int {
        if (pw.isEmpty()) return 0
        var pool = 0
        if (pw.any { it in LOWER }) pool += 26
        if (pw.any { it in UPPER }) pool += 26
        if (pw.any { it in DIGITS }) pool += 10
        if (pw.any { !it.isLetterOrDigit() }) pool += 33
        if (pw.any { it.isLetter() && it !in LOWER && it !in UPPER }) pool += 40 // letras com acento e de outros alfabetos
        val bits = pw.length * log2(pool.coerceAtLeast(2).toDouble())
        // muito repetida ("aaaaaaaa", "12121212") vale bem menos
        val distinct = pw.toSet().size
        return (if (distinct <= pw.length / 3) bits / 3 else bits).toInt()
    }

    /** Em palavras, para a tela. 128 bits ou mais = fora do alcance de qualquer força bruta conhecida. */
    fun label(bits: Int): String = when {
        bits >= 128 -> "muito forte"
        bits >= 80 -> "forte"
        bits >= 60 -> "razoável"
        else -> "fraca"
    }

    /** Quanto tempo uma força bruta levaria, testando um trilhão de senhas por segundo (metade do espaço, em média). */
    fun crackTime(bits: Int): String {
        val years = Math.pow(2.0, (bits - 1).toDouble()) / 1e12 / 31_557_600.0
        return when {
            years >= 1e10 -> "mais que a idade do universo"
            years >= 1e6 -> "milhões de anos"
            years >= 1_000 -> "milhares de anos"
            years >= 1 -> "anos"
            years * 365 >= 1 -> "dias"
            else -> "menos de um dia"
        }
    }

    private fun log2(x: Double) = Math.log(x) / Math.log(2.0)

    /** O que vai cifrado no arquivo: só a senha (o nome fica no índice). */
    fun encode(secret: String): ByteArray = JSONObject().put("v", 1).put("p", secret.take(MAX_SECRET)).toString().toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): String? = runCatching { JSONObject(String(bytes, Charsets.UTF_8)).getString("p") }.getOrNull()

    /** Senha válida para guardar: não vazia, sem quebra de linha, até [MAX_SECRET] caracteres. */
    fun valid(secret: String): Boolean = secret.isNotEmpty() && secret.length <= MAX_SECRET && secret.none { it == '\n' || it == '\r' }

    fun isSecret(item: VaultItem): Boolean = item.mime == MIME
}
