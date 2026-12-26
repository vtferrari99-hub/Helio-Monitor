package com.coffeelabs.monitor.brain

/** Gravidade de um ponto achado na revisão. */
enum class Risk(val label: String) { ALTO("alto"), MEDIO("médio"), BAIXO("baixo") }

/**
 * Um ponto de atenção no código. [line] começa em 1 (0 = o código veio em uma linha só, sem como numerar).
 * [snippet] já vem com senhas e chaves mascaradas: o segredo em si nunca sai daqui.
 */
data class Finding(
    val rule: String,
    val risk: Risk,
    val line: Int,
    val title: String,
    val why: String,
    val fix: String,
    val snippet: String,
    /** Exemplo curto da correção (Kotlin ou XML). Vazio quando não cabe um exemplo. */
    val example: String = "",
)

data class CodeReport(val lang: String, val lines: Int, val findings: List<Finding>, val truncated: Boolean) {
    fun count(r: Risk): Int = findings.count { it.risk == r }
}

/**
 * Storm: revisor de segurança de código. Só LÊ o texto que você colou: não altera arquivo,
 * não executa nada e não usa internet. Lógica pura (sem Android), para dar para testar.
 *
 * Como funciona: procura padrões conhecidos de falha (segredo no código, conexão sem cifra,
 * criptografia fraca, SQL montado com texto, WebView aberta, porta exposta no manifesto…).
 * É uma lista de padrões, não um entendimento do programa: "não achei nada" não é garantia.
 */
object CodeReview {
    const val MAX_CHARS = 60_000
    const val MAX_LINES = 1_500
    const val MAX_FINDINGS = 40

    private class Rule(
        val id: String,
        val risk: Risk,
        val rx: Regex,
        val title: String,
        val why: String,
        val fix: String,
        val example: String = "",
        /** Não vale se a linha também bater com isto. */
        val unless: Regex? = null,
        /** Só vale se alguma linha vizinha (2 acima, 2 abaixo) bater com isto. */
        val near: Regex? = null,
        /** Também olha dentro de comentário (segredo comentado continua sendo segredo). */
        val inComments: Boolean = false,
    )

    private const val I = "(?i)"
    private val secretWords = "senha|password|passwd|pwd|secret|segredo|token|api[_-]?key|apikey|access[_-]?key|private[_-]?key|client[_-]?secret|chave"

    /** Chaves com formato conhecido (GitHub, AWS, Google, OpenAI, Slack, chave privada, JWT). */
    private val tokenRx = Regex(
        "ghp_[A-Za-z0-9]{20,}|gh[ous]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_\\-]{30,}|" +
            "sk-[A-Za-z0-9_\\-]{20,}|xox[baprs]-[A-Za-z0-9\\-]{10,}|-----BEGIN [A-Z ]*PRIVATE KEY-----|" +
            "eyJ[A-Za-z0-9_\\-]{10,}\\.eyJ[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]*",
    )

    /** nomeComSenha = "valor" (Kotlin, Java, Gradle) e senha: "valor" (JSON/YAML). */
    private val assignRx = Regex("$I\\b[\\w.]*(?:$secretWords)\\w*\"?\\s*(?:[:=]|=>)\\s*\"([^\"\\s]{4,})\"")
    private val placeholderRx = Regex("$I^(?:x{3,}|\\*{3,}|\\.{3,}|•+|<.*>|\\$\\{.*\\}|\\$\\w+|.*(?:your|seu|sua|example|exemplo|changeme|todo|aqui).*)$")
    /** Valor que é só o nome de um campo ("pref_token", "senha"), não um segredo. */
    private val fieldNameRx = Regex("$I^[a-z_.\\-]*(?:$secretWords|key|pref|extra|campo|field)[a-z_.\\-]*$")

    private val sensitiveNear = Regex("$I token|senha|password|passwd|secret|segredo|chave|\\bkey\\b|salt|nonce|\\biv\\b|otp|\\bpin\\b|sess(?:ion|ao)|c[oó]digo".replace(" ", ""))

