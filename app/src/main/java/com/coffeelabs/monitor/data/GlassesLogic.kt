package com.coffeelabs.monitor.data

/**
 * Óculos Ray-Ban Meta (0.99.0): o que o Hélio sabe dos óculos agora. Tudo lido no celular, nada sai.
 * [metaAi] = o app Meta AI está instalado (sem ele não há como falar com os óculos);
 * [btAllowed] = "Dispositivos próximos" liberado; [ready] = o kit da Meta subiu;
 * [registered] = o Hélio está registrado no Meta AI (modo desenvolvedor);
 * [worn] = null quando os óculos não sabem dizer; [battery] = null quando não informaram;
 * [hot] = esquentaram a ponto de limitar a câmera; [update] = pedem atualização (óculos ou app dos óculos);
 * [audioOnGlasses] = o som do celular está saindo pelos óculos agora.
 */
data class GlassesView(
    val on: Boolean,
    val metaAi: Boolean,
    val btAllowed: Boolean,
    val ready: Boolean,
    val registered: Boolean,
    val name: String? = null,
    val connected: Boolean = false,
    val worn: Boolean? = null,
    val battery: Int? = null,
    val charging: Boolean? = null,
    val hot: Boolean = false,
    val update: Boolean = false,
    val audioOnGlasses: Boolean = false,
)

/** O que impediu um pedido aos óculos. */
enum class GlassesProblem { OFF, NO_META_AI, NO_BLUETOOTH, NOT_READY, NOT_REGISTERED, NO_GLASSES, CAMERA_PERMISSION, UPDATE, BUSY, TIMEOUT, HOT, NOTHING_FOUND, VAULT, NO_FILES, FAILED }

/** Resposta dos óculos: deu certo ([Ok]) ou o motivo de não dar ([Fail], com detalhe técnico opcional). */
sealed class GlassesResult<out T> {
    data class Ok<T>(val value: T) : GlassesResult<T>()
    data class Fail(val problem: GlassesProblem, val detail: String? = null) : GlassesResult<Nothing>()
}

/** Pix lido de um QR (padrão BR Code do Banco Central). Só leitura: o Hélio nunca paga nada. */
data class PixInfo(
    val key: String?,
    val keyKind: String?,
    val name: String?,
    val city: String?,
    val amount: String?,
    val txid: String?,
    val description: String?,
    /** Link do QR dinâmico: o recebedor e o valor vêm desse endereço, na hora de pagar. */
    val url: String?,
    /** O número de conferência (CRC) do QR bate. false = QR adulterado, cortado ou mal impresso. */
    val crcOk: Boolean,
)

/** O que veio num QR. [pix] só para Pix; [item] = o mesmo leitor das tags NFC (link, Wi-Fi, ligação, texto…). */
data class QrRead(val raw: String, val pix: PixInfo? = null, val item: NfcItem? = null)

/** Foto ou vídeo que o app Meta AI trouxe dos óculos para o celular. [id] = número do arquivo no Android. */
data class MetaMedia(val id: Long, val name: String, val size: Long, val time: Long, val video: Boolean)

/** Lógica dos óculos sem Android (dá para testar). */
object GlassesLogic {
    /** Pacote do app Meta AI (antes Meta View): é por ele que os óculos pareiam e o Hélio se registra. */
    const val META_AI_PKG = "com.facebook.stella"

    /** Esquema que o Meta AI usa para devolver você ao Hélio depois do registro. */
    const val RETURN_SCHEME = "heliooculos"

    /** Arquivos maiores que isso não são trazidos para o Cofre pela importação automática (vídeo longo: guarde pelas Gavetas). */
    const val MAX_IMPORT = 512L * 1024 * 1024

    /** Até quantos arquivos uma importação traz de uma vez. */
    const val MAX_IMPORT_COUNT = 40

    private val glassesName = Regex("(?i)ray[- ]?ban|\\bmeta\\b|oakley|stories")

    /** O nome do aparelho de áudio é dos óculos? (Ray-Ban Meta, Oakley Meta) */
    fun isGlassesName(name: String?): Boolean = name != null && glassesName.containsMatchIn(name)

