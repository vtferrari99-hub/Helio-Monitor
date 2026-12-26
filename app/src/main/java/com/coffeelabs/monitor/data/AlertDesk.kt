package com.coffeelabs.monitor.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Chat Alertas (1.106.0): tudo o que o Hélio viu e acha suspeito, numa lista só, com uma chave ao lado de cada item:
 * "Conheço" ou "Não conheço".
 *
 * - **Conheço** = o alerta para. App: entra nos conhecidos ([TrustStore]) com o que ele tem agora (coisa nova nele
 *   volta a avisar). Arquivo: fica marcado como conhecido. Outro aviso (um aparelho na rede, um cabo): some da lista
 *   e, quando o aviso é de UMA coisa só (aquele aparelho, aquele cabo), o Hélio para de avisar dela.
 * - **Não conheço** = excluir. App: abre a desinstalação do Android (só o Android pode tirar um app, e ele pede a sua
 *   confirmação). Arquivo: com a digital, vai para a quarentena cifrada do Hélio (dá para restaurar por [Quarantine.DAYS] dias).
 *   Outro aviso: não é app nem arquivo, então não há o que excluir; o Hélio diz o que fazer.
 *
 * O que nunca é silenciado, mesmo com "Conheço": sinais de invasão (acessibilidade, administrador, certificado,
 * assinatura trocada, root, núcleo, escudo da Wallet), câmera e microfone escondidos, VPN, teclado USB e os avisos
 * gerais ("vários aparelhos novos"). Nesses, "Conheço" só tira o aviso de agora da lista.
 *
 * Lógica pura (sem Android), para dar para testar. Quem lê o aparelho e executa é o [com.coffeelabs.monitor.guard.AlertasBus].
 */
object AlertDesk {
    enum class Kind { APP, FILE, OTHER }

    /** Um item da lista. [level]: 1 atenção, 2 risco. [waiting] = a desinstalação foi pedida e o Android ainda não tirou o app. */
    data class Item(
        val id: String,
        val kind: Kind,
        val title: String,
        val why: String,
        val level: Int,
        val time: Long,
        val pkg: String? = null,
        val path: String? = null,
        val key: String = "",
        val noticeIds: List<Long> = emptyList(),
        val waiting: Boolean = false,
    )

    // ---------- o que entra ----------

    /** Um achado da varredura de segurança num app (já sem os conhecidos). */
    data class AppFinding(val pkg: String, val label: String, val title: String, val level: Int)

    /** Uma pergunta que o Hélio tinha para fazer ("Você conhece o X?"). */
    data class Ask(val pkg: String, val label: String, val reason: String)

    /** Um arquivo recebido que o Hélio conferiu e achou perigoso ou estranho. */
    data class FlaggedFile(val path: String, val size: Long, val modified: Long, val level: Int, val title: String, val text: String, val time: Long) {
        val name: String get() = path.substringAfterLast('/')
        /** Identidade do arquivo: o mesmo caminho com outro conteúdo é outro arquivo (volta a avisar). */
        val print: String get() = "$path|$size|$modified"
    }

    /** Um aviso do cartão "Notificações do Hélio". [tone]: 0 informação, 1 atenção, 2 risco. */
    data class Notice(val id: Long, val key: String, val title: String, val text: String, val tone: Int, val time: Long)

    /** Avisos que não são "suspeita": saúde do aparelho, recados, a Wallet, as APIs da empresa. Não entram na lista. */
    private val calm = setOf(
        "ok", "status", "upd-fail", "upd", "guia", "wallet", "aws", "empresa", "empresa-ok", "estudo", "rotina", "files",
        "temp", "storage", "drain", "charge", "chargeheat", "thermal", "ram", "panic", "musica", "backup",
    )
    /** Avisos que falam de um app: a chave leva o pacote. */
    private val appKeys = setOf("ask", "installed")

    private fun prefix(key: String) = key.substringBefore(':')

    /** Avisos de UMA coisa só (um aparelho, um cabo): "Conheço" pode silenciar. Os demais só saem da lista. */
    private val mutable = setOf("lan", "bt", "track", "guest", "rid", "upnp", "risk", "usb")
    private val neverMute = setOf("lan:many", "usb:pc", "usb:adb", "usb:relock")

    fun canMute(key: String): Boolean =
        ':' in key && key.substringAfter(':').isNotBlank() && prefix(key) in mutable && key !in neverMute && !key.startsWith("usb:kbd:")

