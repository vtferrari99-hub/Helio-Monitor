package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.SystemInfo

/**
 * Raio-X do sistema: "sistema", "painel do sistema", "saúde da bateria",
 * "sistema rede", "patch de segurança"...
 * Mostra uma parte por vez, com botões para as outras.
 */
object SystemSkill {

    private val sectionWords = mapOf(
        "aparelho" to listOf("aparelho", "android", "patch", "versao do android", "sobre o celular", "sobre o aparelho", "depuracao", "desenvolvedor"),
        "processador" to listOf("processador", "chip", "nucleos", "termico", "temperatura do sistema"),
        "memoria" to listOf("memoria", "armazenamento", "ram plus", "swap"),
        "bateria" to listOf("saude da bateria", "ciclos", "ciclo de carga", "bateria"),
        "rede" to listOf("rede", "wi-fi", "wifi", "vpn", "dns", "nfc", "conexao"),
        "tela" to listOf("tela", "sensor", "sensores", "brilho", "hz"),
    )

    fun matches(q: String): Boolean =
        "sistema" in q || listOf(
            "saude da bateria", "ciclos da bateria", "ciclos de carga", "patch de seguranca", "versao do android",
            "sobre o celular", "sobre o aparelho", "informacoes do aparelho", "info do aparelho", "raio-x", "raio x",
            "sensores do celular", "dns privado", "estado termico",
        ).any { it in q }

    fun answer(q: String, info: SystemInfo): Reply {
        val wanted = sectionWords.entries.firstOrNull { (_, ws) -> ws.any { it in q } }?.key
        if (wanted == null) {
            // visão geral: um resumo de cada parte + avisos
            val warns = info.sections.mapNotNull { it.warn }
            val rows = info.sections.map { s -> s.title to (s.rows.firstOrNull()?.second ?: "") }
            return Reply(
                if (warns.isEmpty()) "Raio-X do sistema: tudo em ordem. ✓ Toque numa parte para ver os detalhes."
                else "Raio-X do sistema. Atenção: " + warns.joinToString(" "),
                ChatCard("Sistema", rows, if (warns.isEmpty()) Tone.GOOD else Tone.BAD),
                info.sections.map { ChatAction(it.title.substringBefore(" "), ChatAction.Kind.ASK, query = "sistema ${it.id}") },
            )
        }
        val s = info.sections.first { it.id == wanted }
        val others = info.sections.filter { it.id != wanted }
        return Reply(
            s.warn ?: "${s.title}: tudo certo. ✓",
            ChatCard(s.title, s.rows, if (s.warn != null) Tone.BAD else Tone.GOOD),
            others.take(4).map { ChatAction(it.title.substringBefore(" "), ChatAction.Kind.ASK, query = "sistema ${it.id}") },
        )
    }
}

/** Ajustes do Hélio que dá para ligar e desligar pelo chat. */
class SettingsAccess(
    val appLockOn: Boolean,
    val deviceSecure: Boolean,
    val installGuardOn: Boolean,
    val setInstallGuard: (Boolean) -> Unit,
    val spotOn: Boolean,
    val setSpot: (Boolean) -> Unit,
    /** Hora, resumo e próxima da última varredura surpresa. */
    val lastSpot: () -> Triple<Long, String, Long>?,
    val spotNow: () -> String,
    val dark: Boolean,
    /** "Abrir ao desbloquear": o Hélio aparece quando o celular é desbloqueado (precisa do Hélio Toque). */
    val unlockOpenOn: Boolean = false,
    val setUnlockOpen: (Boolean) -> Unit = {},
)

/**
 * "Configurações do Hélio", "travar o Hélio com digital", "bloqueio de instalação",
 * "varreduras surpresa", "faça uma varredura agora".
 */
object SettingsSkill {

    fun matches(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        return has("configuracoes do helio", "ajustes do helio", "opcoes do helio", "suas configuracoes") || q.trim() in setOf("configuracoes", "ajustes", "opcoes") ||
            (has("digital", "biometria", "impressao", "senha do helio", "pin") && has("helio", "abrir", "trav", "proteg", "bloque", "lig", "desliga", "ativ", "tir")) ||
            (has("instala", "baixar app", "baixar apps", "download de app") && has("bloque", "trav", "guarda", "impedir", "proib", "ativ", "desativ", "lig", "deslig")) ||
            has("bloqueador automatico", "auto blocker") ||
            (has("varredura") && has("surpresa", "esporadic", "aleatori", "automatic", "agora", "ultima", "quando", "pare", "parar", "desliga", "liga", "ativ")) ||
            (has("varredura") && q.split(" ").size <= 3)
    }

    private fun ago(t: Long): String {
        val m = ((System.currentTimeMillis() - t) / 60_000).coerceAtLeast(0)
        return when { m < 1 -> "agora"; m < 60 -> "há $m min"; m < 1440 -> "há ${m / 60} h"; else -> "há ${m / 1440} d" }
    }

    private fun inT(t: Long): String {
        val m = ((t - System.currentTimeMillis()) / 60_000).coerceAtLeast(0)
        return if (m < 60) "em $m min" else "em ~${m / 60} h"
    }

