package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.DocCheck
import com.coffeelabs.monitor.data.GlassesLogic
import com.coffeelabs.monitor.data.GlassesProblem
import com.coffeelabs.monitor.data.GlassesResult
import com.coffeelabs.monitor.data.GlassesView
import com.coffeelabs.monitor.data.PixInfo
import com.coffeelabs.monitor.data.SafeCheck

/**
 * Óculos Ray-Ban Meta vistos pela conversa (0.99.0). Cada chamada abre os óculos, faz o pedido e fecha.
 * A câmera nunca fica ligada sozinha; foto vai direto para o Cofre; leitura acontece no celular.
 */
class GlassesAccess(
    /** Estado lido agora (sem abrir a câmera). */
    val view: () -> GlassesView,
    /** Tira a foto depois de N segundos e guarda no Cofre. Ok = nome do arquivo. */
    val photo: (Int) -> GlassesResult<String>,
    /** Fotografa o que está à frente e lê o texto no celular. */
    val readText: () -> GlassesResult<String>,
    /** Fotografa e procura um QR. Ok = o conteúdo do QR, cru. */
    val readQr: () -> GlassesResult<String>,
    /** Traz para o Cofre o que o Meta AI baixou dos óculos. Ok = (trazidos, já estavam no Cofre). */
    val importMeta: () -> GlassesResult<Pair<Int, Int>>,
    /** Abre uma sessão, confere e fecha. Ok = nome dos óculos. */
    val check: () -> GlassesResult<String>,
    /** Encerra qualquer sessão do Hélio com os óculos. */
    val release: () -> Unit,
    val quiet: Boolean,
    val setQuiet: (Boolean) -> Unit,
    val guard: Boolean,
    val setGuard: (Boolean) -> Unit,
    /** Para conferir apps que um QR manda abrir (o mesmo do leitor NFC). */
    val nfc: NfcAccess = NfcAccess(true),
)

object GlassesSkill {
    const val TOPIC = "Óculos"

    enum class Kind { HELP, STATUS, BATTERY, REGISTER, CONNECT, RELEASE, PHOTO, READ, QR, IMPORT, QUIET_ON, QUIET_OFF, GUARD_ON, GUARD_OFF }

    /** [seconds] = espera da foto. */
    data class Ask(val kind: Kind, val seconds: Int = 0)

    private const val Z = "^(?:h[eé]lio )?(?:por favor )?"
    private const val O = "(?:oculos|ray ?-?ban(?: meta)?)"
    private const val MY = "(?:os |meus |o )?"