    /** Pastas onde o Meta AI costuma salvar o que veio dos óculos (o nome muda entre versões do app). */
    private val metaPath = Regex("(?i)(^|/)(meta ai|meta view|ray-?ban stories|metaai|meta_ai)(/|$)")

    /** O arquivo veio do Meta AI? Pelo dono (pacote) ou pela pasta. */
    fun isMetaFile(owner: String?, relativePath: String?): Boolean =
        owner == META_AI_PKG || (relativePath != null && metaPath.containsMatchIn(relativePath.trim()))

    /** O que trazer agora: só o que ainda não veio, do mais novo para o mais velho, sem arquivo gigante. */
    fun toImport(found: List<MetaMedia>, done: Set<Long>): List<MetaMedia> =
        found.asSequence().filter { it.id !in done && it.size in 1..MAX_IMPORT }.sortedByDescending { it.time }.take(MAX_IMPORT_COUNT).toList()

    /** Lista de já trazidos, guardada como texto ("1,2,3"). Fica com os 2.000 mais recentes. */
    fun encodeDone(ids: Collection<Long>): String = ids.toList().takeLast(2000).joinToString(",")
    fun decodeDone(s: String?): Set<Long> = s.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    /** Nome do arquivo no Cofre: "Óculos 2026-11-25 10h49m05s.jpg". */
    fun photoName(stamp: String): String = "Óculos $stamp.jpg"

    /** Espera antes da foto: só de 0 a 10 s. */
    fun clampDelay(s: Int): Int = s.coerceIn(0, 10)

