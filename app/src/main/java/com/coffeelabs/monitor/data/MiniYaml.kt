package com.coffeelabs.monitor.data

/**
 * Leitor de YAML pequeno (1.37.0), só o que um arquivo OpenAPI usa: mapas e listas por recuo, textos (com e sem
 * aspas), blocos `|` e `>`, listas e mapas `[ ]` `{ }` numa linha e comentários. Sem âncoras, tags nem vários
 * documentos. Devolve Map<String, Any?>, List<Any?>, String ou null (números e sim/não ficam como texto).
 * Lógica pura (sem Android).
 */
object MiniYaml {

    class YamlError(msg: String) : Exception(msg)

    private class Line(var indent: Int, var text: String, val raw: Int)

    private const val MAX_DEPTH = 64

    fun parse(src: String): Any? {
        val raw = src.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val lines = ArrayList<Line>()
        raw.forEachIndexed { i, r ->
            if (r.contains('\t') && r.trimStart().startsWith('\t')) throw YamlError("tabulação no recuo (linha ${i + 1})")
            val t = stripComment(r)
            if (t.isBlank()) return@forEachIndexed
            val trimmed = t.trim()
            if (trimmed == "---" || trimmed == "...") return@forEachIndexed
            if (trimmed.startsWith("%") || trimmed.startsWith("&") || trimmed.startsWith("*") || trimmed.startsWith("!")) throw YamlError("recurso de YAML não aceito (linha ${i + 1})")
            lines += Line(t.length - t.trimStart().length, t.trimEnd().trimStart(), i)
        }
        if (lines.isEmpty()) return null
        return P(lines, raw).block(0, lines[0].indent, 0).first
    }

    /** Tira o comentário (# depois de espaço, fora de aspas). */
    fun stripComment(s: String): String {
        var q: Char? = null
        for (i in s.indices) {
            val c = s[i]
            if (q != null) { if (c == q && (q == '\'' || s.getOrNull(i - 1) != '\\')) q = null; continue }
            if ((c == '"' || c == '\'') && (i == 0 || s[i - 1].isWhitespace() || s[i - 1] in ":[{,-")) { q = c; continue }
            if (c == '#' && (i == 0 || s[i - 1].isWhitespace())) return s.substring(0, i)
        }
        return s
    }

    private class P(val lines: List<Line>, val raw: List<String>) {

        fun block(i: Int, indent: Int, depth: Int): Pair<Any?, Int> {
            if (depth > MAX_DEPTH) throw YamlError("arquivo fundo demais")
            if (i >= lines.size) return null to i
            return if (isItem(lines[i].text)) list(i, indent, depth) else map(i, indent, depth)
        }

        private fun isItem(t: String) = t == "-" || t.startsWith("- ")

        private fun list(start: Int, indent: Int, depth: Int): Pair<List<Any?>, Int> {
            val out = ArrayList<Any?>()
            var i = start
            while (i < lines.size && lines[i].indent == indent && isItem(lines[i].text)) {
                val content = lines[i].text.removePrefix("-").trimStart()
                val offset = lines[i].text.length - content.length
                when {
                    content.isEmpty() -> {
                        val next = i + 1
                        if (next < lines.size && lines[next].indent > indent) { val (v, j) = block(next, lines[next].indent, depth + 1); out += v; i = j }
                        else { out += null; i = next }
                    }
                    keyOf(content) != null || isItem(content) -> {
                        // "- nome: x" é um mapa (ou "- - x" uma lista) que começa nesta linha
                        lines[i].indent = indent + offset; lines[i].text = content
                        val (v, j) = block(i, indent + offset, depth + 1); out += v; i = j
                    }
                    else -> { val (v, j) = scalar(content, i, indent); out += v; i = j }
                }
            }
            return out to i
        }

        private fun map(start: Int, indent: Int, depth: Int): Pair<Map<String, Any?>, Int> {
            val out = LinkedHashMap<String, Any?>()
            var i = start
            while (i < lines.size && lines[i].indent == indent && !isItem(lines[i].text)) {
                val (key, rest) = keyOf(lines[i].text) ?: throw YamlError("linha ${lines[i].raw + 1} não é \"chave: valor\"")
                val next = i + 1
                when {
                    rest.isEmpty() -> when {
                        next < lines.size && lines[next].indent > indent -> { val (v, j) = block(next, lines[next].indent, depth + 1); out[key] = v; i = j }
                        // a lista de um mapa pode vir no mesmo recuo da chave
                        next < lines.size && lines[next].indent == indent && isItem(lines[next].text) -> { val (v, j) = list(next, indent, depth + 1); out[key] = v; i = j }
                        else -> { out[key] = null; i = next }
                    }
                    else -> { val (v, j) = scalar(rest, i, indent); out[key] = v; i = j }
                }
            }
            return out to i
        }

        /** Valor numa linha: bloco | >, lista/mapa em linha, aspas ou texto (que pode seguir nas linhas mais fundas). */
        private fun scalar(text: String, at: Int, indent: Int): Pair<Any?, Int> {
            val t = text.trim()
            if (t.startsWith("|") || t.startsWith(">")) return blockScalar(t, at, indent)
            if (t.startsWith("[") || t.startsWith("{")) {
                // lista ou mapa em linha que continua nas próximas linhas
                var acc = t; var i = at + 1
                while (!balanced(acc) && i < lines.size && lines[i].indent > indent) { acc += " " + lines[i].text; i++ }
                return Flow(acc).value() to i
            }
            if (t.startsWith("\"") || t.startsWith("'")) return unquote(t) to at + 1
            var acc = t; var i = at + 1
            while (i < lines.size && lines[i].indent > indent && keyOf(lines[i].text) == null && !isItem(lines[i].text)) { acc += " " + lines[i].text; i++ }
            return plain(acc) to i
        }