    private val helpRx = Regex(Z + "(?:o que (?:os )?$O (?:fazem|faz)(?: no h[eé]lio)?|comandos d[oe]s? $O|$O no h[eé]lio|como uso (?:os )?$O)$")
    private val statusRx = Regex(Z + "(?:$MY$O(?: (?:estao |tao |ta |esta )?(?:conectados?|ligados?|ok|prontos?|funcionando))?|(?:estado|status|como estao|como tao) (?:dos |os |meus )?$O)$")
    private val batteryRx = Regex(Z + "(?:(?:qual|como esta|como ta|quanto tem) (?:a |de )?)?bateria (?:dos |do |de )?(?:meus )?$O$")
    private val registerRx = Regex(Z + "(?:registrar|registra|registre|cadastrar|cadastra|cadastre) (?:o h[eé]lio )?(?:nos |aos |no |com os )?$MY$O(?: (?:no|com o) h[eé]lio)?$")
    private val connectRx = Regex(Z + "(?:conectar|conecta|conecte|ligar|liga|ligue|testar|testa|teste) $MY$O$")
    private val releaseRx = Regex(Z + "(?:soltar|solta|solte|desconectar|desconecta|desconecte|largar|larga|largue|desligar|desliga|desligue|fechar|fecha|feche) $MY$O$")
    private val photoRx = Regex(
        Z + "(?:(?:tirar|tira|tire|bater|bate|bata) (?:uma )?foto(?: (?:pelos|pelo|com os|com o|dos|do) $O)?|foto(?: (?:pelos|pelo|com os|dos) $O)?)" +
            "(?: (?:em|daqui a|depois de) (\\w+) segundos?)?(?: (?:pro|para o|pra o|no) cofre)?$",
    )
    private val readRx = Regex(Z + "(?:ler|leia|le|leh) (?:isso|isto)(?: (?:ai|aqui|pra mim|para mim))?$")
    private val qrRx = Regex(Z + "(?:ler|leia|le|escanear|escaneia|escaneie|scan|scanear) (?:o |esse |este |um |essa |a )?(?:qr|qr ?code|qrcode|codigo qr|pix|qr do pix|plaquinha do pix)(?: (?:aqui|ai))?$")
    private val importRx = Regex(
        Z + "(?:(?:trazer|traz|traga|passar|passa|passe|mandar|manda|mande|mover|move|mova|guardar|guarda|guarde|levar|leva|leve) )?(?:as |os )?" +
            "(?:fotos|videos|fotos e videos|midias) (?:do meta ai|dos $O|do $O|da meta)(?: (?:pro|para o|pra o|no) cofre)?$",
    )
    private val quietOnRx = Regex(Z + "(?:(?:ligar|ativar|liga|ativa|ligue|ative) (?:o )?)?modo silencioso (?:nos|no|dos) $O$|^(?:h[eé]lio )?$O em silencio$")
    private val quietOffRx = Regex(Z + "(?:(?:desligar|desativar|desliga|desativa|tirar|tira|tire) (?:o )?modo silencioso (?:nos|no|dos) $O|(?:voltar a|volta a|pode voltar a|pode) falar (?:nos|no|pelos) $O)$")
    private val guardOnRx = Regex(Z + "(?:(?:ligar|ativar|liga|ativa|ligue|ative) (?:o )?)?(?:modo guarda(?: (?:nos|no) (?:oculos|ouvido))?|guarda no ouvido|alertas no ouvido|avisos no ouvido)$")
    private val guardOffRx = Regex(Z + "(?:desligar|desativar|desliga|desativa|parar|para|pare) (?:o )?(?:modo guarda(?: (?:nos|no) (?:oculos|ouvido))?|guarda no ouvido|alertas no ouvido|avisos no ouvido)$")

