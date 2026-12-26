package com.coffeelabs.monitor.ui

import java.time.LocalDate

/**
 * O bloco de notas do calendário (1.82.0), sem Android, para dar para testar.
 * - Cada dia tem a sua lista de itens curtos; tocar no círculo marca como feito e os feitos descem para o fim.
 * - Até [MAX_ITEMS] itens por dia, [MAX_LEN] letras cada; quebra de linha e caracteres de controle viram espaço.
 * - Um dia com tudo feito e mais de [KEEP_DAYS] dias atrás some sozinho; dia com item por fazer nunca some.
 * - O texto guardado é só isso: dia, número, feito e o texto. Quem cifra é o [DayNotesStore].
 */
object DayNotesLogic {

    const val MAX_ITEMS = 20
    const val MAX_LEN = 120
    const val KEEP_DAYS = 60

    data class Note(val id: Long, val text: String, val done: Boolean = false)

    /** A chave de um dia: "2026-12-07". */
    fun key(year: Int, month: Int, day: Int): String = "%04d-%02d-%02d".format(year, month, day)

    /** Limpa o que a pessoa digitou: sem controle, sem espaço repetido, até [MAX_LEN] letras. "" = nada para guardar. */
    fun clean(raw: String): String {
        val s = raw.map { if (it.isISOControl() || it == ' ' || it == ' ') ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim()
        if (s.length <= MAX_LEN) return s
        // não corta um emoji (par substituto) no meio
        var end = MAX_LEN
        if (Character.isHighSurrogate(s[end - 1])) end--
        return s.substring(0, end).trimEnd()
    }

    /** Põe um item no dia. Texto vazio ou dia cheio: devolve o mesmo mapa. */
    fun add(all: Map<String, List<Note>>, day: String, raw: String, id: Long): Map<String, List<Note>> {
        val t = clean(raw)
        val list = all[day].orEmpty()
        if (t.isEmpty() || list.size >= MAX_ITEMS) return all
        val safeId = if (list.any { it.id == id }) (list.maxOf { it.id } + 1) else id
        return all + (day to (list + Note(safeId, t)))
    }

    fun toggle(all: Map<String, List<Note>>, day: String, id: Long): Map<String, List<Note>> {
        val list = all[day] ?: return all
        return all + (day to list.map { if (it.id == id) it.copy(done = !it.done) else it })
    }

    fun remove(all: Map<String, List<Note>>, day: String, id: Long): Map<String, List<Note>> {
        val list = all[day] ?: return all
        val left = list.filterNot { it.id == id }
        return if (left.isEmpty()) all - day else all + (day to left)
    }

    /** Por fazer primeiro (na ordem em que entraram), feitos no fim. */
    fun ordered(list: List<Note>): List<Note> = list.filter { !it.done } + list.filter { it.done }

    /** "1 de 3 feitas"; "" sem itens. */
    fun countText(list: List<Note>): String = if (list.isEmpty()) "" else "${list.count { it.done }} de ${list.size} feitas"

    /** Os dias do mês que têm alguma nota (para o pontinho no calendário). */
    fun dots(all: Map<String, List<Note>>, year: Int, month: Int): Set<Int> {
        val prefix = "%04d-%02d-".format(year, month)
        return all.filter { (k, v) -> k.startsWith(prefix) && v.isNotEmpty() }.keys.mapNotNull { it.substring(8).toIntOrNull() }.toSet()
    }

    /** Some com os dias antigos (mais de [KEEP_DAYS]) em que tudo já foi feito. */
    fun prune(all: Map<String, List<Note>>, today: LocalDate): Map<String, List<Note>> = all.filter { (k, v) ->
        val d = runCatching { LocalDate.parse(k) }.getOrNull() ?: return@filter false
        v.isNotEmpty() && (v.any { !it.done } || !d.isBefore(today.minusDays(KEEP_DAYS.toLong())))
    }

    /** Uma linha por item: dia, número, feito (0/1) e o texto, separados por tab. O texto já vem limpo (sem tab). */
    fun encode(all: Map<String, List<Note>>): String = buildString {
        all.toSortedMap().forEach { (day, list) ->
            list.forEach { append(day).append('\t').append(it.id).append('\t').append(if (it.done) '1' else '0').append('\t').append(clean(it.text)).append('\n') }
        }
    }

    fun decode(s: String?): Map<String, List<Note>> {
        val out = LinkedHashMap<String, MutableList<Note>>()
        s.orEmpty().lineSequence().forEach { line ->
            val p = line.split('\t', limit = 4)
            if (p.size != 4) return@forEach
            val day = p[0].takeIf { runCatching { LocalDate.parse(it) }.isSuccess } ?: return@forEach
            val id = p[1].toLongOrNull() ?: return@forEach
            val text = clean(p[3]).takeIf { it.isNotEmpty() } ?: return@forEach
            val list = out.getOrPut(day) { mutableListOf() }
            if (list.size < MAX_ITEMS && list.none { it.id == id }) list += Note(id, text, p[2] == "1")
        }
        return out
    }
}
