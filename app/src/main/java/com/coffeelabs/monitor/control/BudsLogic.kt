package com.coffeelabs.monitor.control

/**
 * As regras das baterias (1.69.0), sem Android, para dar para testar. Tocando na pílula da bateria na barra do Hélio
 * abre o cartão "Baterias": celular, cada fone conectado e, quando o fone informa, lado esquerdo, lado direito e estojo.
 * Com 15% ou menos, a pílula ganha um ponto vermelho e o Hélio avisa uma vez por item (de novo só depois de recarregar).
 */
object BudsLogic {

    /** A partir daqui é bateria baixa (igual à do celular na barra). */
    const val LOW = 15

    /** O aviso de um item volta a valer só depois que ele passa disto (recarregou). */
    const val REARM = 25

    /** Um fone conectado. -1 = o fone não informou. [id] só vive na memória (não é guardado nem mostrado). */
    data class Bud(
        val id: String,
        val name: String,
        val level: Int = -1,
        val left: Int = -1,
        val right: Int = -1,
        val case: Int = -1,
    ) {
        /** O fone mandou os lados separados. */
        val split: Boolean get() = left >= 0 || right >= 0
    }

    enum class Kind { PHONE, BUD, CASE }

    /**
     * Uma linha do cartão. [percent] -1 = sem leitura. Fone com os lados separados ([split]) é uma linha só, com
     * [left] e [right] (-1 = no estojo enquanto o outro manda) numa barra única que esvazia do meio para cada lado.
     */
    data class Row(
        val key: String,
        val kind: Kind,
        val name: String,
        val percent: Int,
        val inCase: Boolean = false,
        val charging: Boolean = false,
        val split: Boolean = false,
        val left: Int = -1,
        val right: Int = -1,
    ) {
        val low: Boolean get() = items(listOf(this)).any { it.low }
        val text: String get() = when {
            split -> "E ${side(left)} · D ${side(right)}"
            inCase -> "no estojo"
            percent < 0 -> "sem leitura"
            else -> "$percent%"
        }
        /** Quanto enche cada metade da barra única (0 a 1): esquerda e direita. Fone de número único enche as duas igual. */
        val halves: Pair<Float, Float> get() = when {
            split -> frac(left) to frac(right)
            else -> frac(percent) to frac(percent)
        }
        /** 1.72.0: o número de cada lado com o nome ("Esquerdo" 80%). Fone de número único repete o mesmo número nos dois. */
        fun sideText(leftSide: Boolean): String = when {
            split -> side(if (leftSide) left else right).let { if (it == "estojo") "no estojo" else it }
            percent < 0 -> "–"
            else -> "$percent%"
        }
        /** Fone que manda um número só para os dois lados (o Android não separa). */
        val single: Boolean get() = kind == Kind.BUD && !split
        /** Para o leitor de tela: "esquerdo 80%, direito no estojo". */
        val speech: String get() = if (split) "esquerdo ${if (left < 0) "no estojo" else "$left%"}, direito ${if (right < 0) "no estojo" else "$right%"}" else text
        private fun side(v: Int) = if (v < 0) "estojo" else "$v%"
        private fun frac(v: Int) = if (v < 0) 0f else v.coerceIn(0, 100) / 100f
    }

    /** Um item que pode ficar baixo: o celular, cada lado do fone, o estojo ou o fone de número único. */
    data class Item(val key: String, val kind: Kind, val label: String, val percent: Int, val charging: Boolean = false) {
        val low: Boolean get() = !charging && percent in 0..LOW
    }

    /** O Android manda -1 (ou valores estranhos) quando não sabe: vira -1. */
    fun level(raw: Int): Int = if (raw in 0..100) raw else -1

    /** Os dados extras do fone chegam como texto ("80"); o que não for número vira -1. */
    fun meta(bytes: ByteArray?): Int = bytes?.toString(Charsets.UTF_8)?.trim()?.toIntOrNull()?.let(::level) ?: -1

    /** Nome curto e seguro para a tela: sem quebras, até 24 letras; sem nome vira "Fone". */
    fun name(raw: String?): String {
        val clean = raw.orEmpty().replace(Regex("[\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim()
        return if (clean.isEmpty()) "Fone" else clean.take(24)
    }

    /** As linhas do cartão: o celular primeiro, depois cada fone (uma linha só por fone) e o estojo, quando informado. */
    fun rows(phone: Int, phoneCharging: Boolean, buds: List<Bud>): List<Row> = buildList {
        if (phone >= 0) add(Row("celular", Kind.PHONE, "Celular", phone, charging = phoneCharging))
        val many = buds.size > 1
        buds.forEach { b ->
            if (b.split) {
                val known = listOf(b.left, b.right).filter { it >= 0 }
                add(Row(b.id, Kind.BUD, b.name, known.minOrNull() ?: -1, split = true, left = b.left, right = b.right))
                if (b.case >= 0) add(Row("${b.id}|C", Kind.CASE, if (many) "Estojo · ${b.name}" else "Estojo", b.case))
            } else {
                add(Row(b.id, Kind.BUD, b.name, level(b.level)))
            }
        }
    }

    /** Cada item que pode ficar baixo (os lados do fone separados). */
    fun items(rows: List<Row>): List<Item> = rows.flatMap { r ->
        when {
            r.split -> listOfNotNull(
                r.left.takeIf { it >= 0 }?.let { Item("${r.key}|E", Kind.BUD, "fone esquerdo", it) },
                r.right.takeIf { it >= 0 }?.let { Item("${r.key}|D", Kind.BUD, "fone direito", it) },
            )
            r.inCase || r.percent < 0 -> emptyList()
            else -> listOf(Item(r.key, r.kind, r.name.lowercase(), r.percent, r.charging))
        }
    }

    /** "fone esquerdo com 12%" para cada item baixo (para o estado do Hélio e o leitor de tela). */
    fun lows(rows: List<Row>): List<String> = items(rows).filter { it.low }.map { "${it.label} com ${it.percent}%" }

    /** O que o Hélio fala quando um item fica baixo. */
    fun warning(item: Item): String {
        val tip = when (item.kind) {
            Kind.PHONE -> "Bom ligar no carregador."
            Kind.CASE -> "Bom carregar o estojo."
            Kind.BUD -> "Bom guardar no estojo para carregar."
        }
        return "🔋 ${item.label.replaceFirstChar { it.uppercase() }} com ${item.percent}%. $tip"
    }

    /**
     * Quais itens avisar agora: os baixos que ainda não foram avisados. [armed] = já avisados; sai daí quem passou
     * de [REARM] (recarregou) ou sumiu (desconectou). Devolve os itens a avisar e a nova lista de já avisados.
     */
    fun alerts(armed: Set<String>, rows: List<Row>): Pair<List<Item>, Set<String>> {
        val now = items(rows).associateBy { it.key }
        val keep = armed.filter { k -> now[k]?.let { it.charging || it.percent <= REARM } == true }.toMutableSet()
        val fresh = now.values.filter { it.low && it.key !in keep }
        keep += fresh.map { it.key }
        return fresh to keep
    }

    /** Para o leitor de tela na pílula. */
    fun spoken(rows: List<Row>, open: Boolean): String = buildList {
        add("Baterias")
        rows.forEach { add("${it.name} ${it.speech}") }
        val low = lows(rows)
        if (low.isNotEmpty()) add("atenção: ${low.joinToString(", ")}")
        add(if (open) "toque para fechar" else "toque para abrir")
    }.joinToString(". ")
}