    private val rules: List<Rule> = listOf(
        // ---- rede ----
        Rule(
            "http", Risk.MEDIO,
            Regex("$I\"http://(?!localhost|127\\.0\\.0\\.1|10\\.|192\\.168\\.|172\\.(?:1[6-9]|2\\d|3[01])\\.|schemas\\.android\\.com|www\\.w3\\.org|www\\.apache\\.org|ns\\.adobe\\.com|xmlpull\\.org)[A-Za-z0-9]"),
            "Conexão sem cifra (http)",
            "Em http qualquer um na mesma rede lê e altera o que trafega.",
            "Use https. Se o servidor for seu e não tiver https, ative antes de publicar.",
            "val url = \"https://api.exemplo.com/dados\"",
            unless = Regex("xmlns"),
        ),
        Rule(
            "cleartext", Risk.MEDIO, Regex("$I(?:usesCleartextTraffic|cleartextTrafficPermitted)\\s*=\\s*\"true\""),
            "App liberado para tráfego sem cifra",
            "Com isso ligado, todo o app pode falar em http, sem proteção.",
            "Deixe \"false\" e libere só o endereço que precisar em network_security_config.xml.",
            "android:usesCleartextTraffic=\"false\"",
        ),
        Rule(
            "tls-trust", Risk.ALTO,
            Regex("ALLOW_ALL_HOSTNAME_VERIFIER|AllowAllHostnameVerifier|NoopHostnameVerifier|$I\\btrustAll\\w*|$I\\bhostnameVerifier\\b[^\\n]*->\\s*true|\\bverify\\s*\\([^)]*\\)[^\\{=\\n]*(?:=\\s*true|\\{\\s*return\\s+true)|checkServerTrusted\\s*\\([^)]*\\)[^\\{=\\n]*(?:\\{\\s*\\}|=\\s*Unit)"),
            "Certificado do servidor não é conferido",
            "O app aceita qualquer certificado: um atacante na rede se passa pelo servidor e lê tudo.",
            "Apague o TrustManager/HostnameVerifier próprio e use o padrão do sistema. Para servidor próprio, use fixação de certificado (pinning).",
        ),
        Rule(
            "tls-old", Risk.MEDIO, Regex("SSLContext\\.getInstance\\(\\s*\"(?:SSL|SSLv2|SSLv3|TLSv1|TLSv1\\.1)\"\\s*\\)"),
            "Versão antiga de TLS/SSL",
            "SSLv3 e TLS 1.0/1.1 têm falhas conhecidas.",
            "Use \"TLS\" (o sistema escolhe 1.2/1.3) ou \"TLSv1.3\".",
            "SSLContext.getInstance(\"TLS\")",
        ),
        // ---- criptografia ----
        Rule(
            "hash", Risk.MEDIO, Regex("$I MessageDigest\\.getInstance\\(\\s*\"(?:MD2|MD5|SHA-?1)\"|\\bDigestUtils\\.(?:md5|sha1)\\w*\\(|\\.md5\\(\\)".replace(" ", "")),
            "Hash fraco (MD5/SHA-1)",
            "MD5 e SHA-1 já foram quebrados: dá para forjar um conteúdo com o mesmo hash.",
            "Use SHA-256. Para guardar senha, use PBKDF2 ou Argon2 com sal, nunca hash puro. Se for só para achar arquivos iguais, ou exigência de um aparelho antigo, pode ficar.",
            "MessageDigest.getInstance(\"SHA-256\")",
        ),
        Rule(
            "cipher", Risk.ALTO,
            Regex("$I Cipher\\.getInstance\\(\\s*\"(?:AES\"|AES/ECB|DES|DESede|3DES|RC4|ARCFOUR|Blowfish|[A-Za-z0-9]+/ECB/(?!OAEP)[^\"]*\"|RSA/[A-Za-z]+/NoPadding)".replace(" ", "")),
            "Cifra fraca ou em modo ECB",
            "DES/RC4 são quebráveis, e o modo ECB (o padrão de \"AES\" sozinho) deixa o padrão dos dados aparecer.",
            "Use AES em modo GCM, com IV aleatório a cada mensagem.",
            "Cipher.getInstance(\"AES/GCM/NoPadding\")",
            unless = Regex("\"RSA/ECB/(?:OAEP|PKCS1)"),
        ),
        Rule(
            "iv", Risk.ALTO,
            Regex("IvParameterSpec\\(\\s*(?:ByteArray\\(\\d+\\)\\s*\\)|new byte\\[\\d+\\]\\s*\\)|\"[^\"]*\")|GCMParameterSpec\\(\\s*\\d+\\s*,\\s*(?:ByteArray\\(\\d+\\)\\s*\\)|new byte\\[\\d+\\]\\s*\\)|\"[^\"]*\")"),
            "IV fixo na criptografia",
            "Com o mesmo IV toda vez, mensagens iguais geram cifras iguais e o GCM perde a proteção.",
            "Gere um IV novo por mensagem e guarde junto do texto cifrado.",
            "val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }",
        ),
        Rule(
            "key-text", Risk.ALTO, Regex("SecretKeySpec\\(\\s*\"[^\"]+\"\\s*\\.\\s*(?:toByteArray|getBytes)"),
            "Chave de criptografia escrita no código",
            "Quem abrir o APK lê a chave e decifra tudo.",
            "Gere a chave no Android Keystore: ela fica no chip do celular e não sai de lá.",
            "KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, \"AndroidKeyStore\")",
            inComments = true,
        ),
        Rule(
            "random", Risk.MEDIO,
            Regex("\\bjava\\.util\\.Random\\b|\\bkotlin\\.random\\.Random\\b|(?<![\\w.])Random\\(\\s*\\d*\\s*\\)|\\bMath\\.random\\(\\)|(?<![\\w.])Random\\.(?:next\\w+|Default)"),
            "Número aleatório previsível em dado sensível",
            "Random comum é previsível: não serve para token, senha, sal ou IV.",
            "Use java.security.SecureRandom.",
            "val token = ByteArray(32).also { SecureRandom().nextBytes(it) }",
            unless = Regex("SecureRandom"), near = sensitiveNear,
        ),
        // ---- dados ----
        Rule(
            "sql", Risk.ALTO,
            Regex("$I(?:rawQuery|execSQL|compileStatement)\\s*\\(\\s*\"[^\"]*(?:\"\\s*\\+|\\$\\{?\\w)|\"\\s*(?:SELECT\\b[^\"]*\\bFROM|INSERT\\s+INTO|UPDATE\\s+\\w+\\s+SET|DELETE\\s+FROM)\\b[^\"]*(?:\"\\s*\\+\\s*\\w|\\$\\{?\\w)"),
            "SQL montado com texto (injeção)",
            "Se o valor vier de fora, dá para mudar o comando e ler ou apagar o banco.",
            "Use ? no SQL e passe os valores à parte.",
            "db.rawQuery(\"SELECT * FROM usuarios WHERE id = ?\", arrayOf(id))",
        ),
        Rule(
            "log", Risk.MEDIO,
            Regex("$I(?:\\bLog\\.[dveiw]|\\bprintln|\\bprint|\\bTimber\\.\\w+|System\\.(?:out|err)\\.print\\w*)\\s*\\([^\\n]*(?:senha|password|passwd|token|secret|segredo|\\bcpf\\b|cart[aã]o|\\bcvv\\b|api[_-]?key)"),
            "Dado sensível no log",
            "O log pode ser lido por quem ligar o celular no computador e fica guardado em relatórios de erro.",
            "Tire a linha, ou registre só que a operação aconteceu, sem o valor.",
            "Log.d(TAG, \"login ok\")",
        ),
        Rule(
            "prefs", Risk.MEDIO,
            Regex("$I\\.putString\\(\\s*\"[^\"]*(?:senha|password|passwd|token|secret|segredo|\\bpin\\b)[^\"]*\""),
            "Segredo guardado sem cifra",
            "SharedPreferences comum é um arquivo de texto: com acesso ao aparelho (ou backup) dá para ler.",
            "Cifre com uma chave do Android Keystore antes de guardar.",
        ),
        Rule(
            "world", Risk.ALTO, Regex("MODE_WORLD_(?:READABLE|WRITEABLE)"),
            "Arquivo aberto para todos os apps",
            "Qualquer app instalado consegue ler ou trocar esse arquivo.",
            "Use Context.MODE_PRIVATE.",
            "openFileOutput(nome, Context.MODE_PRIVATE)",
        ),
        Rule(
            "external", Risk.BAIXO, Regex("getExternalStorageDirectory\\(|getExternalStoragePublicDirectory\\(|\"/sdcard/|\"/storage/emulated/"),
            "Arquivo em pasta compartilhada",
            "Pastas compartilhadas são lidas por outros apps com permissão de arquivos.",
            "Dado pessoal vai em filesDir (pasta interna do app). Deixe na pasta compartilhada só o que pode ser público.",
            "File(context.filesDir, \"dados.bin\")",
        ),
        Rule(
            "deserialize", Risk.MEDIO, Regex("\\bObjectInputStream\\("),
            "Leitura de objeto Java serializado",
            "Um arquivo montado de propósito pode executar código ao ser lido.",
            "Troque por um formato de dados simples (JSON) e valide os campos.",
        ),
        // ---- execução ----
        Rule(
            "exec-var", Risk.ALTO, Regex("(?:Runtime\\.getRuntime\\(\\)\\.exec|ProcessBuilder)\\s*\\([^\\n]*(?:\"\\s*\\+\\s*\\w|\\$\\{?\\w)"),
            "Comando do sistema montado com texto",
            "Se o texto vier de fora, dá para executar outro comando junto.",
            "Evite chamar o shell. Se precisar, passe os argumentos separados (lista) e aceite só valores de uma lista fixa.",
            "ProcessBuilder(listOf(\"ping\", \"-c\", \"1\", hostValidado))",
        ),
        Rule(
            "exec", Risk.MEDIO, Regex("Runtime\\.getRuntime\\(\\)\\.exec\\s*\\(|\\bProcessBuilder\\s*\\("),
            "Executa comando do sistema",
            "Comandos do sistema fogem das proteções do Android. Confira de onde vêm os argumentos.",
            "Prefira a API do Android para a mesma tarefa. Nunca monte o comando com texto digitado ou recebido.",
        ),
        Rule(
            "dex", Risk.MEDIO, Regex("\\b(?:DexClassLoader|PathClassLoader|InMemoryDexClassLoader)\\s*\\("),
            "Carrega código em tempo de execução",
            "Código baixado ou lido de arquivo roda com as permissões do app, sem passar pela loja nem pela sua revisão.",
            "Evite. Se for mesmo necessário, confira a assinatura do arquivo antes de carregar.",
        ),
        // ---- WebView ----
        Rule(
            "webview-file", Risk.ALTO,
            Regex("allow(?:Universal|File)AccessFromFileURLs\\s*=\\s*true|setAllow(?:Universal|File)AccessFromFileURLs\\(\\s*true"),
            "WebView lê arquivos do aparelho",
            "Uma página aberta ali consegue ler arquivos do app e mandar para fora.",
            "Deixe desligado (é o padrão).",
            "settings.allowUniversalAccessFromFileURLs = false",
        ),
        Rule(
            "webview-bridge", Risk.MEDIO, Regex("\\baddJavascriptInterface\\s*\\("),
            "Página web chama funções do app",
            "Qualquer página carregada nessa WebView pode chamar esses métodos.",
            "Só carregue páginas suas (https) nessa WebView e exponha o mínimo de métodos.",
        ),
        Rule(
            "webview-js-url", Risk.MEDIO, Regex("loadUrl\\(\\s*\"javascript:[^\"]*(?:\"\\s*\\+|\\$\\{?\\w)"),
            "JavaScript montado com texto",
            "Se o valor vier de fora, vira código rodando dentro da página.",
            "Use evaluateJavascript com o valor escapado (JSONObject.quote).",
        ),
        Rule(
            "webview-access", Risk.MEDIO, Regex("\\ballowFileAccess\\s*=\\s*true|setAllowFileAccess\\(\\s*true|setWebContentsDebuggingEnabled\\(\\s*true"),
            "WebView com acesso extra ligado",
            "Acesso a arquivos ou depuração ligados ampliam o que uma página consegue fazer.",
            "Deixe desligado na versão final.",
        ),
        Rule(
            "webview-js", Risk.BAIXO, Regex("\\bjavaScriptEnabled\\s*=\\s*true|setJavaScriptEnabled\\(\\s*true"),
            "JavaScript ligado na WebView",
            "Só é problema se a WebView abrir página que não é sua.",
            "Mantenha ligado apenas para páginas suas, em https.",
        ),
        // ---- manifesto e build ----
        Rule(
            "debuggable", Risk.ALTO, Regex("$I android:debuggable\\s*=\\s*\"true\"".replace(" ", "")),
            "App depurável",
            "Com o app depurável, quem pegar o aparelho consegue ler os dados internos dele.",
            "Tire a linha: o Android liga a depuração só na versão de teste.",
        ),
        Rule(
            "debuggable-gradle", Risk.MEDIO, Regex("\\b(?:isDebuggable\\s*=|debuggable)\\s*true"),
            "Depuração ligada no build",
            "Se isso estiver no bloco release, a versão final sai depurável.",
            "No release deixe isDebuggable = false.",
            "isDebuggable = false",
        ),
        Rule(
            "backup", Risk.BAIXO, Regex("$I android:allowBackup\\s*=\\s*\"true\"".replace(" ", "")),
            "Backup automático ligado",
            "Os dados internos do app entram no backup do aparelho e podem ser copiados.",
            "Use \"false\", ou limite o que entra com dataExtractionRules.",
            "android:allowBackup=\"false\"",
        ),
        Rule(
            "deeplink", Risk.BAIXO, Regex("$I<data\\b[^>\\n]*android:scheme\\s*=\\s*\"(?!(?:https?|content|file|package|tel|mailto|sms|geo)\")[^\"]+\""),
            "Link próprio (deep link)",
            "Qualquer app ou página consegue abrir essa tela com os dados que quiser.",
            "Valide tudo o que chega pelo link antes de usar, e não faça ação sensível sem confirmar com o usuário.",
        ),
        Rule(
            "permission", Risk.BAIXO,
            Regex("uses-permission[^>\\n]*\\.(?:READ_SMS|RECEIVE_SMS|SEND_SMS|READ_CALL_LOG|READ_CONTACTS|RECORD_AUDIO|ACCESS_BACKGROUND_LOCATION|SYSTEM_ALERT_WINDOW|REQUEST_INSTALL_PACKAGES|MANAGE_EXTERNAL_STORAGE|QUERY_ALL_PACKAGES|BIND_ACCESSIBILITY_SERVICE)\\b"),
            "Permissão sensível",
            "É uma permissão forte. Não é falha por si só, mas amplia o estrago se o app for comprometido.",
            "Confirme se o app precisa mesmo dela. Se não, tire.",
        ),
    )

