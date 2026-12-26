package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.FileIndex
import com.coffeelabs.monitor.data.FileIndex.Entry
import com.coffeelabs.monitor.data.FileKind
import com.coffeelabs.monitor.data.Quarantine
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.Fmt

/** Resultado de uma varredura dos arquivos. [diff] = mudanças desde a anterior (null na primeira). */
data class FilesReport(val total: Int, val bytes: Long, val diff: FileIndex.Diff?, val at: Long, val prevAt: Long)

/** O que a conversa pode pedir ao monitor de arquivos. Tudo fica no celular. */
class FilesAccess(
    /** "Acesso a todos os arquivos" liberado? */
    val allowed: Boolean,
    val on: Boolean,
    val setOn: (Boolean) -> Unit,
    /** Varre agora (ou reaproveita a varredura de poucos minutos atrás). */
    val scan: () -> FilesReport,
    /** A última mudança registrada (o vigia em segundo plano também grava). */
    val lastDiff: () -> Pair<FileIndex.Diff, Long>?,
    /** Lista de arquivos atual (varre se a última for antiga). */
    val entries: () -> List<Entry>,
    val quarantine: () -> List<Quarantine.Item>,
    /** Guarda a seleção que espera a digital e devolve a senha dela (vai no botão). */
    val stage: (List<String>) -> String,
    /** A última lista numerada que o Hélio mostrou ("apagar 2"). */
    val lastList: () -> List<String>,
    val setLastList: (List<String>) -> Unit,
    /** Trava de pânico acionada (memórias trancadas): não restaura até destrancar. */
    val locked: Boolean = false,
    val now: () -> Long = System::currentTimeMillis,
    /** Aviso de arrumação (repetidos e sem uso): de quantos em quantos dias. 0 = desligado. */
    val tidyEvery: Int = 30,
    val setTidy: (Int) -> Unit = {},
)

/**
 * Monitor de arquivos por conversa:
 * - "meus arquivos", "monitorar arquivos", "o que mudou nos arquivos", "maiores arquivos";
 * - "procurar arquivo boleto", "onde está o arquivo contrato", "pdfs da pasta download";
 * - "apagar arquivo boleto.pdf", "apagar os apks do whatsapp", "apagar 2", "apagar todos";
 * - "quarentena", "restaurar 1", "esvaziar quarentena";
 * - "arquivos repetidos" / "arquivos duplicados" (mesmo nome e tamanho), "apagar as cópias", "arrumação",
 *   "aviso de arrumação a cada 15 dias", "parar aviso de arrumação".
 * Apagar e restaurar sempre pedem a digital (o botão vai para a MainActivity). Nada é apagado direto:
 * o arquivo vai para a quarentena cifrada por 7 dias.
 */
object FileSkill {
    const val MAX = 200
    private const val Z = "^(?:h[eé]lio )?"
    private const val DEL = "(?:apagar|apaga|apague|excluir|exclui|exclua|deletar|deleta|delete|remover|remove|remova|jogar fora|joga fora|jogue fora|elimina|eliminar)"
    /** Verbos de busca. Os "fracos" (mostrar, listar) só valem quando a frase fala de arquivo, PDF ou um nome com extensão. */
    private const val FIND = "(?:procurar|procura|procure|buscar|busca|busque|achar|acha|ache|encontrar|encontra|encontre|localizar|localiza|onde (?:esta|estao|fica|ficam|ficou|foi parar)|cade)"
    private const val WEAK = "(?:me mostra|mostra|mostrar|mostre|lista|listar|liste|quais sao|ver)"

