package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.DocSection
import com.coffeelabs.monitor.brain.KotlinDocs

/**
 * Programação: o Hélio consulta o manual oficial do Kotlin que fica guardado no celular
 * (assets/helio/kotlin-docs.bin). Não usa internet e não passa pelo portão: é leitura local.
 *
 * Você pergunta em português ("como criar uma lista em kotlin?"); o Hélio troca as palavras
 * pelo termo do manual (lista → list) e mostra a seção que melhor responde, com o exemplo.
 * O texto do manual é o original, em inglês.
 */
object CodeSkill {
    const val TOPIC = "Manual do Kotlin"

    /** Português (sem acento) → termo do manual. As frases mais longas valem primeiro. */
    private val glossary: List<Pair<String, String>> = listOf(
        // começo
        "ola mundo" to "hello world", "hello world" to "hello world", "primeiro programa" to "hello world",
        "comentario" to "comments", "comentarios" to "comments",
        "imprimir" to "print", "println" to "print", "print" to "print", "mostrar na tela" to "print",
        "ler entrada" to "standard input", "entrada do teclado" to "standard input", "readln" to "standard input",
        // variáveis e tipos
        "val e var" to "variables", "var e val" to "variables", "val ou var" to "variables", "var ou val" to "variables",
        "variavel" to "variables", "variaveis" to "variables", "constante" to "variables", "constantes" to "variables",
        "tipos basicos" to "basic types", "tipos de dados" to "basic types", "tipo de dado" to "basic types", "tipos" to "basic types",
        "inferencia" to "type inference",
        "numero" to "numbers", "numeros" to "numbers", "inteiro" to "numbers", "inteiros" to "numbers", "decimal" to "numbers",
        "booleano" to "booleans", "booleanos" to "booleans", "boolean" to "booleans",
        "caractere" to "characters", "caracteres" to "characters",
        "template de string" to "string templates", "interpolacao" to "string templates", "template" to "string templates",
        "texto" to "strings", "textos" to "strings", "string" to "strings", "strings" to "strings", "frase" to "strings",
        "converter" to "type conversion", "conversao" to "type conversion", "cast" to "type casts", "smart cast" to "smart casts",
        // coleções
        "lista mutavel" to "mutablelist", "lista" to "list", "listas" to "list", "list" to "list",
        "conjunto" to "set", "conjuntos" to "set",
        "mapa" to "map", "mapas" to "map", "maps" to "map", "dicionario" to "map", "chave e valor" to "map",
        "colecao" to "collections", "colecoes" to "collections", "collections" to "collections",
        "array" to "arrays", "arrays" to "arrays", "vetor" to "arrays", "vetores" to "arrays",
        "filtrar" to "filter", "filtro" to "filter", "filter" to "filter",
        "ordenar" to "order", "ordenacao" to "order", "ordem" to "order", "sort" to "sort",
        "agrupar" to "grouping", "sequencia" to "sequences", "sequencias" to "sequences",
        "intervalo" to "ranges", "intervalos" to "ranges", "range" to "ranges",
        // controle
        "if else" to "if", "condicao" to "if", "condicoes" to "if", "condicional" to "if", "if" to "if",
        "when" to "when", "switch" to "when",
        "loop for" to "for loops", "laco for" to "for loops", "for" to "for loops",
        "while" to "while loops", "do while" to "while loops",
        "loop" to "loops", "loops" to "loops", "laco" to "loops", "lacos" to "loops", "repeticao" to "loops", "repetir" to "loops",
        "break" to "break and continue", "continue" to "break and continue",
        // funções
        "funcao de extensao" to "extension functions", "funcoes de extensao" to "extension functions", "extension function" to "extension functions",
        "extensao" to "extensions", "extensoes" to "extensions",
        "funcao lambda" to "lambda expressions", "lambda" to "lambda expressions", "lambdas" to "lambda expressions",
        "funcao" to "functions", "funcoes" to "functions", "metodo" to "functions", "metodos" to "functions", "fun" to "functions",
        "parametro" to "parameters", "parametros" to "parameters", "argumento" to "arguments", "argumentos" to "arguments",
        "valor padrao" to "default values", "retorno" to "return", "retornar" to "return", "return" to "return",
        "scope function" to "scope functions", "scope functions" to "scope functions", "funcoes de escopo" to "scope functions", "funcao de escopo" to "scope functions",
        "let" to "let", "apply" to "apply", "also" to "also",
        "inline" to "inline functions", "ordem superior" to "higher-order functions", "high order" to "higher-order functions",
        // classes
        "classe de dados" to "data classes", "data class" to "data classes", "data classes" to "data classes",
        "classe selada" to "sealed classes", "sealed class" to "sealed classes", "sealed" to "sealed classes",
        "classe abstrata" to "abstract classes", "abstrata" to "abstract classes", "abstract" to "abstract classes",
        "classe aninhada" to "nested classes", "enum class" to "enum classes", "enum" to "enum classes", "enumeracao" to "enum classes",
        "companion object" to "companion objects", "companion" to "companion objects", "singleton" to "object declarations",
        "classe" to "classes", "classes" to "classes", "class" to "classes",
        "objeto" to "object declarations", "objetos" to "object declarations", "object" to "object declarations",
        "construtor" to "constructors", "construtores" to "constructors", "constructor" to "constructors",
        "heranca" to "inheritance", "herdar" to "inheritance", "herda" to "inheritance", "sobrescrever" to "overriding", "override" to "overriding",
        "interface" to "interfaces", "interfaces" to "interfaces",
        "propriedade" to "properties", "propriedades" to "properties", "getter" to "getters and setters", "setter" to "getters and setters",
        "lateinit" to "late-initialized", "lazy" to "lazy properties",
        "visibilidade" to "visibility modifiers", "private" to "visibility modifiers", "privado" to "visibility modifiers", "publico" to "visibility modifiers",
        "generico" to "generics", "genericos" to "generics", "generics" to "generics",
        "delegacao" to "delegation", "delegate" to "delegation", "by lazy" to "lazy properties",
        "desestruturacao" to "destructuring declarations", "destructuring" to "destructuring declarations",
        "typealias" to "type aliases", "anotacao" to "annotations", "anotacoes" to "annotations", "reflexao" to "reflection",
        "this" to "this expressions", "pacote" to "packages", "pacotes" to "packages", "import" to "imports", "importar" to "imports",
        "igualdade" to "equality", "comparar" to "equality", "operador" to "operators", "operadores" to "operators",
        "sobrecarga de operador" to "operator overloading",
        // nulo e erros
        "null safety" to "null safety", "seguranca de nulo" to "null safety", "nulidade" to "null safety",
        "nulo" to "null safety", "nulos" to "null safety", "null" to "null safety", "nullable" to "nullable types",
        "elvis" to "elvis operator", "safe call" to "safe calls", "chamada segura" to "safe calls",
        "excecao" to "exceptions", "excecoes" to "exceptions", "exception" to "exceptions", "erro" to "exceptions", "erros" to "exceptions",
        "try catch" to "try-catch", "try" to "try-catch", "catch" to "try-catch", "tratar erro" to "try-catch", "tratar erros" to "try-catch",
        "tratamento de erro" to "try-catch", "tratamento de erros" to "try-catch",
        // corrotinas
        "funcao suspensa" to "suspending functions", "suspend" to "suspending functions", "suspensa" to "suspending functions",
        "corrotina" to "coroutines", "corrotinas" to "coroutines", "coroutine" to "coroutines", "coroutines" to "coroutines", "corotina" to "coroutines", "corotinas" to "coroutines",
        "assincrono" to "asynchronous", "assincrona" to "asynchronous", "async" to "async",
        "flow" to "flows", "fluxo" to "flows", "canal" to "channels", "canais" to "channels", "channel" to "channels",
        "dispatcher" to "dispatchers", "dispatchers" to "dispatchers", "cancelar corrotina" to "cancellation", "cancelamento" to "cancellation",
        "launch" to "launch", "runblocking" to "runblocking", "escopo" to "coroutine scope",
        // Java e o resto
        "java" to "java", "comparacao" to "comparison", "interoperabilidade" to "interop", "chamar java" to "calling java",
        "android" to "android", "convencoes" to "coding conventions", "estilo de codigo" to "coding conventions", "idiomas" to "idioms", "idioms" to "idioms",
        "palavras reservadas" to "keywords", "palavra reservada" to "keywords", "keywords" to "keywords",
    ).sortedByDescending { it.first.length }