    /** Quantos tipos de falha o Storm confere (para dizer na resposta). */
    val checks: Int get() = rules.map { it.id.substringBefore('-') }.distinct().size + 4

    private val commentRx = Regex("^\\s*(?://|/\\*|\\*|<!--|#)")

    // sinais de que o texto é código (cada um vale um ponto)
    private val codeSignals = listOf(
        Regex("\\b(?:fun|val|var|class|object|interface|import|package|return|public|private|protected|static|void|override|suspend)\\s+[A-Za-z_]"),
        Regex("[;\\{\\}]\\s*(?:\\n|$)"),
        Regex("\\w\\.\\w+\\("),
        Regex("</?[A-Za-z][\\w.:\\-]*(?:\\s[^<>]*)?/?>|\\bandroid:\\w+\\s*="),
        Regex("\\w\\s*=\\s*[\"\\d(\\[\\{]"),
        Regex("->|::|==|!=|&&|\\|\\||\\+="),
        Regex("\\b(?:if|for|while|when|catch|switch)\\s*\\("),
    )

    /** O texto parece código? (pergunta curta terminada em "?" não é) */
    fun looksLikeCode(text: String): Boolean {
        val t = text.trim()
        if (t.length < 8) return false
        val multi = t.lines().count { it.isNotBlank() } >= 3
        if (!multi && t.length < 160 && t.endsWith("?")) return false
        if (tokenRx.containsMatchIn(t) && Regex("[=:(\"]").containsMatchIn(t)) return true
        if (rules.any { it.rx.containsMatchIn(t) }) return true
        // etiqueta XML com atributo (ex.: uma linha do manifesto)
        if (Regex("<[A-Za-z][\\w.:\\-]*\\s[^<>]*\\b\\w+:\\w+\\s*=\\s*\"").containsMatchIn(t)) return true
        val score = codeSignals.count { it.containsMatchIn(t) }
        return score >= 3 || (multi && score >= 2)
    }

