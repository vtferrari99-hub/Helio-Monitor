package com.coffeelabs.monitor.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.coffeelabs.monitor.util.DAY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

enum class FileKind(val label: String) {
    IMAGE("Imagem"),
    VIDEO("Vídeo"),
    AUDIO("Áudio"),
    DOC("Documento"),
    APK("Instalador APK"),
    ARCHIVE("Compactado"),
    OTHER("Outro"),
}

data class FileItem(
    val path: String,
    val name: String,
    val size: Long,
    val modified: Long,
    val kind: FileKind,
    /** Pasta de origem legível: "Download", "WhatsApp", "DCIM"... */
    val folder: String,
)

data class DupGroup(val hash: String, val size: Long, val files: List<FileItem>, val keep: String) {
    /** Espaço desperdiçado: todas as cópias menos uma. */
    val wasted: Long get() = size * (files.size - 1)
}

data class CleanScan(
    val timestamp: Long,
    val scannedFiles: Int,
    val scannedBytes: Long,
    val duplicates: List<DupGroup>,
    val old: List<FileItem>,
) {
    val dupBytes: Long get() = duplicates.sumOf { it.wasted }
    val oldBytes: Long get() = old.sumOf { it.size }
}

data class ScanProgress(val phase: String, val files: Int, val current: String, val fraction: Float?)

data class TrashItem(val id: Long, val originalPath: String, val trashPath: String, val size: Long, val deletedAt: Long) {
    val name: String get() = originalPath.substringAfterLast('/')
}

/** Acesso a todos os arquivos (Android 11+) ou permissão de armazenamento antiga (Android 10). */
object StorageAccess {
    fun granted(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    fun settingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))
}

/**
 * Encontra arquivos duplicados (mesmo conteúdo, comparado por hash) e
 * arquivos sem alteração há mais de 6 meses. Nada é apagado direto:
 * os arquivos vão para a lixeira do Monitor Hub e podem voltar por 30 dias.
 */
class FileCleaner(private val ctx: Context) {
    private val root: File = Environment.getExternalStorageDirectory()
    private val trashDir = File(root, TRASH_DIR)
    private val db = HistoryDb.get(ctx)

    suspend fun scan(onProgress: (ScanProgress) -> Unit): CleanScan = withContext(Dispatchers.IO) {
        val files = ArrayList<FileItem>()
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        val rootPath = root.absolutePath
        while (stack.isNotEmpty()) {
            ensureActive()
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (f in children) {
                val name = f.name
                if (name.startsWith(".")) continue
                if (f.isDirectory) {
                    if (dir.absolutePath == rootPath && name == "Android") {
                        // Android/data e Android/obb são privados; só a mídia (WhatsApp, Telegram...) interessa.
                        val media = File(f, "media")
                        if (media.isDirectory) stack.addLast(media)
                        continue
                    }
                    stack.addLast(f)
                } else {
                    val size = f.length()
                    if (size <= 0L) continue
                    files.add(FileItem(f.absolutePath, name, size, f.lastModified(), kindOf(name), folderOf(f.absolutePath, rootPath)))
                    if (files.size % 250 == 0) {
                        onProgress(ScanProgress("Lendo pastas", files.size, dir.absolutePath.removePrefix(rootPath).ifEmpty { "/" }, null))
                    }
                }
            }
        }

        // Duplicados: mesmo tamanho → mesmo início/fim → mesmo hash completo.
        val sameSize = files.filter { it.size >= MIN_DUP_BYTES }.groupBy { it.size }.values.filter { it.size > 1 }
        val totalCandidates = sameSize.sumOf { it.size }.coerceAtLeast(1)
        var checked = 0
        val groups = ArrayList<DupGroup>()
        for (bucket in sameSize) {
            ensureActive()
            val byQuick = bucket.groupBy { quickHash(it.path) }.filter { it.key != null && it.value.size > 1 }.values
            for (quick in byQuick) {
                val byFull = quick.groupBy { fullHash(it.path) }
                for ((hash, list) in byFull) {
                    if (hash == null || list.size < 2) continue
                    groups.add(DupGroup(hash, list.first().size, list.sortedBy { it.modified }, pickKeep(list)))
                }
            }
            checked += bucket.size
            onProgress(ScanProgress("Comparando conteúdo", files.size, bucket.first().name, checked.toFloat() / totalCandidates))
        }

        val cutoff = System.currentTimeMillis() - OLD_DAYS * DAY
        val old = files.filter { it.modified in 1 until cutoff && it.size >= MIN_OLD_BYTES }.sortedByDescending { it.size }

        CleanScan(
            timestamp = System.currentTimeMillis(),
            scannedFiles = files.size,
            scannedBytes = files.sumOf { it.size },
            duplicates = groups.sortedByDescending { it.wasted },
            old = old,
        )
    }

