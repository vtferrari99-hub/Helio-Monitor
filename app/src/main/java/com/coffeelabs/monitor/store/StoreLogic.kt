package com.coffeelabs.monitor.store

/**
 * Um registro do Storage. [level]: 0 = informação, 1 = atenção, 2 = risco.
 * [data] = os números e detalhes daquele registro (ex.: bateria, RAM), sempre como texto.
 */
data class StoreRow(
    val id: Long,
    val ts: Long,
    val source: String,
    val kind: String,
    val level: Int,
    val title: String,
    val data: Map<String, String> = emptyMap(),
)

/** De onde vem um registro. [words] = como você fala dessa origem ("wifi", "apps"…), sem acento e em minúsculas. */
data class StoreSource(val id: String, val label: String, val icon: String, val words: List<String>)

/** Registros de origens diferentes que aconteceram perto um do outro. */
data class StoreCluster(val rows: List<StoreRow>) {
    val start: Long get() = rows.first().ts
    val end: Long get() = rows.last().ts
    val sources: List<String> get() = rows.map { it.source }.distinct()
    val level: Int get() = rows.maxOf { it.level }
}

/** Como o Storage está: quantos registros, desde quando, quanto ocupa e quantos por origem (id da origem, quantidade). */
data class StoreStats(val total: Int, val today: Int, val first: Long?, val bytes: Long, val bySource: List<Pair<String, Int>>)

/**
 * Regras do Storage, sem Android (dá para testar): de qual origem é cada aviso, o que conta como
 * "aconteceu junto" e como um dia de amostras vira um resumo.
 */
object StoreLogic {
    const val SISTEMA = "sistema"
    const val SEGURANCA = "seguranca"
    const val APPS = "apps"
    const val REDE = "rede"
    const val BLUETOOTH = "bluetooth"
    const val FIREWALL = "firewall"
    const val GITHUB = "github"
    const val ARQUIVOS = "arquivos"
    /** Pares de treino: frase sua → o que ela queria dizer (👍, "não era isso", o que o Hélio entendeu). */
    const val TREINO = "treino"
    /** O que você mesmo mandou anotar ("anotar no storage: …"). */
    const val NOTAS = "notas"
    /** O que o Hélio aprendeu sozinho: pesquisas guardadas, estudos da semana, frases que você ensinou, a sua rotina. */
    const val APRENDIZADO = "aprendizado"
    /** Achados do chat Campo (detector magnético): ímã forte, varredura do carro, mapa pela câmera. */
    const val CAMPO = "campo"

    /** Amostra do celular a cada ~15 min (bateria, temperatura, RAM, espaço). */
    const val KIND_SAMPLE = "amostra"
    /** Um dia inteiro de amostras antigas, resumido em uma linha. */
    const val KIND_DAY = "dia"
    /** Resumo de segurança que o Hélio manda de tempos em tempos. */
    const val KIND_STATUS = "status"
    /** Um par de treino novo ou que mudou (a origem dele vai nos detalhes: joinha, correcao, seguiu, entendeu, sem_resposta). */
    const val KIND_TRAIN = "treino"
    const val KIND_NOTE = "nota"
    /** Um aprendizado do Hélio (conta como acontecimento: aparece em "hoje" e "últimos"). */
    const val KIND_LEARN = "aprendeu"
    /** Uma parte do Hélio quebrou (diário de erros): qual parte e o tipo do erro, sem a sua frase. */
    const val KIND_ERROR = "erro"
    /** Tipos de rotina: entram no Storage, mas não aparecem em "hoje" / "últimos" nem contam como acontecimento. */
    val ROUTINE_KINDS = listOf(KIND_SAMPLE, KIND_DAY, KIND_STATUS, KIND_TRAIN)

    private const val MINUTE = 60_000L
    private const val DAY = 86_400_000L

    /** Amostras ficam inteiras por 30 dias; depois, cada dia vira um resumo. */
    const val SAMPLE_DAYS = 30
    /** Todo o resto (e os resumos) fica 180 dias. */
    const val KEEP_DAYS = 180
    /** Limite de tamanho de um título e de cada detalhe (o que passar é cortado). */
    const val MAX_TITLE = 160
    const val MAX_VALUE = 400