    /**
     * É código com certeza? Mais exigente que [looksLikeCode]: serve fora do chat Storm, onde uma mensagem
     * colada com link precisa continuar indo para a checagem de golpe. Pede estrutura de código (três sinais),
     * não basta ter um endereço ou uma palavra parecida.
     */
    fun surelyCode(text: String): Boolean {
        val t = text.trim()
        if (t.length < 20 || (t.lines().count { it.isNotBlank() } < 3 && t.length < 160 && t.endsWith("?"))) return false
        return codeSignals.count { it.containsMatchIn(t) } >= 3
    }

    fun language(text: String): String = when {
        Regex("<manifest\\b|<application\\b|<activity\\b|<uses-permission\\b").containsMatchIn(text) -> "manifesto Android"
        Regex("<\\?xml|</\\w+>|xmlns:").containsMatchIn(text) -> "XML"
        Regex("\\bandroid\\s*\\{|\\bdependencies\\s*\\{|\\bimplementation\\s*[(\"']|\\bbuildTypes\\s*\\{").containsMatchIn(text) -> "Gradle"
        Regex("\\bfun\\s+\\w|\\bval\\s+\\w|\\bvar\\s+\\w+\\s*[:=]|\\bwhen\\s*[(\\{]|\\?\\.").containsMatchIn(text) -> "Kotlin"
        Regex("\\b(?:public|private|protected)\\s+(?:static\\s+)?(?:final\\s+)?[\\w<>\\[\\]]+\\s+\\w+\\s*[(=;]|\\bnew\\s+\\w+\\(|;\\s*(?:\\n|$)").containsMatchIn(text) -> "Java"
        else -> "código"
    }

