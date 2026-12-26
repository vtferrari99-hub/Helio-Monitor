package com.coffeelabs.monitor.ui

/**
 * As regras da lista de chats nova (1.81.0), sem Android, para dar para testar.
 * - Todo chat tem imagem: os fixos e as abas têm um ícone sobre a cor deles; os seus chats têm a inicial sobre uma cor
 *   tirada do nome (o mesmo nome sempre dá a mesma cor), e um chat novo já nasce com imagem.
 * - Os 5 mais usados na semana ficam em cima, maiores conforme a posição (o 1º ocupa a largura toda); o resto vai em
 *   grade, na ordem que você arrumou.
 * - A contagem é só deste celular: quantas vezes você abriu cada chat nos últimos 7 dias.
 * - 1.95.0: a lista virou órbitas: o Hélio fixo no centro, os 5 mais usados perto dele, o resto longe.
 * - 1.104.0: as órbitas saíram e a lista voltou a ser uma lista simples ([lanes]): o Hélio fixo em cima, depois os
 *   mais usados e depois o resto, na ordem que você arrumou em Editar.
 */
object ChatsLogic {

    const val TOP = 5

    /** O chat do Hélio, que fica sempre em cima e fora da contagem. */
    const val HELIO_KEY = "chat:geral"
    const val WEEK_DAYS = 7

    /** Um chat (ou aba) na lista. [key] = "chat:<id>" ou o nome da aba ("notifs", "vault", "apis", "bg"). */
    data class Item(val key: String, val name: String, val open: Boolean = false)

    /** Como a imagem é: [icon] = nome do ícone (null = a inicial do nome), cores do degradê (ARGB). */
    data class Art(val icon: String?, val c1: Long, val c2: Long, val initial: String)

    /** Tamanho do cartão no topo, pela posição (0 = 1º lugar). */
    enum class Size(val fullWidth: Boolean, val heightDp: Int, val artDp: Int, val nameSp: Int) {
        HERO(true, 112, 52, 18), BIG(false, 100, 42, 15), MEDIUM(false, 84, 34, 14);
    }

    private val fixed: Map<String, Triple<String, Long, Long>> = mapOf(
        "chat:geral" to Triple("chats", 0xFF7A5200, 0xFFD9A520),
        "chat:firewall" to Triple("shield", 0xFFB23A2B, 0xFFF2704F),
        "chat:storm" to Triple("code", 0xFF2B3A6B, 0xFF6E82C8),
        "chat:storage" to Triple("storage", 0xFF24365E, 0xFF5A78B8),
        "chat:campo" to Triple("pulse", 0xFF2E6B3E, 0xFF6CC47E),
        "chat:wallet" to Triple("wallet", 0xFF1F7A55, 0xFF43C98A),
        "chat:manual" to Triple("doc", 0xFF3D2F6E, 0xFF7D6BC4),
        "chat:usbc" to Triple("battery", 0xFF4B3A8F, 0xFF9C88F0),
        "chat:fundos" to Triple("hole", 0xFF3A1D6E, 0xFFE0903A),
        "chat:alertas" to Triple("bell", 0xFF8A2B2B, 0xFFF0A04B),
        "chat:earth" to Triple("globe", 0xFF123A7A, 0xFFF0913C),
        "notifs" to Triple("bell", 0xFF7A2E5C, 0xFFD0629E),
        "vault" to Triple("lock", 0xFF3A2A12, 0xFF9C7A3C),
        "apis" to Triple("swap", 0xFF1E5A63, 0xFF3FB0C0),
        "bg" to Triple("eye", 0xFF33304A, 0xFF7A74B0),
    )

    /** Cores para os seus chats (escolhidas pelo nome). */
    private val palette = listOf(
        0xFF5B34B0 to 0xFF9B6CF0, 0xFF1E6E57 to 0xFF3FB48C, 0xFF9A3B5C to 0xFFE46F95, 0xFF20437F to 0xFF4E86F2,
        0xFF8A4B14 to 0xFFE0904A, 0xFF2D5C8A to 0xFF62A6E0, 0xFF6B2E7A to 0xFFC064D6, 0xFF3E6B1E to 0xFF86C24E,
    )

    /** A inicial do nome, em maiúscula ("?" se não tiver letra). */
    fun initial(name: String): String = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

    /** A imagem de um item. */
    fun art(item: Item): Art {
        fixed[item.key]?.let { (icon, a, b) -> return Art(icon, a, b, initial(item.name)) }
        val h = item.name.trim().lowercase().fold(7) { acc, c -> (acc * 31 + c.code) and 0x7FFFFFFF }
        val (a, b) = palette[h % palette.size]
        return Art(null, a, b, initial(item.name))
    }

    /**
     * Separa a lista em [TOP] mais usados (por uso na semana, e na ordem da lista quando empata) e o resto
     * (na ordem da lista). [query] filtra pelo nome, sem acento e sem diferença de maiúscula.
     */
    fun split(items: List<Item>, uses: Map<String, Int>, query: String = ""): Pair<List<Item>, List<Item>> {
        val q = fold(query.trim())
        val shown = items.filter { q.isEmpty() || fold(it.name).contains(q) }
        val top = shown.withIndex().sortedWith(compareByDescending<IndexedValue<Item>> { uses[it.value.key] ?: 0 }.thenBy { it.index })
            .take(TOP).map { it.value }
        val rest = shown.filter { it !in top }
        return top to rest
    }