    private val delRx = Regex("$Z$DEL (.+)$")
    private val findRx = Regex("$Z$FIND (.+)$")
    private val weakRx = Regex("$Z$WEAK (.+)$")
    private val pickRx = Regex("$Z$DEL (?:(?:o|a|os|as) )?(?:numeros? |arquivos? |itens? )?((?:\\d+(?:\\s*(?:e|,)\\s*|\\s+)?)+|todos|tudo|esses|estes|eles|todos eles|esses arquivos|estes arquivos)$")
    private val restoreRx = Regex("$Z(?:restaurar|restaura|restaure|recuperar|recupera|recupere|devolver|devolve|devolva|trazer de volta|traz de volta|traga de volta) (?:(?:o|a|os|as) )?(?:numeros? |arquivos? |itens? )?(.+)$")
    private val numbers = Regex("\\d+")
    private val ageRx = Regex("(?:com mais de|mais antigos? (?:que|do que)|ha mais de|de mais de|(?:sem uso|sem usar|nao usados?|que nao uso|sem abrir|parados?|sem mexer|sem alteracao|esquecidos?) (?:ha|por|faz)(?: mais de)?) (\\d+|um|uma|dois|duas|tres|seis|doze) (dias?|semanas?|meses|mes|anos?)\\b")
    private val folderRx = Regex("(?:da|na|do|no|dentro da|dentro do) pasta (?:do |da |de )?([a-z0-9 ]+?)(?= com mais| mais antig| ha mais| de mais|$)")
    /** "sem uso", "parados", "que não uso" sem dizer o tempo: 6 meses. */
    private val unusedRx = Regex("\\b(?:sem uso|sem usar|nao usados?|que (?:eu )?nao uso|sem abrir|parados?|sem mexer|esquecidos?)\\b")
    const val UNUSED_DEFAULT = 180 * DAY
    /** "arquivos sem uso", "varredura de arquivos parados há 1 ano" (sem verbo). */
    private val unusedAsk = Regex("^(?:h[eé]lio )?(?:(?:fazer |faz |faca )?(?:uma )?(?:varredura|varrer|scan|checagem|checar)(?: d[eo]s?| nos?| em)? )?(?:meus |os )?arquivos? (?:que (?:eu )?nao uso|sem uso|sem usar|nao usados|parados|sem mexer|sem abrir|esquecidos)\\b.*$")
    private val nameExt = Regex("[\\w\\-]+\\.[A-Za-z0-9]{2,5}\\b")

    /** Palavra do pedido → pasta como o Hélio mostra ([com.coffeelabs.monitor.data.FileCleaner.folderOf]). */
    private val folderWords = listOf(
        Regex("\\b(?:do|no|dos|nos|da|na) (?:whatsapp|zap|wpp)\\b") to "WhatsApp",
        Regex("\\b(?:do|no|da|na) telegram\\b") to "Telegram",
        Regex("\\b(?:dos?|nos?|da|na) (?:downloads?|baixados)\\b|\\bque (?:eu )?baixei\\b") to "Download",
        Regex("\\b(?:da|na) (?:camera|galeria)\\b") to "DCIM",
        Regex("\\b(?:prints?|capturas? de tela|screenshots?)\\b") to "Capturas de tela",
    )
    private val folderNames = mapOf(
        "download" to "Download", "downloads" to "Download", "baixados" to "Download", "whatsapp" to "WhatsApp", "zap" to "WhatsApp",
        "telegram" to "Telegram", "documentos" to "Documents", "documents" to "Documents", "dcim" to "DCIM", "camera" to "DCIM",
        "imagens" to "Pictures", "pictures" to "Pictures", "fotos" to "Pictures", "musicas" to "Music", "music" to "Music",
        "filmes" to "Movies", "videos" to "Movies", "movies" to "Movies", "prints" to "Capturas de tela", "capturas de tela" to "Capturas de tela",
    )
    private val kindWords = mapOf(
        "apk" to FileKind.APK, "apks" to FileKind.APK, "instalador" to FileKind.APK, "instaladores" to FileKind.APK,
        "foto" to FileKind.IMAGE, "fotos" to FileKind.IMAGE, "imagem" to FileKind.IMAGE, "imagens" to FileKind.IMAGE,
        "video" to FileKind.VIDEO, "videos" to FileKind.VIDEO,
        "audio" to FileKind.AUDIO, "audios" to FileKind.AUDIO, "musica" to FileKind.AUDIO, "musicas" to FileKind.AUDIO,
        "documento" to FileKind.DOC, "documentos" to FileKind.DOC,
        "compactado" to FileKind.ARCHIVE, "compactados" to FileKind.ARCHIVE, "zip" to FileKind.ARCHIVE, "zips" to FileKind.ARCHIVE,
    )
    private val extWords = mapOf("pdf" to "pdf", "pdfs" to "pdf", "planilha" to "xlsx", "planilhas" to "xlsx")
    private val filler = setOf(
        "o", "a", "os", "as", "um", "uma", "meu", "meus", "minha", "minhas", "esse", "esses", "essa", "essas", "este", "estes", "aquele", "aqueles",
        "do", "da", "dos", "das", "de", "no", "na", "nos", "nas", "em", "e", "que", "com", "pra", "para", "por", "favor", "todos", "todas", "tudo",
        "arquivo", "arquivos", "varredura", "varrer", "scan", "checagem", "checar", "fazer", "faz", "faca", "chamado", "chamada", "chamados", "nome", "se", "chama", "celular", "aparelho", "pasta", "tipo", "ai", "aqui", "agora", "eu", "tenho",
    )
    /** Sem a palavra "arquivo", estes assuntos são de outras habilidades ("apagar a conversa", "apagar o alerta"). */
    /** Pedidos que já têm dono: vigia de downloads, varredura de vírus/APKs. */
    private val others = Regex("arquivos recebidos|arquivos baixados|o que (?:eu )?baixei|\\bvigia|virus|malware|malicios|perig|suspeit|seguran|golpe|espia")
    private val notFiles = listOf("conversa", "chat", "alerta", "atalho", "correc", "lista", "historico", "backup", "copia", "token", "lembranc", "memoria", "camera", "senha", "contato", "numero", "regra", "bloque")

