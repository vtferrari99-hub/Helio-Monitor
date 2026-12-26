package com.coffeelabs.monitor.control

import android.content.Context
import android.widget.RemoteViews
import com.coffeelabs.monitor.R

/**
 * O cenário do Hélio nas notificações tranquilas (1.64.0): música, Firewall de prontidão ou com apps barrados e o
 * status "tudo seguro". Usa o mesmo visual escolhido no Hélio (dia, anoitecer, noite ou espaço), desenhado em
 * vetores (nenhuma imagem trafega na notificação). Alertas, avisos e qualquer piora continuam no padrão do Android,
 * para chamar atenção.
 */
object HelioCard {

    /** O visual escolhido no Hélio, lido das mesmas preferências que a tela usa. */
    fun look(ctx: Context): String = runCatching {
        val p = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)
        HelioCardLogic.look(p.getBoolean("dark", true), p.getBoolean("dusk", false), p.getString("fundo", null))
    }.getOrDefault(HelioCardLogic.NOITE)

    /** O fundo do card para o visual. */
    fun backdrop(look: String): Int = when (look) {
        HelioCardLogic.DIA -> R.drawable.zs_fundo_dia
        HelioCardLogic.ANOITECER -> R.drawable.zs_fundo_anoitecer
        HelioCardLogic.ESPACO -> R.drawable.zs_fundo_espaco
        else -> R.drawable.zs_fundo_noite
    }

    /** O card tranquilo: cenário, o Hélio de guarda no canto e o texto. */
    fun calm(ctx: Context, title: String, text: String, maxLines: Int = 4): RemoteViews =
        RemoteViews(ctx.packageName, R.layout.notif_calmo).apply {
            setImageViewResource(R.id.calmo_fundo, backdrop(look(ctx)))
            setTextViewText(R.id.calmo_titulo, title)
            setTextViewText(R.id.calmo_texto, text)
            setInt(R.id.calmo_texto, "setMaxLines", maxLines)
        }
}

/** As regras puras do card (para teste). */
object HelioCardLogic {
    const val DIA = "dia"
    const val ANOITECER = "anoitecer"
    const val NOITE = "noite"
    const val ESPACO = "espaco"

    /** Mesma conta da tela: claro = dia; escuro com anoitecer = anoitecer; escuro com o fundo espaço (o padrão) = espaço; senão noite. */
    fun look(dark: Boolean, dusk: Boolean, fundo: String?): String = when {
        !dark -> DIA
        dusk -> ANOITECER
        fundo == null || fundo == "espaco" -> ESPACO
        else -> NOITE
    }

    /**
     * O Firewall ganha o cenário só quando está tranquilo: de prontidão ou com apps barrados. Bloqueio geral, aviso
     * (⚠️), erro ou religando ficam no padrão do Android.
     */
    fun firewallCalm(text: String, total: Boolean): Boolean =
        !total && !text.startsWith("⚠️") && (text.startsWith("De prontidão") || Regex("^\\d+ apps? (sem internet|só com internet na tela)").containsMatchIn(text))

    /** O status ganha o cenário só no "tudo seguro" silencioso (nunca quando piorou ou tem ponto de atenção). */
    fun statusCalm(good: Boolean, statusChannel: Boolean): Boolean = good && statusChannel
}