    val sources = listOf(
        StoreSource(SISTEMA, "Sistema", "📱", listOf("sistema", "celular", "bateria", "ram", "memoria", "temperatura", "espaco")),
        StoreSource(SEGURANCA, "Segurança", "🛡️", listOf("seguranca", "alertas", "alerta")),
        StoreSource(APPS, "Apps", "📦", listOf("apps", "app", "aplicativos", "instalacoes")),
        StoreSource(REDE, "Rede", "📶", listOf("rede", "wifi", "wi fi", "wi-fi", "vpn", "usb", "internet")),
        StoreSource(BLUETOOTH, "Bluetooth", "🔷", listOf("bluetooth", "bt")),
        StoreSource(FIREWALL, "Firewall", "🧱", listOf("firewall")),
        StoreSource(GITHUB, "GitHub", "🐙", listOf("github", "git", "repositorio", "repositorios")),
        StoreSource(ARQUIVOS, "Arquivos", "📁", listOf("arquivos", "arquivo", "downloads", "download")),
        StoreSource(TREINO, "Treino", "🎓", listOf("treino", "treinos", "pares", "pares de treino", "frases")),
        StoreSource(NOTAS, "Notas", "📝", listOf("notas", "nota", "anotacoes", "anotacao")),
        StoreSource(APRENDIZADO, "Aprendizado", "🧠", listOf("aprendizado", "aprendizados", "aprendeu", "estudos", "estudo", "biblioteca")),
        StoreSource(CAMPO, "Campo", "🧲", listOf("campo", "ima", "imas", "magnetico", "detector")),
    )

    fun source(id: String): StoreSource? = sources.firstOrNull { it.id == id }
    fun label(id: String): String = source(id)?.label ?: id.replaceFirstChar { it.uppercase() }
    fun icon(id: String): String = source(id)?.icon ?: "•"

    /** Acha a origem pelo jeito de falar ("do wifi", "apps"). [spoken] já sem acento e em minúsculas. */
    fun find(spoken: String): StoreSource? {
        val s = spoken.trim().removePrefix("do ").removePrefix("da ").removePrefix("de ").removePrefix("dos ").removePrefix("das ")
            .removePrefix("o ").removePrefix("a ").removePrefix("os ").removePrefix("as ").trim()
        if (s.isEmpty()) return null
        return sources.firstOrNull { s == it.id || s in it.words }
    }

    // chave do aviso (o que vem antes do ":") → origem. O que não está aqui é segurança.
    private val byKey = mapOf(
        "fw" to FIREWALL,
        "bt" to BLUETOOTH,
        "wifi" to REDE, "lan" to REDE, "vpn" to REDE, "usb" to REDE,
        "gh" to GITHUB,
        // aviso do estudo semanal → aprendizado; internet fora da rotina → rede
        "estudo" to APRENDIZADO, "rotina" to REDE,
        "files" to ARQUIVOS, "dl" to ARQUIVOS,
        "install" to APPS, "remove" to APPS, "installed" to APPS, "ask" to APPS, "ok" to APPS,
        "drain" to SISTEMA, "temp" to SISTEMA, "thermal" to SISTEMA, "storage" to SISTEMA, "ram" to SISTEMA,
        "charge" to SISTEMA, "chargeheat" to SISTEMA, "rule" to SISTEMA, "update" to SISTEMA, "upd-fail" to SISTEMA,
    )

    /** Tipo do aviso: a parte da chave antes do ":" ("fw:com.x" → "fw"). */
    fun kindOf(key: String): String = key.substringBefore(':').trim().lowercase().ifEmpty { "aviso" }

    /** De qual origem é um aviso do Hélio, pela chave dele ("bt:AA:BB" → bluetooth). */
    fun sourceOf(key: String): String = byKey[kindOf(key)] ?: SEGURANCA

    /** Registros de rotina (amostras, resumos, pares de treino): entram no Storage, mas não contam como "aconteceu algo". */
    fun routine(kind: String): Boolean = kind in ROUTINE_KINDS

    /** Origens feitas de rotina: pedir por elas ("storage sistema", "storage treino") mostra a rotina. */
    fun keepsRoutine(source: String?): Boolean = source == SISTEMA || source == TREINO

    /** Texto sem acento e em minúsculas, para comparar. */
    fun plain(s: String): String = com.coffeelabs.monitor.util.HelioText.plain(s)

    /** O registro fala disso? Procura no título e nos detalhes, sem ligar para acento ou maiúscula. [term] vazio não acha nada. */
    fun matches(row: StoreRow, term: String): Boolean {
        val t = plain(term).replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return false
        return t in plain(row.title) || row.data.values.any { t in plain(it) }
    }

