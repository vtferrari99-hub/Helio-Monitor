package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.HelioMemory
import com.coffeelabs.monitor.data.AppEntry
import com.coffeelabs.monitor.data.FixAction
import com.coffeelabs.monitor.data.Severity
import com.coffeelabs.monitor.data.TrustStore
import com.coffeelabs.monitor.data.ApkScanner.Verdict as V

/**
 * "Abrir instagram", "abre o whatsapp", "iniciar spotify".
 * Só responde quando acha um app instalado com nome bem parecido; senão deixa
 * os outros comandos tentarem (ex.: "abra RAM" continua abrindo o gráfico).
 */
object OpenAppSkill {

    private val verb = Regex(
        "^(?:h[eé]lio,? )?(?:abr(?:a|e|ir)|inici(?:a|e|ar)|execut(?:a|e|ar)|entr(?:a|e|ar) n[oa]|open|rod(?:a|e|ar)) (?:(?:o|a|no|na|app|aplicativo|do|da) )*(.+)$",
    )

    /** Palavras que são comandos do próprio Hélio, não apps. */
    private val own = setOf(
        "ram", "memoria", "bateria", "cpu", "processador", "armazenamento", "espaco", "rede", "dados", "internet",
        "temperatura", "limpeza", "grafico", "graficos", "clima", "previsao", "seguranca", "github", "chat",
        "conversa", "otimizacao", "otimizar", "bloqueador", "chamadas", "historico", "sistema", "varredura",
    )

    fun target(q: String): String? {
        val t = verb.find(HelioMemory.norm(q))?.groupValues?.get(1)?.trim() ?: return null
        if (t.isBlank() || t.split(" ").first() in own) return null
        return t
    }

    private fun score(label: String, target: String): Double {
        val l = HelioMemory.norm(label)
        return when {
            l == target -> 1.0
            l.startsWith("$target ") || target.startsWith("$l ") -> 0.9
            l.split(" ").any { it == target } -> 0.85
            target.length >= 4 && l.contains(target) -> 0.8
            // "intagram", "whatsap": tolera erro de digitação no nome
            else -> maxOf(HelioMemory.similar(l, target), Understand.wordSim(l, target), l.split(" ").maxOf { Understand.wordSim(it, target) })
        }
    }

    /** Melhor app para o pedido (só se for bem parecido). */
    fun find(q: String, apps: List<AppEntry>): AppEntry? {
        val t = target(q) ?: return null
        return apps.asSequence().filter { it.hasLauncher && it.enabled }
            .map { it to score(it.label, t) }
            .filter { it.second >= 0.78 }
            .maxByOrNull { it.second }?.first
    }

    fun answer(app: AppEntry): Reply =
        Reply("Abrindo ${app.label}…", launch = app.packageName)
}

/** O que o Hélio precisa para lidar com apps conhecidos. */
class TrustAccess(
    val list: () -> List<TrustStore.Record>,
    /** Marca como conhecido usando o que o Hélio achou agora nesse app. */
    val trust: (pkg: String, label: String) -> Unit,
    val untrust: (pkg: String) -> Boolean,
)

/**
 * "Eu conheço o X", "pode manter o X", "confio no X", "não confio mais no X",
 * "apps conhecidos".
 */
object TrustSkill {

    fun matches(q: String): Boolean =
        listOf(
            "conheco o", "conheco a", "conheco esse", "conheco este", "pode manter", "confio no", "confio na", "confio nesse",
            "nao confio", "desconfi", "apps conhecidos", "aplicativos conhecidos", "lista de conhecidos", "dos conhecidos",
            "quais apps voce confia", "em quais apps voce confia",
        ).any { it in q }

    private fun findApp(q: String, apps: List<AppEntry>): AppEntry? {
        val words = q.split(" ").filter { it.length >= 3 }
        return apps.asSequence()
            .map { a ->
                val l = HelioMemory.norm(a.label)
                val s = when {
                    l.length >= 3 && Regex("\\b${Regex.escape(l)}\\b").containsMatchIn(q) -> 1.0
                    words.any { w -> l.split(" ").any { it == w } } -> 0.8
                    else -> 0.0
                }
                a to s
            }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first
    }

