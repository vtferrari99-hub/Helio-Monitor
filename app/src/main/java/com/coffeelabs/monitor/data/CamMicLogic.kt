package com.coffeelabs.monitor.data

/**
 * Câmera e microfone escondidos. Lógica pura (sem Android), para dar para testar.
 *
 * O Android avisa quando a câmera fica ocupada e quando alguém está gravando áudio (não diz quem).
 * O Hélio junta com: tela acesa ou apagada, ligação em andamento e o app que está na tela.
 *  - tela apagada e sem ligação → 🚨 alguém usou escondido;
 *  - tela acesa, mas o app da tela não tem permissão de câmera/microfone → ⚠️ outro app, em segundo plano;
 *  - o resto é uso normal (só fica no histórico).
 */
object CamMicLogic {
    enum class Kind(val label: String) { CAMERA("câmera"), MIC("microfone") }

    data class Moment(
        val screenOn: Boolean,
        val inCall: Boolean,
        /** App que está na tela (null = não sabe). */
        val fgLabel: String?,
        /** O app da tela tem a permissão (null = não sabe). */
        val fgHasPerm: Boolean?,
    )

    enum class Level { NORMAL, WARN, BAD }

    fun judge(m: Moment): Level = when {
        m.inCall -> Level.NORMAL
        !m.screenOn -> Level.BAD
        m.fgHasPerm == false -> Level.WARN
        else -> Level.NORMAL
    }

    fun title(k: Kind, l: Level): String = when (l) {
        Level.BAD -> "🚨 ${k.label.replaceFirstChar { it.uppercase() }} ligou com a tela apagada"
        Level.WARN -> "⚠️ ${k.label.replaceFirstChar { it.uppercase() }} usado por um app em segundo plano"
        Level.NORMAL -> "${k.label.replaceFirstChar { it.uppercase() }} em uso"
    }

    fun text(k: Kind, l: Level, m: Moment): String = when (l) {
        Level.BAD -> "O ${k.label} começou a ser usado com a tela apagada e sem ligação. O Android não diz qual app foi. " +
            "Veja os apps que rodaram escondido agora na aba Segundo plano."
        Level.WARN -> "Você estava no ${m.fgLabel ?: "celular"}, que não tem permissão de ${k.label}. Outro app, fora da tela, ligou o ${k.label}."
        Level.NORMAL -> "${k.label.replaceFirstChar { it.uppercase() }} usado" + (m.fgLabel?.let { " com $it na tela" } ?: "") + "."
    }

    /** Um aviso por tipo a cada 10 min (a câmera liga e desliga várias vezes seguidas). */
    const val COOLDOWN_MS = 10 * 60_000L
    fun cooled(last: Long, now: Long): Boolean = now - last >= COOLDOWN_MS

    /**
     * Gravações de áudio que contam: tira a do próprio Hélio ("Ei, Hélio" ligado ocupa uma) e a escuta de palavra
     * de ativação do sistema ([hotword]).
     */
    fun foreignRecordings(total: Int, hotword: Int, helioListening: Boolean): Int =
        (total - hotword - if (helioListening) 1 else 0).coerceAtLeast(0)

    // ---------- histórico (últimos 7 dias, até 100) ----------
    data class Event(val time: Long, val kind: Kind, val level: Level, val fg: String?)

    fun encode(list: List<Event>): String = list.takeLast(100).joinToString("\n") { "${it.time}\t${it.kind.name}\t${it.level.name}\t${clean(it.fg)}" }

    fun decode(s: String?, now: Long = System.currentTimeMillis()): List<Event> = s.orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 3) return@mapNotNull null
        val t = p[0].toLongOrNull() ?: return@mapNotNull null
        val k = runCatching { Kind.valueOf(p[1]) }.getOrNull() ?: return@mapNotNull null
        val lv = runCatching { Level.valueOf(p[2]) }.getOrNull() ?: return@mapNotNull null
        Event(t, k, lv, p.getOrNull(3)?.ifBlank { null })
    }.filter { now - it.time in 0..7 * 86_400_000L }

    private fun clean(s: String?) = s.orEmpty().replace(Regex("[\\t\\n\\r]"), " ").take(60)
}