    private fun clean(raw: String) = HelioNorm.of(raw).replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    private val numbers = mapOf("um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9, "dez" to 10)
    private fun seconds(w: String?): Int = GlassesLogic.clampDelay(w?.let { it.toIntOrNull() ?: numbers[it] } ?: 0)

    /** O que a frase pede. null = não é comigo. */
    fun ask(raw: String): Ask? {
        if (raw.length > 90) return null
        val q = clean(raw)
        // "foto" sozinho é vago (pode ser sobre as fotos do celular): só vale com "tirar", os óculos, o cofre ou o tempo
        photoRx.matchEntire(q)?.takeIf { q.removePrefix("helio ").removePrefix("por favor ") != "foto" }
            ?.let { return Ask(Kind.PHOTO, seconds(it.groupValues[1].takeIf { s -> s.isNotEmpty() })) }
        return when {
            readRx.matches(q) -> Ask(Kind.READ)
            qrRx.matches(q) -> Ask(Kind.QR)
            importRx.matches(q) -> Ask(Kind.IMPORT)
            quietOffRx.matches(q) -> Ask(Kind.QUIET_OFF)
            quietOnRx.matches(q) -> Ask(Kind.QUIET_ON)
            guardOffRx.matches(q) -> Ask(Kind.GUARD_OFF)
            guardOnRx.matches(q) -> Ask(Kind.GUARD_ON)
            registerRx.matches(q) -> Ask(Kind.REGISTER)
            releaseRx.matches(q) -> Ask(Kind.RELEASE)
            connectRx.matches(q) -> Ask(Kind.CONNECT)
            batteryRx.matches(q) -> Ask(Kind.BATTERY)
            helpRx.matches(q) -> Ask(Kind.HELP)
            statusRx.matches(q) -> Ask(Kind.STATUS)
            else -> null
        }
    }

    fun isAbout(raw: String): Boolean = ask(raw) != null

    /** null = a frase não é comigo. */
    fun answer(raw: String, a: GlassesAccess): Reply? {
        val ask = ask(raw) ?: return null
        return when (ask.kind) {
            Kind.HELP -> help()
            Kind.STATUS -> status(a.view())
            Kind.BATTERY -> battery(a.view())
            Kind.REGISTER -> register(a.view())
            Kind.CONNECT -> ready(a.view(), camera = false, "conectar óculos") ?: when (val r = a.check()) {
                is GlassesResult.Ok -> Reply("Conectei e soltei ${r.value}: estão prontos para \"tirar foto\", \"ler isso\" e \"ler QR\". A câmera só liga quando você pede e desliga no fim.")
                is GlassesResult.Fail -> problem(r.problem, r.detail, "conectar óculos")
            }
            Kind.RELEASE -> { a.release(); Reply("Soltei os óculos: o Hélio não tem nenhuma sessão aberta com eles agora.") }
            Kind.PHOTO -> ready(a.view(), camera = true, raw) ?: when (val r = a.photo(ask.seconds)) {
                is GlassesResult.Ok -> Reply(
                    "📸 Foto guardada no Cofre (${r.value}), sem localização e sem dados do aparelho. Ela não passou pela Galeria.",
                    null, listOf(ChatAction("Abrir as Gavetas", ChatAction.Kind.ASK, query = "abrir gavetas")),
                )
                is GlassesResult.Fail -> problem(r.problem, r.detail, raw)
            }
            Kind.READ -> ready(a.view(), camera = true, "ler isso") ?: when (val r = a.readText()) {
                is GlassesResult.Ok -> readReply(r.value)
                is GlassesResult.Fail -> if (r.problem == GlassesProblem.NOTHING_FOUND) Reply(
                    "Não achei texto na frente dos óculos. Chegue um pouco mais perto, com luz, e olhe reto para o que quer ler.",
                    null, listOf(ChatAction("Ler de novo", ChatAction.Kind.ASK, query = "ler isso")),
                ) else problem(r.problem, r.detail, "ler isso")
            }
            Kind.QR -> ready(a.view(), camera = true, "ler qr") ?: when (val r = a.readQr()) {
                is GlassesResult.Ok -> qrReply(r.value, a.nfc)
                is GlassesResult.Fail -> if (r.problem == GlassesProblem.NOTHING_FOUND) Reply(
                    "Não achei QR na frente dos óculos. Olhe reto para ele, a um palmo de distância, e peça de novo.",
                    null, listOf(ChatAction("Ler QR de novo", ChatAction.Kind.ASK, query = "ler qr")),
                ) else problem(r.problem, r.detail, "ler qr")
            }
            Kind.IMPORT -> when (val r = a.importMeta()) {
                is GlassesResult.Ok -> {
                    val (n, before) = r.value
                    if (n == 0) Reply("Nada novo do Meta AI para trazer" + (if (before > 0) " ($before já estão no Cofre)." else ".") + " Abra o Meta AI uma vez para ele baixar o que está nos óculos e peça de novo.")
                    else Reply(
                        "Trouxe $n arquivo(s) dos óculos para o Cofre, cifrados e sem localização nas fotos." +
                            (if (before > 0) " $before já estavam lá." else "") +
                            " Os originais continuam no celular e no Meta AI: apague por lá se quiser que fiquem só no Cofre.",
                        null, listOf(ChatAction("Abrir as Gavetas", ChatAction.Kind.ASK, query = "abrir gavetas")),
                    )
                }
                is GlassesResult.Fail -> problem(r.problem, r.detail, "fotos do meta ai pro cofre")
            }
            Kind.QUIET_ON -> { a.setQuiet(true); Reply("Modo silencioso nos óculos ligado: com o som saindo por eles, troco a fala por um bip curto. A resposta continua escrita aqui.") }
            Kind.QUIET_OFF -> { a.setQuiet(false); Reply("Modo silencioso desligado: volto a falar pelos óculos.") }
            Kind.GUARD_ON -> { a.setGuard(true); Reply(
                "Modo guarda ligado ✓ Com os óculos conectados e o som saindo por eles, avisos médios e graves do Hélio (firewall, rede, rastreador, apps) viram uma frase curta no seu ouvido. " +
                    "Sem os óculos, fica só a notificação de sempre. Nada é gravado.",
            ) }
            Kind.GUARD_OFF -> { a.setGuard(false); Reply("Modo guarda desligado: os avisos voltam a ser só notificação.") }
        }
    }

    /** null = dá para seguir; senão, a resposta do que falta. [camera] = o pedido precisa da câmera (óculos conectados). */
    private fun ready(v: GlassesView, camera: Boolean, retry: String): Reply? {
        val miss = GlassesLogic.missing(v) ?: return if (camera && v.hot) problem(GlassesProblem.HOT, null, retry) else null
        // conferir o estado pede só o kit; abrir a câmera pede também os óculos conectados
        if (!camera && miss == GlassesProblem.NO_GLASSES) return null
        return problem(miss, null, retry)
    }

    private fun help() = Reply(
        "Com os óculos Ray-Ban Meta eu tiro foto direto para o Cofre, leio texto e QR (com o Pix conferido) e falo os avisos no seu ouvido. " +
            "A câmera só liga quando você pede; tudo é lido aqui no celular.",
        ChatCard(
            "Óculos", listOf(
                "tirar foto, foto em 3 segundos" to "foto direto no Cofre, sem localização",
                "ler isso" to "lê o texto à frente e fala no ouvido",
                "ler QR" to "lê o QR sem abrir; no Pix, recebedor, valor e chave",
                "fotos do Meta AI pro cofre" to "traz o que o Meta AI baixou dos óculos",
                "óculos conectados?, bateria dos óculos" to "estado e bateria",
                "modo guarda / modo silencioso nos óculos" to "avisos no ouvido / só bip",
                "registrar óculos, soltar óculos" to "registro no Meta AI / encerra a sessão",
            ), Tone.NEUTRAL, stacked = true,
        ),
    )

    private fun status(v: GlassesView): Reply {
        val miss = GlassesLogic.missing(v)
        val head = when (miss) {
            null -> "Óculos prontos ✓ ${v.name ?: "Ray-Ban Meta"} conectados" + (v.battery?.let { ", com $it% de bateria" } ?: "") + ". Peça \"tirar foto\", \"ler isso\" ou \"ler QR\"."
            else -> problemText(miss, null)
        }
        return Reply(head, ChatCard("Óculos", GlassesLogic.statusRows(v), if (miss == null) Tone.GOOD else Tone.NEUTRAL), problemActions(miss, null))
    }

    private fun battery(v: GlassesView): Reply = when {
        v.battery != null -> Reply("Os óculos estão com ${v.battery}% de bateria" + (if (v.charging == true) ", carregando." else "."))
        !v.connected -> Reply("Os óculos não estão conectados agora, então não sei a bateria. Abra as hastes e deixe perto do celular.")
        else -> Reply("Os óculos ainda não informaram a bateria. Ponha no rosto por uns segundos e pergunte de novo.")
    }

    private fun register(v: GlassesView): Reply {
        val before = listOf(GlassesProblem.OFF, GlassesProblem.NO_META_AI, GlassesProblem.NO_BLUETOOTH, GlassesProblem.NOT_READY)
        GlassesLogic.missing(v)?.takeIf { it in before }?.let { return problem(it, null, "registrar óculos") }
        if (v.registered) return Reply("O Hélio já está registrado no Meta AI ✓ Para tirar, use Meta AI › Configurações › Conexões de apps.")
        return problem(GlassesProblem.NOT_REGISTERED, null, null)
    }

    private fun readReply(text: String): Reply {
        val t = GlassesLogic.tidy(text)
        val msg = SafeCheck.message(text)
        val scam = msg.level == DocCheck.Level.BAD || msg.level == DocCheck.Level.WARN
        val why = (msg.findings.filter { it.level == DocCheck.Level.BAD || it.level == DocCheck.Level.WARN }.map { it.text } +
            msg.links.filter { it.level == DocCheck.Level.BAD || it.level == DocCheck.Level.WARN }.map { "Link suspeito: ${it.host}." }).distinct().take(2)
        return Reply(
            (if (scam) "⚠️ Cuidado: isso tem sinal de golpe. ${why.joinToString(" ")} " else "") + "Li: \"$t\"",
            null, listOf(ChatAction("Ler de novo", ChatAction.Kind.ASK, query = "ler isso")),
        )
    }

    private fun money(v: String): String = v.toBigDecimalOrNull()?.let { "R$ " + "%,.2f".format(java.util.Locale("pt", "BR"), it) } ?: v

    private fun qrReply(raw: String, nfc: NfcAccess): Reply {
        val read = GlassesLogic.readQr(raw)
        val again = listOf(ChatAction("Ler outro QR", ChatAction.Kind.ASK, query = "ler qr"))
        read.pix?.let { return pixReply(it, again) }
        val item = read.item ?: return Reply("Li um QR, mas não entendi o conteúdo.", null, again)
        val (shown, note, risk) = NfcSkill.describe(item, nfc)
        val head = when (risk) {
            2 -> "⛔ Não use esse QR. Li sem abrir nada, e o que ele faz tem cara de golpe."
            1 -> "⚠️ Li o QR sem abrir nada. Ele pede atenção antes de você seguir."
            else -> "✓ Li o QR sem abrir nada. Não achei nada de errado."
        }
        return Reply(
            head + (note?.let { " $it" } ?: "") + (item.warn?.takeIf { it != note }?.let { " $it" } ?: ""),
            ChatCard("QR · ${item.title}", listOf(item.title to shown), when (risk) { 2 -> Tone.BAD; 1 -> Tone.NEUTRAL; else -> Tone.GOOD }),
            again,
        )
    }

    private fun pixReply(p: PixInfo, again: List<ChatAction>): Reply {
        val warns = GlassesLogic.pixWarnings(p)
        val head = when {
            !p.crcOk -> "⛔ Não pague por esse QR."
            warns.isNotEmpty() -> "⚠️ Pix lido. Confira antes de pagar."
            else -> "✓ Pix lido sem abrir nada."
        }
        val rows = buildList {
            add("Recebedor" to (p.name ?: "não informado"))
            p.city?.let { add("Cidade" to it) }
            add("Valor" to (p.amount?.let { money(it) } ?: "você digita"))
            p.key?.let { add("Chave" to "$it (${p.keyKind ?: "chave"})") }
            p.description?.let { add("Descrição" to it) }
            p.txid?.let { add("Identificador" to it) }
            add("Tipo" to if (p.url != null) "dinâmico (link: ${p.url.take(60)})" else "estático")
            add("Conferência do QR" to if (p.crcOk) "ok" else "não bate ⛔")
        }
        return Reply(
            head + " " + (if (p.name != null) "Quem recebe: ${p.name}" + (p.amount?.let { ", ${money(it)}" } ?: "") + ". " else "") + warns.joinToString(" "),
            ChatCard("Pix", rows, if (!p.crcOk) Tone.BAD else if (warns.isEmpty()) Tone.GOOD else Tone.NEUTRAL),
            again,
        )
    }

    // ---------- o que falta ----------

    fun problemText(p: GlassesProblem, detail: String?): String = when (p) {
        GlassesProblem.OFF -> "O conector Óculos está desligado. Ligue na aba Conectores (pede a sua digital). Ele fala com os óculos só pelo Bluetooth, pelo kit oficial da Meta; a internet do Hélio não entra nisso."
        GlassesProblem.NO_META_AI -> "Não achei o app Meta AI neste celular. É por ele que os óculos pareiam e que o Hélio se registra."
        GlassesProblem.NO_BLUETOOTH -> "Para falar com os óculos eu preciso da permissão \"Dispositivos próximos\"."
        GlassesProblem.NOT_READY -> "O kit dos óculos não subiu" + (detail?.let { " ($it)" } ?: "") + ". Feche e abra o Hélio e peça de novo."
        GlassesProblem.NOT_REGISTERED -> "Falta registrar o Hélio no Meta AI (uma vez só). Antes, no Meta AI: Configurações › Informações do app, toque 5 vezes na versão e ligue o Modo desenvolvedor. " +
            "Depois toque em Registrar: o Meta AI abre, você confirma e volta para cá. Precisa de internet só nessa hora."
        GlassesProblem.NO_GLASSES -> "Os óculos não estão conectados ao celular agora. Abra as hastes, deixe perto e confira no Meta AI se eles aparecem conectados."
        GlassesProblem.CAMERA_PERMISSION -> "Falta liberar a câmera dos óculos para o Hélio. O Meta AI pergunta: \"permitir uma vez\" pede de novo da próxima vez; \"sempre\" não pergunta mais. O LED dos óculos acende quando a câmera liga."
        GlassesProblem.UPDATE -> "Os óculos (ou o app deles para o kit) pedem atualização no Meta AI antes de abrir a câmera para o Hélio."
        GlassesProblem.BUSY -> "Os óculos estão ocupados (outro pedido meu ou o Meta AI usando a câmera). Tente de novo em alguns segundos."
        GlassesProblem.TIMEOUT -> "Os óculos não responderam a tempo" + (detail?.let { " ($it)" } ?: "") + ". Confira se as hastes estão abertas e se o Meta AI mostra os óculos conectados."
        GlassesProblem.HOT -> "Os óculos estão quentes e limitaram a câmera. Deixe esfriar uns minutos e peça de novo."
        GlassesProblem.NOTHING_FOUND -> "Não achei nada para ler na frente dos óculos."
        GlassesProblem.VAULT -> "Não consegui guardar no Cofre" + (detail?.let { ": $it" } ?: "") + ". Nada ficou pela metade."
        GlassesProblem.NO_FILES -> "Para achar as fotos que o Meta AI trouxe dos óculos eu preciso do acesso aos arquivos (o mesmo da limpeza)."
        GlassesProblem.FAILED -> "Os óculos não conseguiram" + (detail?.let { ": $it" } ?: "") + "."
    }

    private fun problemActions(p: GlassesProblem?, retry: String?): List<ChatAction> = buildList {
        when (p) {
            GlassesProblem.OFF -> add(ChatAction("Abrir os Conectores", ChatAction.Kind.ASK, query = "abrir apis"))
            GlassesProblem.NO_META_AI -> add(ChatAction("Meta AI na Play Store", ChatAction.Kind.LINK, url = "https://play.google.com/store/apps/details?id=${GlassesLogic.META_AI_PKG}"))
            GlassesProblem.NO_BLUETOOTH -> add(ChatAction("Permitir", ChatAction.Kind.GLASSES, query = "bt:" + (retry ?: "óculos conectados?")))
            GlassesProblem.NOT_REGISTERED -> add(ChatAction("Registrar no Meta AI", ChatAction.Kind.GLASSES, query = "register"))
            GlassesProblem.CAMERA_PERMISSION -> add(ChatAction("Liberar a câmera dos óculos", ChatAction.Kind.GLASSES, query = "camera:" + (retry ?: "óculos conectados?")))
            GlassesProblem.UPDATE -> add(ChatAction("Atualizar no Meta AI", ChatAction.Kind.GLASSES, query = "update"))
            GlassesProblem.NO_FILES -> add(ChatAction("Permitir acesso", ChatAction.Kind.STORAGE))
            else -> Unit
        }
        // quem libera algo já refaz o pedido sozinho na volta; os outros ganham "Tentar de novo"
        val redoes = p == GlassesProblem.NO_BLUETOOTH || p == GlassesProblem.CAMERA_PERMISSION
        if (retry != null && p != null && !redoes && p != GlassesProblem.OFF && p != GlassesProblem.NO_META_AI) add(ChatAction("Tentar de novo", ChatAction.Kind.ASK, query = retry))
    }

    private fun problem(p: GlassesProblem, detail: String?, retry: String?): Reply = Reply(problemText(p, detail), null, problemActions(p, retry), failed = p == GlassesProblem.FAILED)
}