    /**
     * Monta a lista. [muted] = chaves silenciadas; [waiting] = pacotes com a desinstalação pedida;
     * [fileExists] diz se o arquivo ainda está lá (o que sumiu sai da lista).
     * Ordem: risco antes de atenção; dentro disso, apps, depois arquivos, depois os outros avisos, do mais novo para o mais antigo.
     */
    fun build(
        findings: List<AppFinding>,
        asks: List<Ask>,
        files: List<FlaggedFile>,
        known: Set<String>,
        notices: List<Notice>,
        muted: Set<String>,
        waiting: Set<String> = emptySet(),
        fileExists: (String) -> Boolean = { true },
    ): List<Item> {
        val out = ArrayList<Item>()
        val used = HashSet<Long>()

        // apps: os achados da varredura + as perguntas pendentes + os avisos com o pacote na chave
        val appNotices = notices.filter { prefix(it.key) in appKeys && it.key.substringAfter(':', "").isNotBlank() }.groupBy { it.key.substringAfter(':') }
        val byPkg = LinkedHashMap<String, MutableList<AppFinding>>()
        findings.filter { it.level >= 1 && it.pkg.isNotBlank() }.forEach { byPkg.getOrPut(it.pkg) { ArrayList() }.add(it) }
        val askBy = asks.filter { it.pkg.isNotBlank() }.associateBy { it.pkg }
        val pkgs = LinkedHashSet<String>().apply { addAll(byPkg.keys); addAll(askBy.keys); addAll(appNotices.filterValues { l -> l.any { it.tone >= 1 } }.keys) }
        for (pkg in pkgs) {
            val f = byPkg[pkg].orEmpty().sortedByDescending { it.level }
            val ns = appNotices[pkg].orEmpty()
            val ask = askBy[pkg]
            val label = f.firstOrNull()?.label?.takeIf { it.isNotBlank() } ?: ask?.label?.takeIf { it.isNotBlank() } ?: pkg
            val reasons = (f.map { it.title } + listOfNotNull(ask?.reason) + ns.filter { it.tone >= 1 }.map { it.text.ifBlank { it.title } })
                .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val why = reasons.take(2).joinToString(" · ").take(MAX_WHY) + if (reasons.size > 2) " (+${reasons.size - 2})" else ""
            val level = maxOf(f.maxOfOrNull { it.level } ?: 0, ns.maxOfOrNull { it.tone } ?: 0, if (ask != null) 1 else 0).coerceIn(1, 2)
            used += ns.map { it.id }
            out += Item("app:$pkg", Kind.APP, label, why.ifBlank { "O Hélio quer saber se você conhece este app." }, level, ns.maxOfOrNull { it.time } ?: 0L, pkg = pkg, noticeIds = ns.map { it.id }, waiting = pkg in waiting)
        }

        // arquivos: os que o Hélio conferiu e não são conhecidos, se ainda existem
        val fileNotices = notices.filter { prefix(it.key) == "dl" }.groupBy { it.key.substringAfter(':') }
        for (file in files.filter { it.level >= 1 && it.print !in known }.distinctBy { it.path }) {
            val ns = fileNotices[file.name].orEmpty()
            used += ns.map { it.id }
            if (!fileExists(file.path)) continue
            out += Item("file:${file.path}", Kind.FILE, file.name, file.text.ifBlank { file.title }.take(MAX_WHY), file.level.coerceIn(1, 2), file.time, path = file.path, noticeIds = ns.map { it.id })
        }
        // aviso de arquivo que já não está na lista de conferidos (conhecido, excluído ou antigo): não repete como "outro"
        used += fileNotices.values.flatten().map { it.id }
        used += appNotices.values.flatten().map { it.id }

        // o resto: avisos de atenção ou risco, um por chave (o mais novo), fora os calmos e os silenciados
        notices.filter { it.id !in used && it.tone >= 1 && prefix(it.key) !in calm && it.key !in muted && it.key.isNotBlank() }
            .groupBy { it.key }
            .forEach { (key, list) ->
                val last = list.maxByOrNull { it.time } ?: return@forEach
                out += Item("aviso:$key", Kind.OTHER, last.title.ifBlank { last.text }.take(MAX_TITLE), (if (last.title.isBlank()) "" else last.text).take(MAX_WHY), last.tone.coerceIn(1, 2), last.time, key = key, noticeIds = list.map { it.id })
            }
        return out.sortedWith(compareByDescending<Item> { it.level }.thenBy { it.kind.ordinal }.thenByDescending { it.time }.thenBy { it.title.lowercase() })
    }