    /** Esconde senhas e chaves de um trecho antes de ele ser mostrado ou guardado. */
    fun mask(s: String): String {
        var out = tokenRx.replace(s) { m -> m.value.take(4) + "••••" }
        out = assignRx.replace(out) { m ->
            val v = m.groupValues[1]
            // chave de formato conhecido já veio mascarada acima (fica o começo, para saber de que tipo é)
            if (isPlaceholder(v) || "••••" in v) m.value else m.value.replace("\"$v\"", "\"••••\"")
        }
        out = Regex("(SecretKeySpec\\(\\s*\")[^\"]+(\")").replace(out) { it.groupValues[1] + "••••" + it.groupValues[2] }
        return out
    }

    private fun isPlaceholder(v: String) = placeholderRx.matches(v) || fieldNameRx.matches(v) || v.toSet().size <= 2

    private fun snippet(line: String): String = mask(line.trim().replace(Regex("\\s+"), " ")).let { if (it.length > 96) it.take(95) + "…" else it }

    /** Código colado em uma linha só (o campo de texto tirou as quebras): corta nos pontos naturais. */
    private fun pseudoLines(t: String): List<String> = t.replace(Regex("([;\\{\\}])\\s+(?=\\S)"), "$1\n").replace(Regex(">\\s*<"), ">\n<").lines()

