package com.coffeelabs.monitor.guard

import android.content.Context
import com.coffeelabs.monitor.data.XRayLogic

/**
 * Raio-X de rede (30 min): o app fica "só com o app na tela" e cada destino que ele tenta fora da tela é anotado
 * (o firewall lê só o cabeçalho: para onde ia, nunca o conteúdo). No fim, o app volta como estava e o resultado
 * vai para o chat Firewall, para a barra e para o Storage. Um raio-X por vez.
 */
object XRay {

    /** Pergunta fixa do botão "Ver resultado" no aviso (a única que o aviso pode fazer). */
    const val ASK_RESULT = "resultado do raio-x de rede"

    private val lock = Any()
    @Volatile private var run: XRayLogic.Run? = null
    private var dirty = 0

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("xray", Context.MODE_PRIVATE)

    private fun load(ctx: Context): XRayLogic.Run? = synchronized(lock) {
        run ?: XRayLogic.decode(prefs(ctx).getString("run", null)).also { run = it }
    }

    private fun save(ctx: Context, r: XRayLogic.Run?) {
        prefs(ctx).edit().putString("run", r?.let(XRayLogic::encode)).apply()
    }

    /** O raio-X atual (em andamento ou o último terminado). */
    fun current(ctx: Context): XRayLogic.Run? = load(ctx)

    /** O app está em raio-X agora? (o firewall não avisa as tentativas dele uma a uma: o raio-X junta tudo) */
    fun active(pkg: String): Boolean = run?.let { !it.done && it.pkg == pkg } ?: false

    sealed class Start {
        data class Ok(val run: XRayLogic.Run) : Start()
        data class Busy(val run: XRayLogic.Run) : Start()
        object Blocked : Start()
        object NotReady : Start()
    }

    /** Começa o raio-X de [pkg]. O firewall precisa estar autorizado pelo Android (é ele que barra e anota). */
    fun start(ctx: Context, pkg: String, label: String, now: Long = System.currentTimeMillis()): Start {
        if (!HelioFirewall.ready(ctx)) return Start.NotReady
        synchronized(lock) {
            load(ctx)?.takeIf { !it.done }?.let { return Start.Busy(it) }
            if (pkg in HelioFirewall.blocked(ctx)) return Start.Blocked
            val r = XRayLogic.Run(pkg, label, now, now + XRayLogic.DURATION_MS, prevBg = pkg in HelioFirewall.bgOnly(ctx), hits = emptyMap())
            run = r
            save(ctx, r)
        }
        HelioFirewall.setBgOnly(ctx, pkg, true)
        return Start.Ok(run!!)
    }

    /** Uma tentativa barrada fora da tela (chamado pelo firewall). */
    fun onHit(ctx: Context, pkg: String, host: String) {
        synchronized(lock) {
            val r = run ?: return
            if (r.done || r.pkg != pkg) return
            run = XRayLogic.add(r, host)
            // grava de vez em quando (se o Hélio for fechado, o raio-X não perde tudo)
            if (++dirty >= 10) { dirty = 0; save(ctx, run) }
        }
    }

    /** Venceu os 30 min? Termina. Chamado pela vigia do firewall e pelo monitor. */
    fun tick(ctx: Context, now: Long = System.currentTimeMillis()) {
        val r = load(ctx) ?: return
        if (!r.done && now >= r.end) finish(ctx, early = false, now = now)
    }

    /** "parar raio-x": termina agora. null = não havia raio-X em andamento. */
    fun stop(ctx: Context, now: Long = System.currentTimeMillis()): XRayLogic.Run? {
        val r = load(ctx) ?: return null
        if (r.done) return null
        return finish(ctx, early = true, now = now)
    }

    private fun finish(ctx: Context, early: Boolean, now: Long): XRayLogic.Run? {
        val done = synchronized(lock) {
            val r = run ?: return null
            if (r.done) return null
            r.copy(done = true, endedEarly = early, end = if (early) now else r.end).also { run = it; save(ctx, it) }
        }
        // volta como estava: só continua "só com o app na tela" se já era antes
        if (!done.prevBg) HelioFirewall.setBgOnly(ctx, done.pkg, false)
        val text = XRayLogic.summary(done)
        HelioFirewall.noteRoom(ctx, "🔎 Raio-X de rede do ${done.label} terminou. $text")
        // 1.86.0: o resultado fica no chat Firewall ("resultado do raio-x"); não vai para a barra
        HelioFirewall.alert(
            ctx, com.coffeelabs.monitor.data.FwAlert.Kind.RAIO_X, "xray:${done.pkg}", "🔎 Raio-X do ${done.label} terminou", text,
            if (done.unknown > 0) HelioPopup.Tone.WARN else HelioPopup.Tone.INFO,
        )
        return done
    }
}
