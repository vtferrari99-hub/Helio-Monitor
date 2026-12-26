package com.coffeelabs.monitor.ui

/**
 * Avisos do Hélio no chat inicial (1.36.0): Wi-Fi conferido, aparelho novo na rede, Bluetooth, instalação.
 * Em vez de entrarem sozinhos no meio da conversa, ficam numa fila: o Hélio vai para a direita, abre um balão
 * e diz um por vez. Você passa de um para o outro, põe na conversa se quiser, ou fecha.
 * Aqui fica só a regra da fila (sem tela), para poder ser testada.
 */
object NoticeDeck {
    /** Máximo de avisos na fila: os mais antigos saem (o aviso do Android na barra continua existindo). */
    const val MAX = 20

    enum class Tone { INFO, WARN, BAD }

    /** Entra na fila, sem repetir um aviso igual que já está lá. */
    fun add(queue: List<String>, incoming: List<String>): List<String> {
        val out = queue.toMutableList()
        incoming.map { it.trim() }.filter { it.isNotEmpty() }.forEach { if (it !in out) out += it }
        return out.takeLast(MAX)
    }

    /** Qual aviso mostrar: [index] sempre dentro da fila (fila vazia = 0). */
    fun clamp(index: Int, size: Int): Int = if (size <= 0) 0 else index.coerceIn(0, size - 1)

    /** Anterior e próximo param nas pontas (não dão a volta: fica claro que acabou). */
    fun prev(index: Int, size: Int): Int = clamp(index - 1, size)
    fun next(index: Int, size: Int): Int = clamp(index + 1, size)

    /** "2 de 5" (vazio com um aviso só). */
    fun counter(index: Int, size: Int): String = if (size <= 1) "" else "${clamp(index, size) + 1} de $size"

    /** Perigo (🚨) fica vermelho, cuidado (⚠️) fica âmbar; o resto é aviso comum. */
    fun tone(text: String): Tone = when {
        "🚨" in text -> Tone.BAD
        "⚠" in text -> Tone.WARN
        else -> Tone.INFO
    }

    /** Com o perigo na fila, ele vem primeiro (o resto mantém a ordem de chegada). */
    fun ordered(queue: List<String>): List<String> = queue.sortedBy { tone(it) != Tone.BAD }
}