    fun review(code: String): CodeReport {
        val clipped = code.replace("\r\n", "\n").replace('\r', '\n').trim('\n').take(MAX_CHARS)
        var lines = clipped.lines()
        val numbered = lines.size > 1 || clipped.length <= 160
        if (!numbered) lines = pseudoLines(clipped)
        val truncated = code.length > MAX_CHARS || lines.size > MAX_LINES
        lines = lines.take(MAX_LINES)
        val all = lines.joinToString("\n")
        val encrypted = "EncryptedSharedPreferences" in all || "AndroidKeyStore" in all
        val found = ArrayList<Finding>()
        fun add(r: String, risk: Risk, i: Int, title: String, why: String, fix: String, example: String = "") {
            found += Finding(r, risk, if (numbered) i + 1 else 0, title, why, fix, snippet(lines[i]), example)
        }

        lines.forEachIndexed { i, line ->
            val isComment = commentRx.containsMatchIn(line)
            // segredo escrito no código (vale até dentro de comentário)
            val secret = tokenRx.containsMatchIn(line) ||
                assignRx.findAll(line).any { !isPlaceholder(it.groupValues[1]) && !Regex("BuildConfig|getenv|System\\.getProperty").containsMatchIn(line) }
            if (secret) add(
                "segredo", Risk.ALTO, i, "Senha ou chave escrita no código",
                "Quem abrir o APK ou o repositório lê esse valor.",
                "Tire do código: guarde no Android Keystore, ou leia de um arquivo que não vai para o Git (local.properties). Se já foi para o GitHub, troque a chave: o histórico guarda a antiga.",
                "val chave = BuildConfig.API_KEY // vem do local.properties",
            )
            for (r in rules) {
                if (isComment && !r.inComments) continue
                if (!r.rx.containsMatchIn(line)) continue
                if (r.unless?.containsMatchIn(line) == true) continue
                if (r.near != null && (maxOf(0, i - 2)..minOf(lines.lastIndex, i + 2)).none { r.near.containsMatchIn(lines[it]) }) continue
                if (r.id == "prefs" && encrypted) continue
                add(r.id, r.risk, i, r.title, r.why, r.fix, r.example)
            }
            if (isComment) return@forEachIndexed
            // certificado: corpo vazio na linha de baixo
            if (Regex("\\bcheckServerTrusted\\s*\\(").containsMatchIn(line) && line.trimEnd().endsWith("{") &&
                lines.drop(i + 1).firstOrNull { it.isNotBlank() }?.trim() == "}"
            ) add(
                "tls-trust", Risk.ALTO, i, "Certificado do servidor não é conferido",
                "O app aceita qualquer certificado: um atacante na rede se passa pelo servidor e lê tudo.",
                "Apague o TrustManager próprio e use o padrão do sistema.",
            )
            // WebView que ignora erro de certificado
            if ("onReceivedSslError" in line && lines.subList(i, minOf(lines.size, i + 7)).any { Regex("\\.proceed\\(\\)").containsMatchIn(it) }) add(
                "tls-webview", Risk.ALTO, i, "WebView ignora erro de certificado",
                "Com proceed(), a página abre mesmo com certificado falso.",
                "Chame handler.cancel() e mostre o erro.",
                "override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) = h.cancel()",
            )
            // PendingIntent: o comando inteiro pode ocupar algumas linhas
            if (Regex("PendingIntent\\.get(?:Activity|Activities|Broadcast|Service|ForegroundService)\\s*\\(").containsMatchIn(line)) {
                val stmt = statement(lines, i)
                // as marcas podem estar numa variável declarada antes, na mesma função ("val flags = …")
                val explicit = Regex("FLAG_(?:UPDATE_CURRENT|CANCEL_CURRENT|ONE_SHOT|NO_CREATE)|,\\s*0\\s*,?\\s*\\)\\s*$").containsMatchIn(stmt)
                var from = i
                while (from > 0 && i - from < 80 && !Regex("\\bfun\\s|\\bvoid\\s").containsMatchIn(lines[from])) from--
                val around = if (explicit) stmt else lines.subList(from, i).joinToString(" ") + " " + stmt
                if ("FLAG_IMMUTABLE" !in around && "FLAG_MUTABLE" !in around) add(
                    "pending", Risk.MEDIO, i, "PendingIntent sem FLAG_IMMUTABLE",
                    "Sem essa marca, outro app pode alterar a ação antes de ela rodar em nome do seu app.",
                    "Acrescente PendingIntent.FLAG_IMMUTABLE.",
                    "PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE)",
                )
            }
            // porta exposta no manifesto
            if (Regex("$I android:exported\\s*=\\s*\"true\"".replace(" ", "")).containsMatchIn(line)) exported(lines, i)?.let { (risk, what) ->
                add(
                    "exported", risk, i, "$what aberto para outros apps",
                    "Com exported=\"true\" e sem permissão, qualquer app instalado consegue chamar esse componente.",
                    "Se só o seu app usa, ponha exported=\"false\". Se precisa ficar aberto, exija uma permissão e valide o que chega.",
                    "android:exported=\"false\"",
                )
            }
        }

        // mesma linha e mesma família: fica só o mais grave ("exec-var" vence "exec")
        val best = found.groupBy { it.line to it.rule.substringBefore('-') to it.snippet }.values.map { g -> g.minByOrNull { it.risk.ordinal }!! }
        val sorted = best.sortedWith(compareBy({ it.risk.ordinal }, { it.line }))
        return CodeReport(language(all), lines.count { it.isNotBlank() }, sorted.take(MAX_FINDINGS), truncated || sorted.size > MAX_FINDINGS)
    }

