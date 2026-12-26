package com.coffeelabs.monitor.control

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import com.coffeelabs.monitor.guard.NotifService
import com.coffeelabs.monitor.guard.NotifStore

/**
 * O que está tocando no celular (1.43.0), para o pop-up do som do Hélio: nome da música, artista, app e andamento.
 * O Android só entrega isso a quem tem o "Acesso a notificações", que o Hélio já usa na aba Notificações: não há
 * permissão nova. Sem esse acesso, [track] devolve nulo e o pop-up segue só com os botões e o volume.
 * Nada daqui é guardado, registrado ou enviado: o nome é lido na hora e fica só na tela.
 */
class NowPlaying(private val ctx: Context) {

    data class Track(val title: String, val artist: String, val app: String, val durationMs: Long, val positionMs: Long, val playing: Boolean)

    /** Você deu ao Hélio o acesso a notificações? (sem ele, o Android não diz o nome da música) */
    fun allowed(): Boolean = NotifStore.granted(ctx)

    fun track(): Track? = try { read() } catch (e: Exception) { null }

    private fun read(): Track? {
        val manager = ctx.getSystemService(MediaSessionManager::class.java) ?: return null
        val sessions = manager.getActiveSessions(ComponentName(ctx, NotifService::class.java))
        // quem está tocando vem primeiro; sem ninguém tocando, a sessão mais recente (música pausada)
        val c = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: sessions.firstOrNull() ?: return null
        val md = c.metadata
        val st = c.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        val duration = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var position = st?.position ?: 0L
        if (playing && st != null && st.lastPositionUpdateTime > 0L) {
            position += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val app = try {
            ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(c.packageName, 0)).toString()
        } catch (e: Exception) { "" }
        return Track(title.orEmpty(), artist.orEmpty(), app, duration.coerceAtLeast(0L), position.coerceAtLeast(0L), playing)
    }
}