    fun answer(raw: String, f: FilesAccess?): Reply? {
        val q = FileIndex.norm(raw)
        if (f == null || q.isEmpty() || raw.length > 200) return null
        if (others.containsMatchIn(q)) return null
        // "procurar o 192.168.1.20 na rede", "procure a fire tv no wi-fi": aparelho da rede, não arquivo (1.57.0)
        if (LanSkill.isSearch(LanSkill.simple(raw))) return null
        val aboutFiles = Regex("\\barquivos?\\b").containsMatchIn(q)

        // ---------- arrumação: repetidos (mesmo nome e tamanho) e sem uso ----------
        if (Regex("\\barrumacao\\b|\\barrumar (?:os |meus )?arquivos\\b").containsMatchIn(q)) return tidy(q, f)
        val dupWord = Regex("\\b(?:duplicad[oa]s?|repetid[oa]s?|copias?)\\b|mesmo nome e (?:o mesmo )?tamanho").containsMatchIn(q)
        if (dupWord && !Regex("drive|backup|seguranca|memoria|conversa|chat").containsMatchIn(q)) {
            if (Regex("$Z$DEL\\b").containsMatchIn(q)) return dupDelete(f)
            if (aboutFiles || "mesmo nome" in q || Regex("^(?:h[eé]lio )?(?:ver |mostrar |mostra |quais sao )?(?:os |as |meus |minhas )?(?:duplicados|repetidos)$").matches(q)) return dups(f)
        }

        // ---------- quarentena ----------
        if (Regex("\\bquarentena\\b|lixeira do h[eé]lio|o que voce apagou|arquivos que voce apagou").containsMatchIn(q)) {
            return if (Regex("\\b(?:esvaziar|esvazia|esvazie|limpar|limpa|limpe|apagar de vez|apaga de vez|zerar|zera)\\b").containsMatchIn(q)) purge(f) else quarantine(f)
        }
        restoreRx.find(q)?.let { m -> restore(m.groupValues[1].trim(), f, aboutFiles)?.let { return it } }

        // ---------- monitor ----------
        val stop = Regex("\\b(?:parar|pare|para|desligar|desliga|desligue|desativar|desativa|desative)\\b").containsMatchIn(q)
        if (Regex("\\bmonitor(?:ar|a|e)? (?:de |os |meus |todos os )?arquivos\\b|\\bmonitor de arquivos\\b").containsMatchIn(q)) {
            return if (stop) {
                f.setOn(false)
                Reply("Parei de monitorar os seus arquivos. A busca e o apagar por comando continuam. Para voltar: \"monitorar arquivos\".")
            } else summary(f, turnOn = true)
        }
        if (Regex("^(?:h[eé]lio )?(?:meus arquivos|resumo dos (?:meus )?arquivos|como estao (?:os )?meus arquivos)$").matches(q)) return summary(f, turnOn = false)
        if (Regex("o que mudou (?:nos|em) (?:meus )?arquivos|mudancas? (?:nos|dos) (?:meus )?arquivos|arquivos (?:novos|alterados|mudaram|que mudaram|sumidos|que sumiram|apagados)|alguem (?:mexeu|apagou) (?:nos|em|meus) (?:meus )?arquivos").containsMatchIn(q)) return changes(f, q)
        if (unusedAsk.matches(q)) return search(parse(q, raw).let { if (it.olderThanMs == null) it.copy(olderThanMs = UNUSED_DEFAULT) else it }, f)
        if (Regex("(?:maiores|mais pesados) arquivos|arquivos (?:maiores|grandes|mais grandes|mais pesados|que mais ocupam)").containsMatchIn(q)) return biggest(f, folderOf(q))

        // ---------- apagar ----------
        pickRx.find(q)?.let { m ->
            val list = f.lastList()
            if (list.isNotEmpty()) return pick(m.groupValues[1], list, f)
            if (numbers.containsMatchIn(m.groupValues[1])) return null
        }
        delRx.find(q)?.let { m ->
            val rest = m.groupValues[1]
            val query = parse(rest, raw)
            val typed = query.kinds.isNotEmpty() || query.exts.isNotEmpty() || nameExt.find(raw) != null
            if (!aboutFiles && !typed) return null
            if (!aboutFiles && query.kinds.isEmpty() && notFiles.any { it in rest }) return null
            return delete(query, f)
        }

        // ---------- procurar ----------
        findRx.find(q)?.let { m ->
            val query = parse(m.groupValues[1], raw)
            val typed = query.kinds.isNotEmpty() || query.exts.isNotEmpty() || nameExt.find(raw) != null
            // "procurar fotos" sem pasta nem nome, ou algo da câmera ao vivo: não é comigo
            if (!aboutFiles && (!typed || "camera" in q || (query.folder == null && query.words.isEmpty() && nameExt.find(raw) == null))) return null
            return search(query, f)
        }
        weakRx.find(q)?.let { m ->
            val query = parse(m.groupValues[1], raw)
            // "mostra a câmera", "quais são os apks": só com "arquivo", PDF ou nome com extensão
            if (aboutFiles || query.exts.isNotEmpty()) return search(query, f)
        }
        Regex("^(?:h[eé]lio )?(?:arquivos|o que tem) (?:da|na|do|no) pasta (.+)$").find(q)?.let { return search(parse(q, raw), f) }
        return null
    }

