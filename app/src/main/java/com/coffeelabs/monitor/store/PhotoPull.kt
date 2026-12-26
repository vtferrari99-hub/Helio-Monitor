package com.coffeelabs.monitor.store

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.coffeelabs.monitor.data.DevicePhoto
import com.coffeelabs.monitor.data.PhotoSources
import com.coffeelabs.monitor.data.StorageAccess

/**
 * "Exportar imagens do aparelho" (1.107.0): lê a lista de imagens que o Android conhece (as mesmas da Galeria) para o
 * Hélio trazer para as Gavetas. Só lê: nada é apagado nem mudado fora das Gavetas. As regras estão em [PhotoSources].
 */
object PhotoPull {
    /** O Hélio tem o acesso aos arquivos (o mesmo da limpeza)? Sem ele, não dá para ver as imagens dos outros apps. */
    fun allowed(ctx: Context): Boolean = StorageAccess.granted(ctx)

    /** Todas as imagens do aparelho, sem as que estão na lixeira ou ainda sendo gravadas. */
    fun find(ctx: Context): List<DevicePhoto> {
        val cols = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.OWNER_PACKAGE_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
        )
        val out = ArrayList<DevicePhoto>()
        ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1).orEmpty()
                if (name.isBlank()) continue
                out += DevicePhoto(c.getLong(0), name, c.getLong(2), c.getLong(3) * 1000, c.getString(4).orEmpty(), c.getString(5), c.getString(6))
            }
        }
        return out
    }

    fun uri(photo: DevicePhoto): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, photo.id)

    /** Nome do app instalado (null = não está mais no celular). */
    fun label(ctx: Context, pkg: String): String? = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
    }.getOrNull()

    /** Marcas ([PhotoSources.mark]) do que já está nas Gavetas. */
    fun marks(index: VaultIndex): Set<String> = index.items.mapTo(HashSet()) { PhotoSources.mark(it.name, it.size) }
}
