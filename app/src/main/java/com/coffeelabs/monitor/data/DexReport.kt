package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.SiteReport.Line
import com.coffeelabs.monitor.data.SiteReport.Style
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Relatório do Raio-X por dentro em PDF (1.29.0): o que o código do app faz, com as chaves privadas achadas
 * (tipo, força, impressão digital, onde e se combinam com um certificado) e o que fazer. Feito para mandar em
 * particular para quem cuida do app. Nunca traz a chave: só a impressão digital da parte pública.
 * Lógica pura: as linhas saem daqui e o desenho fica no [com.coffeelabs.monitor.ui.SiteReportPdf].
 */
object DexReport {

    data class Doc(
        val label: String,
        val pkg: String,
        val version: String?,
        /** "app instalado" ou "arquivo APK". */
        val source: String,
        /** SHA-256 do arquivo APK analisado (quando foi um arquivo). */
        val apkSha256: String?,
        val result: DexXray.Result,
        /** Com quem o app tentou falar e o firewall barrou (1.31.0). null = não se aplica. */
        val tried: List<String>? = null,
        /** Repositórios do GitHub que o app usa, conferidos (1.32.0). null = não conferidos. */
        val github: List<GhRefs.Visto>? = null,
    )

    private fun lvl(l: DexXray.Level) = when (l) { DexXray.Level.HIGH -> Style.BAD; DexXray.Level.MEDIUM -> Style.WARN; DexXray.Level.INFO -> Style.ITEM }
    private fun tag(l: DexXray.Level) = when (l) { DexXray.Level.HIGH -> "[ALTO]"; DexXray.Level.MEDIUM -> "[ATENÇÃO]"; DexXray.Level.INFO -> "[INFO]" }

    fun fileName(d: Doc): String = "Helio-por-dentro-" + d.label.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifBlank { "app" } + ".pdf"

    fun lines(d: Doc, now: Long = System.currentTimeMillis()): List<Line> = buildList {
        val r = d.result
        val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(now))
        add(Line(Style.TITLE, "Raio-X por dentro: ${d.label}"))
        add(Line(Style.SUB, "Pacote ${d.pkg}" + (d.version?.let { " · versão $it" } ?: "") + " · ${d.source} · $date"))
        d.apkSha256?.let { add(Line(Style.SUB, "SHA-256 do APK: $it")) }

        add(Line(Style.H, "Resumo"))
        val highs = r.findings.filter { it.level == DexXray.Level.HIGH }
        add(Line(
            if (r.alarm) Style.BAD else Style.P,
            when {
                r.alarm -> "O código junta comportamentos típicos de golpe bancário: " + highs.take(3).joinToString(", ") { it.title.lowercase() } + "."
                highs.isNotEmpty() -> "O código tem ${highs.size} ponto(s) de risco alto: " + highs.take(3).joinToString(", ") { it.title.lowercase() } + "."
                else -> "Nenhum sinal de golpe no código."
            },
        ))
        add(Line(Style.P, "${r.dexFiles} arquivo(s) DEX · ${r.classes} classes · ${r.methods} métodos."))

        if (r.keys.isNotEmpty()) {
            add(Line(Style.H, "Chaves privadas dentro do app"))
            r.keys.forEachIndexed { i, k ->
                add(Line(if (k.cert != null || (k.library != true && !k.info.encrypted)) Style.BAD else Style.WARN, "Chave ${i + 1}: ${k.info.label}" + if (k.info.encrypted) " (protegida por senha)" else ""))
                add(Line(Style.ITEM, "Onde: " + if (k.where == "código") (k.cls?.let { "código, classe $it" + when (k.library) { true -> " (biblioteca de terceiros)"; false -> " (código do próprio app)"; null -> "" } } ?: "código") else "arquivo ${k.where}"))
                k.info.fingerprint?.let { add(Line(Style.ITEM, "Impressão digital (SHA-256 da chave pública): $it")) }
                k.info.weak?.let { add(Line(Style.WARN, "Força: fraca, $it")) } ?: k.info.bits?.let { add(Line(Style.ITEM, "Força: adequada ($it bits)")) }
                k.cert?.let { add(Line(Style.BAD, "Combina com o certificado \"$it\" que vem no app: é a chave de um serviço de verdade.")) }
                if (k.testLike) add(Line(Style.ITEM, "O nome de onde ela está fala em teste/exemplo: pode ser chave de teste (confirmar com quem desenvolve)."))
            }
            add(Line(Style.P, "O que fazer: gerar uma chave nova, desativar (revogar) a antiga e tirar a chave do app. Só tirar do app não basta: as versões antigas continuam circulando com ela."))
            add(Line(Style.SMALL, "A chave não está neste relatório. A impressão digital identifica a chave sem revelá-la; quem cuida das chaves compara com as que tem."))
        }

