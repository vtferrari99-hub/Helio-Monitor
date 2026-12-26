package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.BtDev
import com.coffeelabs.monitor.data.GattLogic
import com.coffeelabs.monitor.data.XrayReport

/** Raio-X Bluetooth visto pela conversa. */
class XrayAccess(
    /** Aparelhos pareados com este celular (null = falta a permissão "Dispositivos próximos"). */
    val paired: () -> List<BtDev>?,
    /** Conecta no aparelho pareado, lista os serviços e desconecta (uns segundos). */
    val scan: (BtDev) -> XrayReport,
)

/**
 * "raio-x bluetooth", "raio-x do ray-ban", depois da lista "raio-x do 2".
 * Só em aparelho pareado com este celular. O Hélio lista o que o aparelho oferece e lê o que ele diz de si;
 * não escreve nada nele. "Raio-X" de app ("o instagram é seguro?") e do sistema continuam com os donos de sempre.
 */
object XraySkill {
    const val TOPIC = "Raio-X Bluetooth"

    private val rx = Regex("\\braio[- ]?x\\b(?: (?:d[oae]s?|n[oa]s?|em|para))?(?: (?:meu|minha|aparelho|dispositivo))?\\s*(.*)$")

    private fun clean(raw: String) = HelioNorm.of(raw).replace(Regex("[!?.,;:\"]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** Mesma ordem sempre: conectados primeiro, depois por nome (é a ordem dos números da lista). */
    fun order(l: List<BtDev>): List<BtDev> = l.filter { it.bonded }.sortedWith(compareByDescending<BtDev> { it.connected }.thenBy { it.name.lowercase() }.thenBy { it.addr })

    private fun find(target: String, list: List<BtDev>): BtDev? {
        if (target.length < 3) return null
        val named = list.map { it to clean(it.name) }
        named.firstOrNull { it.second == target }?.let { return it.first }
        val word = Regex("\\b${Regex.escape(target)}\\b")
        return named.filter { word.containsMatchIn(it.second) }.singleOrNull()?.first
    }

    /** null = a frase não é comigo. [afterList] = a última resposta foi a lista de aparelhos do raio-X. */
    fun answer(raw: String, a: XrayAccess, afterList: Boolean): Reply? {
        val q = clean(raw)
        val m = rx.find(q) ?: return null
        val rest = m.groupValues[1].trim()
        val aboutBt = "bluetooth" in q
        val target = rest.replace("bluetooth", "").replace(Regex("^(?:d[oae]s?|n[oa]s?) "), "").trim()
        val number = target.toIntOrNull()
        // "raio-x do 2" só vale logo depois da lista; "raio-x do instagram" e "raio-x do aparelho" não são daqui
        if (!aboutBt && number != null && !afterList) return null
        val all = a.paired() ?: return if (aboutBt || afterList) Reply(
            "Para o raio-X eu preciso da permissão \"Dispositivos próximos\" (é ela que mostra os aparelhos pareados).",
            null, listOf(ChatAction("Permitir Bluetooth", ChatAction.Kind.BLUETOOTH)),
        ) else null
        val list = order(all)
        val pick = when {
            number != null -> list.getOrNull(number - 1) ?: return Reply("Não achei o aparelho $number na lista. Peça \"raio-x bluetooth\" para ver os números.")
            target.isNotEmpty() -> find(target, list) ?: return if (aboutBt) list(list, "Não achei \"$target\" entre os pareados.") else null
            !aboutBt && !afterList -> return null // "raio-x" solto é o do sistema
            else -> list.singleOrNull { it.connected } ?: return list(list, null)
        }
        return report(a.scan(pick))
    }

    private fun list(list: List<BtDev>, lead: String?): Reply {
        if (list.isEmpty()) return Reply("Não há aparelho Bluetooth pareado com este celular. O raio-X só funciona nos seus, já pareados.")
        return Reply(
            (lead?.let { "$it " } ?: "") + "Qual aparelho? Diga \"raio-x do 1\" ou o nome. Eu conecto, vejo o que ele oferece e desconecto; não mudo nada nele.",
            ChatCard("Raio-X Bluetooth", list.take(10).mapIndexed { i, d -> "${i + 1}. ${d.name}" to (if (d.connected) "conectado" else "pareado") + " · ${d.type}" }, Tone.NEUTRAL, limit = 6),
        )
    }

    fun report(r: XrayReport): Reply {
        if (r.services.isEmpty()) return Reply(
            "Não consegui o raio-X de ${r.name}: ${r.error ?: "ele não respondeu"}. Dica: o aparelho precisa estar ligado e perto.",
            null, listOf(ChatAction("Tentar de novo", ChatAction.Kind.ASK, query = "raio-x bluetooth")),
        )
        val (read, write, notify) = GattLogic.exposure(r)
        val vendor = GattLogic.vendorServices(r)
        val notes = buildList {
            if (GattLogic.actsAsKeyboard(r)) add("Ele se apresenta como teclado/mouse: normal em controles e teclados, estranho em fone ou lâmpada.")
            if (GattLogic.hasFirmwareUpdate(r)) add("Aceita atualização do programa interno pelo ar: mantenha o app do fabricante atualizado.")
            if (vendor > 0) add("$vendor serviço(s) próprio(s) do fabricante: não dá para saber o que fazem só de olhar.")
            r.error?.let { add("Atenção: $it.") }
        }
        val rows = GattLogic.facts(r) + r.services.take(12).map { s ->
            val w = s.chars.count { it.props and (GattLogic.WRITE or GattLogic.WRITE_NO_RESPONSE) != 0 }
            GattLogic.serviceName(s.uuid) to ("${s.chars.size} " + (if (s.chars.size == 1) "item" else "itens") + if (w > 0) ", $w aceita(m) escrita" else "")
        } + if (r.services.size > 12) listOf("… e mais ${r.services.size - 12} serviço(s)" to "") else emptyList()
        return Reply(
            "Raio-X de ${r.name}: ${r.services.size} serviço(s). Ele deixa ler $read ponto(s), escrever em $write e manda avisos por $notify. " +
                "Quem protege isso é o pareamento: só o seu celular tem a chave. Eu só olhei e já desconectei; não mudei nada. " + notes.joinToString(" "),
            ChatCard("Raio-X · ${r.name.take(24)}", rows, Tone.NEUTRAL, limit = 8),
        )
    }
}