    private val secretRx = Regex("(?i)(ghp_|gho_|ghs_|github_pat_|(?:\\d[ .-]?){13,})")
    /** Parece token ou número de cartão? Isso o Storage não guarda como nota. */
    fun secret(s: String): Boolean = secretRx.containsMatchIn(s)

    /** Como um par de treino aparece no chat. [origin] = joinha, correcao, conversa, pedido, seguiu, entendeu ou sem_resposta. */
    fun trainTitle(phrase: String, cmd: String?, origin: String): String = when {
        origin == "conversa" -> "💬 \"$phrase\" (conversa, não pedido)"
        origin == "pedido" -> "☝ \"$phrase\" (pedido, não conversa)"
        cmd == null || origin == "sem_resposta" -> "❓ \"$phrase\" (sem resposta)"
        origin == "joinha" -> "👍 \"$phrase\" → $cmd"
        origin == "correcao" -> "✏️ \"$phrase\" → $cmd"
        origin == "seguiu" -> "↪ \"$phrase\" → $cmd"
        else -> "\"$phrase\" → $cmd"
    }

    /** Corta o que é grande demais e tira quebras de linha, para um registro nunca virar um arquivo. */
    fun tidy(text: String, max: Int): String = text.replace(Regex("\\s+"), " ").trim().let { if (it.length > max) it.take(max - 1) + "…" else it }

    /**
     * Momentos em que origens diferentes registraram algo com pouco tempo de diferença
     * (ex.: Bluetooth novo + firewall barrando). Um registro entra no mesmo momento se veio até [gapMs] depois do anterior,
     * e um momento não passa de [spanMs]. Rotina e notas suas ficam de fora. Devolve do mais recente para o mais antigo.
     */
    fun clusters(rows: List<StoreRow>, gapMs: Long = 5 * MINUTE, spanMs: Long = 15 * MINUTE): List<StoreCluster> {
        val sorted = rows.filter { !routine(it.kind) && it.source != NOTAS }.sortedBy { it.ts }
        val out = ArrayList<StoreCluster>()
        var cur = ArrayList<StoreRow>()
        fun close() {
            if (cur.map { it.source }.distinct().size >= 2) out += StoreCluster(cur)
            cur = ArrayList()
        }
        for (r in sorted) {
            if (cur.isNotEmpty() && (r.ts - cur.last().ts > gapMs || r.ts - cur.first().ts > spanMs)) close()
            cur += r
        }
        close()
        return out.reversed()
    }

    /** Início do dia (meia-noite local) de um instante. [offsetMs] = fuso em relação ao UTC naquele instante. */
    fun dayStart(ts: Long, offsetMs: Long): Long = ts - Math.floorMod(ts + offsetMs, DAY)

    /**
     * Resumo de um dia de amostras: quantas foram, bateria mínima e máxima, temperatura máxima,
     * RAM média e máxima (%) e o menor espaço livre. Amostra sem um dos números só fica fora daquele número.
     * null = não há amostras.
     */
    fun daySummary(samples: List<StoreRow>): Map<String, String>? {
        val s = samples.filter { it.kind == KIND_SAMPLE }
        if (s.isEmpty()) return null
        fun nums(key: String) = s.mapNotNull { it.data[key]?.replace(',', '.')?.toDoubleOrNull() }
        fun one(v: Double) = (Math.round(v * 10.0) / 10.0).let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() }
        val out = LinkedHashMap<String, String>()
        out["n"] = s.size.toString()
        nums("bat").let { if (it.isNotEmpty()) { out["bat_min"] = one(it.min()); out["bat_max"] = one(it.max()) } }
        nums("temp").let { if (it.isNotEmpty()) out["temp_max"] = one(it.max()) }
        nums("ram").let { if (it.isNotEmpty()) { out["ram_med"] = one(it.average()); out["ram_max"] = one(it.max()) } }
        nums("livre").let { if (it.isNotEmpty()) out["livre_min"] = one(it.min()) }
        return out
    }

    /** Título do resumo de um dia, do jeito que aparece no chat. */
    fun dayTitle(sum: Map<String, String>): String = buildList {
        add("${sum["n"] ?: "0"} amostras")
        if (sum["bat_min"] != null) add("bateria ${sum["bat_min"]}–${sum["bat_max"]}%")
        if (sum["temp_max"] != null) add("até ${sum["temp_max"]} °C")
        if (sum["ram_med"] != null) add("RAM média ${sum["ram_med"]}%")
    }.joinToString(" · ")
}