    fun answer(q: String, apps: List<AppEntry>, t: TrustAccess): Reply {
        fun has(vararg w: String) = w.any { it in q }
        if (has("apps conhecidos", "aplicativos conhecidos", "lista de conhecidos", "quais apps voce confia", "em quais apps voce confia") && !has("tire", "tirar", "remov")) {
            val l = t.list()
            if (l.isEmpty()) return Reply("Você ainda não marcou nenhum app como conhecido. Quando eu achar algo estranho, eu pergunto se você conhece.")
            return Reply(
                "Estes você disse que conhece. Fico quieto sobre o que já existia neles, mas aviso se ganharem acesso novo, trocarem de assinatura ou de origem.",
                ChatCard("Apps conhecidos (${l.size})", l.sortedBy { it.label }.map { it.label to "✓ vigiando" }, Tone.GOOD),
            )
        }
        val app = findApp(q, apps)
            ?: return Reply("Qual app? Diga o nome como aparece no celular, por exemplo \"eu conheço o WhatsApp\".")
        return if (has("nao confio", "desconfi", "tire", "tirar", "remov")) {
            t.untrust(app.packageName)
            Reply(
                "Certo, ${app.label} saiu dos conhecidos. Volto a te avisar de tudo nele.",
                null,
                listOf(
                    ChatAction("Ver app", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = app.packageName),
                    ChatAction("Desinstalar", ChatAction.Kind.FIX, fix = FixAction.UNINSTALL, pkg = app.packageName, danger = true),
                ),
            )
        } else {
            t.trust(app.packageName, app.label)
            trusted(app.label)
        }
    }

    fun trusted(label: String) = Reply(
        "Combinado: $label fica como conhecido. Não te incomodo com o que ele já tem, mas continuo vigiando. Se ele ganhar um acesso novo, virar acessibilidade ou administrador, trocar de assinatura (sinal de versão falsa) ou vier de outra loja, eu aviso na hora.",
    )

    /** Pergunta "você conhece?" com os dois botões. */
    fun question(pkg: String, label: String, why: String, wasTrusted: Boolean): Reply = Reply(
        if (wasTrusted) "👀 $label, que você marcou como conhecido, mudou: $why. Foi você?"
        else "🤔 Vi algo no $label: $why. Você conhece esse app e quer manter?",
        null,
        listOf(
            ChatAction(if (wasTrusted) "Fui eu, pode manter" else "Conheço, pode manter", ChatAction.Kind.TRUST, pkg = pkg),
            ChatAction(if (wasTrusted) "Não fui eu" else "Não conheço", ChatAction.Kind.DISTRUST, pkg = pkg, danger = true),
        ),
    )

    fun distrusted(label: String, pkg: String) = Reply(
        "Então é melhor tirar o $label do celular. Se acha que ele já fez algo, use a trava.",
        null,
        listOf(
            ChatAction("Desinstalar", ChatAction.Kind.FIX, fix = FixAction.UNINSTALL, pkg = pkg, danger = true),
            ChatAction("Ver app", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = pkg),
            ChatAction("🔒 Travar", ChatAction.Kind.PANIC, danger = true),
        ),
    )

    /** Primeiro app suspeito que você ainda não confirmou (para o Hélio perguntar). */
    fun firstUnknown(report: com.coffeelabs.monitor.data.SecurityReport): com.coffeelabs.monitor.data.Finding? =
        report.findings.firstOrNull { it.packageName != null && (it.severity == Severity.HIGH || it.severity == Severity.MEDIUM) }
}

/** "Trava", "modo pânico", "fui invadido": prepara a trava com confirmação. */
object PanicSkill {

    fun matches(q: String): Boolean {
        val t = q.trim().trimEnd('!', '.', '?')
        return t in setOf("trava", "travar", "panico", "trava tudo", "travar tudo") || listOf(
            "modo trava", "modo panico", "botao de trava", "travar o celular", "trava o celular", "travar celular",
            "travar agora", "trava agora", "bloquear tudo", "fui invadido", "estou sendo invadido", "to sendo invadido",
            "me invadiram", "invadiram meu", "fui hackeado", "me hackearam", "estou sendo hackeado", "hackearam meu",
        ).any { it in q }
    }

    private val totalRx = Regex("\\bcorte total\\b|\\b(?:panico|trava)\\b.*\\bmodo aviao\\b|\\bmodo aviao\\b.*\\b(?:panico|trava)\\b")
    private val lineRx = Regex("\\b(?:panico|trava)\\b.*\\b(?:mantendo|manter|mantem|mantenha) a linha\\b")
    private val offRx = Regex("\\b(?:sem|desligar|desliga|desligue|desativar|desativa|desative|tirar|tira|tire|cancelar|cancela|cancele|nao quero)\\b")
    private val onRx = Regex("\\b(?:com|ligar|liga|ligue|ativar|ativa|ative|quero|usar|usa|use)\\b")

