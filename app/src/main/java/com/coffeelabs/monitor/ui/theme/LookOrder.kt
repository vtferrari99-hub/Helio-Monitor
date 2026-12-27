package com.coffeelabs.monitor.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * A ordem do botão de visual (1.88.0), arrumada no chat Fundos. Sem Android, para dar para testar.
 * - A ordem é a lista dos seis visuais; os "pulados" ficam na lista mas o botão passa por cima deles.
 * - Sempre ficam pelo menos [MIN_ON] ligados, para o botão ter para onde ir.
 * - Sem nada guardado vale a ordem de sempre: dia → anoitecer → noite → espaço → chuva → buraco negro → sua foto.
 * - 2.10.0: "Sua foto" só vale com uma imagem escolhida. Sem imagem ela fica em [State.gone]: o botão passa por cima
 *   e ela não conta para os [MIN_ON] ligados (com ou sem imagem), para o botão nunca ficar sem ter para onde ir.
 */
object LookOrder {

    const val MIN_ON = 2
    val DEFAULT: List<ThemeLook> = ThemeLook.values().toList()

    data class State(val order: List<ThemeLook> = DEFAULT, val off: Set<ThemeLook> = emptySet(), val gone: Set<ThemeLook> = emptySet()) {
        val on: List<ThemeLook> get() = order.filter { it !in off && it !in gone }
        /** Os ligados sem contar a foto (são eles que garantem o mínimo). */
        val base: List<ThemeLook> get() = order.filter { it !in off && it != ThemeLook.PHOTO }
    }

    /** O próximo visual depois de [current]. Se [current] estiver pulado, segue da posição dele na ordem. */
    fun next(current: ThemeLook, s: State): ThemeLook {
        val on = s.on
        if (on.size < MIN_ON) return current.next()
        val i = s.order.indexOf(current)
        if (i < 0) return on.first()
        for (k in 1..s.order.size) {
            val c = s.order[(i + k) % s.order.size]
            if (c !in s.off && c !in s.gone) return c
        }
        return current.next()
    }

    fun move(s: State, look: ThemeLook, delta: Int): State {
        val i = s.order.indexOf(look)
        val j = i + delta
        if (i < 0 || j < 0 || j >= s.order.size) return s
        val o = s.order.toMutableList()
        o[i] = o[j]; o[j] = look
        return s.copy(order = o)
    }

    /** Coloca [look] logo depois de [after] (ou no começo, com [after] nulo). */
    fun placeAfter(s: State, look: ThemeLook, after: ThemeLook?): State {
        if (look == after) return s
        val o = s.order.filter { it != look }.toMutableList()
        val at = if (after == null) 0 else o.indexOf(after) + 1
        o.add(at.coerceIn(0, o.size), look)
        return s.copy(order = o, off = s.off - look)
    }

    /** Liga ou pula. Pular o penúltimo ligado não vale (ficaria só um). */
    fun setOn(s: State, look: ThemeLook, on: Boolean): State = when {
        on -> s.copy(off = s.off - look)
        look != ThemeLook.PHOTO && s.base.size <= MIN_ON && look !in s.off -> s
        else -> s.copy(off = s.off + look)
    }

    /** "DAY,HOLE,-RAIN,…" (o "-" marca pulado). */
    fun encode(s: State): String = s.order.joinToString(",") { (if (it in s.off) "-" else "") + it.name }

    /** Lê o guardado; o que faltar entra no fim (na ordem de sempre), repetido e estranho saem. */
    fun decode(raw: String?): State {
        if (raw.isNullOrBlank()) return State()
        val seen = LinkedHashSet<ThemeLook>()
        val off = HashSet<ThemeLook>()
        raw.split(',').forEach { part ->
            val p = part.trim()
            val skip = p.startsWith("-")
            val l = ThemeLook.values().firstOrNull { it.name == p.removePrefix("-") } ?: return@forEach
            if (seen.add(l) && skip) off += l
        }
        DEFAULT.forEach { seen.add(it) }
        val st = State(seen.toList(), off)
        return if (st.base.size < MIN_ON) st.copy(off = emptySet()) else st
    }

    // ---------- o que se diz no chat Fundos ----------

    private val names: List<Pair<ThemeLook, Regex>> = listOf(
        ThemeLook.PHOTO to Regex("(?:minha |sua )?(?:foto|imagem)"),
        ThemeLook.HOLE to Regex("buraco(?: negro)?"),
        ThemeLook.RAIN to Regex("(?:noite )?chuvosa|chuva"),
        ThemeLook.SPACE to Regex("espaco"),
        ThemeLook.DUSK to Regex("anoitecer|por do sol"),
        ThemeLook.NIGHT to Regex("noite|escuro"),
        ThemeLook.DAY to Regex("dia|claro"),
    )

    /** O visual citado em [q] (já sem acento e em minúsculas). */
    fun lookIn(q: String): ThemeLook? = names.firstOrNull { (_, rx) -> Regex("^(?:o |a |os |as )?(?:${rx.pattern})$").matches(q.trim()) }?.first

    sealed class Cmd {
        data class After(val look: ThemeLook, val after: ThemeLook) : Cmd()
        data class First(val look: ThemeLook) : Cmd()
        data class Skip(val look: ThemeLook) : Cmd()
        data class Use(val look: ThemeLook) : Cmd()
        object Reset : Cmd()
        object Show : Cmd()
    }