    // ---------- entender o pedido ----------

    fun parse(rest: String, raw: String = rest): FileIndex.Query {
        var s = " ${FileIndex.norm(rest)} "
        // "sem uso": fotos da câmera ficam de fora (a menos que você diga a pasta)
        val unusedSaid = unusedRx.containsMatchIn(s)
        var older: Long? = null
        ageRx.find(s)?.let { m ->
            val n = when (val v = m.groupValues[1]) { "um", "uma" -> 1; "dois", "duas" -> 2; "tres" -> 3; "seis" -> 6; "doze" -> 12; else -> v.toInt() }
            val unit = when {
                m.groupValues[2].startsWith("dia") -> DAY
                m.groupValues[2].startsWith("semana") -> 7 * DAY
                m.groupValues[2].startsWith("ano") -> 365 * DAY
                else -> 30 * DAY
            }
            older = n * unit
            s = s.replace(m.value, " ")
        }
        unusedRx.find(s)?.let { m ->
            if (older == null) older = UNUSED_DEFAULT
            s = s.replace(m.value, " ")
        }
        var folder: String? = null
        folderRx.find(s.trim())?.let { m ->
            val name = m.groupValues[1].trim()
            folder = folderNames[name] ?: name
            s = " " + s.trim().replace(m.value, " ") + " "
        }
        if (folder == null) for ((rx, name) in folderWords) {
            val m = rx.find(s) ?: continue
            folder = name
            s = s.replace(m.value, " ")
            break
        }
        val kinds = HashSet<FileKind>()
        val exts = HashSet<String>()
        val words = ArrayList<String>()
        // nome com extensão ("boleto.pdf"): a extensão vira filtro exato
        nameExt.findAll(raw).forEach { exts.add(it.value.substringAfterLast('.').lowercase()) }
        for (w in s.trim().split(' ')) {
            if (w.isEmpty() || w in filler) continue
            when {
                kindWords[w] != null -> kinds.add(kindWords[w]!!)
                extWords[w] != null -> exts.add(extWords[w]!!)
                w in exts -> {}
                else -> words.add(w)
            }
        }
        // "comprovante.pdf": "pdf" já é extensão; se só pediu o tipo pelo nome, não exige a palavra
        return FileIndex.Query(words, kinds, exts, folder, older, skipCamera = unusedSaid && folder == null)
    }

    private fun folderOf(q: String): String? = parse(q).folder

    // ---------- respostas ----------

    private fun span(ms: Long): String = when {
        ms >= 365 * DAY && ms % (365 * DAY) == 0L -> (ms / (365 * DAY)).let { if (it == 1L) "1 ano" else "$it anos" }
        ms >= 30 * DAY && ms % (30 * DAY) == 0L -> (ms / (30 * DAY)).let { if (it == 1L) "1 mês" else "$it meses" }
        ms >= 7 * DAY && ms % (7 * DAY) == 0L -> (ms / (7 * DAY)).let { if (it == 1L) "1 semana" else "$it semanas" }
        else -> (ms / DAY).let { if (it == 1L) "1 dia" else "$it dias" }
    }

    private fun needAccess(): Reply = Reply(
        "Para eu enxergar os seus arquivos, o Android pede o \"acesso a todos os arquivos\". Tudo é lido no próprio celular; nada sai daqui. Libere e diga \"feito\".",
        null, listOf(ChatAction("Liberar acesso", ChatAction.Kind.STORAGE)),
    )

    private fun row(i: Int, e: Entry, now: Long): Pair<String, String> =
        "$i. ${e.name}" to "${e.folder} · ${Fmt.bytes(e.size)}${if (e.mtime > 0) " · " + age(now - e.mtime) else ""}"