    /** Palavras que só fazem a pergunta (não são o assunto). */
    private val stop = setOf(
        "como", "faco", "fazer", "faz", "fazemos", "criar", "crio", "cria", "criamos", "usar", "uso", "usa", "usamos", "declarar", "declaro", "declara",
        "definir", "defino", "escrever", "escrevo", "o", "a", "os", "as", "um", "uma", "uns", "umas", "de", "do", "da", "dos", "das", "em", "no", "na",
        "nos", "nas", "e", "ou", "que", "qual", "quais", "para", "pra", "por", "com", "sem", "eu", "me", "meu", "minha", "se", "kotlin", "manual",
        "helio", "sobre", "explica", "explique", "explicar", "mostra", "mostre", "mostrar", "exemplo", "exemplos", "funciona", "funcionam", "serve",
        "servem", "significa", "sao", "ser", "isso", "esse", "essa", "tem", "ter", "existe", "posso", "pode", "quero", "queria", "preciso", "saber",
        "entender", "aprender", "ensina", "ensine", "ensinar", "diferenca", "entre", "linguagem", "programacao", "programar", "codigo", "coisa",
        "jeito", "forma", "dentro", "voce", "favor", "ai", "la", "ja", "mais", "muito", "bem", "quando", "onde", "porque", "oi", "ola", "doc",
        "documentacao", "consultar", "consulta", "consulte", "ver", "veja", "ao", "aos", "the", "is", "of", "to", "what", "how",
    )

