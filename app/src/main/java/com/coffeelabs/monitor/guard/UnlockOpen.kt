package com.coffeelabs.monitor.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.coffeelabs.monitor.MainActivity

/**
 * "Abrir ao desbloquear": quando você desbloqueia o celular, o Hélio já aparece na tela.
 *
 * Como funciona, sem pedir nenhuma permissão nova:
 * - o Android avisa do desbloqueio (USER_PRESENT) só para quem já está acordado; quem fica acordado
 *   é o Hélio Toque (o serviço de acessibilidade), então é ele que escuta;
 * - o Android só deixa um app se abrir sozinho em poucos casos; ter um serviço de acessibilidade
 *   ligado por você é um deles. Por isso não precisa da permissão de "sobrepor outros apps".
 *
 * Travas:
 * - vem desligado; só liga quando você pede no chat;
 * - não abre por cima de ligação, nem enquanto o Hélio Toque está no meio de uma ação;
 * - não pula a digital do Hélio: se ela estiver ligada, o Hélio abre e pede a digital como sempre;
 * - a Trava (pânico) desliga o Hélio Toque, e com ele isto para também.
 */
object UnlockOpen {

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_unlock", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", false)

    fun setEnabled(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("on", on).apply() }

    /** Motivo para NÃO abrir agora (null = pode abrir). Sem Android: dá para testar. */
    fun skipReason(on: Boolean, inCall: Boolean, touchBusy: Boolean, helioVisible: Boolean, sinceLastMs: Long): String? = when {
        !on -> "desligado"
        helioVisible -> "o Hélio já está na tela"
        inCall -> "ligação em andamento"
        touchBusy -> "Hélio Toque no meio de uma ação"
        // o Android às vezes avisa duas vezes do mesmo desbloqueio
        sinceLastMs in 0L until 1_500L -> "desbloqueio repetido"
        else -> null
    }

    private var receiver: BroadcastReceiver? = null
    private var lastOpen = 0L

    /** Chamado pelo Hélio Toque quando o Android liga o serviço. */
    fun attach(service: Context) {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_USER_PRESENT) onUnlocked(service)
            }
        }
        // aviso do próprio Android; nenhum outro app consegue mandar para cá
        runCatching {
            ContextCompat.registerReceiver(service, r, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
            receiver = r
        }
    }

    fun detach(service: Context) {
        receiver?.let { runCatching { service.unregisterReceiver(it) } }
        receiver = null
    }

    private fun inCall(ctx: Context): Boolean = runCatching {
        when (ctx.getSystemService(AudioManager::class.java)?.mode) {
            AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_CALL_SCREENING -> true
            else -> false
        }
    }.getOrDefault(false)

    private fun onUnlocked(service: Context) {
        val now = android.os.SystemClock.elapsedRealtime()
        val why = skipReason(
            on = enabled(service),
            inCall = inCall(service),
            touchBusy = HelioTouch.job != null || HelioTouch.chaining(),
            helioVisible = HelioPopup.appVisible,
            sinceLastMs = if (lastOpen == 0L) -1 else now - lastOpen,
        )
        if (why != null) return
        lastOpen = now
        // parte do serviço de acessibilidade: é o que o Android aceita para abrir uma tela sozinho
        runCatching {
            service.startActivity(
                Intent(service, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }
}