    private fun age(ms: Long): String = when {
        ms < DAY -> "hoje"
        ms < 2 * DAY -> "ontem"
        ms < 60 * DAY -> "há ${ms / DAY} dias"
        ms < 730 * DAY -> "há ${ms / (30 * DAY)} meses"
        else -> "há ${ms / (365 * DAY)} anos"
    }

    private fun summary(f: FilesAccess, turnOn: Boolean): Reply {
        if (!f.allowed) return needAccess()
        val wasOn = f.on
        if (turnOn && !wasOn) f.setOn(true)
        val r = f.scan()
        val d = r.diff
        val head = (if (turnOn && !wasOn) "Monitor de arquivos ligado ✓ " else "") +
            "Você tem ${r.total} arquivos (${Fmt.bytes(r.bytes)})."
        val tail = when {
            d == null -> " Guardei a lista de hoje. A partir de agora eu comparo e aviso se aparecer arquivo de programa escondido ou se muita coisa sumir de uma vez."
            d.isEmpty -> " Nada mudou desde ${Fmt.dateTime(r.prevAt)}."
            else -> " Desde ${Fmt.dateTime(r.prevAt)}: ${d.added.size} novo(s), ${d.changed.size} alterado(s) e ${d.removed.size} sumido(s)."
        }
        val rows = FileIndex.byFolder(f.entries()).map { (folder, b) -> folder to Fmt.bytes(b) }
        return Reply(
            head + tail, if (rows.isEmpty()) null else ChatCard("Onde estão", rows, Tone.NEUTRAL),
            if (d != null && !d.isEmpty) listOf(ChatAction("O que mudou?", ChatAction.Kind.ASK, query = "o que mudou nos arquivos")) else emptyList(),
        )
    }

    private fun changes(f: FilesAccess, q: String): Reply {
        if (!f.allowed) return needAccess()
        val (d, at) = f.lastDiff() ?: f.scan().let { r -> r.diff?.let { it to r.at } } ?: return summary(f, turnOn = false)
        if (d.isEmpty) return Reply("Nada mudou nos seus arquivos na última checagem (${Fmt.dateTime(at)}).")
        val now = f.now()
        val only = when {
            Regex("novos").containsMatchIn(q) -> "novos"
            Regex("sumid|sumiram|apagad").containsMatchIn(q) -> "sumidos"
            Regex("alterad").containsMatchIn(q) -> "alterados"
            else -> null
        }
        val rows = ArrayList<Pair<String, String>>()
        val list = ArrayList<String>()
        fun add(tag: String, es: List<Entry>) = es.forEach { e -> list.add(e.rel); rows.add(row(list.size, e, now).let { (a, b) -> a to "$tag · $b" }) }
        if (only == null || only == "novos") add("novo", d.added.take(30))
        if (only == null || only == "alterados") add("alterado", d.changed.take(30))
        // os que sumiram não podem ser apagados: entram só para ver
        val gone = if (only == null || only == "sumidos") d.removed.take(30) else emptyList()
        f.setLastList(list)
        gone.forEach { e -> rows.add("✕ ${e.name}" to "sumiu · ${e.folder} · ${Fmt.bytes(e.size)}") }
        return Reply(
            "Até ${Fmt.dateTime(at)}: ${d.added.size} novo(s) (${Fmt.bytes(d.addedBytes)}), ${d.changed.size} alterado(s) e ${d.removed.size} sumido(s) (${Fmt.bytes(d.removedBytes)}).",
            ChatCard("Mudanças", rows, Tone.NEUTRAL, limit = 10),
        )
    }

    private fun biggest(f: FilesAccess, folder: String?): Reply {
        if (!f.allowed) return needAccess()
        val all = f.entries()
        val top = FileIndex.biggest(all, folder, 10)
        if (top.isEmpty()) return Reply(if (folder != null) "Não achei arquivos na pasta $folder." else "Não achei arquivos para listar.")
        val now = f.now()
        f.setLastList(top.map { it.rel })
        return Reply(
            "Os maiores${folder?.let { " da pasta $it" } ?: ""} somam ${Fmt.bytes(top.sumOf { it.size })}. Para apagar: \"apagar 2\" ou \"apagar 1 e 3\".",
            ChatCard("Maiores arquivos", top.mapIndexed { i, e -> row(i + 1, e, now) }, Tone.NEUTRAL),
        )
    }

