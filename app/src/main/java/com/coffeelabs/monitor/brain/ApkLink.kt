package com.coffeelabs.monitor.brain

/**
 * Link de APK na conversa: acha o endereço, diz se parece um APK e confere se dá para baixar com segurança.
 * Lógica pura (sem Android nem internet), para dar para testar.
 */
object ApkLink {
    /** Tamanho máximo de um APK que o Hélio baixa para analisar. */
    const val MAX_BYTES = 300L * 1024 * 1024

    private val urlRx = Regex("(?i)\\bhttps?://[^\\s<>\"'`]+")
    private val hintRx = Regex("(?i)\\b(apk|baixar|baixa|baixe|download|instalar|instala|instale|analisar|analisa|analise|validar|valida|valide|conferir|confere|confira|verificar|verifica|verifique|seguro)\\b")

    /** O primeiro endereço da mensagem (sem a pontuação grudada no fim). */
    fun urlIn(text: String): String? = urlRx.find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '>')

    /** O endereço termina em .apk (sem contar o que vem depois de "?" ou "#")? */
    fun looksApk(url: String): Boolean = url.substringBefore('?').substringBefore('#').lowercase().endsWith(".apk")

    /** A mensagem é um pedido para baixar/conferir um APK por link? (link de .apk, ou link + palavra de pedido) */
    fun wants(text: String): Boolean {
        val url = urlIn(text) ?: return false
        if (looksApk(url)) return true
        val rest = text.replace(url, " ")
        return Regex("(?i)\\bapk\\b").containsMatchIn(rest) || (hintRx.containsMatchIn(rest) && Regex("(?i)\\b(app|aplicativo)\\b").containsMatchIn(rest))
    }

    /** Por que o Hélio não baixa este endereço. null = pode baixar. */
    fun refuse(url: String): String? = when {
        url.startsWith("http://", ignoreCase = true) -> "o endereço não é seguro (http). Só baixo por https, para ninguém trocar o arquivo no caminho"
        !DeepLogic.safeUrl(url, files = true) -> "o endereço não passa nas minhas regras (só site público com nome, por https, na porta padrão; nunca a sua rede de casa)"
        else -> null
    }

    /** Nome do arquivo para mostrar ("app-release.apk"); sem nome claro, "arquivo". */
    fun fileName(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfter("://").substringAfter('/', "").trimEnd('/').substringAfterLast('/').take(60).ifBlank { "arquivo" }

    /** O começo do arquivo é de um APK (um .zip)? Página de site ou erro em HTML não passam. */
    fun isZip(head: ByteArray): Boolean = head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte()

    fun mb(bytes: Long): String = if (bytes < 1024 * 1024) "${(bytes / 1024).coerceAtLeast(1)} KB" else "${bytes / (1024 * 1024)} MB"
}