    /**
     * "pânico com corte total" → "on"; "pânico mantendo a linha", "desligar corte total" → "off";
     * "corte total" solto → "status" (explica e mostra como está). null = a frase não é sobre isso.
     */
    fun totalAsk(q: String): String? = when {
        lineRx.containsMatchIn(q) -> "off"
        !totalRx.containsMatchIn(q) -> null
        offRx.containsMatchIn(q) -> "off"
        onRx.containsMatchIn(q) -> "on"
        else -> "status"
    }

    /** Liga, desliga ou explica o corte total. Só muda a escolha: a trava continua esperando o seu toque. */
    fun setTotal(mode: String, c: AssistantContext): Reply {
        val toOn = ChatAction("Ligar corte total", ChatAction.Kind.ASK, query = "pânico com corte total")
        val toOff = ChatAction("Manter a linha", ChatAction.Kind.ASK, query = "pânico mantendo a linha")
        val needTouch = if (c.touchOn) "" else " O Hélio Toque está desligado: sem ele eu não ligo sozinho, mas o checklist traz o botão do modo avião."
        return when (mode) {
            "on" -> {
                c.setPanicTotal(true)
                Reply(
                    "Corte total ligado ✓ Quando você acionar a trava, além de Wi-Fi, Bluetooth e NFC eu ligo o modo avião: caem os dados móveis, as ligações e o SMS. " +
                        "Atenção: nesse estado o celular também some do Localizador até você desligar o modo avião." + needTouch,
                    null, listOf(toOff),
                )
            }
            "off" -> {
                c.setPanicTotal(false)
                Reply("A trava mantém a linha ✓ Eu corto Wi-Fi, Bluetooth e NFC; ligações, SMS e dados móveis continuam (o checklist traz os botões para cortar na hora, se precisar).", null, listOf(toOn))
            }
            else -> Reply(
                (if (c.panicTotal) "O corte total está ligado: a trava também liga o modo avião." else "O corte total está desligado: a trava corta Wi-Fi, Bluetooth e NFC e mantém a linha.") +
                    " Com o corte total, caem também os dados móveis, as ligações e o SMS, e o celular some do Localizador enquanto o modo avião estiver ligado.",
                null, listOf(if (c.panicTotal) toOff else toOn),
            )
        }
    }

    fun answer(adminReady: Boolean, touchOn: Boolean = false, total: Boolean = false, firewallReady: Boolean = false): Reply {
        val steps = buildList {
            add("1. Tranco o GitHub deste celular (o token fica guardado, sem uso, até a sua digital)" to "")
            add("2. " + (if (touchOn) "Desligo o Wi-Fi, o Bluetooth e o NFC (por onde a maioria das invasões entra)" else "Te dou os botões para desligar Wi-Fi, Bluetooth e NFC (com o Hélio Toque eu desligo sozinho)") to "")
            add(
                "3. " + (when {
                    total -> "Corte total: ligo o modo avião (sem dados móveis, ligações e SMS)"
                    firewallReady -> "Corto a internet de todos os apps pelo firewall; ligações e SMS continuam"
                    else -> "Mantenho a linha: dados móveis, ligações e SMS continuam"
                }) to "",
            )
            add("4. " + (if (adminReady) "Bloqueio a tela" else "Bloqueio a tela (ative abaixo, uma vez só)") to "")
            add("5. Te passo o checklist do que fazer" to "")
        }
        val actions = buildList {
            add(ChatAction("🔒 Travar agora", ChatAction.Kind.PANIC, danger = true))
            if (!adminReady) add(ChatAction("Ativar bloqueio de tela", ChatAction.Kind.ADMIN))
            add(if (total) ChatAction("Manter a linha", ChatAction.Kind.ASK, query = "pânico mantendo a linha") else ChatAction("Ligar corte total", ChatAction.Kind.ASK, query = "pânico com corte total"))
        }
        return Reply(
            "Se parece que alguém está mexendo no seu celular, toque em Travar agora. Dica: dá para deixar um botão \"Trava Hélio\" nas Configurações rápidas (puxe a barra de cima, toque no lápis e arraste o bloco).",
            ChatCard("O que a trava faz", steps, Tone.BAD),
            actions,
        )
    }

    private val ghUnlockRx = Regex("\\b(?:destrancar|destranca|destranque|desbloquear|desbloqueia|desbloqueie|liberar|libera|libere)\\b.*\\bgithub\\b")

