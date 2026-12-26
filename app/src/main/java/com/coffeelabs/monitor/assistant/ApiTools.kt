package com.coffeelabs.monitor.assistant

/**
 * Aba APIs: digital para entrar, diário de chamadas e faxina dos conectores parados.
 * Lógica pura (sem Android), para dar para testar.
 */
object ApiTools {
    /** Sem tocar na aba por esse tempo, ela tranca (mesmo com o Hélio aberto). */
    const val LOCK_MS = 2 * 60_000L
    /** Depois de chamar a porta de um app (que abre outro app), sair do Hélio não tranca por esse tempo. */
    const val CALL_GRACE_MS = 60_000L
    /** Conector ligado e sem uso há esse tempo entra na faxina. */
    const val IDLE_MS = 30 * 86_400_000L

    /** Nunca entram na faxina: atualização (segurança) e backups (desligar pararia o backup sem você ver). */
    val KEEP_ON = setOf("ATUALIZACAO", "DRIVE", "GAVETAS")

    fun idleLock(now: Long, lastTouch: Long, busy: Boolean): Boolean = !busy && now - lastTouch >= LOCK_MS

    /** Sair do Hélio tranca a aba, menos logo depois de chamar a porta de um app (ela abre o outro app). */
    fun lockOnLeave(now: Long, lastCall: Long): Boolean = now - lastCall >= CALL_GRACE_MS

    /**
     * Conectores ligados e parados há 30 dias. [last] = último uso por conector (id → hora), [base] = desde quando
     * dá para saber (ligou ou o Hélio começou a anotar). Sem dado nenhum, não entra: melhor não desligar no escuro.
     */
    fun idle(items: List<NetItem>, last: Map<String, Long>, base: Map<String, Long>, now: Long): List<NetItem> =
        items.filter { i ->
            if (!i.on || i.id in KEEP_ON) return@filter false
            val known = maxOf(last[i.id] ?: 0L, base[i.id] ?: 0L)
            known > 0 && now - known >= IDLE_MS
        }

    /** Uma linha do diário. */
    data class Line(val time: Long, val ok: Boolean, val title: String, val detail: String)

    /** Chamada de porta de app (Validar app). [why] = motivo quando falhou. */
    data class DoorCall(val time: Long, val app: String, val door: String, val ok: Boolean, val why: String?)

    /** Junta as chamadas da internet do Hélio e as portas de apps, do mais novo ao mais velho. */
    fun diary(log: List<NetLog>, doors: List<DoorCall>, max: Int = 40): List<Line> {
        val a = log.map { Line(it.time, it.blocked == null, it.conn, if (it.blocked == null) it.host else "barrado: ${it.blocked}") }
        val b = doors.map { Line(it.time, it.ok, "${it.app} (porta do app)", it.door + (it.why?.let { w -> " · $w" } ?: "")) }
        return (a + b).sortedByDescending { it.time }.take(max)
    }

    // ---------- guardar as chamadas de portas (últimos 7 dias, até 100) ----------
    private const val KEEP_MS = 7 * 86_400_000L
    private fun clean(s: String, n: Int) = s.replace(Regex("[\\t\\n\\r]"), " ").trim().take(n)

    fun addDoor(list: List<DoorCall>, c: DoorCall): List<DoorCall> =
        (list.filter { c.time - it.time in 0..KEEP_MS } + c).takeLast(100)

    fun encodeDoors(list: List<DoorCall>): String =
        list.takeLast(100).joinToString("\n") { "${it.time}\t${clean(it.app, 60)}\t${clean(it.door, 80)}\t${if (it.ok) 1 else 0}\t${clean(it.why.orEmpty(), 120)}" }

    fun decodeDoors(s: String?, now: Long): List<DoorCall> = s.orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t')
        if (p.size != 5) return@mapNotNull null
        DoorCall(p[0].toLongOrNull() ?: return@mapNotNull null, p[1], p[2], p[3] == "1", p[4].ifBlank { null })
    }.filter { now - it.time in 0..KEEP_MS }
}
