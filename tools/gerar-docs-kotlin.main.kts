/*
 * Gera o manual do Kotlin que o Hélio consulta offline
 * (app/src/main/assets/helio/kotlin-docs.bin).
 *
 * Fonte: a documentação oficial, em Markdown, dos repositórios
 *   - JetBrains/kotlin-web-site   (docs/topics)  → linguagem, biblioteca padrão, tour, Java
 *   - Kotlin/kotlinx.coroutines   (docs/topics)  → corrotinas
 * Os dois são Apache 2.0 (ver licenses/APACHE-2.0-Kotlin-docs.txt).
 *
 * Como rodar (no computador, não no celular):
 *   git clone --depth 1 https://github.com/JetBrains/kotlin-web-site
 *   git clone --depth 1 https://github.com/Kotlin/kotlinx.coroutines
 *   kotlinc -script tools/gerar-docs-kotlin.main.kts \
 *       kotlin-web-site/docs/topics kotlinx.coroutines/docs/topics \
 *       app/src/main/assets/helio/kotlin-docs.bin "kotlin-web-site@<commit> kotlinx.coroutines@<commit>"
 *
 * Formato do arquivo (texto UTF-8 compactado com gzip):
 *   linha 1: "#ZEUSDOCS 1 <data> <origem>"
 *   depois, um bloco por seção, separados por uma linha com o caractere U+001E:
 *     url <TAB> título da página <TAB> título da seção
 *     texto da seção...
 *     (linha com U+001F)
 *     primeiro exemplo de código da seção, se houver
 */

import java.io.File
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

val RS = "\u001e"
val US = "\u001f"
val SITE = "https://kotlinlang.org/docs/"

/** Páginas da raiz que não ensinam a linguagem (comunidade, ferramentas, notas internas). */
val skipRoot = Regex(
    "^(gsoc-.*|kug-.*|kotlin-night-.*|books|kotlin-brand-assets|contribute|eap|configure-build-for-eap|roadmap|releases|test-page|" +
        "slack-code-of-conduct|security|kotlin-pdf|api-references|components-stability.*|kotlin-evolution-principles|" +
        "kotlin-language-features-and-proposals|edu-tools-.*|learning-materials-overview|koans|kotlin-hands-on|advent-of-code|" +
        "competitive-programming|kotlin-daemon|kotlin-osgi|kotlin-ide|kotlin-lsp|kotlin-and-ci|build-tools-api|compose-compiler-.*|" +
        "code-style-migration-guide|metadata-jvm|data-analysis-overview|kotlin-notebook-overview|web-overview|run-code-snippets|" +
        "unused-return-value-checker|getting-started|kotlin-tips)$",
)

/** Da pasta jvm/, só o que fala de Java ↔ Kotlin. */
val keepJvm = Regex("^(java-interop|java-to-kotlin-.*|comparison-to-java|jvm-records|mixing-java-kotlin-intellij)$")

/** Das corrotinas, fica de fora o que é só de depuração na IDE. */
val skipCoroutines = Regex("^(debug-.*|debugging|compatibility|coroutines-debugging)$")

/** Seções que são só exercício ou "próximo passo". */
val skipHeading = Regex("^(exercise.*|practice.*|next step|what's next\\??|what is next\\??)$", RegexOption.IGNORE_CASE)

data class Section(val url: String, val page: String, val heading: String, val text: String, val code: String)

fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("&nbsp;", " ").replace("&quot;", "\"")

/** Tira as marcas de uma linha de texto, sem mexer no que está entre crases (código). */
fun cleanLine(raw: String): String {
    var s = raw
    s = s.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)(\\{[^}]*})?"), "")                 // imagens
    s = s.replace(Regex("\\[(`[^`]+`|[^\\]]+)]\\([^)]*\\)"), "$1")                  // links → só o texto
    s = s.replace(Regex("^\\s*>\\s?"), "")                                           // citações (dica, nota)
    val parts = s.split('`')
    s = parts.mapIndexed { i, p ->
        if (i % 2 == 1) p
        else p.replace(Regex("</?[a-zA-Z][a-zA-Z0-9-]*(\\s[^<>]*)?/?>"), "").replace(Regex("\\{[a-z-]+=\"[^\"]*\"[^}]*}"), "")
    }.joinToString("`")
    return unescape(s).trimEnd()
}

fun anchorOf(heading: String): String =
    heading.lowercase().replace("`", "").replace(Regex("[^a-z0-9 -]"), "").trim().replace(Regex("\\s+"), "-")

