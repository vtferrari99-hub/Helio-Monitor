package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.control.DeviceControl
import com.coffeelabs.monitor.data.FixAction

/**
 * O Hélio mexe direto (sem abrir Configurações): "brilho 40%", "diminui o brilho",
 * "brilho automático", "tela apagar em 1 minuto", "liga a lanterna", "volume 60",
 * "modo vibrar", "não perturbe". Wi-Fi/NFC/internet: o Android só deixa abrir o
 * painel rápido por cima do Hélio.
 */
object ControlSkill {

    private val number = Regex("(\\d{1,3})")

    fun matches(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        return has("brilho", "lanterna", "flash", "volume", "nao perturbe", "nao incomodar", "modo vibrar", "vibracao", "no vibrar", "modo silencioso", "helio toque", "toque de helio", "toque automatico", "tocar nos ajustes") ||
            (has("bluetooth") && has("lig", "ativ", "acende", "apaga") && !has("aviso", "avise", "notifica")) ||
            (has("bloqueador automatico", "auto blocker") && has("liga", "desliga", "ativa", "desativa", "religa")) ||
            (has("tela") && has("apagar", "apaga", "desligar", "desliga", "tempo limite") && number.containsMatchIn(q)) ||
            (has("wi-fi", "nfc") && has("lig", "ativ", "conecta", "troca") && !has("segur", "valid", "verific", "analis")) ||
            (has("internet", "dados moveis") && has("liga", "desliga", "ativa", "desativa", "corta", "cortar")) ||
            isOpen(q)
    }

    /** "abrir wifi", "mostra o bluetooth", "configurações do nfc": abre o painel, sem ligar nem desligar. */
    fun isOpen(q: String): Boolean {
        fun has(vararg w: String) = w.any { it in q }
        return has("wi-fi", "bluetooth", "nfc") &&
            Regex("\\b(abr[aei]r?|abre|abri|mostr[ae]r?|painel|configurac\\w*|ajustes?|entrar|entra)\\b").containsMatchIn(q) &&
            !has("lig", "ativ", "apaga", "segur", "valid", "verific", "analis", "grafico", "historico", "consumo", "aviso", "avise", "notifica")
    }