    // ---------- o que cada posição da chave faz ----------

    /** O que "Conheço" faz com o item. [mute] = chave que para de avisar (null = só sai da lista). */
    data class KnownPlan(val trustPkg: String? = null, val knowFile: String? = null, val mute: String? = null, val removeNotices: List<Long> = emptyList(), val said: String)

    fun known(item: Item): KnownPlan = when (item.kind) {
        Kind.APP -> KnownPlan(trustPkg = item.pkg, removeNotices = item.noticeIds, said = "${item.title} fica como conhecido. Se ele ganhar acesso novo ou trocar de assinatura, eu aviso de novo.")
        Kind.FILE -> KnownPlan(knowFile = item.path, removeNotices = item.noticeIds, said = "${item.title} fica como conhecido. Se o arquivo mudar, eu confiro de novo.")
        Kind.OTHER ->
            if (canMute(item.key)) KnownPlan(mute = item.key, removeNotices = item.noticeIds, said = "Anotado: você conhece. Paro de avisar disso. Para voltar a avisar, é só tocar em \"Voltar a avisar\" na lista de silenciados.")
            else KnownPlan(removeNotices = item.noticeIds, said = "Tirei da lista. Esse tipo de aviso eu não silencio: se acontecer de novo, eu aviso de novo.")
    }

    enum class Act { UNINSTALL, DELETE_FILE, NOTHING }

    /** O que "Não conheço" faz com o item. [said] é o que o Hélio diz antes de agir (ou no lugar de agir). */
    data class UnknownPlan(val act: Act, val pkg: String? = null, val path: String? = null, val said: String)

    fun unknown(item: Item): UnknownPlan = when (item.kind) {
        Kind.APP -> UnknownPlan(Act.UNINSTALL, pkg = item.pkg, said = "Abrindo a desinstalação de ${item.title}. Quem tira o app é o Android: confirme na tela dele.")
        Kind.FILE -> UnknownPlan(Act.DELETE_FILE, path = item.path, said = "Com a sua digital eu tiro ${item.title} do celular e guardo trancado na quarentena por ${Quarantine.DAYS} dias, caso você precise de volta.")
        Kind.OTHER -> UnknownPlan(Act.NOTHING, said = hint(item.key))
    }

    /** Não é app nem arquivo: o que dá para fazer com cada tipo de aviso. */
    fun hint(key: String): String {
        val start = "Não é app nem arquivo, então não tenho o que excluir. "
        return start + when (prefix(key)) {
            "lan", "guest", "rid", "risk", "upnp" -> "Para tirar esse aparelho da rede, troque a senha do Wi-Fi (\"senha do wi-fi\") ou bloqueie ele no app do roteador. O aviso continua ligado."
            "bt", "track" -> "Desligue o Bluetooth ou use \"caçar rastreador\" para achar o aparelho. O aviso continua ligado."
            "usb" -> "Tire o cabo. A trava USB só libera dados com a sua digital."
            "cammic" -> "Use \"quem usou a câmera\" para ver os apps que estavam ativos e excluir o que você não reconhecer."
            "link" -> "O link já foi barrado. Não abra."
            "gh" -> "Confira no GitHub e troque o token se não foi você."
            "vpn", "wifi", "localports" -> "Saia dessa rede e confira no chat Segurança. O aviso continua ligado."
            "acc", "adm", "cert", "sig", "root", "spot", "core", "shield" -> "Isso pode ser invasão: use a trava (\"pânico\") e confira no chat Segurança."
            else -> "Se você acha que é invasão, use a trava (\"pânico\"). O aviso continua ligado."
        }
    }

    // ---------- textos ----------

    fun levelLabel(level: Int) = if (level >= 2) "Risco" else "Atenção"

    fun kindLabel(kind: Kind) = when (kind) { Kind.APP -> "App"; Kind.FILE -> "Arquivo"; Kind.OTHER -> "Aviso" }

