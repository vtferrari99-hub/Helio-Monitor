package com.coffeelabs.monitor.guard

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.assistant.FilesReport
import com.coffeelabs.monitor.data.FileCleaner
import com.coffeelabs.monitor.data.FileIndex
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.Quarantine
import com.coffeelabs.monitor.data.StorageAccess
import com.coffeelabs.monitor.util.DAY
import com.coffeelabs.monitor.util.HOUR
import com.coffeelabs.monitor.util.MINUTE
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Monitor de arquivos: de tempos em tempos o Hélio tira uma "foto" do armazenamento compartilhado
 * (nome, tamanho e data de cada arquivo; nunca o conteúdo), compara com a anterior e avisa quando:
 * - aparece arquivo que roda código fora das pastas que o vigia de downloads já confere;
 * - muita coisa some ou muda de uma vez (pode ser vírus que sequestra arquivos).
 * A foto fica só na pasta privada do Hélio. Não enxerga os dados internos dos apps (Android/data): o Android não deixa.
 *
 * Apagar por comando: o arquivo vai para a [Quarantine] cifrada (chave no cofre do Android) por 7 dias.
 */
object FileWatch {
    /** Varredura automática (pelo trabalho de 15 em 15 min) só se a última tiver mais que isso. */
    val INTERVAL = 3 * HOUR
    /** A conversa reaproveita uma varredura recente em vez de varrer de novo. */
    private val FRESH = 5 * MINUTE
    private const val MAX_FILES = 300_000
    private const val ALERT_COOLDOWN = 6 * HOUR

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_arquivos", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, "helio/arquivos").apply { mkdirs() }

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", true)

    /** Aviso de arrumação (repetidos e sem uso): de quantos em quantos dias. 0 = desligado. */
    fun tidyEvery(ctx: Context) = prefs(ctx).getInt("tidy_days", 30)
    fun setTidy(ctx: Context, days: Int) { prefs(ctx).edit().putInt("tidy_days", days.coerceIn(0, 90)).putLong("tidy_at", System.currentTimeMillis()).apply() }

    /** Perguntas que o botão do aviso pode mandar ao Hélio (só estas: outro app não consegue mandar outra). */
    const val ASK_DUPS = "arquivos repetidos"
    const val ASK_UNUSED = "arquivos sem uso"
    const val ASK_TIDY = "arrumação"
    val ASKS = setOf(ASK_DUPS, ASK_UNUSED, ASK_TIDY)
    fun setEnabled(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("on", on).apply() }
    fun allowed(ctx: Context) = StorageAccess.granted(ctx)

    fun root(): File = Environment.getExternalStorageDirectory()

    @Volatile private var cache: Pair<Long, List<FileIndex.Entry>>? = null

    // ---------- varrer ----------

    /** Lê nome, tamanho e data de cada arquivo (sem abrir nenhum). */
    private fun walk(): List<FileIndex.Entry> {
        val root = root()
        val rootPath = root.absolutePath
        val out = ArrayList<FileIndex.Entry>()
        val stack = ArrayDeque<File>().apply { addLast(root) }
        while (stack.isNotEmpty() && out.size < MAX_FILES) {
            val d = stack.removeLast()
            val kids = d.listFiles() ?: continue
            for (f in kids) {
                val name = f.name
                if (f.isDirectory) {
                    if (d.absolutePath == rootPath && name == "Android") {
                        // Android/data e obb são privados; só a mídia dos apps (WhatsApp, Telegram…) é sua
                        File(f, "media").takeIf { it.isDirectory }?.let { stack.addLast(it) }
                        continue
                    }
                    if (name in SKIP_DIRS || name.startsWith(".trashed-") || name.startsWith(".pending-")) continue
                    stack.addLast(f)
                } else {
                    out.add(FileIndex.Entry(f.absolutePath.removePrefix(rootPath).trimStart('/'), f.length(), f.lastModified()))
                }
            }
        }
        return out
    }

    private val SKIP_DIRS = setOf(FileCleaner.TRASH_DIR, ".thumbnails", ".Trash", ".trash", ".cache", "cache", ".nomedia")

    /**
     * Varre, compara com a anterior e grava. [notify]: avisos por pop-up.
     * A primeira vez só guarda a foto (não avisa de nada que já existia).
     */
    @Synchronized fun scan(ctx: Context, notify: Boolean): FilesReport? {
        if (!allowed(ctx)) return null
        val now = System.currentTimeMillis()
        val p = prefs(ctx)
        val prevAt = p.getLong("at", 0L)
        val old = load(ctx)
        val fresh = walk()
        cache = now to fresh
        save(ctx, "indice", fresh)
        p.edit().putLong("at", now).apply()
        if (old.isNullOrEmpty()) return FilesReport(fresh.size, fresh.sumOf { it.size }, null, now, prevAt)
        val d = FileIndex.diff(old, fresh)
        if (!d.isEmpty) {
            save(ctx, "novos", d.added.take(500))
            save(ctx, "alterados", d.changed.take(500))
            save(ctx, "sumidos", d.removed.take(500))
            p.edit().putLong("diff_at", now).putLong("diff_from", prevAt)
                .putInt("n_added", d.added.size).putInt("n_changed", d.changed.size).putInt("n_removed", d.removed.size).apply()
        }
        // o que o próprio Hélio pôs na quarentena desde a última vez não conta como "alguém apagou"
        val own = p.getStringSet("own_removed", emptySet()).orEmpty()
        p.edit().remove("own_removed").apply()
        if (notify && enabled(ctx)) {
            for (a in FileIndex.alerts(d, own)) alert(ctx, a, now)
            runCatching { tidyNotice(ctx, fresh, now) }
        }
        return FilesReport(fresh.size, fresh.sumOf { it.size }, d, now, prevAt)
    }