    private fun pct(q: String): Int? = number.find(q)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..100 }

    private var touch = false

    private fun needWrite() = Reply(
        "Para eu mexer no brilho e no tempo da tela direto daqui, o Android pede uma autorização uma única vez." +
            if (touch) " Eu ligo para você: confirme com sua digital." else " Toque abaixo, ligue \"Hélio\" e volte que eu faço.",
        null,
        listOf(if (touch) ChatAction("Autorizar (uma vez)", ChatAction.Kind.TOUCH, query = "WRITE_SETTINGS") else ChatAction("Autorizar (uma vez)", ChatAction.Kind.FIX, fix = FixAction.WRITE_SETTINGS)),
        autoTouch = if (touch) "WRITE_SETTINGS" else null,
    )

    /** Liga/desliga pelo Hélio Toque (com digital) ou, sem ele, abre o painel rápido. */
    private fun toggle(what: String, task: String, fallback: FixAction): Reply =
        if (touch) Reply("Vou $what nas Configurações por você. Confirme com sua digital ou PIN.", null, listOf(ChatAction("Aprovar", ChatAction.Kind.TOUCH, query = task)), autoTouch = task)
        else Reply("O Android não deixa app fazer isso sozinho. Abri o painel aqui por cima: é só tocar. Se quiser que eu toque por você, diga \"ativar Hélio Toque\".", autoFix = fallback)

    fun answer(q: String, d: DeviceControl, touchOn: Boolean = false): Reply {
        touch = touchOn
        fun has(vararg w: String) = w.any { it in q }
        val off = has("deslig", "apaga", "desativ", "tira", "sem ")
        return when {
            // ---------- só abrir (sem ligar/desligar) ----------
            isOpen(q) -> when {
                has("bluetooth") -> Reply("Abri o Bluetooth para você. Quando terminar, é só voltar aqui.", autoFix = FixAction.BLUETOOTH_SETTINGS)
                has("nfc") -> Reply("Abri o painel do NFC aqui por cima.", autoFix = FixAction.NFC_PANEL)
                else -> Reply("Abri o painel do Wi-Fi aqui por cima: dá para ligar, desligar ou escolher a rede.", autoFix = FixAction.WIFI_PANEL)
            }
            // ---------- Hélio Toque ----------
            // cortina: mostrar ou esconder as telas em que o Hélio Toque mexe
            has("helio toque", "toque de helio", "toque automatico") && has("mostr", "visivel", "ver o que", "sem cortina", "tira a cortina", "tirar a cortina", "quero ver") -> {
                d.setTouchCurtain(false)
                Reply("Combinado: no Hélio Toque você vai ver as telas em que eu mexo, sem a cortina por cima. Para voltar: \"hélio toque em segundo plano\".")
            }
            has("helio toque", "toque de helio", "toque automatico") && has("cortina", "escond", "segundo plano", "so o helio", "por baixo", "sem mostrar") -> {
                d.setTouchCurtain(true)
                Reply("Pronto: enquanto eu toco em outro app, a tela continua sendo o Hélio, mostrando o passo em que estou e o botão Cancelar. Se o Android pedir PIN ou digital, eu saio da frente.")
            }
            has("helio toque", "toque de helio", "toque automatico", "tocar nos ajustes") -> if (touchOn) Reply(
                "Hélio Toque está ligado ✓ Eu posso desligar/religar o Bloqueador automático, Wi-Fi, Bluetooth e NFC, liberar permissões do próprio Hélio e bloquear aparelho no app Deco, sempre com sua digital antes e conferindo cada tela antes de tocar. Só enxergo as Configurações e o app Deco.",
                null, listOf(ChatAction("Desligar Hélio Toque", ChatAction.Kind.FIX, fix = FixAction.ACCESSIBILITY)),
            ) else touchSetup()
            // ---------- Bloqueador automático e Bluetooth ----------
            has("bloqueador automatico", "auto blocker") -> if (off) toggle("desligar o Bloqueador automático", "AUTO_BLOCKER_OFF", FixAction.SECURITY)
            else toggle("religar o Bloqueador automático", "AUTO_BLOCKER_ON", FixAction.SECURITY)
            // Bluetooth: pop-up do Android para você confirmar (igual ao Wi-Fi)
            has("bluetooth") -> when {
                !d.btAllowed() -> Reply(
                    "Para eu ${if (off) "desligar" else "ligar"} o Bluetooth por aqui, o Android pede a permissão \"Dispositivos próximos\" (uma vez). Toque em Permitir e me peça de novo.",
                    null, listOf(ChatAction("Permitir", ChatAction.Kind.BLUETOOTH)),
                )
                d.btOn() == !off -> Reply("O Bluetooth já está ${if (off) "desligado" else "ligado"}. ✓")
                else -> Reply(
                    "Pedi ao Android para ${if (off) "desligar" else "ligar"} o Bluetooth: confirme no aviso que apareceu.",
                    autoFix = if (off) FixAction.BT_DISABLE else FixAction.BT_ENABLE,
                )
            }
            // ---------- lanterna ----------
            has("lanterna", "flash") -> if (d.torch(!off)) Reply(if (off) "Lanterna apagada. 🔦" else "Lanterna acesa! 🔦 Diga \"apaga a lanterna\" quando quiser.")
            else Reply("Não consegui mexer na lanterna agora (a câmera pode estar em uso).")

            // ---------- brilho ----------
            has("brilho") -> when {
                !d.canWrite() -> needWrite()
                has("automatic") -> if (d.setAutoBrightness(!off)) Reply(if (off) "Brilho automático desligado." else "Brilho automático ligado ✓: a tela se ajusta à luz do ambiente.") else needWrite()
                else -> {
                    val now = d.brightness().coerceAtLeast(0)
                    val target = pct(q) ?: when {
                        has("maximo", "todo", "100") -> 100
                        has("minimo") -> 5
                        has("aumenta", "mais", "sobe", "aumentar") -> (now + 20).coerceAtMost(100)
                        has("diminui", "abaixa", "menos", "baixa", "diminuir") -> (now - 20).coerceAtLeast(5)
                        else -> null
                    }
                    if (target == null) Reply("O brilho está em $now%${if (d.autoBrightness()) " (automático)" else ""}. Diga, por exemplo, \"brilho 40%\" ou \"diminui o brilho\".")
                    else if (d.setBrightness(target)) Reply("Brilho em $target% ✓" + if (target >= 80) " Brilho alto gasta mais bateria." else "")
                    else needWrite()
                }
            }

            // ---------- tempo para apagar a tela ----------
            has("tela") && has("apagar", "apaga", "desligar", "desliga", "tempo limite") -> {
                if (!d.canWrite()) return needWrite()
                val n = number.find(q)!!.groupValues[1].toInt()
                val ms = if (has("minuto")) n * 60_000 else n * 1000
                if (d.setTimeout(ms)) Reply("Pronto ✓ A tela apaga depois de ${if (ms >= 60_000) "${ms / 60_000} min" else "${ms / 1000} s"} sem uso. Tempo curto ajuda a bateria e a segurança.")
                else needWrite()
            }

            // ---------- Não perturbe ----------
            has("nao perturbe", "nao incomodar", "modo silencioso") -> when {
                !d.dndAllowed() -> Reply(
                    "Para ligar o Não perturbe por aqui, o Android pede uma autorização uma única vez. Toque abaixo, ligue \"Hélio\" e volte.",
                    null, listOf(ChatAction("Autorizar (uma vez)", ChatAction.Kind.FIX, fix = FixAction.DND_ACCESS)),
                )
                d.setDnd(!off) -> Reply(if (off) "Não perturbe desligado. 🔔" else "Não perturbe ligado 🌙 Só chamadas e alarmes importantes passam.")
                else -> Reply("Não consegui mudar o Não perturbe agora.")
            }

            // ---------- vibrar ----------
            has("vibrar", "vibracao") -> if (d.vibrate(!off)) Reply(if (off) "Som normal de volta. 🔔" else "Modo vibrar ligado 📳") else Reply("O Android não deixou mudar agora; tente pelos botões de volume.")

            // ---------- volume ----------
            has("volume") -> {
                val s = when {
                    has("toque", "campainha", "ligacao", "chamada") -> DeviceControl.Stream.RING
                    has("alarme", "despertador") -> DeviceControl.Stream.ALARM
                    has("notifica") -> DeviceControl.Stream.NOTIF
                    else -> DeviceControl.Stream.MEDIA
                }
                val now = d.volume(s)
                val target = pct(q) ?: when {
                    has("maximo", "todo") -> 100
                    has("mudo", "zero", "minimo") -> 0
                    has("aumenta", "mais", "sobe", "aumentar") -> (now + 20).coerceAtMost(100)
                    has("diminui", "abaixa", "menos", "baixa", "diminuir") -> (now - 20).coerceAtLeast(0)
                    else -> null
                }
                if (target == null) Reply("Volume de ${s.nome} em $now%. Diga \"volume 60\" ou \"aumenta o volume do toque\".")
                else if (d.setVolume(s, target)) Reply("Volume de ${s.nome} em $target% ✓")
                else Reply("O Android não deixou mudar esse volume agora (o Não perturbe pode estar ligado).")
            }

            // ---------- Wi-Fi / NFC / internet: painel rápido por cima ----------
            // Wi-Fi e NFC: o painel rápido do Android, por cima do Hélio (funciona sempre, sem acessibilidade)
            has("nfc") -> Reply("Abri o painel do NFC aqui por cima: é só tocar para ${if (off) "desligar" else "ligar"}.", autoFix = FixAction.NFC_PANEL)
            has("wi-fi") -> if (d.wifiOn() == !off) Reply("O Wi-Fi já está ${if (off) "desligado" else "ligado"}. ✓")
            else Reply("Abri o painel do Wi-Fi aqui por cima: é só tocar para ${if (off) "desligar" else "ligar"}.", autoFix = FixAction.WIFI_PANEL)
            else -> Reply("O Android não deixa app cortar a internet sozinho. Abri o painel rápido aqui por cima: é só tocar.", autoFix = FixAction.INTERNET_PANEL)
        }
    }

    /** Como ligar o Hélio Toque (uma vez). */
    fun touchSetup(): Reply = Reply(
        "Com o Hélio Toque, eu toco nos botões das Configurações por você, sem você sair daqui. Travas: só enxergo as Configurações, só faço ações da minha lista e cada ação pede sua digital ou PIN antes. Para ligar (uma vez):\n1. Toque em \"Liberar\" → ⋮ (canto de cima) → \"Permitir configurações restritas\" (se aparecer).\n2. Toque em \"Ativar\" → Apps instalados → Hélio Toque → ligar.",
        ChatCard("Hélio Toque", listOf("Enxerga" to "só as Configurações", "Age" to "só quando você pede", "Aprovação" to "digital ou PIN", "Trava do Hélio" to "desliga na hora"), Tone.GOOD),
        listOf(
            ChatAction("Liberar", ChatAction.Kind.FIX, fix = FixAction.APP_DETAILS, pkg = "self"),
            ChatAction("Ativar", ChatAction.Kind.FIX, fix = FixAction.ACCESSIBILITY),
        ),
    )
}
