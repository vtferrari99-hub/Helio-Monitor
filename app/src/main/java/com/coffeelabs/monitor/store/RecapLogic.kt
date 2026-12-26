package com.coffeelabs.monitor.store

/** De quando é o resumo pedido. */
enum class RecapSpan { SINCE_LEFT, TODAY, YESTERDAY, HOURS, WEEK }

/** Um pedido de resumo: o período e, para [RecapSpan.HOURS], quantas horas. */
data class RecapAsk(val span: RecapSpan, val hours: Int = 0)

/**
 * Um resumo pronto: [text] = o que o Hélio fala, [rows] = os destaques (quando · origem → aviso),
 * [level] = o pior aviso do período (0 informação, 1 atenção, 2 risco), [sources] = origens que registraram algo.
 */
data class Recap(
    val text: String,
    val rows: List<Pair<String, String>>,
    val level: Int,
    val sources: List<String>,
    val events: Int,
)

/**
 * Resumos do que aconteceu ("resumo do que aconteceu desde que eu saí", "o que rolou enquanto eu estava fora",
 * "resumo de hoje", "o que aconteceu ontem", "resumo das últimas 3 horas", "resumo da semana").
 * Sem Android (dá para testar): recebe os registros do Storage e monta o texto.
 */
object RecapLogic {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    /** Sair do app por menos que isso (seletor de arquivo, câmera) não conta como "sair". */
    const val AWAY_MIN = 2 * MINUTE
    /** Sem saber quando você saiu: resumo das últimas horas. */
    const val FALLBACK_HOURS = 12
    /** Quantos destaques aparecem no cartão. */
    const val TOP = 6

    private val since = Regex(
        "\\b(?:desde (?:que )?(?:eu )?(?:sai|fui embora|fechei(?: o (?:app|h[eé]lio))?|deixei o (?:app|h[eé]lio)|a ultima vez(?: que (?:eu )?(?:entrei|abri|vim|olhei|passei))?|a minha ultima visita)" +
            "|enquanto (?:eu )?(?:estava|tava|estive|fiquei|tive|estou|to) (?:fora|longe|ausente|dormindo|sem olhar|offline)" +
            "|enquanto (?:eu )?(?:dormia|sai|nao estava)|na minha ausencia|que (?:eu )?perdi)\\b",
    )
    private val what = Regex(
        "\\b(?:resumo|resume|resuma|resumir|resumao|o que (?:aconteceu|rolou|houve|mudou|teve|ocorreu|tem de novo|ha de novo)" +
            "|(?:aconteceu|rolou|houve|teve) (?:algo|alguma coisa|algum problema|algum alerta)|novidades?|o que (?:eu )?perdi" +
            "|me (?:atualiza|atualize|poe a par|coloca a par|conta tudo))\\b",
    )
    private val happened = Regex("\\b(?:aconteceu|rolou|houve|ocorreu|mudou|teve)\\b")
    private val todayRx = Regex("\\b(?:hoje|do dia|de hoje)\\b")
    private val yesterdayRx = Regex("\\bontem\\b")
    private val weekRx = Regex("\\b(?:semana|(?:7|sete) dias)\\b")
    private val hoursRx = Regex("\\bultimas? (\\d{1,2}|uma|duas|tres|quatro|cinco|seis|oito|doze|vinte e quatro) ?h(?:oras?)?\\b")
    private val lastHourRx = Regex("\\bultima hora\\b")
    // assunto de outra habilidade: "o que aconteceu no github", "o que mudou nos arquivos", "saí de casa" (a casa conta a rede)
    private val elsewhere = Regex("\\b(?:github|git|arquivos?|downloads?|pasta|wi ?fi|bluetooth|firewall|de casa|app novo|versao|atualizacao|storage)\\b")
    private val words = mapOf("uma" to 1, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "oito" to 8, "doze" to 12, "vinte e quatro" to 24)

