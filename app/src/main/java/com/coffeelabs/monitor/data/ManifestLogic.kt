package com.coffeelabs.monitor.data

/**
 * Lê o AndroidManifest.xml de um APK (formato binário do Android) e devolve os componentes com os filtros
 * de pedido de cada um (ações, categorias, links). O Android não mostra os filtros de outro app; o manifesto mostra.
 * Lógica pura (sem Android), para dar para testar. Só leitura.
 */
object ManifestLogic {

    data class Data(val scheme: String? = null, val host: String? = null, val path: String? = null, val mime: String? = null)

    data class Filter(val actions: List<String>, val categories: List<String>, val data: List<Data>)

    /** [tag] = activity, activity-alias, service, receiver ou provider. [name] = nome inteiro da classe. */
    data class Component(
        val tag: String,
        val name: String,
        val exported: Boolean? = null,
        val permission: String? = null,
        val readPermission: String? = null,
        val writePermission: String? = null,
        val authorities: String? = null,
        val filters: List<Filter> = emptyList(),
    )

    // ids de atributo do Android (valem mesmo quando o manifesto vem com os nomes embaralhados)
    private const val A_NAME = 0x01010003
    private const val A_PERMISSION = 0x01010006
    private const val A_READ_PERMISSION = 0x01010007
    private const val A_WRITE_PERMISSION = 0x01010008
    private const val A_EXPORTED = 0x01010010
    private const val A_AUTHORITIES = 0x01010018
    private const val A_SCHEME = 0x01010027
    private const val A_HOST = 0x01010028
    private const val A_PATH = 0x0101002a
    private const val A_PATH_PREFIX = 0x0101002b
    private const val A_PATH_PATTERN = 0x0101002c
    private const val A_MIME = 0x01010026

    private val COMPONENTS = setOf("activity", "activity-alias", "service", "receiver", "provider")

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, o: Int) = u16(b, o) or (u16(b, o + 2) shl 16)

    private fun pool(b: ByteArray, at: Int): List<String> {
        val count = u32(b, at + 8)
        val flags = u32(b, at + 16)
        val strStart = at + u32(b, at + 20)
        val utf8 = (flags and 0x100) != 0
        return (0 until count).map { i ->
            runCatching {
                var p = strStart + u32(b, at + u16(b, at + 2) + i * 4)
                if (utf8) {
                    // tamanho em UTF-16 (1 ou 2 bytes), depois em bytes (1 ou 2 bytes)
                    p += if ((b[p].toInt() and 0x80) != 0) 2 else 1
                    var len = b[p].toInt() and 0xFF
                    if ((len and 0x80) != 0) { len = ((len and 0x7F) shl 8) or (b[p + 1].toInt() and 0xFF); p += 2 } else p += 1
                    String(b, p, len, Charsets.UTF_8)
                } else {
                    var len = u16(b, p)
                    if ((len and 0x8000) != 0) { len = ((len and 0x7FFF) shl 16) or u16(b, p + 2); p += 4 } else p += 2
                    String(b, p, len * 2, Charsets.UTF_16LE)
                }
            }.getOrDefault("")
        }
    }

    /** Componentes do manifesto. Arquivo que não é manifesto binário: lista vazia. */
    fun parse(b: ByteArray): List<Component> {
        if (b.size < 8 || u16(b, 0) != 0x0003) return emptyList()
        var strings: List<String> = emptyList()
        var resIds = IntArray(0)
        val out = ArrayList<Component>()
        var cur: Component? = null
        var filter: Filter? = null
        var pkg = ""
        var p = u16(b, 2)
        while (p + 8 <= b.size) {
            val type = u16(b, p)
            val size = u32(b, p + 4)
            if (size < 8 || p + size > b.size) break
            when (type) {
                0x0001 -> strings = pool(b, p)
                0x0180 -> resIds = IntArray((size - 8) / 4) { u32(b, p + 8 + it * 4) }
                0x0102 -> { // início de elemento
                    val tag = strings.getOrElse(u32(b, p + 20)) { "" }
                    val attrStart = u16(b, p + 24)
                    val attrSize = u16(b, p + 26).coerceAtLeast(20)
                    val count = u16(b, p + 28)
                    val attrs = HashMap<Int, String>()
                    val named = HashMap<String, String>()
                    for (i in 0 until count) {
                        val a = p + 16 + attrStart + i * attrSize
                        if (a + 20 > b.size) break
                        val nameIdx = u32(b, a + 4)
                        val raw = u32(b, a + 8)
                        val dataType = b[a + 15].toInt() and 0xFF
                        val data = u32(b, a + 16)
                        val value = when {
                            raw != -1 -> strings.getOrElse(raw) { "" }
                            dataType == 0x03 -> strings.getOrElse(data) { "" }
                            dataType == 0x12 -> if (data != 0) "true" else "false"
                            dataType == 0x01 -> "@" + Integer.toHexString(data) // recurso: valor fica no resources.arsc
                            else -> data.toString()
                        }
                        val id = resIds.getOrElse(nameIdx) { 0 }
                        if (id != 0) attrs[id] = value
                        strings.getOrNull(nameIdx)?.takeIf { it.isNotEmpty() }?.let { named[it] = value }
                    }
                    fun attr(id: Int, n: String) = attrs[id] ?: named[n]
                    when {
                        tag == "manifest" -> pkg = named["package"].orEmpty()
                        tag in COMPONENTS -> cur = Component(
                            tag, full(pkg, attr(A_NAME, "name").orEmpty()),
                            exported = attr(A_EXPORTED, "exported")?.let { it == "true" },
                            permission = attr(A_PERMISSION, "permission"),
                            readPermission = attr(A_READ_PERMISSION, "readPermission"),
                            writePermission = attr(A_WRITE_PERMISSION, "writePermission"),
                            authorities = attr(A_AUTHORITIES, "authorities"),
                        )
                        tag == "intent-filter" && cur != null -> filter = Filter(emptyList(), emptyList(), emptyList())
                        tag == "action" && filter != null -> attr(A_NAME, "name")?.let { filter = filter!!.copy(actions = filter!!.actions + it) }
                        tag == "category" && filter != null -> attr(A_NAME, "name")?.let { filter = filter!!.copy(categories = filter!!.categories + it) }
                        tag == "data" && filter != null -> filter = filter!!.copy(
                            data = filter!!.data + Data(
                                attr(A_SCHEME, "scheme"), attr(A_HOST, "host"),
                                attr(A_PATH, "path") ?: attr(A_PATH_PREFIX, "pathPrefix")?.let { "$it*" } ?: attr(A_PATH_PATTERN, "pathPattern"),
                                attr(A_MIME, "mimeType"),
                            ),
                        )
                    }
                }
                0x0103 -> { // fim de elemento
                    val tag = strings.getOrElse(u32(b, p + 20)) { "" }
                    when {
                        tag == "intent-filter" -> { val f = filter; if (f != null && cur != null) cur = cur!!.copy(filters = cur!!.filters + f); filter = null }
                        tag in COMPONENTS -> { cur?.let(out::add); cur = null }
                    }
                }
            }
            p += size
        }
        return out
    }

    /** ".MainActivity" → "com.app.MainActivity". */
    fun full(pkg: String, name: String): String = when {
        name.startsWith(".") -> pkg + name
        '.' !in name && pkg.isNotEmpty() && name.isNotEmpty() -> "$pkg.$name"
        else -> name
    }
}
