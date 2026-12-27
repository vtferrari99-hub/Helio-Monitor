package com.coffeelabs.monitor.ui

import kotlin.math.pow

/**
 * Cores dos balões do Hélio e da barra de chats (2.8.0). Aqui fica só a regra (sem tela), para poder ser testada.
 * As cores são fixas e escuras o bastante para a letra branca ler bem em cima delas.
 */
object ColorLogic {
    /** Cor dos balões do Hélio. [DOURADO] é a de fábrica. [MULTI]: cada fala dele sai numa cor da lista, em roda. */
    enum class Balloon(val key: String, val title: String, val argb: Long) {
        MULTI("multicor", "Multicor", 0L),
        DOURADO("dourado", "Dourado", 0xFF7A5200),
        AZUL("azul", "Azul", 0xFF2459B8),
        VIOLETA("violeta", "Violeta", 0xFF6A3FC4),
        PETROLEO("petroleo", "Petróleo", 0xFF0F6F78),
        ROSA("rosa", "Rosa", 0xFFA8327A),
        VERDE("verde", "Verde", 0xFF1F7A4D),
        AMBAR("ambar", "Âmbar", 0xFFA8521A),
    }

    /** As cores da roda do Multicor, na ordem em que aparecem. O âmbar fica de fora: é vizinho do dourado, e duas falas seguidas ficariam quase iguais. */
    val cycle: List<Balloon> = Balloon.values().filter { it != Balloon.MULTI && it != Balloon.AMBAR }

    /** O que estava guardado; nada guardado (ou um nome que não existe mais) = Dourado, a cor do Hélio. */
    fun balloonOf(key: String?): Balloon = Balloon.values().firstOrNull { it.key == key } ?: Balloon.DOURADO

    /** A cor do balão: [order] = quantas falas do Hélio vieram antes desta na conversa. */
    fun tint(choice: Balloon, order: Int): Long =
        if (choice == Balloon.MULTI) cycle[Math.floorMod(order, cycle.size)].argb else choice.argb

    /** Para cada fala do Hélio (pelo número dela), a posição entre as falas dele. As suas falas ficam de fora. */
    fun order(talk: List<Pair<Long, Boolean>>): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        var n = 0
        for ((id, fromUser) in talk) if (!fromUser) out[id] = n++
        return out
    }

    fun balloonNote(c: Balloon): String =
        if (c == Balloon.MULTI) "Multicor: cada fala do Hélio sai numa cor." else "Todas as falas do Hélio em ${c.title.lowercase()}."

    /**
     * Cor da barra (e da lista) de chats: [bg] é o fundo; [tone] é só o anel da amostra. 2.9.0: [icon] é a cor única
     * dos ícones de todos os chats, e [pick] a cor oposta, clara, que marca o chat aberto.
     */
    enum class Bar(val key: String, val title: String, val bg: Long, val tone: Long, val icon: Long, val pick: Long) {
        GRAFITE("grafite", "Grafite", 0xFF0C0F16, 0xFF7D88A8, 0xFF3B4A78, 0xFFF7B23A),
        AZUL("azul", "Azul", 0xFF0E1B3D, 0xFF5A8FF5, 0xFF2F55B8, 0xFFF7A23A),
        VIOLETA("violeta", "Violeta", 0xFF1F1442, 0xFF9A78F0, 0xFF5B3FB0, 0xFFF2D640),
        PETROLEO("petroleo", "Petróleo", 0xFF08282D, 0xFF3FB0C0, 0xFF156F80, 0xFFFFC2AD),
        VINHO("vinho", "Vinho", 0xFF331226, 0xFFE46F95, 0xFF8A2F5E, 0xFF4FE0AA),
        VERDE("verde", "Verde", 0xFF0F2A1C, 0xFF5FCF8F, 0xFF23704A, 0xFFFFC0DD),
        AMBAR("ambar", "Âmbar", 0xFF33200C, 0xFFF0A04B, 0xFF8A5A1A, 0xFFB9D8FF),
    }

    /** O desenho do ícone: claro em cima da cor única, escuro em cima da cor do chat aberto. */
    const val ICON_INK = 0xFFF1F4FC
    const val PICK_INK = 0xFF10131C

    fun barOf(key: String?): Bar = Bar.values().firstOrNull { it.key == key } ?: Bar.GRAFITE

    fun barNote(b: Bar): String =
        if (b == Bar.GRAFITE) "Grafite: a cor de sempre." else "A barra e a lista de chats em ${b.title.lowercase()}."

    /** Contraste entre duas cores cheias (a conta do WCAG): 4,5 ou mais lê bem em letra normal. */
    fun contrast(a: Long, b: Long): Double {
        val la = lum(a)
        val lb = lum(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun lum(argb: Long): Double {
        fun ch(v: Long): Double {
            val s = (v and 0xFF).toDouble() / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(argb shr 16) + 0.7152 * ch(argb shr 8) + 0.0722 * ch(argb)
    }
}
