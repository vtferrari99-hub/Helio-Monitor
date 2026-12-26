package com.coffeelabs.monitor.control

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent
import com.coffeelabs.monitor.assistant.MediaKey
import com.coffeelabs.monitor.assistant.Player

/**
 * Fala com os apps de música pelas portas que eles mesmos deixam abertas no Android:
 * "tocar por busca" (android.media.action.MEDIA_PLAY_FROM_SEARCH) e os botões de mídia do sistema.
 * Não usa login nem internet do Hélio: o pedido vai de um app para o outro, dentro do celular.
 */
class MediaControl(private val ctx: Context) {

    /** Apps instalados que aceitam "tocar <busca>". */
    fun players(): List<Player> = runCatching {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH), 0)
            .map { Player(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .distinctBy { it.pkg }
    }.getOrDefault(emptyList())

    /** Pede ao app para procurar e tocar. Se a porta falhar no Spotify, abre a busca dele pelo link próprio. */
    fun playSearch(pkg: String, query: String): Boolean {
        val search = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .setPackage(pkg)
            .putExtra(SearchManager.QUERY, query)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(search) }.isSuccess) return true
        if (pkg != "com.spotify.music") return false
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(query))).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(link) }.isSuccess
    }

    /** Botão de mídia do sistema: vai para o player que estiver ativo. */
    fun key(k: MediaKey): Boolean = runCatching {
        val code = when (k) {
            MediaKey.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaKey.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaKey.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaKey.PREV -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        val am = ctx.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        true
    }.getOrDefault(false)

    fun playing(): Boolean = runCatching { ctx.getSystemService(AudioManager::class.java).isMusicActive }.getOrDefault(false)
}
