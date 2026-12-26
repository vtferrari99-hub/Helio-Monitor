package com.coffeelabs.monitor.ui

/**
 * O calendário do pop-up da hora (1.72.0), sem Android, para dar para testar: mês em grade começando no domingo
 * (como no Brasil), nomes em português, ir e voltar de mês. Não lê a agenda: só as datas.
 */
object CalendarLogic {

    val MONTHS = listOf("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")
    val WEEK = listOf("D", "S", "T", "Q", "Q", "S", "S")
    val WEEKDAYS = listOf("domingo", "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado")

    fun leap(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    /** Dias do mês ([month] de 1 a 12). */
    fun daysIn(year: Int, month: Int): Int = when (month) {
        2 -> if (leap(year)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** Dia da semana: 0 = domingo … 6 = sábado. */
    fun weekday(year: Int, month: Int, day: Int): Int {
        val t = intArrayOf(0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4)
        val y = if (month < 3) year - 1 else year
        return (y + y / 4 - y / 100 + y / 400 + t[month - 1] + day) % 7
    }

    /** A grade do mês: semanas de 7 casas, null nas casas de fora do mês. */
    fun grid(year: Int, month: Int): List<Int?> {
        val lead = weekday(year, month, 1)
        val cells = List(lead) { null } + (1..daysIn(year, month)).toList()
        val tail = (7 - cells.size % 7) % 7
        return cells + List(tail) { null }
    }

    /** "Dezembro de 2026". */
    fun title(year: Int, month: Int): String = "${MONTHS[month - 1].replaceFirstChar { it.uppercase() }} de $year"

    /** "sábado, 5 de dezembro". */
    fun longDate(year: Int, month: Int, day: Int): String = "${WEEKDAYS[weekday(year, month, day)]}, $day de ${MONTHS[month - 1]}"

    /** "seg, 7 dez" (o dia das notas, 1.82.0). */
    fun shortDate(year: Int, month: Int, day: Int): String = "${WEEKDAYS[weekday(year, month, day)].take(3)}, $day ${MONTHS[month - 1].take(3)}"

    /** Anda [delta] meses: (2026, 12) + 1 = (2027, 1). */
    fun shift(year: Int, month: Int, delta: Int): Pair<Int, Int> {
        val total = year * 12 + (month - 1) + delta
        return Math.floorDiv(total, 12) to Math.floorMod(total, 12) + 1
    }
}