    /** O comando que começa na linha [at], até fechar os parênteses (no máximo 12 linhas). */
    private fun statement(lines: List<String>, at: Int): String {
        var depth = 0
        var opened = false
        val sb = StringBuilder()
        for (j in at until minOf(lines.size, at + 12)) {
            val l = if (j == at) lines[j].substring(lines[j].indexOf("PendingIntent.get").coerceAtLeast(0)) else lines[j]
            for (ch in l) {
                sb.append(ch)
                if (ch == '(') { depth++; opened = true } else if (ch == ')') depth--
                if (opened && depth == 0) return sb.toString()
            }
            sb.append(' ')
        }
        return sb.toString()
    }

    /**
     * Componente com exported="true": devolve a gravidade e o tipo, ou null se está protegido
     * (tem android:permission) ou é a tela de abertura do app (essa precisa ficar aberta).
     */
    private fun exported(lines: List<String>, at: Int): Pair<Risk, String>? {
        var start = at
        while (start > 0 && !Regex("<(?:activity|activity-alias|service|receiver|provider)\\b").containsMatchIn(lines[start]) && at - start < 12) start--
        val kind = Regex("<(activity|activity-alias|service|receiver|provider)\\b").find(lines[start])?.groupValues?.get(1) ?: "componente"
        // a etiqueta de abertura vai até o primeiro ">" (pode ocupar várias linhas)
        var end = start
        while (end < lines.lastIndex && end - start < 15 && '>' !in lines[end].substringAfter("<$kind", lines[end])) end++
        val opening = lines.subList(start, end + 1).joinToString("\n").substringAfter("<$kind").substringBefore(">")
        // se ela não fecha em si mesma ("/>"), o bloco segue até a etiqueta de fechamento
        if (!opening.trimEnd().endsWith("/")) while (end < lines.lastIndex && end - start < 60 && "</$kind>" !in lines[end]) end++
        val block = lines.subList(start, end + 1).joinToString("\n")
        if (Regex("android:(?:permission|readPermission|writePermission)\\s*=").containsMatchIn(opening)) return null
        if ("android.intent.category.LAUNCHER" in block) return null
        return when (kind) {
            "provider" -> Risk.ALTO to "Provedor de dados"
            "service" -> Risk.MEDIO to "Serviço"
            "receiver" -> Risk.MEDIO to "Receptor"
            "activity", "activity-alias" -> Risk.MEDIO to "Tela"
            else -> Risk.MEDIO to "Componente"
        }
    }
}
