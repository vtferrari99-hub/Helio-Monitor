package com.coffeelabs.monitor.store

import org.json.JSONArray
import org.json.JSONObject

/** Tipo do arquivo guardado (decide como o Hélio mostra). */
enum class VaultKind { PHOTO, VIDEO, DOC, OTHER }

/** Uma gaveta do cofre. */
data class Drawer(val id: Long, val name: String)

/**
 * Um arquivo guardado. O conteúdo fica num arquivo cifrado de nome aleatório ([blob]); o nome verdadeiro,
 * o tipo e o tamanho só existem aqui, no índice (que também é cifrado).
 */
data class VaultItem(
    val id: Long,
    val drawer: Long,
    val name: String,
    val mime: String,
    val kind: VaultKind,
    val size: Long,
    val time: Long,
    val blob: String,
    /** SHA-256 do arquivo original (para conferir que a cópia guardada é idêntica). */
    val sha256: String,
    val hasThumb: Boolean = false,
)

/**
 * Índice do cofre: as gavetas e o que tem em cada uma. Lógica pura (sem Android), para dar para testar.
 * O cofre nunca vai para o GitHub. No Drive, só se você ligar o backup das Gavetas (sobem os arquivos já cifrados).
 */
data class VaultIndex(val drawers: List<Drawer> = DEFAULT, val items: List<VaultItem> = emptyList(), val nextId: Long = 100) {

    fun drawer(id: Long): Drawer? = drawers.firstOrNull { it.id == id }
    fun inDrawer(id: Long): List<VaultItem> = items.filter { it.drawer == id }.sortedByDescending { it.time }
    fun count(id: Long): Int = items.count { it.drawer == id }
    fun bytes(id: Long? = null): Long = items.filter { id == null || it.drawer == id }.sumOf { it.size }
    fun item(id: Long): VaultItem? = items.firstOrNull { it.id == id }

    /**
     * Busca pelo nome, sem ligar para maiúsculas, acentos e pontuação. Todas as palavras precisam aparecer.
     * [drawer] nulo = em todas as gavetas. Mais novos primeiro.
     */
    fun search(query: String, drawer: Long? = null): List<VaultItem> {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return items.filter { (drawer == null || it.drawer == drawer) && fold(it.name).let { n -> words.all { w -> w in n } } }.sortedByDescending { it.time }
    }

    /** Gaveta padrão para um tipo de arquivo (Fotos, Vídeos, Documentos, Outros). */
    fun defaultFor(kind: VaultKind): Long = when (kind) { VaultKind.PHOTO -> PHOTOS; VaultKind.VIDEO -> VIDEOS; VaultKind.DOC -> DOCS; VaultKind.OTHER -> OTHERS }

    /** Cria uma gaveta. null = nome vazio, repetido ou já tem [MAX_DRAWERS]. */
    fun withDrawer(name: String): VaultIndex? {
        val n = cleanName(name, MAX_DRAWER_NAME)
        if (n.isEmpty() || drawers.size >= MAX_DRAWERS || drawers.any { it.name.equals(n, ignoreCase = true) }) return null
        return copy(drawers = drawers + Drawer(nextId, n), nextId = nextId + 1)
    }

    fun renamed(id: Long, name: String): VaultIndex? {
        val n = cleanName(name, MAX_DRAWER_NAME)
        if (n.isEmpty() || drawer(id) == null || drawers.any { it.id != id && it.name.equals(n, ignoreCase = true) }) return null
        return copy(drawers = drawers.map { if (it.id == id) it.copy(name = n) else it })
    }

    /** Tira uma gaveta. Só as que você criou e só se estiver vazia (nada some junto). */
    fun withoutDrawer(id: Long): VaultIndex? =
        if (id < 100 || drawer(id) == null || count(id) > 0) null else copy(drawers = drawers.filter { it.id != id })

    /** Guarda um arquivo novo no índice. Nome repetido na gaveta ganha " (2)", " (3)"... */
    fun added(drawer: Long, name: String, mime: String, size: Long, time: Long, blob: String, sha256: String, hasThumb: Boolean): Pair<VaultIndex, VaultItem> {
        // 1.68.0: senha só mora na gaveta Senhas, e a gaveta Senhas só guarda senhas
        val secret = mime == PasswordLogic.MIME
        val d = when {
            secret -> SENHAS
            drawer != SENHAS && drawer(drawer) != null -> drawer
            else -> defaultFor(kindOf(mime, name))
        }
        val item = VaultItem(nextId, d, unique(d, cleanName(name, MAX_NAME).ifEmpty { "arquivo" }), mime.take(80), kindOf(mime, name), size, time, blob, sha256, hasThumb)
        return copy(items = items + item, nextId = nextId + 1) to item
    }

    fun moved(id: Long, to: Long): VaultIndex? {
        val it = item(id) ?: return null
        if (drawer(to) == null) return null
        // senha não sai da gaveta Senhas, e arquivo comum não entra nela
        if ((it.mime == PasswordLogic.MIME) != (to == SENHAS)) return null
        if (it.drawer == to) return this
        return copy(items = items.map { x -> if (x.id == id) x.copy(drawer = to, name = unique(to, x.name)) else x })
    }

    fun removed(id: Long): VaultIndex = copy(items = items.filter { it.id != id })

