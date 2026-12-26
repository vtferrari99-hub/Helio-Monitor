package com.coffeelabs.monitor.data

import java.text.Normalizer

/**
 * Monitor de arquivos (lógica pura, sem Android): a "foto" do armazenamento compartilhado
 * (caminho, tamanho, data de alteração), a comparação entre duas fotos e a busca por nome,
 * tipo, pasta e idade. Nada aqui lê o conteúdo dos arquivos e nada sai do celular.
 */
object FileIndex {

    /** Um arquivo, com o caminho a partir da raiz do armazenamento ("Download/boleto.pdf"). */
    data class Entry(val rel: String, val size: Long, val mtime: Long) {
        val name: String get() = rel.substringAfterLast('/')
        val ext: String get() = name.substringAfterLast('.', "").lowercase()
        val folder: String get() = FileCleaner.folderOf(rel, "")
        val kind: FileKind get() = FileCleaner.kindOf(name)
    }

    data class Diff(val added: List<Entry>, val changed: List<Entry>, val removed: List<Entry>) {
        val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty() && removed.isEmpty()
        val addedBytes: Long get() = added.sumOf { it.size }
        val removedBytes: Long get() = removed.sumOf { it.size }
    }

    fun diff(old: Collection<Entry>, new: Collection<Entry>): Diff {
        val before = old.associateBy { it.rel }
        val now = new.associateBy { it.rel }
        val added = ArrayList<Entry>()
        val changed = ArrayList<Entry>()
        for (e in new) {
            val o = before[e.rel]
            when {
                o == null -> added.add(e)
                o.size != e.size || o.mtime != e.mtime -> changed.add(e)
            }
        }
        val removed = old.filter { it.rel !in now }
        return Diff(added.sortedByDescending { it.mtime }, changed.sortedByDescending { it.mtime }, removed.sortedByDescending { it.size })
    }

    // ---------- guardar a foto (só no celular, na pasta privada do Hélio) ----------

    private const val HEAD = "helio-indice-v1"

    /** Uma linha por arquivo: caminho, tamanho e data, separados por TAB. TAB e quebra de linha no nome viram escape. */
    fun encode(entries: Collection<Entry>): String = buildString {
        append(HEAD).append('\n')
        for (e in entries) append(esc(e.rel)).append('\t').append(e.size).append('\t').append(e.mtime).append('\n')
    }