        add(Line(Style.H, "O que o código faz"))
        if (r.findings.isEmpty()) add(Line(Style.P, "Nada a apontar."))
        r.findings.filter { !it.id.startsWith("key_") }.forEach { f ->
            add(Line(lvl(f.level), "${tag(f.level)} ${f.title}" + if (f.detail.isNotBlank()) ": ${f.detail}" else ""))
        }

        if (r.trackers.isNotEmpty()) {
            add(Line(Style.H, "Rastreadores (${r.trackers.size})"))
            add(Line(Style.P, r.trackers.joinToString(", ")))
        }
        val m = r.apis
        if (m.servidores.isNotEmpty()) {
            add(Line(Style.H, "APIs do app (${m.servidores.size} servidores)"))
            add(Line(Style.SMALL, "Endereços escritos no código, nas bibliotecas nativas e nos arquivos do app. O Hélio só lista: não chamou nenhum deles."))
            m.servidores.forEach { s ->
                val st = when {
                    s.servico == ApiMap.Servico.MENSAGEM -> Style.BAD
                    s.segredos.isNotEmpty() || s.semCadeado -> Style.WARN
                    else -> Style.ITEM
                }
                add(Line(st, "${s.host}: " + ApiMap.resumo(s, caminhos = ApiMap.MAX_CAMINHOS)))
            }
            if (m.servidores.any { it.segredos.isNotEmpty() }) add(Line(Style.P, "Link com chave ou senha: o valor não está neste relatório. Quem cuida do app deve trocar essa chave e tirá-la do app; quem tem o APK consegue ler."))
        } else if (r.hosts.isNotEmpty()) {
            add(Line(Style.H, "Endereços no código (${r.hosts.size})"))
            add(Line(Style.P, r.hosts.joinToString(", ")))
        }
        val refs = GhRefs.refs(m)
        if (refs.isNotEmpty()) {
            add(Line(Style.H, "Repositórios do GitHub que o app usa (${refs.size})"))
            val vistos = d.github
            if (vistos == null) {
                add(Line(Style.P, refs.joinToString(", ") { it.nome }))
                add(Line(Style.SMALL, "Não conferidos. No chat, \"Validar no GitHub\" mostra se cada um é público, privado, se o dono ainda existe e o link."))
            } else {
                vistos.forEach { v ->
                    val (nome, texto) = GhRefs.linha(v)
                    val st = if (v.grave) Style.BAD else Style.ITEM
                    add(Line(st, "$nome: $texto"))
                }
                if (vistos.any { it.grave }) add(Line(Style.P, "Dono que não existe mais: qualquer pessoa pode criar essa conta no GitHub e entregar o que quiser ao app (sequestro de repositório). A empresa deve tirar esse endereço do app ou registrar a conta."))
                add(Line(Style.SMALL, "Conferido só pelos dados públicos do repositório, sem baixar arquivos."))
            }
        }
        if (m.chamadas.isNotEmpty()) {
            add(Line(Style.H, "Chamadas declaradas no código (${m.chamadas.size}, Retrofit)"))
            m.chamadas.forEach { c -> add(Line(Style.ITEM, ApiMap.linha(c) + if (c.classe.isNotBlank()) " · ${c.classe}" else "")) }
        }
        d.tried?.let { t ->
            add(Line(Style.H, "Visto pelo firewall"))
            val cruz = ApiMap.cruzar(m, t)
            if (cruz.isEmpty()) add(Line(Style.P, "Nenhuma tentativa barrada deste app. O firewall só anota os apps que estão bloqueados."))
            cruz.forEach { (h, noApp) -> add(Line(if (noApp) Style.ITEM else Style.WARN, "$h: tentou acessar · " + if (noApp) "está escrito no app" else "não está escrito no app (montado na hora ou veio do servidor)")) }
        }
        if (r.certs.isNotEmpty()) {
            add(Line(Style.H, "Certificados que vêm no app (${r.certs.size})"))
            r.certs.forEach { add(Line(Style.ITEM, "${it.subject} · chave pública SHA-256 ${it.fingerprint}")) }
        }
        if (r.nativeLibs.isNotEmpty()) {
            add(Line(Style.H, "Bibliotecas nativas"))
            add(Line(Style.P, r.nativeLibs.joinToString(", ")))
        }
        if (r.skipped.isNotEmpty()) {
            add(Line(Style.H, "O que não foi lido"))
            r.skipped.forEach { add(Line(Style.ITEM, it)) }
        }

        add(Line(Style.H, "Como foi feito"))
        add(Line(Style.SMALL, "Análise estática feita pelo Hélio no próprio celular: leitura do código compilado (DEX) e dos arquivos do APK. Nada foi executado, modificado ou enviado para fora. Código nativo (.so) e código protegido por packer não são lidos por dentro. O que aparece é o que o código consegue fazer; o que ele faz de fato depende das permissões ligadas no aparelho."))
    }
}
