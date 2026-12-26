package com.coffeelabs.monitor.util

import java.text.Normalizer

/**
 * Texto do jeito que o Hélio compara: minúsculas e sem acento ("Câmera" → "camera").
 * Um lugar só para isso (antes eram 19 cópias, cada uma recompilando a expressão a cada chamada).
 */
object HelioText {
    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")
    private val notWord = Regex("[^a-z0-9 ]+")

    /** Minúsculas e sem acento. */
    fun plain(s: String): String = marks.replace(Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD), "")

    /** [plain] + só letras, números e um espaço entre as palavras ("Contrato João & Maria.pdf" → "contrato joao maria pdf"). */
    fun words(s: String): String = spaces.replace(notWord.replace(plain(s), " "), " ").trim()

    /** Junta espaços repetidos e corta as pontas. */
    fun squeeze(s: String): String = spaces.replace(s, " ").trim()
}
