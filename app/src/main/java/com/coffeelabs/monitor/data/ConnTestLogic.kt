package com.coffeelabs.monitor.data

/**
 * "Testar conexão com o app X": o Hélio tenta se conectar às portas abertas de um app e mede o nível de segurança.
 * Só testes que não fazem o app agir:
 * - provedor de dados: tenta LER (só leitura; não mostra nem guarda o conteúdo);
 * - serviço: pede conexão ao Android e solta na hora, sem acordar o serviço e sem mandar nada;
 * - porta aberta no celular (conhecida): bate e fecha.
 * Receptores e telas não são acionados (poderiam fazer o app agir de verdade): só entram na conta.
 * Lógica pura (sem Android), para dar para testar.
 */
object ConnTestLogic {

    enum class Result { REFUSED, RESPONDED, EMPTY, ERROR, ACCEPTS, OPEN, CLOSED, COUNTED }

    /** Um teste. [kind] = provider, service, receiver, screen, link ou port. [rows] = linhas que o provedor entregou (nunca o conteúdo). */
    data class Probe(val kind: String, val name: String, val result: Result, val rows: Int = -1, val note: String = "")

    enum class Level(val label: String, val icon: String) { HIGH("ALTO", "🟢"), MEDIUM("MÉDIO", "🟡"), LOW("BAIXO", "🔴") }

    data class Report(val label: String, val score: Int, val level: Level, val probes: List<Probe>, val outside: Boolean, val webApk: Boolean)

    /** Nota de 0 a 100. Começa em 100 e perde pelo que ficou exposto de verdade (o que respondeu pesa mais do que o que só existe). */
    fun score(probes: List<Probe>, outside: Boolean, webApk: Boolean): Int {
        var s = 100
        fun cap(kind: String, r: Result, each: Int, max: Int) {
            s -= minOf(max, probes.count { it.kind == kind && it.result == r } * each)
        }
        cap("provider", Result.RESPONDED, 30, 60)
        cap("provider", Result.EMPTY, 5, 15)
        cap("service", Result.ACCEPTS, 8, 24)
        cap("receiver", Result.COUNTED, 4, 12)
        cap("screen", Result.COUNTED, 4, 12)
        cap("link", Result.COUNTED, 2, 8)
        cap("port", Result.OPEN, 40, 40)
        if (outside && !webApk) s -= 15
        return s.coerceIn(0, 100)
    }

    fun level(score: Int): Level = when {
        score >= 80 -> Level.HIGH
        score >= 50 -> Level.MEDIUM
        else -> Level.LOW
    }

    fun report(label: String, probes: List<Probe>, outside: Boolean, webApk: Boolean): Report {
        val s = score(probes, outside, webApk)
        return Report(label, s, level(s), probes, outside, webApk)
    }

    /** Linha do cartão para cada teste. */
    fun row(p: Probe): Pair<String, String> = when (p.kind) {
        "provider" -> when (p.result) {
            Result.RESPONDED -> "🔴 Provedor ${p.name}" to (if (p.rows >= 0) "entregou ${p.rows} linha(s)" else "entregou dados")
            Result.EMPTY -> "🟡 Provedor ${p.name}" to "respondeu vazio"
            Result.REFUSED -> "🟢 Provedor ${p.name}" to "recusou (pediu permissão)"
            Result.ERROR -> "🟢 Provedor ${p.name}" to "não entregou nada"
            else -> "· Provedor ${p.name}" to p.result.name.lowercase()
        }
        "service" -> when (p.result) {
            Result.ACCEPTS -> "🟡 Serviço ${p.name}" to "aceita conexão de qualquer app"
            else -> "🟢 Serviço ${p.name}" to "recusou conexão"
        }
        "port" -> if (p.result == Result.OPEN) "🔴 Porta ${p.name} do celular" to "aberta agora" else "🟢 Porta ${p.name} do celular" to "fechada"
        "receiver" -> "· Receptor ${p.name}" to "não aciono (poderia agir)"
        "screen" -> "· Tela ${p.name}" to "não abro sozinho"
        "link" -> "· Link ${p.name}" to "conferir ou abrir abaixo"
        else -> "· ${p.name}" to ""
    }

    /** Frase de abertura: nível, nota e o que mais pesou. */
    fun headline(r: Report): String {
        val responded = r.probes.count { it.kind == "provider" && it.result == Result.RESPONDED }
        val accepts = r.probes.count { it.kind == "service" && it.result == Result.ACCEPTS }
        val port = r.probes.any { it.kind == "port" && it.result == Result.OPEN }
        val worst = when {
            port -> "tem porta de rastreio aberta no celular agora."
            responded > 0 -> "$responded provedor(es) entregaram dados para mim sem pedir permissão. Outro app conseguiria o mesmo."
            accepts > 0 -> "$accepts serviço(s) aceitam conexão de qualquer app (eu só conectei e soltei, sem mandar nada)."
            r.probes.none { it.kind == "provider" || it.kind == "service" } -> "não tem porta de dados nem de serviço aberta para outros apps."
            else -> "as portas de dados e de serviço recusaram minha conexão."
        }
        val origin = when {
            r.webApk -> " É um atalho de site criado pelo Chrome."
            r.outside -> " Veio de fora da loja, o que pesa na nota."
            else -> ""
        }
        return "${r.level.icon} Nível de segurança do ${r.label}: ${r.level.label} (${r.score}/100). Na minha tentativa de conexão, $worst$origin"
    }
}