    private val direct = listOf(
        "corrotina", "corotina", "coroutine", "data class", "sealed class", "companion object", "null safety", "mutablelist", "listof(",
        "println", "programacao", "linguagem de programacao", "aprender a programar", "aprender programacao", "skill de programacao", "aula de programacao",
    )

    private fun norm(s: String) = com.coffeelabs.monitor.util.HelioText.plain(s).replace(Regex("[!?.,;:\"“”]+"), " ").replace(Regex("\\s+"), " ").trim()

    private fun hasWord(q: String, w: String) = Regex("(?<![a-z0-9])" + Regex.escape(w) + "(?![a-z0-9])").containsMatchIn(q)

    /** A pergunta é de programação? (precisa falar "Kotlin", "Java" ou um termo que só existe em código) */
    fun matches(q: String): Boolean =
        hasWord(q, "kotlin") || hasWord(q, "java") || q.startsWith("manual kotlin #") || direct.any { it in q }

    /**
     * Termos do manual que a pergunta pede. [strict] = só o que está no glossário
     * (para continuar o assunto sem roubar perguntas do celular).
     */
    fun terms(raw: String, strict: Boolean = false): List<String> {
        var q = " " + norm(raw) + " "
        val out = ArrayList<String>()
        for ((pt, en) in glossary) {
            val rx = Regex("(?<![a-z0-9])" + Regex.escape(pt) + "(?![a-z0-9])")
            if (rx.containsMatchIn(q)) {
                // "for" e "if" são palavras do Kotlin, mas "do", "a", "e" continuam sendo português
                out += en
                q = rx.replace(q, " ")
            }
        }
        if (!strict) q.split(' ').filter { it.length >= 3 && it !in stop && it.all { c -> c.isLetterOrDigit() } }.forEach { out += it }
        return out.distinct()
    }