    private val afterRx = Regex("^(?:colocar |coloque |colocar o |coloque o |por |poe |bota |botar )?(.+?) (?:depois|apos|logo depois) d[oae]s? (.+)$")
    private val beforeRx = Regex("^(?:colocar |coloque |por |poe |bota |botar )?(.+?) antes d[oae]s? (.+)$")
    private val firstRx = Regex("^(?:colocar |coloque |por |poe |bota |botar )?(.+?) (?:primeiro|em primeiro|no comeco|no inicio)$")
    private val skipRx = Regex("^(?:pular|pula|pule|tirar|tira|tire|desligar|desliga|esconder|esconde) (?:o |a )?(.+)$")
    private val useRx = Regex("^(?:usar|usa|use|voltar|volta|ligar|liga|mostrar) (?:com |o |a )?(.+?)(?: de novo)?$")
    private val resetRx = Regex("^(?:voltar ao padrao|volta ao padrao|ordem padrao|ordem de sempre|resetar ordem|restaurar ordem)$")
    private val showRx = Regex("^(?:qual (?:e )?a ordem|ordem|mostrar a ordem|ver a ordem)$")

    /** Entende uma frase do chat Fundos ([q] já normalizada). null = não é daqui. */
    fun parse(q: String): Cmd? {
        val t = q.trim().trimEnd('?', '!', '.')
        if (resetRx.matches(t)) return Cmd.Reset
        if (showRx.matches(t)) return Cmd.Show
        afterRx.matchEntire(t)?.let { m -> val a = lookIn(m.groupValues[1]); val b = lookIn(m.groupValues[2]); if (a != null && b != null) return Cmd.After(a, b) }
        firstRx.matchEntire(t)?.let { m -> lookIn(m.groupValues[1])?.let { return Cmd.First(it) } }
        skipRx.matchEntire(t)?.let { m -> lookIn(m.groupValues[1])?.let { return Cmd.Skip(it) } }
        useRx.matchEntire(t)?.let { m -> lookIn(m.groupValues[1])?.let { return Cmd.Use(it) } }
        beforeRx.matchEntire(t)?.let { m ->
            val a = lookIn(m.groupValues[1]); val b = lookIn(m.groupValues[2])
            if (a != null && b != null) return BeforeMark(a, b)
        }
        return null
    }

    /** "antes de" (resolvido em [apply], que conhece a ordem). */
    data class BeforeMark(val look: ThemeLook, val before: ThemeLook) : Cmd()

    /** Aplica e diz o que fez. */
    fun apply(s: State, c: Cmd): Pair<State, String> = when (c) {
        is Cmd.After -> placeAfter(s, c.look, c.after).let { it to "Feito: ${c.look.label} vem depois de ${c.after.label}. ${describe(it)}" }
        is BeforeMark -> {
            val i = s.order.filter { it != c.look }.indexOf(c.before)
            val prev = if (i <= 0) null else s.order.filter { it != c.look }[i - 1]
            placeAfter(s, c.look, prev).let { it to "Feito: ${c.look.label} vem antes de ${c.before.label}. ${describe(it)}" }
        }
        is Cmd.First -> placeAfter(s, c.look, null).let { it to "Feito: ${c.look.label} é o primeiro. ${describe(it)}" }
        is Cmd.Skip -> setOn(s, c.look, false).let { n ->
            if (n == s && c.look !in s.off) s to "Não dá para pular ${c.look.label}: ficariam menos de $MIN_ON visuais no botão."
            else n to "Pronto: o botão pula ${c.look.label}. ${describe(n)}"
        }
        is Cmd.Use -> if (c.look in s.gone) s to "Ainda não tem foto: escolha uma imagem em Configurações → Fundos."
        else setOn(s, c.look, true).let { it to "Pronto: ${c.look.label} volta para o botão. ${describe(it)}" }
        Cmd.Reset -> State(gone = s.gone).let { it to "Voltei para a ordem de sempre. ${describe(it)}" }
        Cmd.Show -> s to describe(s)
    }

    /** "Ordem: Dia → Buraco negro → Noite (pulados: Noite chuvosa)." */
    fun describe(s: State): String =
        "Ordem: " + s.on.joinToString(" → ") { it.label } + s.order.filter { it in s.off && it !in s.gone }.let { skipped ->
            if (skipped.isEmpty()) "." else " (pulados: ${skipped.joinToString(", ") { it.label }})."
        }
}

/** A ordem de agora (guardada em "ui", chave "ordem_fundos"), para o botão de visual e o chat Fundos. */
object LookOrderNow {
    var state by androidx.compose.runtime.mutableStateOf(LookOrder.State())
        private set
    @Volatile private var app: android.content.Context? = null

    fun load(ctx: android.content.Context) {
        app = ctx.applicationContext
        state = LookOrder.decode(ctx.applicationContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE).getString("ordem_fundos", null))
            .copy(gone = gone(com.coffeelabs.monitor.ui.kit.PhotoBack.exists(ctx)))
    }

    private fun gone(hasPhoto: Boolean): Set<ThemeLook> = if (hasPhoto) emptySet() else setOf(ThemeLook.PHOTO)

    /** 2.10.0: a imagem foi escolhida ([has]) ou tirada: "Sua foto" entra ou sai do botão. */
    fun photo(has: Boolean) { state = state.copy(gone = gone(has)) }

    fun set(s: LookOrder.State) {
        // a foto continua valendo (ou não) como estava: quem manda nisso é [photo]
        state = s.copy(gone = state.gone)
        app?.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)?.edit()?.putString("ordem_fundos", LookOrder.encode(s))?.apply()
    }
}
