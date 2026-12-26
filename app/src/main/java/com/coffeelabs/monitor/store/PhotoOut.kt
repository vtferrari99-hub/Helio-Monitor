package com.coffeelabs.monitor.store

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.ExifInterface
import android.net.Uri
import com.coffeelabs.monitor.data.PhotoSources
import java.io.File

/**
 * Uma foto das Gavetas saindo do Hélio (1.107.0): "Compartilhar" e "Stories" na foto em tela cheia.
 *
 * - A cópia que sai vai sem a localização: os dados de GPS da foto são apagados da cópia temporária (a imagem não é
 *   recomprimida). A foto guardada nas Gavetas não muda.
 * - O Hélio nunca envia sozinho: ele abre o outro app com a foto anexada e quem publica é você.
 */
object PhotoOut {
    const val INSTAGRAM = "com.instagram.android"

    /** [NONE] = a cópia não tinha localização; [REMOVED] = tinha e saiu; [STUCK] = tem e não deu para tirar. */
    enum class Strip { NONE, REMOVED, STUCK }

    /** Só a identificação da versão do GPS não diz onde a foto foi tirada. */
    private val where = listOf(
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LATITUDE_REF, ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
        ExifInterface.TAG_GPS_DEST_BEARING, ExifInterface.TAG_GPS_DEST_BEARING_REF, ExifInterface.TAG_GPS_DEST_DISTANCE, ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
        ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.TAG_GPS_TRACK, ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_SATELLITES, ExifInterface.TAG_GPS_STATUS,
        ExifInterface.TAG_GPS_MEASURE_MODE, ExifInterface.TAG_GPS_DOP, ExifInterface.TAG_GPS_MAP_DATUM, ExifInterface.TAG_GPS_DIFFERENTIAL,
    )
    private val all = where + ExifInterface.TAG_GPS_VERSION_ID

    private fun located(f: File): Boolean = ExifInterface(f.absolutePath).let { ex -> where.any { ex.getAttribute(it) != null } }

    /** Tira a localização da cópia temporária [f] e confere lendo de novo. Arquivo que não é foto com dados: [Strip.NONE]. */
    fun stripLocation(f: File): Strip {
        // não deu nem para ler os dados: não é uma foto com localização que o Android entenda
        if (!runCatching { located(f) }.getOrDefault(false)) return Strip.NONE
        return runCatching {
            val ex = ExifInterface(f.absolutePath)
            all.forEach { ex.setAttribute(it, null) }
            ex.saveAttributes()
            if (located(f)) Strip.STUCK else Strip.REMOVED
        }.getOrDefault(Strip.STUCK)
    }

    private fun send(uri: Uri, mime: String, name: String): Intent =
        Intent(Intent.ACTION_SEND)
            .setType(mime.ifBlank { "*/*" })
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .also { it.clipData = ClipData.newRawUri(name, uri) }

    /** "Compartilhar": a folha de compartilhar do Android, para você escolher o app. */
    fun share(uri: Uri, mime: String, name: String): Intent =
        Intent.createChooser(send(uri, mime, name), "Compartilhar \"$name\"")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    fun hasInstagram(ctx: Context): Boolean = runCatching { ctx.packageManager.getPackageInfo(INSTAGRAM, 0); true }.getOrDefault(false)

    /**
     * "Stories": abre o Instagram com a foto. Se o Instagram tiver a entrada de compartilhar direto nos stories, vai
     * nela; se não, ele mesmo pergunta (Stories, Feed, Mensagem). O caminho oficial "direto no story" exige um app
     * registrado na Meta, e o Hélio não se registra em lugar nenhum.
     */
    fun story(ctx: Context, uri: Uri, mime: String, name: String): Intent {
        val type = mime.ifBlank { "image/*" }
        val i = send(uri, type, name).setPackage(INSTAGRAM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val door = runCatching {
            ctx.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType(type).setPackage(INSTAGRAM), 0)
                .map { it.activityInfo.name }.firstOrNull { PhotoSources.storyDoor(it) }
        }.getOrNull()
        if (door != null) i.setClassName(INSTAGRAM, door)
        return i
    }
}