    private fun search(query: FileIndex.Query, f: FilesAccess): Reply {
        if (!f.allowed) return needAccess()
        if (query.isEmpty) return Reply("Qual arquivo? Diga parte do nome, o tipo ou a pasta. Ex.: \"procurar arquivo boleto\", \"pdfs da pasta download\".")
        val now = f.now()
        val found = FileIndex.search(f.entries(), query, now, MAX)
        if (found.isEmpty()) return Reply("Não achei nenhum arquivo ${describe(query)}.")
        f.setLastList(found.map { it.rel })
        val note = if (query.olderThanMs != null) " Conto pela última alteração: o Android não registra quando um arquivo foi aberto." else ""
        return Reply(
            "Achei ${found.size}${if (found.size >= MAX) "+" else ""} arquivo(s) ${describe(query)} (${Fmt.bytes(found.sumOf { it.size })}). Para apagar: \"apagar 2\" ou \"apagar todos\".$note",
            ChatCard("Arquivos", found.take(50).mapIndexed { i, e -> row(i + 1, e, now) }, Tone.NEUTRAL, limit = 10),
        )
    }

    private fun describe(q: FileIndex.Query): String = buildList {
        if (q.words.isNotEmpty()) add("com \"${q.words.joinToString(" ")}\" no nome")
        val types = q.kinds.map { it.label.lowercase() } + q.exts.map { it.uppercase() }
        if (types.isNotEmpty()) add("do tipo ${types.joinToString(" ou ")}")
        q.folder?.let { add("na pasta $it") }
        q.olderThanMs?.let { add("sem alteração há mais de ${span(it)}") }
        if (q.skipCamera) add("fora as fotos da câmera")
    }.joinToString(", ")

    private fun delete(query: FileIndex.Query, f: FilesAccess): Reply {
        if (!f.allowed) return needAccess()
        if (query.isEmpty) return Reply("Qual arquivo eu apago? Diga parte do nome, o tipo ou a pasta. Ex.: \"apagar arquivo boleto.pdf\", \"apagar os apks da pasta download\".")
        val found = FileIndex.search(f.entries(), query, f.now(), MAX + 1)
        if (found.isEmpty()) return Reply("Não achei nenhum arquivo ${describe(query)}. Nada foi apagado.")
        if (found.size > MAX) return Reply("Achei mais de $MAX arquivos ${describe(query)}. Apago no máximo $MAX por vez: diga um nome, uma pasta ou uma idade (\"com mais de 6 meses\").")
        return confirm(found, f)
    }

    private fun pick(sel: String, list: List<String>, f: FilesAccess): Reply {
        val rels = if (numbers.containsMatchIn(sel)) {
            val idx = numbers.findAll(sel).map { it.value.toInt() }.toList()
            val bad = idx.filter { it < 1 || it > list.size }
            if (bad.isNotEmpty()) return Reply("A lista tem ${list.size} item(ns); não existe o ${bad.joinToString(", ")}. Nada foi apagado.")
            idx.distinct().map { list[it - 1] }
        } else list
        if (rels.size > MAX) return Reply("São ${rels.size} arquivos; apago no máximo $MAX por vez. Escolha pelos números ou refine a busca.")
        val byRel = f.entries().associateBy { it.rel }
        val found = rels.mapNotNull { byRel[it] }
        if (found.isEmpty()) return Reply("Esses arquivos não estão mais lá. Nada foi apagado.")
        return confirm(found, f)
    }

    private fun confirm(found: List<Entry>, f: FilesAccess): Reply {
        val now = f.now()
        val token = f.stage(found.map { it.rel })
        f.setLastList(found.map { it.rel })
        return Reply(
            "Vou apagar ${found.size} arquivo(s) (${Fmt.bytes(found.sumOf { it.size })}). Eles ficam ${Quarantine.DAYS} dias na quarentena cifrada do Hélio e dá para restaurar. Confirme com a digital.",
            ChatCard("Para apagar", found.mapIndexed { i, e -> row(i + 1, e, now) }, Tone.BAD, limit = 10),
            listOf(ChatAction("Apagar ${found.size} com a digital", ChatAction.Kind.FILES, query = "delete:$token", danger = true)),
        )
    }

    /** Separador entre a cópia e a que fica, na seleção de repetidos (o Hélio confere o conteúdo antes de apagar). */
    const val KEEP = '\u0001'

    private fun dups(f: FilesAccess): Reply {
        if (!f.allowed) return needAccess()
        val d = FileIndex.duplicates(f.entries())
        if (d.isEmpty()) return Reply("Não achei arquivos repetidos (mesmo nome e mesmo tamanho). ✓", null, listOf(ChatAction("Abrir Limpeza", ChatAction.Kind.CLEANER)))
        val copies = d.sumOf { it.files.size - 1 }
        return Reply(
            "Achei ${d.size} arquivo(s) repetido(s) (mesmo nome e tamanho): $copies cópia(s) a mais, ocupando ${Fmt.bytes(d.sumOf { it.wasted })}. " +
                "Se apagar, fica 1 de cada (a da câmera ou das suas pastas antes da de Download e WhatsApp), e eu confiro o conteúdo antes de apagar cada cópia.",
            ChatCard("Repetidos", d.take(50).mapIndexed { i, g ->
                "${i + 1}. ${g.name}" to "${g.files.size}x · ${Fmt.bytes(g.size)} · fica: ${g.keep.folder}"
            }, Tone.NEUTRAL, limit = 10),
            listOf(ChatAction("Apagar as cópias", ChatAction.Kind.ASK, query = "apagar as cópias repetidas"), ChatAction("Abrir Limpeza", ChatAction.Kind.CLEANER)),
        )
    }