        private fun blockScalar(head: String, at: Int, indent: Int): Pair<String, Int> {
            val folded = head.startsWith(">")
            val keep = head.contains('+'); val strip = head.contains('-')
            val rawStart = lines[at].raw + 1
            var i = at + 1
            while (i < lines.size && lines[i].indent > indent) i++
            val rawEnd = if (i < lines.size) lines[i].raw else raw.size
            val body = raw.subList(rawStart, rawEnd)
            val ind = body.filter { it.isNotBlank() }.minOfOrNull { it.length - it.trimStart().length } ?: 0
            val parts = body.map { if (it.isBlank()) "" else it.drop(ind).trimEnd() }.dropLastWhile { it.isEmpty() && !keep }
            val text = if (folded) parts.joinToString("\n").replace(Regex("(?<!\n)\n(?!\n)"), " ") else parts.joinToString("\n")
            return (if (strip) text else "$text\n").let { if (strip) it.trimEnd('\n') else it } to i
        }
    }

    private fun balanced(s: String): Boolean {
        var d = 0; var q: Char? = null
        for (c in s) {
            if (q != null) { if (c == q) q = null; continue }
            when (c) { '"', '\'' -> q = c; '[', '{' -> d++; ']', '}' -> d-- }
        }
        return d <= 0
    }

    /** "chave: valor" → (chave, valor). Respeita aspas e colchetes; o ":" precisa de espaço depois (ou fim). */
    fun keyOf(t: String): Pair<String, String>? {
        var q: Char? = null; var d = 0
        for (i in t.indices) {
            val c = t[i]
            if (q != null) { if (c == q && (q == '\'' || t.getOrNull(i - 1) != '\\')) q = null; continue }
            when {
                (c == '"' || c == '\'') && i == 0 -> q = c
                c == '[' || c == '{' -> if (i == 0) return null else d++
                c == ']' || c == '}' -> d--
                c == ':' && d == 0 && (i == t.length - 1 || t[i + 1] == ' ') -> {
                    val k = t.substring(0, i).trim()
                    if (k.isEmpty()) return null
                    return (if (k.startsWith("\"") || k.startsWith("'")) unquote(k) else k) to t.substring(i + 1).trim()
                }
            }
        }
        return null
    }

    fun unquote(t: String): String {
        val s = t.trim()
        if (s.length >= 2 && s.first() == '\'' && s.last() == '\'') return s.substring(1, s.length - 1).replace("''", "'")
        if (s.length >= 2 && s.first() == '"' && s.last() == '"') {
            val b = StringBuilder(); var i = 1
            while (i < s.length - 1) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length - 1) {
                    when (val n = s[i + 1]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); '"' -> b.append('"'); '\\' -> b.append('\\'); '/' -> b.append('/')
                        'u' -> { s.substring(i + 2, minOf(i + 6, s.length)).toIntOrNull(16)?.let { b.append(it.toChar()) }; i += 4 }
                        else -> b.append(n)
                    }
                    i += 2
                } else { b.append(c); i++ }
            }
            return b.toString()
        }
        return s
    }

    private fun plain(t: String): String? = t.trim().let { if (it == "~" || it == "null" || it == "Null" || it == "NULL") null else it }

    /** Lista ou mapa numa linha: [a, "b", {c: d}] */
    private class Flow(val s: String) {
        var i = 0
        fun value(): Any? {
            ws()
            if (i >= s.length) return null
            return when (s[i]) {
                '[' -> { i++; val out = ArrayList<Any?>(); ws(); if (peek(']')) { i++; return out }; while (true) { out += value(); ws(); if (peek(',')) { i++; continue }; expect(']'); return out } }
                '{' -> {
                    i++; val out = LinkedHashMap<String, Any?>(); ws(); if (peek('}')) { i++; return out }
                    while (true) {
                        val k = atom(key = true)?.toString() ?: ""
                        ws(); if (peek(':')) { i++; out[k] = value() } else out[k] = null
                        ws(); if (peek(',')) { i++; ws(); continue }; expect('}'); return out
                    }
                    @Suppress("UNREACHABLE_CODE") out
                }
                else -> atom(key = false)
            }
        }
        private fun atom(key: Boolean): Any? {
            ws()
            if (i < s.length && (s[i] == '"' || s[i] == '\'')) {
                val q = s[i]; val st = i; i++
                while (i < s.length && !(s[i] == q && (q == '\'' || s[i - 1] != '\\'))) i++
                i++
                return unquote(s.substring(st, minOf(i, s.length)))
            }
            val st = i
            while (i < s.length && s[i] !in (if (key) ",:}]" else ",}]")) i++
            return plain(s.substring(st, i))
        }
        private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun peek(c: Char) = i < s.length && s[i] == c
        private fun expect(c: Char) { if (!peek(c)) throw YamlError("\"$c\" faltando em ${s.take(40)}"); i++ }
    }
}
