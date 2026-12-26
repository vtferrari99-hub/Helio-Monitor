package com.coffeelabs.monitor.data

/**
 * Uma imagem do aparelho, como o Android lista. [time] em milissegundos; [owner] = pacote do app que gravou (pode faltar);
 * [path] = pasta relativa ("DCIM/Camera/").
 */
data class DevicePhoto(val id: Long, val name: String, val size: Long, val time: Long, val mime: String, val owner: String?, val path: String?)

/** De onde vêm as imagens: um app (ou uma pasta, quando não dá para saber o app). [fresh] = quantas ainda não estão nas Gavetas. */
data class PhotoSource(val key: String, val label: String, val pkg: String?, val count: Int, val bytes: Long, val fresh: Int, val freshBytes: Long)

/**
 * "Exportar imagens do aparelho" (1.107.0), na gaveta Fotos: o Hélio pergunta de qual app, você escolhe e ele traz as
 * imagens desse app para as Gavetas, cifradas, com o arquivo original inteiro (sem recomprimir).
 *
 * Lógica pura (sem Android), para dar para testar: de qual app é cada imagem, a lista de apps, o que falta trazer e os
 * recados. Quem lê o aparelho é o [com.coffeelabs.monitor.store.PhotoPull].
 *
 * De qual app é a imagem, nesta ordem: a pasta do próprio app (Android/media/pacote), as pastas conhecidas (Câmera,
 * Capturas de tela, WhatsApp, Instagram…), o app que gravou o arquivo e, por fim, a pasta onde ela está.
 */
object PhotoSources {
    /** O celular fica com pelo menos isso livre: a importação para antes de encher. */
    const val RESERVE = 500L * 1024 * 1024

    const val CAMERA = "cam"
    const val SHOTS = "shots"
    const val DOWNLOADS = "dl"

    data class Origin(val key: String, val label: String?, val pkg: String?)

    private fun app(pkg: String) = Origin("pkg:$pkg", null, pkg)

    private val ownFolder = Regex("^android/media/([a-z0-9_]+(?:\\.[a-z0-9_]+)+)(/|$)")

    /** Pastas conhecidas. A ordem importa: "WhatsApp Business" antes de "WhatsApp". */
    private val folders: List<Pair<Regex, Origin>> = listOf(
        Regex("(^|/)dcim/camera(/|$)") to Origin(CAMERA, "Câmera", null),
        Regex("(^|/)(screenshots?|capturas de tela)(/|$)") to Origin(SHOTS, "Capturas de tela", null),
        Regex("whatsapp business") to app("com.whatsapp.w4b"),
        Regex("whatsapp") to app("com.whatsapp"),
        Regex("(^|/)instagram(/|$)") to app("com.instagram.android"),
        Regex("telegram") to app("org.telegram.messenger"),
        Regex("(^|/)messenger(/|$)") to app("com.facebook.orca"),
        Regex("(^|/)facebook(/|$)") to app("com.facebook.katana"),
        Regex("(^|/)(twitter|x)(/|$)") to app("com.twitter.android"),
        Regex("(^|/)snapchat(/|$)") to app("com.snapchat.android"),
        Regex("(^|/)tiktok(/|$)") to app("com.zhiliaoapp.musically"),
        Regex("(^|/)(meta ai|meta view|ray-?ban stories|metaai|meta_ai)(/|$)") to app(GlassesLogic.META_AI_PKG),
        Regex("^downloads?(/|$)") to Origin(DOWNLOADS, "Downloads", null),
    )

    /** Nome para mostrar quando o app não está mais instalado (ou o Android não diz o nome). */
    private val names = mapOf(
        "com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business", "com.instagram.android" to "Instagram",
        "org.telegram.messenger" to "Telegram", "com.facebook.orca" to "Messenger", "com.facebook.katana" to "Facebook",
        "com.twitter.android" to "X", "com.snapchat.android" to "Snapchat", "com.zhiliaoapp.musically" to "TikTok",
        GlassesLogic.META_AI_PKG to "Meta AI",
    )

    /** De qual app (ou pasta) é a imagem. */
    fun origin(owner: String?, path: String?): Origin {
        val raw = path.orEmpty().trim().trim('/')
        val p = raw.lowercase()
        ownFolder.find(p)?.let { return app(it.groupValues[1]) }
        folders.firstOrNull { it.first.containsMatchIn(p) }?.let { return it.second }
        owner?.trim()?.takeIf { it.isNotEmpty() }?.let { return app(it.lowercase()) }
        val parts = raw.split('/').filter { it.isNotBlank() }.take(2)
        if (parts.isEmpty()) return Origin("dir:", "Armazenamento", null)
        return Origin("dir:" + parts.joinToString("/").lowercase(), "Pasta " + parts.last(), null)
    }