    /** As três partes da lista: o Hélio (fixo), os mais usados e o resto. */
    data class Lanes(val helio: Item?, val top: List<Item>, val rest: List<Item>) {
        val isEmpty: Boolean get() = helio == null && top.isEmpty() && rest.isEmpty()
    }

    /**
     * 1.104.0: a lista simples. [query] filtra pelo nome (sem acento e sem diferença de maiúscula), o Hélio incluído.
     * Em "mais usados" só entra o que foi aberto na semana (até [TOP], do mais usado para o menos; empate fica na
     * ordem da lista). O resto segue a ordem da lista.
     */
    fun lanes(items: List<Item>, uses: Map<String, Int>, query: String = ""): Lanes {
        val q = fold(query.trim())
        val shown = items.filter { q.isEmpty() || fold(it.name).contains(q) }
        val helio = shown.firstOrNull { it.key == HELIO_KEY }
        val others = shown.filter { it.key != HELIO_KEY }
        val top = others.withIndex().filter { (uses[it.value.key] ?: 0) > 0 }
            .sortedWith(compareByDescending<IndexedValue<Item>> { uses[it.value.key] ?: 0 }.thenBy { it.index })
            .take(TOP).map { it.value }
        val topKeys = top.map { it.key }.toSet()
        return Lanes(helio, top, others.filter { it.key !in topKeys })
    }

    /** 1.104.0: a linha de resumo de um chat no modo Editar (o que ele faz, ou quanto ele lembra). */
    fun aboutLine(id: String, about: String, facts: Int): String = about.trim().ifEmpty {
        when {
            id == "geral" -> "Sem memória fixa: começa limpo"
            facts <= 0 -> "Ainda sem lembranças"
            facts == 1 -> "Lembra de 1 coisa"
            else -> "Lembra de $facts coisas"
        }
    }

    /** 1.104.0: a linha de resumo de uma aba no modo Editar (null = não é aba). */
    fun tabLine(key: String): String? = when (key) {
        "notifs" -> "Recentes (24 h): ver, apagar e códigos com a digital"
        "vault" -> "Arquivos, fotos e vídeos cifrados · só com a digital"
        "apis" -> "Conectores de internet: ver e ligar/desligar"
        "bg" -> "O que os apps fazem fora da tela · portas · câmera e microfone"
        else -> null
    }

    /** Tamanho do cartão pela posição no topo. */
    fun size(rank: Int): Size = when (rank) { 0 -> Size.HERO; 1, 2 -> Size.BIG; else -> Size.MEDIUM }

    /** "12 usos esta semana", "1 uso esta semana", "ainda não usado". */
    fun usesText(n: Int): String = when (n) { 0 -> "ainda não usado"; 1 -> "1 uso esta semana"; else -> "$n usos esta semana" }

    /** Conta de uma semana: [days] = dia (época) → aberturas; vale só o que tem até [WEEK_DAYS] dias. */
    fun week(days: Map<Long, Int>, today: Long): Int = days.filterKeys { today - it in 0 until WEEK_DAYS }.values.sum()

    /** Guarda mais uma abertura hoje e esquece o que passou de uma semana. */
    fun record(days: Map<Long, Int>, today: Long): Map<Long, Int> =
        (days.filterKeys { today - it in 0 until WEEK_DAYS } + (today to ((days[today] ?: 0) + 1)))

    /** "dia:vezes,dia:vezes" (como fica guardado) e de volta. */
    fun encode(days: Map<Long, Int>): String = days.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }
    fun decode(s: String?): Map<Long, Int> = s.orEmpty().split(',').mapNotNull { part ->
        val p = part.split(':')
        val d = p.getOrNull(0)?.toLongOrNull()
        val n = p.getOrNull(1)?.toIntOrNull()
        if (d != null && n != null && n > 0) d to n else null
    }.toMap()

    /** Quanto de cada item aparece na abertura (entra em cascata, 35 ms entre um e outro). */
    // 2.6.0: a partir da 12ª linha o atraso para de crescer: antes o fim da lista ficava apagado mesmo com ela toda aberta
    fun stagger(progress: Float, index: Int): Float = ((progress.coerceIn(0f, 1f) - index.coerceIn(0, 11) * 0.035f) / 0.6f).coerceIn(0f, 1f)

    /**
     * Como a tela do chat fica num ponto da abertura (1.81.1). O progresso vem preso entre 0 e 1 antes de tudo: na
     * 1.81.0 a mola passava um pouco de 0 ao fechar e o canto arredondado ficava negativo, o que derruba o app.
     */
    data class Frame(val shift: Float, val scale: Float, val turn: Float, val cornerDp: Float, val shadowDp: Float, val scrim: Float, val shown: Boolean)

    fun frame(progress: Float): Frame {
        val p = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)
        return Frame(
            shift = p,
            scale = 1f - 0.14f * p,
            turn = 12f * p,
            cornerDp = 30f * p,
            shadowDp = 18f * p,
            scrim = 0.35f * p,
            shown = p > 0.001f,
        )
    }

    /** Duração da abertura e do fechamento, sem mola (não passa do ponto e não treme). */
    const val OPEN_MS = 340
    const val CLOSE_MS = 280

    private fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
}