    fun decode(text: String): List<Entry> {
        val lines = text.split('\n')
        if (lines.firstOrNull() != HEAD) return emptyList()
        return lines.drop(1).mapNotNull { l ->
            val p = l.split('\t')
            if (p.size != 3) return@mapNotNull null
            val size = p[1].toLongOrNull() ?: return@mapNotNull null
            val mtime = p[2].toLongOrNull() ?: return@mapNotNull null
            Entry(unesc(p[0]), size, mtime)
        }
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
    private fun unesc(s: String): String {
        val b = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) { 't' -> b.append('\t'); 'n' -> b.append('\n'); else -> b.append(s[i + 1]) }
                i += 2
            } else { b.append(c); i++ }
        }
        return b.toString()
    }

    // ---------- avisos ----------

    /** Arquivos que rodam código (instaladores, bibliotecas, scripts). */
    val EXEC = setOf("apk", "xapk", "apks", "apkm", "dex", "jar", "so", "sh", "bin", "elf", "odex", "vdex")

    /** Pastas que o vigia de downloads já confere (ele avisa desses; aqui não repete). */
    fun inDownloadWatch(rel: String): Boolean {
        val r = rel.lowercase()
        return r.startsWith("download/") || r.startsWith("telegram/telegram documents/") ||
            r.startsWith("android/media/com.whatsapp/whatsapp/media/whatsapp documents/") ||
            r.startsWith("android/media/com.whatsapp.w4b/whatsapp business/media/whatsapp business documents/")
    }

    data class Alert(val key: String, val level: Int, val title: String, val text: String)

    const val MANY_REMOVED = 100
    const val BIG_REMOVED = 2L * 1024 * 1024 * 1024
    const val MANY_CHANGED = 200

    /**
     * O que vira aviso numa comparação. level: 1 atenção, 2 perigo.
     * - arquivo que roda código apareceu fora das pastas que o vigia de downloads já confere;
     * - muitos arquivos apagados de uma vez (100+ ou 2 GB+): pode ser você limpando, um app, ou alguém;
     * - muitos arquivos alterados de uma vez (200+), principalmente se o nome ganhou extensão estranha
     *   (é o jeito de agir de vírus que sequestra arquivos).
     * [ownRemoved]: caminhos que o próprio Hélio mandou para a quarentena (não contam como "alguém apagou").
     */
    fun alerts(d: Diff, ownRemoved: Set<String> = emptySet()): List<Alert> {
        val out = ArrayList<Alert>()
        val exec = d.added.filter { it.ext in EXEC && !inDownloadWatch(it.rel) }
        if (exec.isNotEmpty()) {
            val hidden = exec.any { e -> e.rel.split('/').any { it.startsWith(".") } }
            val first = exec.first()
            out.add(Alert(
                "exec:${first.rel}", if (hidden) 2 else 1,
                if (hidden) "🚨 Arquivo de programa escondido: ${first.name}" else "⚠️ Arquivo de programa novo: ${first.name}",
                (if (exec.size > 1) "Apareceram ${exec.size} arquivos que rodam código (o primeiro em ${first.folder}). " else "Apareceu em ${first.folder}. ") +
                    (if (hidden) "Está numa pasta escondida, o que é comum em app malicioso. " else "") +
                    "Não abra nem instale sem saber de onde veio.",
            ))
        }
        val removed = d.removed.filter { it.rel !in ownRemoved }
        val removedBytes = removed.sumOf { it.size }
        // vírus que sequestra arquivos costuma trocar cada arquivo por uma cópia cifrada com extensão nova
        val odd = d.added.filter { it.ext.length in 3..12 && it.kind == FileKind.OTHER && it.ext !in EXEC && it.ext !in COMMON }
        if (odd.size >= RANSOM && removed.size >= RANSOM) {
            val ext = odd.groupingBy { it.ext }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
            out.add(Alert(
                "ransom", 2, "🚨 Arquivos sendo trocados em massa",
                "${removed.size} arquivo(s) sumiram e ${odd.size} apareceram com uma extensão estranha (.$ext). " +
                    "Isso parece vírus que sequestra arquivos: acione a trava e desligue a internet.",
            ))
        } else if (removed.size >= MANY_REMOVED || removedBytes >= BIG_REMOVED) {
            val top = removed.groupingBy { it.folder }.eachCount().maxByOrNull { it.value }?.key ?: "várias pastas"
            out.add(Alert(
                "removed", 1, "⚠️ Muitos arquivos sumiram",
                "${removed.size} arquivo(s) foram apagados ou movidos desde a última checagem, a maioria de $top. " +
                    "Se não foi você nem um app que você usa para limpar, me diga \"o que mudou nos arquivos\".",
            ))
        }
        if (d.changed.size >= MANY_CHANGED) {
            out.add(Alert(
                "changed", 1, "⚠️ Muitos arquivos alterados",
                "${d.changed.size} arquivo(s) foram alterados de uma vez. Se não foi um app seu (galeria, backup), me pergunte \"o que mudou nos arquivos\".",
            ))
        }
        return out
    }

    const val RANSOM = 50
    /** Extensões comuns que não são mídia nem documento (não contam como "estranhas"). */
    private val COMMON = setOf("json", "xml", "log", "tmp", "nomedia", "db", "dat", "cache", "bak", "ini", "cfg", "html", "htm", "srt", "vcf", "ics", "torrent", "crypt14", "crypt15", "crdownload", "part")

    // ---------- busca ----------

    data class Query(
        /** Palavras do nome (todas precisam aparecer). */
        val words: List<String> = emptyList(),
        val kinds: Set<FileKind> = emptySet(),
        /** Extensões exatas pedidas ("pdf"). */
        val exts: Set<String> = emptySet(),
        /** Pasta legível, como em [FileCleaner.folderOf] ("Download", "WhatsApp", "DCIM"…). */
        val folder: String? = null,
        /** Só arquivos sem alteração há mais que isso. */
        val olderThanMs: Long? = null,
        /** Deixar de fora as fotos e vídeos da câmera ("arquivos sem uso"). */
        val skipCamera: Boolean = false,
    ) {
        val isEmpty: Boolean get() = words.isEmpty() && kinds.isEmpty() && exts.isEmpty() && folder == null && olderThanMs == null
    }

    fun norm(s: String): String =
        com.coffeelabs.monitor.util.HelioText.plain(s).replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun matches(e: Entry, q: Query, now: Long): Boolean {
        if (q.folder != null && norm(e.folder) != norm(q.folder)) return false
        if (q.kinds.isNotEmpty() || q.exts.isNotEmpty()) {
            if (e.kind !in q.kinds && e.ext !in q.exts) return false
        }
        if (q.olderThanMs != null && (e.mtime <= 0 || now - e.mtime < q.olderThanMs)) return false
        if (q.skipCamera && camera(e)) return false
        if (q.words.isNotEmpty()) {
            val n = norm(e.name)
            val parts = n.split(' ')
            if (!q.words.all { w -> parts.any { it.startsWith(w) } || (w.length >= 4 && w in n) }) return false
        }
        return true
    }

    /** O que bate com o pedido: nome exato primeiro, depois os maiores. */
    fun search(entries: Collection<Entry>, q: Query, now: Long, limit: Int = 200): List<Entry> {
        val phrase = q.words.joinToString(" ")
        return entries.asSequence().filter { matches(it, q, now) }
            .sortedWith(compareBy<Entry>({ if (phrase.isNotEmpty() && norm(it.name.substringBeforeLast('.')) == phrase) 0 else 1 }, { -it.size }))
            .take(limit).toList()
    }

    fun biggest(entries: Collection<Entry>, folder: String?, n: Int = 10): List<Entry> =
        entries.asSequence().filter { folder == null || norm(it.folder) == norm(folder) }.sortedByDescending { it.size }.take(n).toList()

    /** Quanto ocupa cada pasta (as maiores primeiro). */
    fun byFolder(entries: Collection<Entry>, n: Int = 6): List<Pair<String, Long>> =
        entries.groupBy { it.folder }.map { (f, l) -> f to l.sumOf { it.size } }.sortedByDescending { it.second }.take(n)

    // ---------- arrumação: repetidos e sem uso ----------

    /** Arquivos com o mesmo nome e o mesmo tamanho. [keep] é o que fica; os outros são cópias. */
    data class Dup(val name: String, val size: Long, val files: List<Entry>, val keep: Entry) {
        val copies: List<Entry> get() = files.filter { it.rel != keep.rel }
        /** Espaço que as cópias ocupam a mais. */
        val wasted: Long get() = size * (files.size - 1)
    }

    /** Pequenos demais para valer o aviso (ícones, figurinhas, miniaturas). */
    const val MIN_DUP = 10L * 1024
    const val MIN_UNUSED = 100L * 1024
    const val UNUSED_MS = 180L * 24 * 3600 * 1000

    fun duplicates(entries: Collection<Entry>, min: Long = MIN_DUP): List<Dup> =
        entries.asSequence().filter { it.size >= min }
            .groupBy { it.name.lowercase() to it.size }.values
            .filter { it.size > 1 }
            .map { l -> Dup(l.first().name, l.first().size, l.sortedBy { it.rel }, keeper(l)) }
            .sortedByDescending { it.wasted }

    /** Qual cópia fica: a da câmera/pastas pessoais antes de Download e mensageiros; empate → a mais antiga. */
    fun keeper(list: List<Entry>): Entry {
        fun rank(e: Entry): Int {
            val p = "/" + e.rel
            return when {
                "/DCIM/" in p -> 0
                "/Pictures/" in p || "/Documents/" in p || "/Music/" in p || "/Movies/" in p -> 1
                "/Download" in p || "WhatsApp" in p || "Telegram" in p -> 3
                else -> 2
            }
        }
        return list.sortedWith(compareBy<Entry>({ rank(it) }, { it.mtime }, { it.rel })).first()
    }

    /** Fotos e vídeos da câmera ficam fora do "sem uso": guardar foto antiga é normal. */
    fun camera(e: Entry): Boolean = e.rel.startsWith("DCIM/") && !e.rel.startsWith("DCIM/Screenshots/")

    fun unused(entries: Collection<Entry>, now: Long, olderThan: Long = UNUSED_MS): List<Entry> =
        entries.filter { it.size >= MIN_UNUSED && it.mtime > 0 && now - it.mtime >= olderThan && !camera(it) }.sortedByDescending { it.size }

    data class Tidy(val dupGroups: Int, val dupCopies: Int, val dupBytes: Long, val unusedCount: Int, val unusedBytes: Long) {
        /** Vale avisar? (pouca coisa não incomoda) */
        val worth: Boolean get() = dupBytes >= 10L * 1024 * 1024 || unusedBytes >= 100L * 1024 * 1024
    }

    fun tidy(entries: Collection<Entry>, now: Long): Tidy {
        val d = duplicates(entries)
        val u = unused(entries, now)
        return Tidy(d.size, d.sumOf { it.files.size - 1 }, d.sumOf { it.wasted }, u.size, u.sumOf { it.size })
    }
}