    /** Chamado pelo trabalho em segundo plano. */
    fun maybeScan(ctx: Context) {
        if (!enabled(ctx) || !allowed(ctx)) return
        if (System.currentTimeMillis() - prefs(ctx).getLong("at", 0L) < INTERVAL) return
        runCatching { scan(ctx, notify = true) }
    }

    /** Para a conversa: reaproveita a varredura de poucos minutos atrás. */
    fun report(ctx: Context): FilesReport {
        val p = prefs(ctx)
        val c = cache
        if (c != null && System.currentTimeMillis() - c.first < FRESH && p.getLong("at", 0L) == c.first) {
            val d = lastDiff(ctx)?.takeIf { it.second == c.first }?.first
            return FilesReport(c.second.size, c.second.sumOf { it.size }, d, c.first, p.getLong("diff_from", 0L))
        }
        return scan(ctx, notify = false) ?: FilesReport(0, 0, null, System.currentTimeMillis(), 0L)
    }

    fun entries(ctx: Context): List<FileIndex.Entry> {
        val c = cache
        if (c != null && System.currentTimeMillis() - c.first < FRESH) return c.second
        return if (scan(ctx, notify = false) != null) cache?.second.orEmpty() else emptyList()
    }

    /** A última mudança gravada e quando (até 500 de cada tipo). */
    fun lastDiff(ctx: Context): Pair<FileIndex.Diff, Long>? {
        val p = prefs(ctx)
        val at = p.getLong("diff_at", 0L).takeIf { it > 0 } ?: return null
        val d = FileIndex.Diff(load(ctx, "novos").orEmpty(), load(ctx, "alterados").orEmpty(), load(ctx, "sumidos").orEmpty())
        return d to at
    }

    private fun alert(ctx: Context, a: FileIndex.Alert, now: Long) {
        val p = prefs(ctx)
        val k = "alert_" + a.key.substringBefore(':')
        if (now - p.getLong(k, 0L) < ALERT_COOLDOWN) return
        p.edit().putLong(k, now).apply()
        HelioPopup.show(
            ctx, "files:${a.key.substringBefore(':')}", a.title, a.text,
            if (a.level >= 2) HelioPopup.Tone.BAD else HelioPopup.Tone.WARN,
            listOfNotNull(HelioPopup.Btn.OpenHelio("Abrir o Hélio"), if (a.level >= 2) HelioPopup.Btn.Panic("Travar agora") else null),
            force = true, channel = MonitorApp.CHANNEL_ALERTS,
        )
    }

    /** De tempos em tempos (30 dias por padrão): repetidos (mesmo nome e tamanho) e sem uso há 6+ meses. */
    private fun tidyNotice(ctx: Context, entries: List<FileIndex.Entry>, now: Long) {
        val days = tidyEvery(ctx)
        if (days <= 0) return
        val p = prefs(ctx)
        val last = p.getLong("tidy_at", 0L)
        if (last == 0L) { p.edit().putLong("tidy_at", now - days * DAY + 3 * HOUR).apply(); return } // primeiro aviso 3 h depois de ligar
        if (now - last < days * DAY) return
        p.edit().putLong("tidy_at", now).apply()
        val t = FileIndex.tidy(entries, now)
        if (!t.worth) return
        val parts = buildList {
            if (t.dupCopies > 0) add("${t.dupCopies} cópia(s) repetida(s) (mesmo nome e tamanho) ocupando ${com.coffeelabs.monitor.util.Fmt.bytes(t.dupBytes)}")
            if (t.unusedCount > 0) add("${t.unusedCount} arquivo(s) sem uso há 6+ meses (${com.coffeelabs.monitor.util.Fmt.bytes(t.unusedBytes)})")
        }
        HelioPopup.show(
            ctx, "files:tidy", "🧹 Dá para liberar ${com.coffeelabs.monitor.util.Fmt.bytes(t.dupBytes + t.unusedBytes)}",
            parts.joinToString(" e ") + ". Nada é apagado sem a sua digital.",
            HelioPopup.Tone.INFO,
            buildList {
                if (t.dupCopies > 0) add(HelioPopup.Btn.Ask("Ver repetidos", ASK_DUPS))
                if (t.unusedCount > 0) add(HelioPopup.Btn.Ask("Ver sem uso", ASK_UNUSED))
            },
            force = true,
        )
    }

    // ---------- guardar a foto (gzip, pasta privada) ----------