    private fun dupDelete(f: FilesAccess): Reply {
        if (!f.allowed) return needAccess()
        val d = FileIndex.duplicates(f.entries())
        if (d.isEmpty()) return Reply("Não achei arquivos repetidos. Nada para apagar. ✓")
        val pairs = d.flatMap { g -> g.copies.map { it to g.keep } }.take(MAX)
        val now = f.now()
        val token = f.stage(pairs.map { (c, k) -> c.rel + KEEP + k.rel })
        f.setLastList(emptyList())
        return Reply(
            "Vou apagar ${pairs.size} cópia(s) (${Fmt.bytes(pairs.sumOf { it.first.size })}) e deixar 1 de cada. Antes de cada uma eu confiro se o conteúdo é igual ao que fica; se não for, não apago. " +
                "Elas ficam ${Quarantine.DAYS} dias na quarentena. Confirme com a digital." + if (pairs.size == MAX) " (Apago no máximo $MAX por vez.)" else "",
            ChatCard("Cópias para apagar", pairs.mapIndexed { i, (c, k) -> row(i + 1, c, now).let { (a, b) -> a to "$b · fica a de ${k.folder}" } }, Tone.BAD, limit = 10),
            listOf(ChatAction("Apagar ${pairs.size} cópias com a digital", ChatAction.Kind.FILES, query = "delete:$token", danger = true)),
        )
    }

    private fun tidy(q: String, f: FilesAccess): Reply {
        val off = Regex("\\b(?:parar|pare|para|desligar|desliga|desligue|desativar|desativa|nao quero)\\b").containsMatchIn(q)
        val every = Regex("a cada (\\d+) (dias?|semanas?|mes|meses)").find(q)?.let { m ->
            val n = m.groupValues[1].toInt()
            when { m.groupValues[2].startsWith("semana") -> n * 7; m.groupValues[2].startsWith("mes") -> n * 30; else -> n }
        }
        val aviso = Regex("\\b(?:aviso|avisar|avise|lembrete|lembrar)\\b").containsMatchIn(q)
        when {
            off && aviso -> { f.setTidy(0); return Reply("Desliguei o aviso de arrumação. Quando quiser ver: \"arrumação\". Para voltar: \"ligar aviso de arrumação\".") }
            every != null -> {
                val days = every.coerceIn(1, 90)
                f.setTidy(days)
                return Reply("Combinado: a cada $days dia(s) eu aviso dos arquivos repetidos e dos sem uso há 6+ meses (só se valer a pena). ✓")
            }
            aviso && Regex("\\b(?:ligar|liga|ligue|ativar|ativa|ative|voltar|volta)\\b").containsMatchIn(q) -> {
                f.setTidy(30)
                return Reply("Aviso de arrumação ligado: uma vez por mês eu aviso dos arquivos repetidos e dos sem uso há 6+ meses. ✓")
            }
        }
        if (!f.allowed) return needAccess()
        val t = FileIndex.tidy(f.entries(), f.now())
        val rows = listOf(
            "Repetidos (mesmo nome e tamanho)" to if (t.dupCopies == 0) "nenhum" else "${t.dupCopies} cópia(s) · ${Fmt.bytes(t.dupBytes)}",
            "Sem uso há 6+ meses (fora fotos da câmera)" to if (t.unusedCount == 0) "nenhum" else "${t.unusedCount} · ${Fmt.bytes(t.unusedBytes)}",
        )
        val when_ = if (f.tidyEvery <= 0) "O aviso automático está desligado." else "Eu aviso disso a cada ${f.tidyEvery} dia(s)."
        val actions = buildList {
            if (t.dupCopies > 0) add(ChatAction("Ver repetidos", ChatAction.Kind.ASK, query = "arquivos repetidos"))
            if (t.unusedCount > 0) add(ChatAction("Ver sem uso", ChatAction.Kind.ASK, query = "arquivos sem uso"))
        }
        return Reply(
            if (t.dupCopies == 0 && t.unusedCount == 0) "Tudo arrumado: nenhum repetido e nada parado há 6 meses. ✓ $when_"
            else "Dá para liberar até ${Fmt.bytes(t.dupBytes + t.unusedBytes)}. $when_",
            ChatCard("Arrumação", rows, Tone.NEUTRAL), actions,
        )
    }

