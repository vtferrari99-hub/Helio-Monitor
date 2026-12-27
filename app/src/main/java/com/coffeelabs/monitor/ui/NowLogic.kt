package com.coffeelabs.monitor.ui

import java.util.Calendar
import java.util.TimeZone

/**
 * O que o Hélio conta de relance na tela grande (2.6.0), sem Android, para dar para testar: o quadro "Agora" do chat
 * inicial e a linha de cada chat na lista fixa.
 *
 * Regra de segurança: aqui só entra situação (ligado, trancado, quantos). Nunca saldo, código, nome de app barrado,
 * nome da rede nem o que foi falado. O que só abre com a digital (Conectores, API, Gavetas, GitHub) diz só isso.
 */
object NowLogic {

    /** [alerts] null = ainda não li. [locked] = as memórias estão trancadas: os alertas não são contados. */
    data class Now(
        val ready: Boolean = false,
        val fwRunning: Boolean = false, val fwTotal: Boolean = false, val fwBlocked: Int = 0,
        val alerts: Int? = null, val alertAt: Long = 0L, val locked: Boolean = false,
        val battery: Int = -1, val charging: Boolean = false, val saving: Boolean = false,
        val net: HelioBarLogic.Net = HelioBarLogic.Net.NADA, val wifiOn: Boolean? = null,
    )

    enum class Go { FIREWALL, ALERTAS, BATERIA, REDE }

    /** GOOD = tudo certo; WARN = pede um olhar; BAD = sem proteção ou no fim; PLAIN = só informação. */
    enum class Tone { GOOD, WARN, BAD, PLAIN }

    /** Um cartão do quadro. [short] = o que cabe na faixa fina, durante a conversa. */
    data class Tile(val go: Go, val name: String, val value: String, val note: String, val short: String, val tone: Tone)

    /** A linha de um chat na lista. [warn] = em âmbar. */
    data class Line(val text: String, val warn: Boolean = false)

    fun apps(n: Int): String = when (n) { 0 -> "nenhum app barrado"; 1 -> "1 app barrado"; else -> "$n apps barrados" }

    fun toSee(n: Int): String = if (n == 0) "nada suspeito" else "$n para ver"

    /** "o último às 21h40", "o último foi ontem", "o último faz 5 dias" (vazio sem hora). */
    fun whenText(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        if (at <= 0L || at > now + 60_000L) return ""
        fun day(ms: Long): Long = Math.floorDiv(ms + zone.getOffset(ms), 86_400_000L)
        return when (val d = day(now) - day(at)) {
            0L -> Calendar.getInstance(zone).run {
                timeInMillis = at
                "o último às ${get(Calendar.HOUR_OF_DAY)}h${get(Calendar.MINUTE).toString().padStart(2, '0')}"
            }
            1L -> "o último foi ontem"
            else -> "o último faz $d dias"
        }
    }

    fun tiles(n: Now, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): List<Tile> = listOf(firewall(n), alerts(n, nowMs, zone), battery(n), net(n))

    private fun firewall(n: Now): Tile {
        val (value, note, tone) = when {
            !n.ready -> Triple("Lendo…", "", Tone.PLAIN)
            // parado com apps marcados: eles estão com internet, e o quadro não pode dizer o contrário
            !n.fwRunning && (n.fwBlocked > 0 || n.fwTotal) -> Triple("Desligado", "sem proteção agora", Tone.BAD)
            !n.fwRunning -> Triple("Desligado", "toque para ligar", Tone.PLAIN)
            n.fwTotal -> Triple("Geral", "tudo travado, menos o Hélio", Tone.WARN)
            else -> Triple("Ligado", apps(n.fwBlocked), Tone.GOOD)
        }
        return Tile(Go.FIREWALL, "Firewall", value, note, if (n.ready) value else "…", tone)
    }

    private fun alerts(n: Now, nowMs: Long, zone: TimeZone): Tile = when {
        n.locked -> Tile(Go.ALERTAS, "Alertas", "Trancado", "abre com a digital", "Trancado", Tone.PLAIN)
        n.alerts == null -> Tile(Go.ALERTAS, "Alertas", "Lendo…", "", "…", Tone.PLAIN)
        n.alerts == 0 -> Tile(Go.ALERTAS, "Alertas", "Nenhum", "nada suspeito", "0", Tone.GOOD)
        else -> Tile(Go.ALERTAS, "Alertas", toSee(n.alerts), whenText(n.alertAt, nowMs, zone).ifEmpty { "esperando você decidir" }, "${n.alerts}", Tone.WARN)
    }