    /**
     * Como as Gavetas reconhecem uma imagem que já veio: mesmo nome e mesmo tamanho. O "(2)" que as Gavetas põem em nome
     * repetido não conta.
     */
    fun mark(name: String, size: Long): String {
        val n = name.trim().lowercase()
        val dot = n.lastIndexOf('.').takeIf { it > 0 }
        val base = (if (dot != null) n.substring(0, dot) else n).replace(Regex(" \\(\\d+\\)$"), "")
        val ext = if (dot != null) n.substring(dot) else ""
        return "$base$ext|$size"
    }

    fun mark(p: DevicePhoto): String = mark(p.name, p.size)

    /** A lista de apps para escolher: mais imagens primeiro. [inVault] = marcas do que já está nas Gavetas; [labelOf] = nome do app instalado. */
    fun group(photos: List<DevicePhoto>, inVault: Set<String>, labelOf: (String) -> String?): List<PhotoSource> =
        photos.filter { it.size > 0 }.groupBy { origin(it.owner, it.path) }.map { (o, list) ->
            val fresh = list.filter { mark(it) !in inVault }.distinctBy { mark(it) }
            val label = o.label ?: o.pkg?.let { pkg -> labelOf(pkg)?.trim()?.takeIf { it.isNotEmpty() } ?: names[pkg] ?: pkg } ?: o.key
            PhotoSource(o.key, label, o.pkg, list.size, list.sumOf { it.size }, fresh.size, fresh.sumOf { it.size })
        }.sortedWith(compareByDescending<PhotoSource> { it.count }.thenBy { it.label.lowercase() })

    /**
     * O que trazer de um app: só o que ainda não está nas Gavetas, sem repetir, da mais antiga para a mais nova (assim a
     * mais nova entra por último e fica no começo da gaveta).
     */
    fun todo(photos: List<DevicePhoto>, key: String, inVault: Set<String>): List<DevicePhoto> =
        photos.asSequence().filter { it.size > 0 && origin(it.owner, it.path).key == key && mark(it) !in inVault }
            .distinctBy { mark(it) }.sortedWith(compareBy<DevicePhoto> { it.time }.thenBy { it.id }).toList()

    /** Cabe trazer esta imagem sem encher o celular? [sealed] = quanto ela ocupa cifrada. */
    fun fits(free: Long, sealed: Long): Boolean = free - sealed >= RESERVE

    fun line(s: PhotoSource): String {
        val n = "${s.count} ${if (s.count == 1) "imagem" else "imagens"} · ${size(s.bytes)}"
        return when {
            s.fresh == 0 -> "$n · todas já estão aqui"
            s.fresh == s.count -> n
            else -> "$n · ${s.fresh} ${if (s.fresh == 1) "nova" else "novas"}"
        }
    }

    fun progress(done: Int, total: Int, label: String): String = "Trazendo ${done + 1} de $total · $label"

    /** O recado do fim. [stopped] = "você parou", "faltou espaço"… (null = foi até o fim). */
    fun summary(label: String, ok: Int, failed: Int, left: Int, stopped: String?, firstError: String?): String {
        val got = when (ok) {
            0 -> if (failed == 0 && left == 0) "Nada novo de $label: tudo já está aqui." else "Não trouxe nenhuma imagem de $label."
            1 -> "Trouxe 1 imagem de $label, conferida."
            else -> "Trouxe $ok imagens de $label, conferidas."
        }
        val kept = if (ok > 0) " Os originais continuam no celular." else ""
        val bad = if (failed == 0) "" else " ${if (failed == 1) "1 não entrou" else "$failed não entraram"}${firstError?.let { ": $it" }.orEmpty()}."
        val rest = if (stopped == null || left <= 0) "" else " Parei ($stopped): ${if (left == 1) "falta 1" else "faltam $left"}. Toque de novo para continuar de onde parou."
        return (got + kept + bad + rest).trim()
    }

    /** A entrada do Instagram que recebe a foto direto nos stories: reconhecida pelo nome da tela dele. */
    fun storyDoor(activity: String): Boolean = activity.substringAfterLast('.').contains("story", ignoreCase = true)

    private fun size(bytes: Long): String = when {
        bytes < 1024L * 1024 -> "${(bytes / 1024).coerceAtLeast(if (bytes > 0) 1 else 0)} KB"
        bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
        else -> String.format(java.util.Locale("pt", "BR"), "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    }
}