    /** O título do painel e a fala do chat. */
    fun summary(items: List<Item>): String {
        if (items.isEmpty()) return "Nada suspeito agora."
        val apps = items.count { it.kind == Kind.APP }
        val files = items.count { it.kind == Kind.FILE }
        val other = items.size - apps - files
        val parts = listOfNotNull(
            apps.takeIf { it > 0 }?.let { if (it == 1) "1 app" else "$it apps" },
            files.takeIf { it > 0 }?.let { if (it == 1) "1 arquivo" else "$it arquivos" },
            other.takeIf { it > 0 }?.let { if (it == 1) "1 aviso" else "$it avisos" },
        )
        val risk = items.count { it.level >= 2 }
        return (if (items.size == 1) "1 coisa suspeita: " else "${items.size} coisas suspeitas: ") + join(parts) +
            (if (risk > 0) " ($risk de risco)." else ".")
    }

    private fun join(parts: List<String>) = when (parts.size) {
        0 -> ""
        1 -> parts[0]
        else -> parts.dropLast(1).joinToString(", ") + " e " + parts.last()
    }

    // ---------- o que fica guardado (arquivos conferidos, conhecidos e silenciados) ----------

    /** Um aviso silenciado: a chave e o nome que aparecia, para você poder voltar atrás. */
    data class Mute(val key: String, val title: String, val time: Long)

    /**
     * O caderno do chat Alertas: arquivos que o Hélio achou estranhos, os que você disse que conhece e os avisos silenciados.
     * Guarda caminho e nome de arquivo, nunca o conteúdo.
     */
    data class Book(val files: List<FlaggedFile> = emptyList(), val known: Set<String> = emptySet(), val mutes: List<Mute> = emptyList()) {

        /** Arquivo conferido de novo: fica só o registro mais novo desse caminho. */
        fun flagged(f: FlaggedFile): Book =
            if (f.level < 1 || f.path.isBlank()) this else copy(files = (listOf(f) + files.filter { it.path != f.path }).take(MAX_FILES))

        fun knowFile(path: String): Book {
            val f = files.firstOrNull { it.path == path } ?: return this
            return copy(files = files.filter { it.path != path }, known = (known + f.print).toList().takeLast(MAX_KNOWN).toSet())
        }

        /** O arquivo foi excluído (ou sumiu): sai da lista. */
        fun dropFile(path: String): Book = if (files.none { it.path == path }) this else copy(files = files.filter { it.path != path })

        fun mute(key: String, title: String, now: Long): Book =
            if (!canMute(key)) this else copy(mutes = (listOf(Mute(key, title.take(MAX_TITLE), now)) + mutes.filter { it.key != key }).take(MAX_MUTES))

        fun unmute(key: String): Book = if (mutes.none { it.key == key }) this else copy(mutes = mutes.filter { it.key != key })

        val muted: Set<String> get() = mutes.map { it.key }.toSet()

        fun toJson(): String = JSONObject().apply {
            put("files", JSONArray().apply { files.forEach { put(JSONObject().put("p", it.path).put("s", it.size).put("m", it.modified).put("l", it.level).put("t", it.title).put("x", it.text).put("d", it.time)) } })
            put("known", JSONArray(known.toList()))
            put("mutes", JSONArray().apply { mutes.forEach { put(JSONObject().put("k", it.key).put("t", it.title).put("d", it.time)) } })
        }.toString()

        companion object {
            fun fromJson(s: String?): Book = runCatching {
                val o = JSONObject(s ?: return Book())
                val fa = o.optJSONArray("files") ?: JSONArray()
                val ka = o.optJSONArray("known") ?: JSONArray()
                val ma = o.optJSONArray("mutes") ?: JSONArray()
                Book(
                    (0 until fa.length()).mapNotNull { i ->
                        fa.optJSONObject(i)?.let { FlaggedFile(it.optString("p"), it.optLong("s"), it.optLong("m"), it.optInt("l"), it.optString("t"), it.optString("x"), it.optLong("d")) }
                    }.filter { it.path.isNotBlank() && it.level >= 1 }.take(MAX_FILES),
                    (0 until ka.length()).map { ka.optString(it) }.filter { it.isNotBlank() }.takeLast(MAX_KNOWN).toSet(),
                    (0 until ma.length()).mapNotNull { i -> ma.optJSONObject(i)?.let { Mute(it.optString("k"), it.optString("t"), it.optLong("d")) } }
                        .filter { canMute(it.key) }.take(MAX_MUTES),
                )
            }.getOrDefault(Book())
        }
    }

    const val MAX_FILES = 60
    const val MAX_KNOWN = 300
    const val MAX_MUTES = 80
    const val MAX_WHY = 220
    const val MAX_TITLE = 90
}
