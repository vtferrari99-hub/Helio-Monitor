package com.coffeelabs.monitor.ui

import com.coffeelabs.monitor.util.Fmt
import kotlin.math.abs

/**
 * As contas do quadro "Velocidade de carga" ao vivo (1.79.0), sem Android, para dar para testar. O quadro relê a bateria
 * a cada segundo, desenha a energia correndo do carregador até a bateria (mais rápida com mais corrente) e guarda o
 * último minuto num gráfico pequeno. Nada é guardado depois que a conversa fecha.
 */
object ChargeLiveLogic {

    /** Uma leitura da bateria. [ma] positivo = entrando. [capMah] = capacidade estimada (pode faltar). */
    data class Now(
        val charging: Boolean,
        val ma: Int?,
        val watts: Double?,
        val level: Int,
        val capMah: Double?,
        val fullInMs: Long?,
    )

    /** Quantos % por hora a corrente dá, pela capacidade. */
    fun pctPerHour(ma: Int?, capMah: Double?): Double? =
        if (ma == null || capMah == null || capMah <= 0.0) null else abs(ma) / capMah * 100.0

    /** Quanto falta para encher: o do Android, ou a conta pelo ritmo de agora. */
    fun fullIn(n: Now): Long? {
        n.fullInMs?.takeIf { it > 0 }?.let { return it }
        val rate = pctPerHour(n.ma, n.capMah)?.takeIf { it > 0.5 } ?: return null
        val left = (100 - n.level).coerceAtLeast(0)
        return (left / rate * 3_600_000).toLong()
    }

    /** As linhas do quadro. */
    fun rows(n: Now): List<Pair<String, String>> = buildList {
        if (n.charging) {
            add("Entrando agora" to (n.ma?.let { "${it.coerceAtLeast(0)} mA" } ?: "—"))
            n.watts?.let { add("Potência" to "${Fmt.dec(it, 2)} W") }
            pctPerHour(n.ma, n.capMah)?.let { add("Subindo" to "${Fmt.dec(it, 1)} %/h") }
            add("Bateria" to "${n.level}%")
            if (n.level >= 100) add("Cheia em" to "já está cheia")
            else fullIn(n)?.let { add("Cheia em" to Fmt.duration(it)) }
        } else {
            add("Carregador" to "desconectado")
            n.ma?.let { add("Saindo agora" to "${abs(it)} mA") }
            add("Bateria" to "${n.level}%")
        }
    }

    /** Velocidade da energia correndo no desenho: voltas por segundo (parada sem carregar). */
    fun speed(n: Now): Float {
        if (!n.charging) return 0f
        val ma = (n.ma ?: 0).coerceAtLeast(0)
        return (0.25f + ma / 2500f).coerceIn(0.25f, 2.2f)
    }

    /** Guarda o último minuto (uma leitura por segundo). */
    fun push(history: List<Int>, ma: Int?, max: Int = 60): List<Int> = (history + (ma?.coerceAtLeast(0) ?: 0)).takeLast(max)

    /** Para o leitor de tela. */
    fun spoken(n: Now): String = "Velocidade de carga ao vivo. " + rows(n).joinToString(". ") { "${it.first}: ${it.second}" }
}