    /** A frase pede um resumo? [norm] = sem acento e em minúsculas. null = não é comigo. */
    fun parse(norm: String): RecapAsk? {
        val q = norm.replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()
        if (q.isEmpty() || elsewhere.containsMatchIn(q)) return null
        val sinceHit = since.containsMatchIn(q)
        if (!what.containsMatchIn(q) && !sinceHit) return null
        hoursRx.find(q)?.let { m ->
            val n = m.groupValues[1].let { it.toIntOrNull() ?: words[it] } ?: return null
            if (n in 1..48) return RecapAsk(RecapSpan.HOURS, n)
        }
        if (lastHourRx.containsMatchIn(q)) return RecapAsk(RecapSpan.HOURS, 1)
        // "desde que eu saí" sem pedir nada ("o wifi caiu desde que eu saí") não é pedido de resumo
        if (sinceHit) return if (what.containsMatchIn(q) || q.startsWith("e ")) RecapAsk(RecapSpan.SINCE_LEFT) else null
        if (yesterdayRx.containsMatchIn(q)) return RecapAsk(RecapSpan.YESTERDAY)
        if (weekRx.containsMatchIn(q)) return RecapAsk(RecapSpan.WEEK)
        if (todayRx.containsMatchIn(q)) return RecapAsk(RecapSpan.TODAY)
        // "resumo do que aconteceu" (sem dizer quando) = desde que você saiu; "resumo" sozinho continua sendo o check-up do celular
        if (Regex("\\bresum").containsMatchIn(q) && happened.containsMatchIn(q)) return RecapAsk(RecapSpan.SINCE_LEFT)
        return null
    }

    /** Início do dia (meia-noite local) de um instante. */
    private fun dayStart(ts: Long, zone: java.util.TimeZone) = StoreLogic.dayStart(ts, zone.getOffset(ts).toLong())

    /**
     * O período do pedido: (de, até, como falar dele). [left] = quando você saiu do app pela última vez (null = não sei).
     */
    fun window(ask: RecapAsk, now: Long, left: Long?, zone: java.util.TimeZone): Triple<Long, Long, String> = when (ask.span) {
        RecapSpan.SINCE_LEFT ->
            if (left != null && left < now) Triple(left, now, "Desde que você saiu (${clock(left, now, zone)}, há ${span(now - left)})")
            else Triple(now - FALLBACK_HOURS * HOUR, now, "Ainda não tenho marcada a hora em que você saiu (começo a marcar a partir de agora). Nas últimas $FALLBACK_HOURS horas")
        RecapSpan.TODAY -> Triple(dayStart(now, zone), now, "Hoje")
        RecapSpan.YESTERDAY -> dayStart(now, zone).let { t -> Triple(dayStart(t - DAY / 2, zone), t, "Ontem") }
        RecapSpan.HOURS -> Triple(now - ask.hours * HOUR, now, if (ask.hours == 1) "Na última hora" else "Nas últimas ${ask.hours} horas")
        RecapSpan.WEEK -> Triple(now - 7 * DAY, now, "Nos últimos 7 dias")
    }

    /** "às 21:40" (hoje), "ontem às 23:10" ou "em 18/11 às 08:00". */
    fun clock(ts: Long, now: Long, zone: java.util.TimeZone): String {
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR")).apply { timeZone = zone }.format(java.util.Date(ts))
        val d = dayStart(ts, zone)
        val today = dayStart(now, zone)
        return when {
            d == today -> "às $hm"
            d == dayStart(today - DAY / 2, zone) -> "ontem às $hm"
            else -> "em " + java.text.SimpleDateFormat("dd/MM", java.util.Locale("pt", "BR")).apply { timeZone = zone }.format(java.util.Date(ts)) + " às $hm"
        }
    }

    /** "5 min", "2 h 15 min", "3 dias". */
    fun span(ms: Long): String {
        val m = (ms / MINUTE).coerceAtLeast(1)
        return when {
            m < 60 -> "$m min"
            m < 48 * 60 -> (m / 60).let { h -> if (m % 60 == 0L) "$h h" else "$h h ${m % 60} min" }
            else -> "${m / (24 * 60)} dias"
        }
    }