    /** "destrancar github" (frase já sem acentos e em minúsculas). */
    fun asksGithubUnlock(q: String): Boolean = ghUnlockRx.containsMatchIn(q)

    /** GitHub trancado pela trava: qualquer pedido sobre ele recebe isto, com o botão que chama a digital. */
    fun githubLocked() = Reply(
        "O GitHub está trancado pela trava. O token continua guardado e cifrado neste celular, sem uso. Para voltar, só com a sua digital (o PIN não vale aqui).",
        null, listOf(ChatAction("Destrancar GitHub", ChatAction.Kind.GH_UNLOCK)),
    )

    /** Checklist depois de travar. [suspects] = apps suspeitos ainda não confirmados. */
    fun checklist(locked: Boolean, githubCut: Boolean, suspects: List<Pair<String, String>>, radiosOff: Boolean = false, total: Boolean = false, netCut: Boolean = false): Reply {
        val head = buildList {
            add("🔒 Trava ativada.")
            if (radiosOff) add("Desliguei o Wi-Fi, o Bluetooth e o NFC.")
            // o modo avião é pedido por último: confira, porque a tela dele muda de um celular para outro
            if (radiosOff && total) add("Pedi o modo avião (corte total): confira o aviãozinho na barra de cima.")
            if (netCut) add("O firewall entrou em bloqueio geral: todos os apps, menos o Hélio, sem internet, nem pelos dados móveis; ligações e SMS continuam (para voltar: \"encerrar bloqueio geral\", com a digital).")
            add("Tranquei as memórias dos chats. Nada foi apagado (para abrir: \"destrancar memórias\").")
            add("Cortei a internet do próprio Hélio (para voltar: \"ligar internet do Hélio\").")
            if (locked) add("Tela bloqueada.")
            if (githubCut) add("GitHub trancado neste celular: o token ficou guardado e cifrado, sem uso (para voltar: \"destrancar GitHub\", só com a digital).")
            add("Agora, com calma:")
        }.joinToString(" ")
        val rows = buildList {
            add(
                (when {
                    radiosOff && total -> "1. Confira o modo avião ligado: sem ele, os dados móveis continuam abertos"
                    netCut -> "1. Confira a chave de VPN na barra de cima: com ela, a internet de todos os apps está cortada"
                    radiosOff -> "1. Confira se os dados móveis também podem ficar desligados"
                    else -> "1. Desligue Wi-Fi, Bluetooth, NFC e dados móveis (botões abaixo)"
                }) to "",
            )
            add("2. Revise acessibilidade, administradores e leitura de notificações: desligue o que não reconhece" to "")
            suspects.take(3).forEach { (label, _) -> add("⚠️ Suspeito: $label" to "") }
            add("3. Troque a senha do Google e veja os aparelhos conectados" to "")
            add("4. No GitHub, encerre as sessões e apague tokens que não reconhece (se a invasão for real, apague também o do Hélio e crie outro)" to "")
            add("5. Perdeu o celular? Bloqueie ou apague de longe pelo Encontre Meu Dispositivo" to "")
        }
        val actions = buildList {
            if (!radiosOff) {
                add(ChatAction("Desligar Wi-Fi", ChatAction.Kind.FIX, fix = FixAction.WIFI_PANEL))
                add(ChatAction("Desligar Bluetooth", ChatAction.Kind.FIX, fix = FixAction.BT_DISABLE))
                add(ChatAction("Desligar NFC", ChatAction.Kind.FIX, fix = FixAction.NFC_PANEL))
            }
            add(ChatAction("Desligar internet", ChatAction.Kind.FIX, fix = FixAction.INTERNET_PANEL))
            add(ChatAction("Modo avião", ChatAction.Kind.FIX, fix = FixAction.AIRPLANE))
            if (netCut) add(ChatAction("Encerrar bloqueio geral", ChatAction.Kind.FIREWALL, query = "release"))
            add(ChatAction("Acessibilidade", ChatAction.Kind.FIX, fix = FixAction.ACCESSIBILITY))
            add(ChatAction("Administradores", ChatAction.Kind.FIX, fix = FixAction.SECURITY))
            add(ChatAction("Notificações", ChatAction.Kind.FIX, fix = FixAction.NOTIFICATION_LISTENERS))
            suspects.take(2).forEach { (label, pkg) -> add(ChatAction("Remover $label", ChatAction.Kind.FIX, fix = FixAction.UNINSTALL, pkg = pkg, danger = true)) }
            add(ChatAction("Conta Google", ChatAction.Kind.LINK, url = "https://myaccount.google.com/security-checkup"))
            add(ChatAction("Sessões do GitHub", ChatAction.Kind.LINK, url = "https://github.com/settings/sessions"))
            add(ChatAction("Encontrar dispositivo", ChatAction.Kind.LINK, url = "https://www.google.com/android/find"))
        }
        return Reply(head, ChatCard("Checklist da trava", rows, Tone.BAD), actions)
    }
}