    private fun save(ctx: Context, name: String, entries: List<FileIndex.Entry>) {
        val f = File(dir(ctx), "$name.gz")
        val tmp = File(f.parentFile, "$name.tmp")
        GZIPOutputStream(tmp.outputStream().buffered()).use { it.write(FileIndex.encode(entries).toByteArray()) }
        tmp.renameTo(f)
    }

    private fun load(ctx: Context, name: String = "indice"): List<FileIndex.Entry>? {
        val f = File(dir(ctx), "$name.gz")
        if (!f.isFile) return null
        return runCatching { GZIPInputStream(f.inputStream().buffered()).use { FileIndex.decode(String(it.readBytes())) } }.getOrNull()
    }

    // ---------- apagar (quarentena) e restaurar ----------

    fun quarantine(ctx: Context) = Quarantine(File(ctx.filesDir, "helio/quarentena"), KeystoreSealer())

    /**
     * Confere que o caminho pedido é um arquivo de verdade dentro do armazenamento compartilhado
     * (sem "../", sem pasta privada de app, sem a lixeira da Limpeza).
     */
    fun target(rel: String): File? = runCatching {
        val root = root().canonicalFile
        val f = File(root, rel).canonicalFile
        val r = f.path.removePrefix(root.path + File.separator)
        val ok = f.path.startsWith(root.path + File.separator) && f.isFile &&
            !r.startsWith("Android/data/") && !r.startsWith("Android/obb/") && !r.startsWith(FileCleaner.TRASH_DIR + "/")
        f.takeIf { ok }
    }.getOrNull()

    data class Done(val ok: List<String>, val bytes: Long, val failed: List<Pair<String, String>>, val noSpace: Boolean)

    /** Manda para a quarentena (a digital já foi confirmada). */
    fun delete(ctx: Context, rels: List<String>): Done {
        val q = quarantine(ctx)
        val ok = ArrayList<String>()
        val failed = ArrayList<Pair<String, String>>()
        var bytes = 0L
        var noSpace = false
        val root = root().canonicalFile
        for (item in rels.distinct()) {
            // cópia de um repetido: "cópia␁a que fica". Só apaga se o conteúdo for igual ao da que fica.
            val rel = item.substringBefore(com.coffeelabs.monitor.assistant.FileSkill.KEEP)
            val keepRel = item.substringAfter(com.coffeelabs.monitor.assistant.FileSkill.KEEP, "").ifEmpty { null }
            val f = target(rel)
            if (f == null) { failed.add(rel to "não está mais lá"); continue }
            if (keepRel != null) {
                val k = target(keepRel)
                if (k == null || k.canonicalPath == f.canonicalPath) { failed.add(rel to "a cópia que ia ficar sumiu; não apaguei"); continue }
                if (k.length() != f.length() || sha(k) != sha(f)) { failed.add(rel to "conteúdo diferente da que fica; não apaguei"); continue }
            }
            val realRel = f.path.removePrefix(root.path + File.separator)
            q.put(f, realRel).fold(
                onSuccess = { ok.add(realRel); bytes += it.size },
                onFailure = { e ->
                    if (e is Quarantine.NoSpace) noSpace = true
                    failed.add(rel to (if (e is Quarantine.NoSpace) "falta espaço para a cópia" else e.message ?: "erro"))
                },
            )
        }
        if (ok.isNotEmpty()) {
            val p = prefs(ctx)
            p.edit().putStringSet("own_removed", p.getStringSet("own_removed", emptySet()).orEmpty() + ok).apply()
            // a lista guardada já não tem esses arquivos
            cache = cache?.let { (t, l) -> val gone = ok.toSet(); t to l.filter { it.rel !in gone } }
            runCatching { MediaScannerConnection.scanFile(ctx, ok.map { File(root, it).path }.toTypedArray(), null, null) }
        }
        return Done(ok, bytes, failed, noSpace)
    }

    private fun sha(f: File): String? = runCatching {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().buffered().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    /** Devolve da quarentena para o lugar de onde saiu. Devolve (nome restaurado ou erro). */
    fun restore(ctx: Context, ids: List<String>): List<Pair<String, Result<File>>> {
        val q = quarantine(ctx)
        val items = q.list().associateBy { it.id }
        val root = root().canonicalFile
        return ids.map { id ->
            val item = items[id] ?: return@map id to Result.failure<File>(IllegalStateException("já não está na quarentena"))
            val dest = runCatching { File(root, item.rel).canonicalFile }.getOrNull()
            if (dest == null || !dest.path.startsWith(root.path + File.separator)) return@map item.name to Result.failure<File>(IllegalStateException("caminho inválido"))
            val r = q.restore(id, dest)
            r.onSuccess { runCatching { MediaScannerConnection.scanFile(ctx, arrayOf(it.path), null, null) } }
            item.name to r
        }.also { cache = null }
    }

    /** Some de vez o que passou de 7 dias na quarentena (trabalho em segundo plano). */
    fun purgeOld(ctx: Context) { runCatching { quarantine(ctx).purge(Quarantine.DAYS * DAY) } }
}
