package com.coffeelabs.monitor.control

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.coffeelabs.monitor.MainActivity
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.assistant.MediaKey
import com.coffeelabs.monitor.guard.NotifStore

/**
 * Notificação de música do Hélio (1.60.0): o que está tocando, com ⏮ ⏯ ⏭ e o volume, na barra e na tela de bloqueio.
 *
 * - Só música: os botões mandam os comandos de mídia do sistema e mexem no volume. Nada de voz por aqui
 *   (decisão do dono: música livre na tela de bloqueio, falar com o Hélio só com o celular destravado).
 * - O nome da música vem do Acesso a notificações, que o Hélio já usa na aba Notificações. Ele é lido na hora e não é
 *   guardado em lugar nenhum; nada sai do celular.
 * - Quem avisa que a música mudou é o próprio Android: cada vez que o app de música atualiza a notificação dele,
 *   o serviço de notificações do Hélio chama [refresh].
 * - 1.63.0: o volume aparece numa barrinha dentro da notificação aberta. Os botões − e + mudam o volume sem abrir o
 *   seletor do Android (que cobria a notificação), e a barrinha acompanha também os botões laterais do celular ([watchVolume]).
 */
object MusicBar {
    private const val ID = 5501
    private const val PREFS = "helio_musica"
    private const val ON = "barra"
    const val ACTION = "com.coffeelabs.monitor.MUSICA"
    const val EXTRA = "botao"
    private const val GONE = "fora"

    /** A música cuja notificação você tirou da barra (só na memória: some ao fechar o app). */
    @Volatile private var dismissed: String? = null
    /** O que está na barra agora, para não refazer a notificação sem motivo (só na memória). */
    @Volatile private var lastShown: String? = null
    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun on(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ON, true)