    private fun unique(drawer: Long, name: String): String {
        val taken = items.filter { it.drawer == drawer }.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in taken) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 && name.length - it <= 6 }
        val base = if (dot != null) name.substring(0, dot) else name
        val ext = if (dot != null) name.substring(dot) else ""
        var n = 2
        while ("$base ($n)$ext".lowercase() in taken) n++
        return "$base ($n)$ext"
    }

    fun toJson(): String = JSONObject().apply {
        put("next", nextId)
        put("drawers", JSONArray().apply { drawers.forEach { put(JSONObject().put("i", it.id).put("n", it.name)) } })
        put("items", JSONArray().apply {
            items.forEach { put(JSONObject().put("i", it.id).put("d", it.drawer).put("n", it.name).put("m", it.mime).put("k", it.kind.name).put("s", it.size).put("t", it.time).put("b", it.blob).put("h", it.sha256).put("p", it.hasThumb)) }
        })
    }.toString()

    companion object {
        const val DOCS = 1L
        const val PHOTOS = 2L
        const val VIDEOS = 3L
        const val OTHERS = 4L
        /** 1.68.0: gaveta fixa das senhas (repositório de senhas). Quem já tinha as gavetas ganha ela sozinho. */
        const val SENHAS = 5L
        val DEFAULT = listOf(Drawer(DOCS, "Documentos"), Drawer(PHOTOS, "Fotos"), Drawer(VIDEOS, "Vídeos"), Drawer(OTHERS, "Outros"), Drawer(SENHAS, "Senhas"))
        const val MAX_DRAWERS = 24
        const val MAX_DRAWER_NAME = 30
        const val MAX_NAME = 120
        /** Sem tocar na tela por esse tempo, as gavetas trancam sozinhas (mesmo com o Hélio aberto). */
        const val IDLE_MS = 2 * 60_000L

        /** Hora de trancar por falta de uso? Nunca no meio de um trabalho nem com o seletor de arquivos por cima. */
        fun idle(now: Long, lastTouch: Long, busy: Boolean, picking: Boolean): Boolean = !busy && !picking && now - lastTouch >= IDLE_MS

        /** Texto para comparar na busca: minúsculo, sem acento, só letras e números separados por espaço. */
        fun fold(s: String): String =
            com.coffeelabs.monitor.util.HelioText.plain(s).replace(Regex("[^a-z0-9]+"), " ").trim()

        /** 1.107.0: foto em tela cheia: a resolução inteira, até este tamanho no lado maior (uma foto de 12 MP aparece inteira). */
        const val FULL_PX = 4096

        /** Tamanho para mostrar uma imagem de [w] x [h] sem passar de [max] no lado maior. Nunca aumenta. */
        fun fit(w: Int, h: Int, max: Int): Pair<Int, Int> {
            val big = maxOf(w, h)
            if (big <= max || big <= 0) return w to h
            val f = max.toDouble() / big
            return (w * f).toInt().coerceAtLeast(1) to (h * f).toInt().coerceAtLeast(1)
        }

        /** Maior arquivo que o cofre aceita. */
        const val MAX_FILE = 4L * 1024 * 1024 * 1024

        /** Nome sem caminho, sem quebras de linha e sem caracteres de controle. */
        fun cleanName(name: String, max: Int): String =
            name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("\\s+"), " ").filter { it >= ' ' && it != '\u007f' }.trim().take(max).trim()

        private val docExt = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "odt", "ods", "rtf", "md", "json", "xml")
        private val photoExt = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng")
        private val videoExt = setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v")

        /** Tipo pelo que o sistema informou; se ele não souber, pela extensão do nome. */
        fun kindOf(mime: String, name: String): VaultKind {
            val m = mime.lowercase()
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                m.startsWith("image/") -> VaultKind.PHOTO
                m.startsWith("video/") -> VaultKind.VIDEO
                m == "application/pdf" || m.startsWith("text/") || "document" in m || "sheet" in m || "msword" in m || "excel" in m || "powerpoint" in m || "presentation" in m -> VaultKind.DOC
                ext in photoExt -> VaultKind.PHOTO
                ext in videoExt -> VaultKind.VIDEO
                ext in docExt -> VaultKind.DOC
                else -> VaultKind.OTHER
            }
        }

        fun size(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
            else -> String.format(java.util.Locale("pt", "BR"), "%.1f GB", bytes / (1024.0 * 1024 * 1024))
        }

        /** Nome aleatório do arquivo cifrado: só letras e números, para nunca virar caminho. */
        fun validBlob(name: String) = Regex("^[a-f0-9]{32}$").matches(name)

        fun fromJson(s: String): VaultIndex {
            val o = JSONObject(s)
            val ds = o.optJSONArray("drawers") ?: JSONArray()
            val its = o.optJSONArray("items") ?: JSONArray()
            val drawers = (0 until ds.length()).mapNotNull { i -> ds.optJSONObject(i)?.let { Drawer(it.optLong("i"), it.optString("n")) } }.filter { it.id > 0 && it.name.isNotBlank() }
            val all = (DEFAULT.filter { d -> drawers.none { it.id == d.id } } + drawers).sortedBy { it.id }
            val items = (0 until its.length()).mapNotNull { i ->
                val it = its.optJSONObject(i) ?: return@mapNotNull null
                val blob = it.optString("b")
                if (!validBlob(blob)) return@mapNotNull null
                VaultItem(
                    it.optLong("i"), it.optLong("d").let { d -> if (all.any { x -> x.id == d }) d else OTHERS }, it.optString("n"), it.optString("m"),
                    runCatching { VaultKind.valueOf(it.optString("k")) }.getOrDefault(VaultKind.OTHER), it.optLong("s"), it.optLong("t"), blob, it.optString("h"), it.optBoolean("p"),
                )
            }
            val top = maxOf(o.optLong("next", 100), 100, (items.maxOfOrNull { it.id } ?: 0) + 1, (all.maxOfOrNull { it.id } ?: 0) + 1)
            return VaultIndex(all, items, top)
        }
    }
}