    /** Continuação do assunto ("e uma lista?", "como faço um loop?") depois de uma resposta do manual. */
    fun follows(raw: String): Boolean = terms(raw, strict = true).isNotEmpty()

    private fun intro(all: List<DocSection>): Reply {
        val pages = all.map { it.url.substringBefore('#') }.distinct().size
        return Reply(
            "Tenho o manual oficial do Kotlin guardado aqui no celular ($pages páginas) e consulto sem internet. " +
                "Pergunte do seu jeito, com a palavra Kotlin. O texto do manual está em inglês.",
            null,
            listOf(
                ChatAction("Como criar uma lista?", ChatAction.Kind.ASK, query = "como criar uma lista em kotlin"),
                ChatAction("O que é null safety?", ChatAction.Kind.ASK, query = "o que é null safety no kotlin"),
                ChatAction("Corrotinas", ChatAction.Kind.ASK, query = "corrotinas no kotlin"),
            ),
        )
    }

    private fun show(s: DocSection, others: List<DocSection>): Reply {
        val body = buildString {
            append("📘 ").append(s.label).append("\n(manual oficial do Kotlin, em inglês)\n\n")
            append(KotlinDocs.excerpt(s.text).ifBlank { "Veja o exemplo:" })
            if (s.code.isNotBlank()) append("\n\nExemplo:\n").append(s.code.lines().take(22).joinToString("\n"))
        }
        val link = ChatAction("Abrir no manual", ChatAction.Kind.LINK, url = s.url)
        val related = others.take(2).map { o -> ChatAction(o.label.take(38), ChatAction.Kind.ASK, query = "manual kotlin #${o.id}") }
        return Reply(body, null, listOf(link) + related, subject = "Kotlin", more = listOf(link))
    }

    /**
     * [q] = pergunta já limpa (abreviações e erros corrigidos); [raw] = como você escreveu
     * (os termos saem daqui, para a correção de digitação não trocar "coleção" por outra palavra).
     */
    fun answer(q: String, raw: String, docs: (() -> List<DocSection>)?): Reply {
        val all = runCatching { docs?.invoke() }.getOrNull().orEmpty()
        if (all.isEmpty()) return Reply("O manual do Kotlin não carregou nesta versão do Hélio. Atualize o app e tente de novo.", failed = true)

        // botão "ver também": abre a seção pelo número
        Regex("^manual kotlin #(\\d+)$").find(q.trim())?.let { m ->
            val s = all.getOrNull(m.groupValues[1].toInt()) ?: return intro(all)
            return show(s, emptyList())
        }

        val ts = terms(raw)
        val onlyJava = hasWord(q, "java") && !hasWord(q, "kotlin")
        if (ts.isEmpty()) return intro(all)
        if (onlyJava && ts == listOf("java")) return Reply(
            "De Java eu ainda só tenho a parte do manual do Kotlin que compara as duas linguagens. O manual do Java entra numa próxima etapa.",
            null,
            listOf(ChatAction("Kotlin x Java", ChatAction.Kind.ASK, query = "comparação kotlin java")),
        )

        val hits = KotlinDocs.search(all, ts, limit = 3)
        if (hits.isEmpty()) {
            val what = norm(raw).split(' ').filter { it !in stop }.joinToString(" ").ifBlank { norm(raw) }
            return Reply(
                "Não achei \"$what\" no manual do Kotlin que tenho aqui. Quer que eu pesquise?",
                subject = "Kotlin",
                offer = SearchSkill.answer("pesquisar kotlin $what", "pesquisar kotlin $what").actions.take(3),
            )
        }
        return show(hits.first(), hits.drop(1))
    }
}