    private fun battery(n: Now): Tile {
        val low = HelioBarLogic.low(n.battery, n.charging)
        val value = if (n.battery < 0) "Lendo…" else "${n.battery}%"
        val note = when {
            n.battery < 0 -> ""
            n.charging -> "carregando"
            n.saving -> "economia ligada"
            low -> "hora de carregar"
            else -> "economia desligada"
        }
        return Tile(Go.BATERIA, "Bateria", value, note, if (n.battery < 0) "…" else value, if (n.battery < 0) Tone.PLAIN else if (low) Tone.BAD else Tone.GOOD)
    }

    private fun net(n: Now): Tile = when (n.net) {
        HelioBarLogic.Net.WIFI -> Tile(Go.REDE, "Rede", "Wi-Fi", "conectado", "Wi-Fi", Tone.PLAIN)
        HelioBarLogic.Net.DADOS -> Tile(Go.REDE, "Rede", "Móvel", if (n.wifiOn == false) "Wi-Fi desligado" else "fora do Wi-Fi", "Móvel", Tone.PLAIN)
        HelioBarLogic.Net.NADA -> Tile(Go.REDE, "Rede", "Sem rede", if (n.wifiOn == false) "Wi-Fi desligado" else "sem internet agora", "Sem rede", if (n.ready) Tone.WARN else Tone.PLAIN)
    }

    /**
     * 2.9.0: os cartões ficaram estreitos (98 dp), então o texto é encurtado sem mudar o que ele diz:
     * "2 apps barrados" → "2 barrados", "economia desligada" → "economia off"…
     */
    fun compact(text: String): String = when {
        text == "nenhum app barrado" -> "nada barrado"
        text.endsWith(" app barrado") -> text.removeSuffix(" app barrado") + " barrado"
        text.endsWith(" apps barrados") -> text.removeSuffix(" apps barrados") + " barrados"
        text == "nada suspeito" -> "tudo certo"
        text == "sem proteção agora" -> "sem proteção"
        text == "toque para ligar" -> "toque aqui"
        text == "tudo travado, menos o Hélio" -> "tudo travado"
        text == "esperando você decidir" -> "a decidir"
        text == "abre com a digital" -> "pede digital"
        text == "economia ligada" -> "economia"
        text == "economia desligada" -> "sem economia"
        text == "hora de carregar" -> "carregar já"
        text == "Wi-Fi desligado" -> "Wi-Fi off"
        text == "sem internet agora" -> "sem internet"
        text.startsWith("o último ") -> text.removePrefix("o último ").removePrefix("foi ")
        else -> text
    }

    /** O que os cofres dizem na lista: aberto agora ou não. */
    data class Locks(val wallet: Boolean = false, val hidden: Boolean = true, val vault: Boolean = false)

    /** A linha do chat [key] ("chat:firewall", "vault"…); null = só o nome. [mood] = o estado do Hélio, [moodWarn] = pede atenção. */
    fun line(key: String, n: Now, locks: Locks, mood: String = "", moodWarn: Boolean = false): Line? = when (key) {
        ChatsLogic.HELIO_KEY -> mood.ifBlank { null }?.let { Line(it, moodWarn) }
        "chat:firewall" -> when {
            !n.ready -> null
            !n.fwRunning -> if (n.fwBlocked > 0 || n.fwTotal) Line("desligado: sem proteção", true) else Line("desligado")
            n.fwTotal -> Line("bloqueio geral", true)
            else -> Line("ligado · ${apps(n.fwBlocked)}")
        }
        "chat:alertas" -> if (n.locked || n.alerts == null) null else Line(toSee(n.alerts), n.alerts > 0)
        "chat:wallet" -> Line(if (!locks.wallet) "trancada" else if (locks.hidden) "valores escondidos" else "aberta agora")
        "chat:casa" -> if (n.ready && n.net != HelioBarLogic.Net.WIFI) Line("fora do Wi-Fi") else null
        "vault" -> Line(if (locks.vault) "abertas agora" else "trancadas")
        "apis" -> Line("abre com a digital")
        else -> null
    }

    /** O número em cima do ícone (null = nada). Só os alertas têm. */
    fun badge(key: String, n: Now): String? =
        if (key != "chat:alertas" || n.locked || (n.alerts ?: 0) <= 0) null else if (n.alerts!! > 9) "9+" else "${n.alerts}"

    /** O estado do Hélio sem o "atento: " na frente (na lista não cabe). */
    fun mood(label: String): String = label.removePrefix("atento: ").removePrefix("atenção: ")
}
