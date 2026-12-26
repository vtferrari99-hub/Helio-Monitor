package com.coffeelabs.monitor.ui.kit

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import com.coffeelabs.monitor.ui.theme.Helio

/**
 * O visual 2.0 (2.0.0): esfera e céus desenhados na placa de vídeo, chats em folha e painéis sólidos. É só aparência:
 * desligar em Configurações devolve o visual de antes, na hora. Fica guardado só neste celular (preferências "ui").
 */
object Look2 {
    var on by mutableStateOf(true)
        private set
    /** Resposta do Hélio dentro de balão. Desligado, à noite ela aparece direto no céu (de dia o balão fica, para dar leitura). */
    var balloons by mutableStateOf(false)
        private set
    /** Abertura longa do buraco negro (4,5 s) no lugar da abertura da esfera (1,4 s). */
    var longIntro by mutableStateOf(false)
        private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        on = p.getBoolean("visual2", true)
        balloons = p.getBoolean("visual2_baloes", false)
        longIntro = p.getBoolean("visual2_abertura_longa", false)
    }

    fun setOn(ctx: Context, v: Boolean) { on = v; prefs(ctx).edit().putBoolean("visual2", v).apply() }
    fun setBalloons(ctx: Context, v: Boolean) { balloons = v; prefs(ctx).edit().putBoolean("visual2_baloes", v).apply() }
    fun setLongIntro(ctx: Context, v: Boolean) { longIntro = v; prefs(ctx).edit().putBoolean("visual2_abertura_longa", v).apply() }
}

/** Onde a esfera do Hélio está agora (px, na raiz), para ela voar de um lugar para o outro em vez de sumir e aparecer. */
object OrbTrack {
    /** No alto do chat inicial. */
    var home by mutableStateOf(Offset.Unspecified)
    /** Na faixa de chat embaixo de um painel. */
    var strip by mutableStateOf(Offset.Unspecified)
    /** Voando: a da faixa espera escondida até ela chegar. */
    var flying by mutableStateOf(false)
}

/**
 * Um relógio só, no ritmo da tela, para a esfera: anda com o humor do Hélio (em alerta, 4x mais rápido) e com a
 * velocidade escolhida. Com as animações do Android desligadas, fica parado. Ler só dentro do desenho.
 */
@Composable
internal fun rememberHelioClock(active: Boolean): FloatState {
    val t = remember { mutableFloatStateOf(3f) }
    LaunchedEffect(active) {
        if (!active || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) t.floatValue = Look2Logic.tick(t.floatValue, now - last, Helio.pace)
            last = now
        }
    }
    return t
}