fun tidyCode(lines: List<String>): String {
    var ls = lines
    val a = ls.indexOfFirst { "sampleStart" in it }
    val b = ls.indexOfLast { "sampleEnd" in it }
    if (a >= 0 && b > a) ls = ls.subList(a + 1, b)
    ls = ls.filterNot { "sampleStart" in it || "sampleEnd" in it }.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
    val indent = ls.filter { it.isNotBlank() }.minOfOrNull { l -> l.indexOfFirst { !it.isWhitespace() } } ?: 0
    ls = ls.map { if (it.length >= indent) it.substring(indent) else it.trim() }.map { it.replace("\t", "    ").trimEnd() }
    if (ls.size > 30) ls = ls.take(30) + "// …"
    return ls.joinToString("\n")
}

fun parseFile(f: File): List<Section> {
    val name = f.nameWithoutExtension
    val src = f.readText().replace("\r\n", "\n").replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
    val page = Regex("\\[//]: # \\(title: (.+)\\)").find(src)?.groupValues?.get(1)?.trim() ?: name
    val out = ArrayList<Section>()

    var heading = page
    var anchor = ""
    val text = ArrayList<String>()
    var code = ""
    var anyCode = ""

    fun flush() {
        val body = text.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        val ex = code.ifBlank { anyCode }
        if (!skipHeading.matches(heading) && (body.length >= 40 || ex.isNotBlank())) {
            out += Section(SITE + name + ".html" + (if (anchor.isBlank()) "" else "#$anchor"), page, heading, body, ex)
        }
        text.clear(); code = ""; anyCode = ""
    }

    var inCode = false
    var fence = ""
    var lang = ""
    val buf = ArrayList<String>()
    for (line in src.split('\n')) {
        val t = line.trim()
        if (inCode) {
            if (t.startsWith(fence) && t.trim('`', '~').isBlank()) {
                inCode = false
                val c = tidyCode(buf)
                if (c.isNotBlank()) {
                    if (code.isBlank() && (lang == "kotlin" || lang == "kt")) code = c
                    if (anyCode.isBlank() && lang in setOf("", "kotlin", "kt", "java")) anyCode = c
                }
                buf.clear()
            } else buf += line
            continue
        }
        if (t.startsWith("```") || t.startsWith("~~~")) {
            inCode = true
            fence = t.take(3)
            lang = t.drop(3).trim().lowercase().substringBefore(' ').substringBefore('{')
            continue
        }
        val h = Regex("^(#{2,3})\\s+(.+)$").find(line)
        if (h != null) {
            flush()
            var title = h.groupValues[2].trim()
            val id = Regex("\\{[^}]*\\bid=\"?([A-Za-z0-9_-]+)\"?[^}]*}").find(title)?.groupValues?.get(1)
            title = cleanLine(title.replace(Regex("\\{[^}]*}"), "")).replace("`", "").trim()
            heading = title
            anchor = id ?: anchorOf(title)
            continue
        }
        if (t.startsWith("[//]: #")) continue
        if (Regex("^\\{.*}$").matches(t)) continue
        if (Regex("^\\|[-:| ]+\\|$").matches(t)) continue                                // linha de traços de tabela
        val c = cleanLine(line.replace(Regex("^#{4,}\\s+"), ""))
        if (c.isBlank() && t.isNotBlank()) continue                                      // era só marcação
        text += c
    }
    flush()
    return out
}

// ---------- principal ----------

if (args.size < 3) {
    System.err.println("uso: gerar-docs-kotlin.main.kts <kotlin-web-site/docs/topics> <kotlinx.coroutines/docs/topics> <saida.bin> [origem]")
    kotlin.system.exitProcess(2)
}
val web = File(args[0])
val cor = File(args[1])
val outFile = File(args[2])
val origin = args.getOrElse(3) { "" }

fun md(dir: File) = (dir.listFiles() ?: emptyArray()).filter { it.isFile && it.extension == "md" }.sortedBy { it.name }

val files =
    md(File(web, "tour")) +
        md(web).filterNot { skipRoot.matches(it.nameWithoutExtension) } +
        md(File(web, "collections")) +
        md(File(web, "jvm")).filter { keepJvm.matches(it.nameWithoutExtension) } +
        md(cor).filterNot { skipCoroutines.matches(it.nameWithoutExtension) }

val sections = files.flatMap { parseFile(it) }
val sb = StringBuilder()
sb.append("#ZEUSDOCS 1 ").append(LocalDate.now()).append(' ').append(origin).append('\n')
for (s in sections) {
    sb.append(RS).append('\n')
    sb.append(s.url).append('\t').append(s.page.replace('\t', ' ')).append('\t').append(s.heading.replace('\t', ' ')).append('\n')
    sb.append(s.text).append('\n')
    if (s.code.isNotBlank()) sb.append(US).append('\n').append(s.code).append('\n')
}
outFile.parentFile?.mkdirs()
GZIPOutputStream(outFile.outputStream()).use { it.write(sb.toString().toByteArray(Charsets.UTF_8)) }
println("páginas: ${files.size}  seções: ${sections.size}  texto: ${sb.length / 1024} KB  arquivo: ${outFile.length() / 1024} KB")
