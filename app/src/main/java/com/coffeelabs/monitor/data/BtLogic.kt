package com.coffeelabs.monitor.data

/** Um aparelho Bluetooth do jeito que o Hélio mostra. [since] = quando conectou (0 = não está conectado). */
data class BtDev(
    val addr: String,
    val name: String,
    val type: String,
    val bonded: Boolean,
    val connected: Boolean,
    val known: Boolean,
    val since: Long = 0L,
)

/** Retrato do Bluetooth agora. */
data class BtView(
    val enabled: Boolean,
    /** Permissão "Dispositivos próximos" (sem ela o Android não mostra os aparelhos). */
    val allowed: Boolean,
    val items: List<BtDev>,
    /** Aviso de aparelho novo ligado? */
    val notifyOn: Boolean,
) {
    val connected: List<BtDev> get() = items.filter { it.connected }
    val bonded: List<BtDev> get() = items.filter { it.bonded }
}

/** Regras da validação do Bluetooth. Lógica pura (sem Android). */
object BtLogic {
    /** Tipos que, desconhecidos e conectados, podem mexer no celular (trocar arquivos, digitar). */
    val SENSITIVE = setOf("computador", "celular", "teclado/mouse")

    /** Muitos pareamentos antigos: cada um é uma porta que pode reconectar sem pedir. */
    const val MANY_BONDED = 12

    /** Conectados primeiro, desconhecidos antes, depois por nome. */
    fun order(items: List<BtDev>): List<BtDev> =
        items.sortedWith(compareByDescending<BtDev> { it.connected }.thenBy { it.known }.thenBy { it.name.lowercase() })

    /** Pontos de atenção, do mais grave para o mais leve. */
    fun alerts(v: BtView): List<String> {
        if (!v.enabled) return emptyList()
        val out = ArrayList<String>()
        v.connected.filter { !it.known && it.type in SENSITIVE }.forEach { out += "⚠️ ${it.type.replaceFirstChar { c -> c.uppercase() }} que você ainda não confirmou está conectado: ${it.name}. Se não for seu, desconecte e remova o pareamento." }
        v.connected.filter { !it.known && it.type !in SENSITIVE }.forEach { out += "${it.name} está conectado e ainda não foi confirmado como seu." }
        if (v.bonded.size > MANY_BONDED) out += "Há ${v.bonded.size} aparelhos pareados. Remover os que você não usa mais diminui as portas de entrada."
        if (!v.notifyOn) out += "O aviso de aparelho novo está desligado."
        return out
    }

    /** Endereço encurtado para mostrar (os dois últimos pares), sem expor o endereço inteiro. */
    fun shortAddr(addr: String): String = addr.split(':').takeLast(2).joinToString(":").ifEmpty { addr }

    /** Conectado há quanto tempo, em palavras curtas. */
    fun age(since: Long, now: Long): String {
        if (since <= 0) return ""
        val m = ((now - since) / 60_000L).coerceAtLeast(0)
        return when {
            m < 1 -> "agora"
            m < 60 -> "há $m min"
            m < 60 * 24 -> "há ${m / 60} h"
            else -> "há ${m / (60 * 24)} dia(s)"
        }
    }
}
