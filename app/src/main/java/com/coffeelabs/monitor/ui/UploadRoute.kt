package com.coffeelabs.monitor.ui

/**
 * Enviar arquivo pelo chat (1.42.0): para onde vai o arquivo que você escolheu. O Hélio só aceita o que ele sabe
 * conferir; o resto ele recusa e não guarda. Aqui fica só a regra (sem tela), para poder ser testada.
 */
object UploadRoute {
    enum class To { DOC, APK, API, NO }

    /** Tipos que o seletor do Android mostra. "octet-stream" entra porque muitos apps entregam o APK com esse tipo; quem decide é [of]. */
    val pickerTypes = arrayOf(
        "text/html", "application/xhtml+xml", "application/pdf", "text/plain",
        "application/vnd.android.package-archive", "application/octet-stream",
        // 1.43.0: arquivo OpenAPI/Swagger
        "application/json", "application/yaml", "application/x-yaml", "text/yaml", "text/x-yaml",
    )

    /** Página ou manual (HTML), PDF e texto vão para a conferência de documento; APK vai para a análise de APK; OpenAPI (YAML ou JSON) vai para a conferência de API; o resto não entra. */
    fun of(mime: String?, name: String?): To {
        val type = mime.orEmpty().trim().lowercase()
        val file = name.orEmpty().trim().lowercase()
        return when {
            file.endsWith(".apk") || type == "application/vnd.android.package-archive" -> To.APK
            com.coffeelabs.monitor.data.OpenApiCheck.isSpecName(file, type) -> To.API
            "html" in type || "pdf" in type || type.startsWith("text/") -> To.DOC
            file.endsWith(".html") || file.endsWith(".htm") || file.endsWith(".pdf") || file.endsWith(".txt") -> To.DOC
            else -> To.NO
        }
    }

    /** O que o Hélio diz quando não sabe conferir o arquivo. */
    fun refusal(name: String?): String {
        val shown = name.orEmpty().trim().take(60)
        return "Ainda não sei conferir esse tipo de arquivo" + (if (shown.isBlank()) "" else " ($shown)") +
            ". Por enquanto eu confiro página ou manual (HTML), PDF, texto, APK e OpenAPI/Swagger (YAML ou JSON). Não guardei nada dele."
    }
}