    /** Move para a lixeira do app. Retorna quantos arquivos foram movidos. */
    suspend fun moveToTrash(paths: Collection<String>): Int = withContext(Dispatchers.IO) {
        trashDir.mkdirs()
        runCatching { File(trashDir, ".nomedia").createNewFile() }
        var moved = 0
        val touched = ArrayList<String>()
        val now = System.currentTimeMillis()
        for (path in paths) {
            val src = File(path)
            if (!src.isFile) continue
            val size = src.length()
            val dest = File(trashDir, "${now}_${moved}_${src.name}")
            val ok = src.renameTo(dest) || copyThenDelete(src, dest)
            if (ok) {
                db.addTrash(path, dest.absolutePath, size, now)
                touched.add(path)
                moved++
            }
        }
        if (touched.isNotEmpty()) MediaScannerConnection.scanFile(ctx, touched.toTypedArray(), null, null)
        moved
    }

    suspend fun restore(item: TrashItem): Boolean = withContext(Dispatchers.IO) {
        val src = File(item.trashPath)
        if (!src.exists()) {
            db.removeTrash(item.id)
            return@withContext false
        }
        var dest = File(item.originalPath)
        if (dest.exists()) {
            val base = dest.nameWithoutExtension
            val ext = dest.extension.let { if (it.isEmpty()) "" else ".$it" }
            dest = File(dest.parentFile, "$base (restaurado)$ext")
        }
        dest.parentFile?.mkdirs()
        val ok = src.renameTo(dest) || copyThenDelete(src, dest)
        if (ok) {
            db.removeTrash(item.id)
            MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), null, null)
        }
        ok
    }

    /** Apaga de vez o que está na lixeira (tudo, ou só o que passou de [olderThanMs]). */
    suspend fun purge(olderThanMs: Long? = null): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        var freed = 0L
        for (item in db.trashItems()) {
            if (olderThanMs != null && now - item.deletedAt < olderThanMs) continue
            val f = File(item.trashPath)
            if (!f.exists() || f.delete()) {
                freed += item.size
                db.removeTrash(item.id)
            }
        }
        freed
    }

    fun trash(): List<TrashItem> = db.trashItems()

    private fun copyThenDelete(src: File, dest: File): Boolean = try {
        src.copyTo(dest, overwrite = false)
        src.delete()
    } catch (e: Exception) {
        false
    }

    private fun quickHash(path: String): String? = try {
        RandomAccessFile(path, "r").use { raf ->
            val md = MessageDigest.getInstance("SHA-256")
            val len = raf.length()
            val chunk = ByteArray(QUICK_CHUNK)
            val head = raf.read(chunk, 0, minOf(QUICK_CHUNK.toLong(), len).toInt())
            if (head > 0) md.update(chunk, 0, head)
            if (len > QUICK_CHUNK * 2L) {
                raf.seek(len - QUICK_CHUNK)
                val tail = raf.read(chunk, 0, QUICK_CHUNK)
                if (tail > 0) md.update(chunk, 0, tail)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (e: Exception) {
        null
    }

    private fun fullHash(path: String): String? = try {
        FileInputStream(path).use { input ->
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }
    } catch (e: Exception) {
        null
    }

    /** Qual cópia manter: a da câmera/pastas pessoais antes de Download e mensageiros; empate → a mais antiga. */
    private fun pickKeep(list: List<FileItem>): String {
        fun rank(p: String): Int = when {
            "/DCIM/" in p -> 0
            "/Pictures/" in p || "/Documents/" in p || "/Music/" in p || "/Movies/" in p -> 1
            "/Download" in p || "WhatsApp" in p || "Telegram" in p -> 3
            else -> 2
        }
        return list.sortedWith(compareBy<FileItem>({ rank(it.path) }, { it.modified })).first().path
    }

    companion object {
        const val TRASH_DIR = ".MonitorHubLixeira"
        const val OLD_DAYS = 180L
        const val TRASH_DAYS = 30L
        private const val MIN_DUP_BYTES = 50L * 1024
        private const val MIN_OLD_BYTES = 100L * 1024
        private const val QUICK_CHUNK = 64 * 1024

        fun kindOf(name: String): FileKind = when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "dng" -> FileKind.IMAGE
            "mp4", "mkv", "mov", "3gp", "webm", "avi" -> FileKind.VIDEO
            "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr" -> FileKind.AUDIO
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "odt", "csv", "epub" -> FileKind.DOC
            "apk", "xapk", "apks" -> FileKind.APK
            "zip", "rar", "7z", "tar", "gz" -> FileKind.ARCHIVE
            else -> FileKind.OTHER
        }

        fun folderOf(path: String, rootPath: String): String {
            val rel = path.removePrefix(rootPath).trimStart('/')
            return when {
                "com.whatsapp" in rel || rel.startsWith("WhatsApp") -> "WhatsApp"
                "org.telegram" in rel || rel.startsWith("Telegram") -> "Telegram"
                rel.startsWith("DCIM/Screenshots") || rel.startsWith("Pictures/Screenshots") -> "Capturas de tela"
                else -> rel.substringBefore('/').ifEmpty { "Raiz" }
            }
        }
    }
}