    /** Texto lido pela câmera, pronto para falar e mostrar: sem linhas vazias, sem espaço duplicado, até [max] letras. */
    fun tidy(text: String, max: Int = 600): String {
        val lines = text.lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }
        val joined = lines.joinToString("\n")
        return if (joined.length <= max) joined else joined.take(max).substringBeforeLast(' ').trimEnd() + "…"
    }

    // ---------- Pix (BR Code) ----------

    /** Campos do padrão EMV (id de 2 dígitos + tamanho de 2 dígitos + valor). null = texto fora do padrão. */
    fun tlv(s: String): Map<String, String>? {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < s.length) {
            if (i + 4 > s.length) return null
            val id = s.substring(i, i + 2)
            val len = s.substring(i + 2, i + 4).toIntOrNull() ?: return null
            if (!id.all { it.isDigit() } || i + 4 + len > s.length) return null
            out[id] = s.substring(i + 4, i + 4 + len)
            i += 4 + len
        }
        return out
    }

    /** CRC16-CCITT (polinômio 0x1021, começa em 0xFFFF), como o Banco Central pede no campo 63. */
    fun crc16(s: String): String {
        var c = 0xFFFF
        for (b in s.toByteArray(Charsets.UTF_8)) {
            c = c xor ((b.toInt() and 0xFF) shl 8)
            repeat(8) { c = if (c and 0x8000 != 0) (c shl 1) xor 0x1021 else c shl 1; c = c and 0xFFFF }
        }
        return "%04X".format(c)
    }

    /** É um Pix? (começa com o formato 01 e traz o identificador do Pix) */
    fun isPix(s: String): Boolean = s.startsWith("000201") && s.contains("br.gov.bcb.pix", ignoreCase = true)

    fun parsePix(raw: String): PixInfo? {
        val s = raw.trim()
        if (!isPix(s)) return null
        val f = tlv(s) ?: return null
        val acc = (26..51).map { "%02d".format(it) }.mapNotNull { f[it] }.mapNotNull { tlv(it) }
            .firstOrNull { it["00"].equals("br.gov.bcb.pix", ignoreCase = true) } ?: return null
        val crcField = f["63"]
        val crcOk = crcField != null && s.length >= 4 && s.endsWith(crcField) && crc16(s.dropLast(4)).equals(crcField, ignoreCase = true)
        val key = acc["01"]?.trim()?.takeIf { it.isNotEmpty() }
        return PixInfo(
            key = key,
            keyKind = key?.let { keyKind(it) },
            name = f["59"]?.trim()?.takeIf { it.isNotEmpty() },
            city = f["60"]?.trim()?.takeIf { it.isNotEmpty() },
            amount = f["54"]?.trim()?.takeIf { it.isNotEmpty() },
            txid = f["62"]?.let { tlv(it) }?.get("05")?.takeIf { it.isNotEmpty() && it != "***" },
            description = acc["02"]?.trim()?.takeIf { it.isNotEmpty() },
            url = acc["25"]?.trim()?.takeIf { it.isNotEmpty() },
            crcOk = crcOk,
        )
    }

    /** Tipo da chave Pix, pelo formato. */
    fun keyKind(k: String): String {
        val digits = k.filter { it.isDigit() }
        return when {
            k.startsWith("+") && digits.length in 12..13 -> "telefone"
            '@' in k -> "e-mail"
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$").matches(k) -> "chave aleatória"
            digits.length == 11 && digits == k.filter { it.isLetterOrDigit() } -> "CPF"
            digits.length == 14 && digits == k.filter { it.isLetterOrDigit() } -> "CNPJ"
            else -> "chave"
        }
    }

    /** Cuidado do Pix, do mais grave para o mais leve. Cada linha é uma frase pronta para falar. */
    fun pixWarnings(p: PixInfo): List<String> = buildList {
        if (!p.crcOk) add("O número de conferência do QR não bate: ele pode ter sido adulterado ou colado por cima. Não pague por ele.")
        if (p.url != null) add("É um Pix dinâmico: o recebedor e o valor vêm de um link na hora de pagar. Confira o nome no app do banco antes de confirmar.")
        if (p.name == null) add("O QR não diz o nome de quem recebe.")
        if (p.amount == null) add("O valor não vem no QR: você digita. Confira antes de pagar.")
        if (p.keyKind == "chave aleatória") add("A chave é aleatória: só o app do banco mostra o dono de verdade. Compare com o nome escrito no lugar.")
    }

    // ---------- QR ----------

    /** Entende o texto de um QR sem abrir nada: Pix, link, Wi-Fi, ligação, SMS, texto… */
    fun readQr(raw: String): QrRead {
        val s = raw.trim()
        parsePix(s)?.let { return QrRead(s, pix = it) }
        if (isPix(s)) return QrRead(s, pix = PixInfo(null, null, null, null, null, null, null, null, crcOk = false))
        val looksUri = Regex("^[a-zA-Z][a-zA-Z0-9+.-]{1,30}:").containsMatchIn(s) && ' ' !in s.substringBefore(':')
        val item = if (looksUri) NfcLogic.fromUri(s) else NfcItem(NfcKind.TEXT, "Texto", s.take(400))
        return QrRead(s, item = item)
    }

    // ---------- estado ----------

    /** O primeiro passo que falta para os óculos funcionarem (null = tudo pronto). A ordem importa: cada um depende do anterior. */
    fun missing(v: GlassesView): GlassesProblem? = when {
        !v.on -> GlassesProblem.OFF
        !v.metaAi -> GlassesProblem.NO_META_AI
        !v.btAllowed -> GlassesProblem.NO_BLUETOOTH
        !v.ready -> GlassesProblem.NOT_READY
        !v.registered -> GlassesProblem.NOT_REGISTERED
        !v.connected -> GlassesProblem.NO_GLASSES
        v.update -> GlassesProblem.UPDATE
        else -> null
    }

    /** Uma linha do estado, para o cartão. */
    fun statusRows(v: GlassesView): List<Pair<String, String>> = buildList {
        add("Conector Óculos" to if (v.on) "ligado" else "desligado")
        add("App Meta AI" to if (v.metaAi) "instalado" else "não encontrado")
        add("Registro do Hélio" to if (v.registered) "feito" else "falta")
        add("Óculos" to when {
            v.connected -> (v.name ?: "conectados") + " · conectados"
            v.name != null -> v.name + " · fora de alcance"
            else -> "nenhum encontrado"
        })
        v.worn?.let { add("No rosto" to if (it) "sim" else "não") }
        v.battery?.let { add("Bateria" to "$it%" + if (v.charging == true) " (carregando)" else "") }
        if (v.hot) add("Temperatura" to "quentes: a câmera pode ficar limitada")
        if (v.update) add("Atualização" to "pendente no app Meta AI")
        add("Som do Hélio" to if (v.audioOnGlasses) "saindo pelos óculos" else "saindo pelo celular")
    }
}