/**
 * Antes de instalar um app por APK: "vou instalar um app", "analisar apk",
 * "desligar o bloqueador para instalar". O Hélio analisa o arquivo e pergunta
 * se você quer desligar o Bloqueador automático; depois lembra de religar.
 */
object ApkSkill {

    fun matches(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        if (has("guarda", "bloqueio de", "bloquear", "impedir", "proib")) return false
        return has("apk") ||
            (has("instalar", "subir", "baixar", "instalacao") && has(" app", "aplicativo") && !has("desinstal")) ||
            (has("bloqueador") && has("instal", "subir", "atualiz"))
    }

    fun ask(): Reply = Reply(
        "Me mande o APK que eu analiso antes de instalar: toque em Escolher APK, ou no app Arquivos toque no APK e escolha \"Hélio\". Eu confiro quem é, que acessos pede, se a assinatura bate e o que o código faz por dentro; aí pergunto se você quer desligar o Bloqueador automático, e depois te lembro de religar.",
        null,
        listOf(ChatAction("Escolher APK", ChatAction.Kind.PICK_APK)),
    )

    fun report(r: com.coffeelabs.monitor.data.ApkScanner.Report): Reply {
        val verdict = when {
            r.isHelio && r.sameSigner == true -> "✓ É uma atualização oficial do Hélio (mesma assinatura)."
            r.verdict == V.SAFE -> "✓ Parece seguro."
            r.verdict == V.CAUTION -> "⚠️ Pede acessos fortes. Só instale se você sabe o que é."
            else -> "🚨 Não recomendo instalar."
        } + (r.xray?.takeIf { it.alarm }?.let { x ->
            " Por dentro, o código junta o que golpe bancário faz: " +
                x.findings.filter { it.level == com.coffeelabs.monitor.data.DexXray.Level.HIGH }.take(2).joinToString(" e ") { it.title.replaceFirstChar { c -> c.lowercase() } } + "."
        } ?: "")
        val blocker = if (r.verdict == V.DANGER) ""
        else " Para instalar app de fora da loja, o Bloqueador automático da Samsung precisa estar desligado. Quer desligar agora? Eu abro a tela (Segurança e privacidade → Bloqueador automático) e, quando terminar de instalar, te lembro de religar."
        val sig = when (r.sameSigner) {
            null -> "app novo"
            true -> "✓ igual ao instalado"
            false -> "🚨 diferente do instalado"
        }
        val rows = buildList {
            add("App" to r.label)
            add("Pacote" to r.pkg)
            add("Versão" to (r.installedVersion?.let { "$it → ${r.version}" } ?: r.version))
            add("Tamanho" to "%.1f MB".format(r.size / 1_048_576.0))
            add("Assinatura" to sig)
            r.risks.take(6).forEach { add(it to "") }
            add("SHA-256" to r.sha256.take(16) + "…")
        }
        // Raio-X por dentro (1.28.0): o resumo e os achados mais fortes à vista; o resto em "Ver mais"
        val inside = r.xray?.let { com.coffeelabs.monitor.data.DexXray.rows(it) }.orEmpty()
        val allRows = rows + inside
        val actions = buildList {
            if (r.xray != null && r.xray.dexFiles > 0) add(ChatAction("Gerar relatório PDF", ChatAction.Kind.XRAY_PDF))
            if (r.verdict != V.DANGER) {
                add(ChatAction("Desligar Bloqueador", ChatAction.Kind.TOUCH, query = "AUTO_BLOCKER_OFF"))
                add(ChatAction("Instalar", ChatAction.Kind.INSTALL_APK))
            } else {
                add(ChatAction("Instalar mesmo assim", ChatAction.Kind.INSTALL_APK, danger = true))
            }
        }
        val tone = when (r.verdict) { V.SAFE -> Tone.GOOD; V.CAUTION -> Tone.NEUTRAL; V.DANGER -> Tone.BAD }
        return Reply("🔍 Analisei o APK. $verdict$blocker", ChatCard("Raio-X do APK", allRows, tone, limit = if (inside.isEmpty()) 0 else rows.size + 4), actions)
    }
}
