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
 * Nada daqui é guardado, registrado ou enviado: o nome é lido na hora e fica só na tela. A capa (2.9.0) vem pelo
 * mesmo caminho e também não sai da memória.
 */
class NowPlaying(private val ctx: Context) {

    /** [cover] (2.9.0): a capa que o tocador entrega junto com o nome; nula se ele não manda. Fica só na memória, enquanto a música é a mesma. */
    data class Track(val title: String, val artist: String, val app: String, val durationMs: Long, val positionMs: Long, val playing: Boolean, val cover: android.graphics.Bitmap? = null)

    // a capa da música atual, já reduzida: só é trocada quando a música muda
    private var coverKey: String? = null
    private var coverNow: android.graphics.Bitmap? = null

    private fun cover(md: MediaMetadata?, key: String): android.graphics.Bitmap? {
        if (md == null) { coverKey = null; coverNow = null; return null }
        if (key == coverKey) return coverNow
        val raw = runCatching {
            md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }.getOrNull()
        coverKey = key
        coverNow = raw?.let { b ->
            runCatching {
                // cópia própria e pequena (no máximo 640 px de lado): o tocador pode reciclar a dele
                val side = maxOf(b.width, b.height)
                if (side <= 0) null
                else if (side > 640) android.graphics.Bitmap.createScaledBitmap(b, (b.width * 640f / side).toInt().coerceAtLeast(1), (b.height * 640f / side).toInt().coerceAtLeast(1), true)
                else b.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
            }.getOrNull()
        }
        return coverNow
    }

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
        return Track(title.orEmpty(), artist.orEmpty(), app, duration.coerceAtLeast(0L), position.coerceAtLeast(0L), playing, cover(md, "${c.packageName}|$title|$artist|$duration"))
    }
}