    fun answer(q: String, s: SettingsAccess): Reply {
        fun has(vararg w: String) = w.any { it in q }
        val off = has("desativ", "deslig", "tirar", "tire", "remov", "sem digital", "pare", "parar", "nao quero")
        return when {
            // ---------- digital / PIN ----------
            has("digital", "biometria", "impressao", "senha do helio", "pin") -> when {
                !s.deviceSecure -> Reply("Para travar o Hélio, o celular precisa ter um PIN, senha ou padrão. Coloque um em Configurações → Tela de bloqueio e me peça de novo.")
                off -> Reply("Quer mesmo tirar a trava de abertura do Hélio?", null, listOf(ChatAction("Tirar a trava", ChatAction.Kind.APPLOCK, query = "off", danger = true)))
                s.appLockOn -> Reply("O Hélio já abre só com a sua digital ou o PIN do celular. ✓", null, listOf(ChatAction("Tirar a trava", ChatAction.Kind.APPLOCK, query = "off")))
                else -> Reply(
                    "Posso pedir sua digital (ou o PIN do celular) toda vez que abrir o Hélio, e de novo se ele ficar mais de 30 s fora da tela. O Android cuida disso: eu nunca vejo nem guardo a digital ou o PIN.",
                    null,
                    listOf(ChatAction("Ativar digital/PIN", ChatAction.Kind.APPLOCK, query = "on")),
                )
            }
            // ---------- guarda de instalação ----------
            has("instala", "baixar app", "download de app", "bloqueador automatico", "auto blocker") -> {
                val autoBlocker = ChatAction("Bloqueador automático", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.SECURITY)
                val sources = ChatAction("Quem pode instalar", ChatAction.Kind.FIX, fix = com.coffeelabs.monitor.data.FixAction.INSTALL_SOURCES)
                if (off && !has("bloqueador automatico", "auto blocker")) {
                    s.setInstallGuard(false)
                    Reply("Guarda de instalação desligada: não aviso mais na hora quando instalar um app (o monitor de sempre continua). Se ligou o Bloqueador automático da Samsung, ele continua barrando apps de fora da loja até você desligar lá.", null, listOf(autoBlocker))
                } else {
                    s.setInstallGuard(true)
                    Reply(
                        "Guarda de instalação ligada ✓: todo app novo vira aviso na hora, com botão para desinstalar, e eu pergunto se foi você. O Android não deixa um app proibir instalações sozinho; quem bloqueia de verdade é o Bloqueador automático da Samsung: abra Segurança e privacidade → Bloqueador automático. Atenção: com ele ligado, o APK do Hélio também é barrado; desligue por um instante quando for atualizar.",
                        ChatCard("Proteção contra apps", listOf("Guarda do Hélio" to "✓ ligada", "Bloqueador automático" to "Samsung, você liga", "Apps fora da loja" to "barrados pela Samsung"), Tone.GOOD),
                        listOf(autoBlocker, sources),
                    )
                }
            }
            // ---------- varreduras ----------
            has("varredura") -> when {
                off -> { s.setSpot(false); Reply("Varreduras surpresa desligadas. Para voltar: \"ligar varreduras surpresa\".") }
                has("ultima", "quando") -> s.lastSpot()?.let { (t, sum, next) ->
                    Reply("Última varredura surpresa ${ago(t)}: $sum" + (if (s.spotOn && next > System.currentTimeMillis()) " A próxima é surpresa, ${inT(next)} mais ou menos." else ""))
                } ?: Reply("Ainda não rodei nenhuma varredura surpresa. A primeira vem nas próximas horas; ou peça \"varredura agora\".")
                !has("surpresa", "esporadic", "aleatori", "automatic", "liga", "ativ") -> Reply(
                    "🔍 Varredura completa feita: " + s.spotNow(),
                    null,
                    listOf(ChatAction("Ver detalhes", ChatAction.Kind.ASK, query = "tem algo suspeito?"), ChatAction("Sistema", ChatAction.Kind.ASK, query = "sistema")),
                )
                else -> {
                    s.setSpot(true)
                    Reply(
                        "Varreduras surpresa ligadas ✓. Em horários aleatórios (a cada 2 a 6 h) eu confiro apps, permissões e as proteções do aparelho. Só aviso se aparecer algo novo.",
                        null,
                        listOf(ChatAction("Varredura agora", ChatAction.Kind.ASK, query = "varredura agora")),
                    )
                }
            }
            // ---------- painel de ajustes ----------
            else -> Reply(
                "Seus ajustes do Hélio:",
                ChatCard(
                    "Configurações",
                    listOf(
                        "Abrir com digital/PIN" to if (s.appLockOn) "✓ ligado" else "desligado",
                        "Guarda de instalação" to if (s.installGuardOn) "✓ ligada" else "desligada",
                        "Varreduras surpresa" to if (s.spotOn) "✓ ligadas" else "desligadas",
                        "Abrir ao desbloquear" to if (s.unlockOpenOn) "✓ ligado" else "desligado",
                        "Tema" to if (s.dark) "escuro" else "claro",
                    ),
                ),
                listOf(
                    if (s.appLockOn) ChatAction("Tirar digital", ChatAction.Kind.APPLOCK, query = "off") else ChatAction("Ativar digital", ChatAction.Kind.APPLOCK, query = "on"),
                    ChatAction(if (s.installGuardOn) "Desligar guarda" else "Ligar guarda", ChatAction.Kind.ASK, query = if (s.installGuardOn) "desligar guarda de instalacao" else "ligar guarda de instalacao"),
                    ChatAction(if (s.spotOn) "Parar varreduras" else "Ligar varreduras", ChatAction.Kind.ASK, query = if (s.spotOn) "parar varreduras surpresa" else "ligar varreduras surpresa"),
                    ChatAction(if (s.unlockOpenOn) "Não abrir ao desbloquear" else "Abrir ao desbloquear", ChatAction.Kind.ASK, query = if (s.unlockOpenOn) "não abrir ao desbloquear" else "abrir ao desbloquear"),
                    ChatAction("Trocar tema", ChatAction.Kind.THEME),
                ),
            )
        }
    }
}