    private fun quarantine(f: FilesAccess): Reply {
        val items = f.quarantine()
        if (items.isEmpty()) return Reply("A quarentena está vazia. Quando você me pede para apagar um arquivo, ele fica aqui por ${Quarantine.DAYS} dias antes de sumir de vez.")
        val now = f.now()
        val total = items.sumOf { it.size }
        return Reply(
            "Na quarentena: ${items.size} arquivo(s) (${Fmt.bytes(total)}), cifrados. Cada um some ${Quarantine.DAYS} dias depois de apagado. Para trazer de volta: \"restaurar 1\".",
            ChatCard("Quarentena", items.mapIndexed { i, it ->
                val left = (Quarantine.DAYS * DAY - (now - it.at)).coerceAtLeast(0)
                "${i + 1}. ${it.name}" to "${Fmt.bytes(it.size)} · some em ${if (left < DAY) "menos de 1 dia" else "${left / DAY} dia(s)"}"
            }, Tone.NEUTRAL, limit = 10),
            listOf(ChatAction("Esvaziar quarentena", ChatAction.Kind.FILES, query = "purge", danger = true)),
        )
    }

    private fun purge(f: FilesAccess): Reply {
        val items = f.quarantine()
        if (items.isEmpty()) return Reply("A quarentena já está vazia.")
        return Reply(
            "Esvaziar a quarentena apaga de vez ${items.size} arquivo(s) (${Fmt.bytes(items.sumOf { it.size })}). Depois disso não dá para restaurar. Confirme com a digital.",
            null, listOf(ChatAction("Apagar de vez com a digital", ChatAction.Kind.FILES, query = "purge", danger = true)),
        )
    }

    /** null = não era pedido de restaurar arquivo (ex.: "restaurar as memórias do Drive"). */
    private fun restore(sel: String, f: FilesAccess, aboutFiles: Boolean): Reply? {
        if (Regex("memoria|backup|drive|conversa|chat|lembranc|correc|padrao|fabrica|bateria|wi ?fi|conexao").containsMatchIn(sel)) return null
        val items = f.quarantine()
        if (items.isEmpty()) return if (aboutFiles || numbers.containsMatchIn(sel)) Reply("A quarentena está vazia: não tenho arquivo para restaurar.") else null
        if (f.locked) return Reply("A trava está ativa e as memórias estão trancadas. Destranque antes de restaurar arquivos.", null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)))
        val chosen: List<Quarantine.Item> = when {
            numbers.containsMatchIn(sel) -> {
                val idx = numbers.findAll(sel).map { it.value.toInt() }.toList()
                val bad = idx.filter { it < 1 || it > items.size }
                if (bad.isNotEmpty()) return Reply("A quarentena tem ${items.size} item(ns); não existe o ${bad.joinToString(", ")}.")
                idx.distinct().map { items[it - 1] }
            }
            Regex("^(?:todos|tudo|todos eles|os arquivos|tudo da quarentena)$").matches(sel) -> items
            Regex("^(?:o )?ultimo(?: arquivo)?$|^(?:o )?que (?:voce )?apagou$").matches(sel) -> listOf(items.first())
            else -> {
                val words = FileIndex.norm(sel).split(' ').filter { it.length >= 2 && it !in filler }
                if (words.isEmpty()) return if (aboutFiles) Reply("Qual arquivo? Diga \"quarentena\" para ver a lista com os números.") else null
                val hit = items.filter { i -> val n = FileIndex.norm(i.name); words.all { it in n } }
                if (hit.isEmpty()) return if (aboutFiles) Reply("Não achei \"${words.joinToString(" ")}\" na quarentena.") else null
                hit
            }
        }
        if (chosen.size == 1) {
            val it = chosen.single()
            return Reply(
                "Vou devolver ${it.name} (${Fmt.bytes(it.size)}) para ${it.rel.substringBeforeLast('/', "a raiz")}. Confirme com a digital.",
                null, listOf(ChatAction("Restaurar com a digital", ChatAction.Kind.FILES, query = "restore:${it.id}")),
            )
        }
        return Reply(
            "Vou devolver ${chosen.size} arquivo(s) (${Fmt.bytes(chosen.sumOf { it.size })}) para onde estavam. Confirme com a digital.",
            ChatCard("Restaurar", chosen.mapIndexed { i, it -> "${i + 1}. ${it.name}" to Fmt.bytes(it.size) }, Tone.NEUTRAL, limit = 10),
            listOf(ChatAction("Restaurar ${chosen.size} com a digital", ChatAction.Kind.FILES, query = "restore:" + chosen.joinToString(",") { it.id })),
        )
    }
}
