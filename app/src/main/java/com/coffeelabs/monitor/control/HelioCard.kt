package com.coffeelabs.monitor.control

import android.content.Context
import android.widget.RemoteViews
import com.coffeelabs.monitor.R

/**
 * O cenário do Hélio nas notificações tranquilas (1.64.0): música, Firewall de prontidão ou com apps barrados e o
 * status "tudo seguro". Usa o mesmo visual escolhido no Hélio (dia, anoitecer, noite ou espaço). Nenhuma imagem
 * trafega na notificação: os desenhos são recursos do app, e o aviso leva só o número de cada um. Alertas, avisos e
 * qualquer piora continuam no padrão do Android, para chamar atenção.
 *
 * O aviso tranquilo (Firewall e status) não tem moldura (1.2.1): o cenário ocupa toda a área que o Android entrega ao app e se
 * desfaz nas bordas, e o Hélio é o átomo vivo (paira, e os dois elétrons dão a volta no núcleo). A coluna do ícone e a
 * linha do nome e da hora são do Android desde a versão 12: nenhum app desenha ali. São dois layouts: o aberto
 * ([calm]) e o fechado, de 48dp ([calmShort]).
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

    /** O cenário sem moldura (borda esfumada) do aviso tranquilo aberto. */
    fun scene(look: String): Int = when (look) {
        HelioCardLogic.DIA -> R.drawable.zs_cena_dia
        HelioCardLogic.ANOITECER -> R.drawable.zs_cena_anoitecer
        HelioCardLogic.ESPACO -> R.drawable.zs_cena_espaco
        else -> R.drawable.zs_cena_noite
    }

    /** A faixa do horizonte do cenário, para o aviso tranquilo fechado. */
    fun strip(look: String): Int = when (look) {
        HelioCardLogic.DIA -> R.drawable.zs_faixa_dia
        HelioCardLogic.ANOITECER -> R.drawable.zs_faixa_anoitecer
        HelioCardLogic.ESPACO -> R.drawable.zs_faixa_espaco
        else -> R.drawable.zs_faixa_noite
    }

    /** O aviso tranquilo aberto: o cenário na área toda, o Hélio vivo à esquerda e o texto. */
    fun calm(ctx: Context, title: String, text: String): RemoteViews =
        RemoteViews(ctx.packageName, R.layout.notif_calmo).apply {
            setImageViewResource(R.id.calmo_fundo, scene(look(ctx)))
            setTextViewText(R.id.calmo_titulo, title)
            setTextViewText(R.id.calmo_texto, text)
        }

    /** O aviso tranquilo fechado: a faixa do cenário, o Hélio vivo pequeno, o título e uma linha de texto. */
    fun calmShort(ctx: Context, title: String, text: String): RemoteViews =
        RemoteViews(ctx.packageName, R.layout.notif_calmo_curto).apply {
            setImageViewResource(R.id.calmo_fundo, strip(look(ctx)))
            setTextViewText(R.id.calmo_titulo, title)
            setTextViewText(R.id.calmo_texto, text)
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