    fun setOn(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ON, on).apply()
        dismissed = null
        lastShown = null
        refresh(ctx, 0L)
    }

    /** A notificação de outro app é de música? (categoria de mídia ou com sessão de mídia) */
    fun isMedia(sbn: StatusBarNotification, self: String): Boolean = runCatching {
        sbn.packageName != self && (
            sbn.notification.category == Notification.CATEGORY_TRANSPORT ||
                sbn.notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
            )
    }.getOrDefault(false)

    /** Refaz a notificação daqui a pouco (várias chamadas seguidas viram uma só). */
    fun refresh(ctx: Context, delayMs: Long = 350L) {
        val app = ctx.applicationContext
        main.post {
            pending?.let { main.removeCallbacks(it) }
            val r = Runnable { pending = null; runCatching { show(app) } }
            pending = r
            main.postDelayed(r, delayMs)
        }
    }

    private fun show(ctx: Context) {
        val nm = NotificationManagerCompat.from(ctx)
        val granted = NotifStore.granted(ctx)
        val t = if (granted) NowPlaying(ctx).track() else null
        val key = MusicBarLogic.key(t?.title.orEmpty(), t?.app.orEmpty())
        if (t?.playing == true) dismissed = null
        if (!MusicBarLogic.show(on(ctx), granted, t != null, t?.title.orEmpty(), t?.playing == true, key, dismissed) || t == null) {
            nm.cancel(ID)
            lastShown = null
            return
        }
        if (!nm.areNotificationsEnabled()) return
        val title = MusicBarLogic.title(t.title, t.app)
        val info = MusicBarLogic.info(t.artist, t.app, t.playing)
        // 1.64.0: os botões ficam em cima do cenário do Hélio (sempre escuro do lado do texto): brancos em qualquer tema
        val ink = 0xFFFFFFFF.toInt()
        val look = HelioCard.look(ctx)
        val playIcon = if (t.playing) R.drawable.ic_mus_pause else R.drawable.ic_mus_play
        val playLabel = if (t.playing) "Pausar" else "Tocar"
        val audio = runCatching { ctx.getSystemService(AudioManager::class.java) }.getOrNull()
        val volume = MusicBarLogic.percent(
            runCatching { audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0 }.getOrDefault(0),
            runCatching { audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0 }.getOrDefault(0),
        )

        // nada mudou (o aviso de ajuste do Android também vem por brilho e afins): não mexe na notificação
        val sign = listOf(title, info, t.playing, volume, look).joinToString("|")
        if (sign == lastShown) return
        lastShown = sign

        fun views(layout: Int, full: Boolean) = RemoteViews(ctx.packageName, layout).apply {
            // 1.64.0: o cenário do visual escolhido; aberta, o Hélio dança enquanto toca e fica parado quando pausa
            setImageViewResource(R.id.musica_fundo, HelioCard.backdrop(look))
            if (full) {
                setViewVisibility(R.id.musica_danca, if (t.playing) android.view.View.VISIBLE else android.view.View.GONE)
                setViewVisibility(R.id.musica_parado, if (t.playing) android.view.View.GONE else android.view.View.VISIBLE)
            }
            setTextViewText(R.id.musica_titulo, title)
            if (full) {
                setTextViewText(R.id.musica_info, info)
                setProgressBar(R.id.musica_volume, 100, volume, false)
                setTextViewText(R.id.musica_volume_txt, MusicBarLogic.volumeText(volume))
                setContentDescription(R.id.musica_volume, "Volume ${MusicBarLogic.volumeText(volume)}")
            }
            setImageViewResource(R.id.musica_tocar, playIcon)
            setContentDescription(R.id.musica_tocar, playLabel)
            val buttons = buildList {
                add(R.id.musica_voltar to MusicBarLogic.Button.PREV)
                add(R.id.musica_tocar to MusicBarLogic.Button.TOGGLE)
                add(R.id.musica_avancar to MusicBarLogic.Button.NEXT)
                if (full) { add(R.id.musica_menos to MusicBarLogic.Button.VOL_DOWN); add(R.id.musica_mais to MusicBarLogic.Button.VOL_UP) }
            }
            buttons.forEach { (id, b) ->
                setOnClickPendingIntent(id, press(ctx, b.name, b.ordinal + 1))
                setInt(id, "setColorFilter", ink)
            }
        }

        val open = PendingIntent.getActivity(
            ctx, 5502, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, MonitorApp.CHANNEL_MUSICA)
            .setSmallIcon(R.drawable.ic_stat_monitor)
            .setContentTitle(title)
            .setContentText(info)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(R.layout.notif_musica_curta, full = false))
            .setCustomBigContentView(views(R.layout.notif_musica, full = true))
            .setContentIntent(open)
            .setDeleteIntent(press(ctx, GONE, 9))
            .setOngoing(MusicBarLogic.sticky(t.playing))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            // música livre na tela de bloqueio (escolha do dono); a voz não passa por aqui
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        runCatching { nm.notify(ID, n) }
    }

    @Volatile private var volumeWatch: ContentObserver? = null

    /**
     * Acompanha o volume mudado pelos botões laterais (ou por qualquer lugar): a barrinha da notificação acerta sozinha.
     * Só olha o aviso de "um ajuste mudou" do Android; não lê nem guarda nada além do volume da música.
     */
    fun watchVolume(ctx: Context) {
        if (volumeWatch != null) return
        val app = ctx.applicationContext
        val obs = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = refresh(app, 120L)
        }
        runCatching {
            app.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, obs)
            volumeWatch = obs
        }
    }

    fun stopVolume(ctx: Context) {
        val obs = volumeWatch ?: return
        volumeWatch = null
        runCatching { ctx.applicationContext.contentResolver.unregisterContentObserver(obs) }
    }

    private fun press(ctx: Context, what: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
        ctx, 5510 + code,
        Intent(ctx, MusicBarReceiver::class.java).setAction(ACTION).putExtra(EXTRA, what),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Um botão da notificação foi tocado (ou ela foi arrastada para fora). */
    internal fun pressed(ctx: Context, what: String?) {
        if (what == GONE) {
            lastShown = null
            NowPlaying(ctx).track()?.let { dismissed = MusicBarLogic.key(it.title, it.app) }
            return
        }
        val b = runCatching { MusicBarLogic.Button.valueOf(what.orEmpty()) }.getOrNull() ?: return
        val media = MediaControl(ctx)
        when (b) {
            MusicBarLogic.Button.PREV -> media.key(MediaKey.PREV)
            MusicBarLogic.Button.NEXT -> media.key(MediaKey.NEXT)
            MusicBarLogic.Button.TOGGLE -> {
                val playing = NowPlaying(ctx).track()?.playing ?: media.playing()
                media.key(if (MusicBarLogic.toggleKey(playing) == "PAUSE") MediaKey.PAUSE else MediaKey.PLAY)
            }
            MusicBarLogic.Button.VOL_DOWN, MusicBarLogic.Button.VOL_UP -> runCatching {
                ctx.getSystemService(AudioManager::class.java).adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (b == MusicBarLogic.Button.VOL_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    // 1.63.0: sem o seletor do Android por cima; o volume aparece na barrinha da notificação
                    0,
                )
            }
        }
        val volumeButton = b == MusicBarLogic.Button.VOL_DOWN || b == MusicBarLogic.Button.VOL_UP
        refresh(ctx, if (volumeButton) 60L else 500L)
    }
}

/** Recebe os toques da notificação de música. Não é aberto a outros apps (só o Hélio manda para ele). */
class MusicBarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MusicBar.ACTION) return
        runCatching { MusicBar.pressed(context.applicationContext, intent.getStringExtra(MusicBar.EXTRA)) }
    }
}