    private fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

    /**
     * Monta o resumo. [events] = registros do período sem a rotina (qualquer ordem); [samples] = amostras do celular
     * no período (bateria, temperatura, carga). [head] = como falar do período (de [window]).
     */
    fun build(head: String, events: List<StoreRow>, samples: List<StoreRow>, zone: java.util.TimeZone, now: Long): Recap {
        val ev = events.filter { it.kind !in StoreLogic.ROUTINE_KINDS }
        val risks = ev.count { it.level >= 2 }
        val warns = ev.count { it.level == 1 }
        val bySource = ev.groupingBy { it.source }.eachCount().entries.sortedByDescending { it.value }
        val parts = ArrayList<String>()

        if (ev.isEmpty()) parts += "$head: tudo calmo, nenhum aviso meu."
        else {
            val tone = when {
                risks > 0 -> " — " + plural(risks, "de risco 🔴", "de risco 🔴") + if (warns > 0) " e " + plural(warns, "de atenção 🟡", "de atenção 🟡") else ""
                warns > 0 -> " — " + plural(warns, "pede atenção 🟡", "pedem atenção 🟡")
                else -> ", nada de risco"
            }
            val where = bySource.joinToString(", ") { (src, n) -> "${StoreLogic.label(src)} $n" }
            parts += "$head: ${plural(ev.size, "registro", "registros")}$tone. Por origem: $where."
            // o que o Hélio aprendeu também conta, mas sem alarde
            val learned = ev.count { it.source == StoreLogic.APRENDIZADO }
            if (learned > 0 && learned == ev.size) parts[parts.lastIndex] = "$head: só aprendizado — ${plural(learned, "coisa nova que guardei", "coisas novas que guardei")}. Nenhum aviso de segurança."
        }

        device(samples)?.let { parts += it }

        val top = ev.sortedWith(compareByDescending<StoreRow> { it.level }.thenByDescending { it.ts }).take(TOP)
        val hm = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR")).apply { timeZone = zone }
        val rows = top.map { r ->
            "${hm.format(java.util.Date(r.ts))} · ${StoreLogic.icon(r.source)} ${StoreLogic.label(r.source)}" to
                ((if (r.level >= 2) "🔴 " else if (r.level == 1) "🟡 " else "") + r.title.ifBlank { r.kind })
        }
        if (ev.size > top.size) parts += "No cartão estão os ${top.size} mais importantes."
        return Recap(parts.joinToString(" "), rows, ev.maxOfOrNull { it.level } ?: 0, bySource.map { it.key }, ev.size)
    }

    /** Como o celular passou o período, pelas amostras: bateria de/para, se carregou e a temperatura mais alta. null = sem amostras. */
    fun device(samples: List<StoreRow>): String? {
        val s = samples.filter { it.kind == StoreLogic.KIND_SAMPLE }.sortedBy { it.ts }
        if (s.isEmpty()) return null
        fun num(r: StoreRow, k: String) = r.data[k]?.replace(',', '.')?.toDoubleOrNull()
        val bats = s.mapNotNull { r -> num(r, "bat")?.let { r to it.toInt() } }
        val out = ArrayList<String>()
        if (bats.isNotEmpty()) {
            val first = bats.first().second
            val last = bats.last().second
            val charged = s.any { it.data["carga"] == "1" }
            out += when {
                bats.size == 1 -> "Bateria em $last%"
                charged && last > first -> "Bateria foi de $first% para $last% (carregou)"
                charged -> "Bateria foi de $first% para $last% (esteve na tomada)"
                last < first -> "Bateria caiu de $first% para $last%"
                else -> "Bateria ficou em $last%"
            }
        }
        val hot = s.mapNotNull { num(it, "temp") }.maxOrNull()
        if (hot != null && hot >= 40.0) out += "esquentou até ${(Math.round(hot * 10) / 10.0).toString().replace('.', ',')} °C"
        return if (out.isEmpty()) null else out.joinToString("; ") + "."
    }
}
